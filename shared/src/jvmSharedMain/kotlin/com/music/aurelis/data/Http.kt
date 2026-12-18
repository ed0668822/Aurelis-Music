// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.data

import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.Source
import okio.buffer
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * One OkHttp client for the whole app.
 *
 * Sharing matters: googlevideo binds a stream URL to the connection context of
 * the `player` request that minted it. If Innertube and ExoPlayer used
 * separate HTTP stacks they could resolve to different addresses and the
 * media fetch would come back 403. Sharing the transport keeps DNS and
 * connection pooling identical for both. It does not keep the address family
 * identical: the player request and the media fetch go to different hosts,
 * and fast fallback picks IPv4 or IPv6 for each connection on its own. That
 * part is [YouTubeAddressFamily]'s, through the resolver and guard installed
 * below.
 *
 * That sharing has a cost the defaults don't budget for. Every request the
 * app makes — [Innertube]'s player/browse calls, NewPipe's own signature and
 * `next`-endpoint fetches, [ChunkedDataSource][com.music.aurelis.playback.ChunkedDataSource]
 * and [AudioCache][com.music.aurelis.playback.AudioCache]'s multi-megabyte
 * chunk downloads, and every [StreamResolver] probe — funnels through this
 * one client, and OkHttp's stock [Dispatcher] allows only 5 requests in
 * flight to a single host at a time. A track streaming while its successor
 * pre-caches is two or three of those requests already; a resolve running
 * alongside them queues behind whichever is occupying the rest — invisibly,
 * since a request stuck in OkHttp's queue and a slow server both just look
 * like a request that took several extra seconds. Sized well past anything
 * this app actually drives concurrently, so the queue is never the reason a
 * request was slow.
 */
object Http {

    // ---- Temporary data-usage instrumentation --------------------------
    private const val USAGE_LOGGING_ENABLED = false
    private const val USAGE_TAG = "BCDataUsage"
    private val usageTotals = ConcurrentHashMap<String, AtomicLong>()

    /** Closing an idle TLS socket can perform network I/O, so never do it on the caller's thread. */
    private val connectionEvictor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "Aurelis-connection-evictor").apply { isDaemon = true }
    }

    private class CountingSource(source: Source, private val onClose: (Long) -> Unit) :
        ForwardingSource(source) {
        private var bytes = 0L
        override fun read(sink: Buffer, byteCount: Long): Long {
            val read = super.read(sink, byteCount)
            if (read > 0) bytes += read
            return read
        }
        override fun close() {
            super.close()
            onClose(bytes)
        }
    }

    private class CountedBody(
        private val delegate: ResponseBody,
        private val counted: BufferedSource,
    ) : ResponseBody() {
        override fun contentType() = delegate.contentType()
        override fun contentLength() = delegate.contentLength()
        override fun source() = counted
    }

    private val usageInterceptor = okhttp3.Interceptor { chain ->
        val request = chain.request()
        val response = chain.proceed(request)
        val body = response.body
        if (body == null) {
            response
        } else {
            val host = request.url.host
            val range = request.header("Range")
            val counting = CountingSource(body.source()) { bytes ->
                val total = usageTotals.computeIfAbsent(host) { AtomicLong() }.addAndGet(bytes)
                DebugLog.d(
                    USAGE_TAG,
                    "$host ${request.method} ${request.url.encodedPath} " +
                        "range=$range status=${response.code} bytes=$bytes total[$host]=$total",
                )
            }.buffer()
            response.newBuilder().body(CountedBody(body, counting)).build()
        }
    }
    // ---- End temporary instrumentation ----------------------------------

    /**
     * The dispatcher's thread pool, which nothing outside this object can shut down.
     *
     * Ktor's OkHttp engine, on [io.ktor.client.HttpClient.close], shuts down the
     * dispatcher executor of the client it built from `preconfigured`. That client
     * comes from `newBuilder()`, so it shares this app-wide dispatcher. Shutdown
     * is a no-op here, so the pool lives as long as the process does. Its threads
     * still die after a minute idle.
     */
    private class ProcessLifetimeExecutor(
        private val delegate: ExecutorService,
    ) : AbstractExecutorService() {
        override fun execute(command: Runnable) = delegate.execute(command)
        override fun shutdown() = Unit
        override fun shutdownNow(): MutableList<Runnable> = mutableListOf()
        override fun isShutdown() = false
        override fun isTerminated() = false
        override fun awaitTermination(timeout: Long, unit: TimeUnit) = false
    }

    private val dispatcherExecutor: ExecutorService = ProcessLifetimeExecutor(
        // OkHttp's own default pool: unbounded, no queue, idle threads reaped.
        ThreadPoolExecutor(0, Int.MAX_VALUE, 60, TimeUnit.SECONDS, SynchronousQueue()) { task ->
            Thread(task, "OkHttp Dispatcher").apply { isDaemon = false }
        },
    )

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .dispatcher(Dispatcher(dispatcherExecutor).apply { maxRequestsPerHost = 16 })
        .connectionPool(ConnectionPool(16, 5, TimeUnit.MINUTES))
        // YouTube on IPv4 only, on networks where the families split its link
        // from its media; everything else resolves as the system does.
        .dns(YouTubeAddressFamily.dns)
        .addInterceptor(YouTubeAddressFamily.connectGuard)
        .addNetworkInterceptor(com.music.aurelis.data.webdav.WebDavAuth.networkInterceptor)
        .apply { if (USAGE_LOGGING_ENABLED) addNetworkInterceptor(usageInterceptor) }
        .build()

    /** Drops pooled connections after an address-family change. */
    fun evictConnections() {
        connectionEvictor.execute { client.connectionPool.evictAll() }
    }
}
