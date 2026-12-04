// SPDX-License-Identifier: LGPL-3.0-or-later
package com.music.aurelis.fusion

import ai.onnxruntime.OrtSession
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CancellationException
import java.util.concurrent.FutureTask
import java.util.concurrent.PriorityBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.Semaphore
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

internal class WorkContext(private val deadline: Long) {
    private var cancelled = false
    private var running: OrtSession.RunOptions? = null

    fun remaining() = deadline - System.nanoTime()

    @Synchronized
    fun check() {
        if (cancelled || Thread.currentThread().isInterrupted) throw CancellationException()
        if (remaining() <= 0) throw TimeoutException()
    }

    @Synchronized
    fun cancel() {
        cancelled = true
        running?.let { runCatching { it.setTerminate(true) } }
    }

    fun <T> inference(action: (OrtSession.RunOptions) -> T): T {
        return OrtSession.RunOptions().use { options ->
            synchronized(this) {
                check()
                running = options
            }
            try {
                action(options).also { check() }
            } finally {
                synchronized(this) { running = null }
            }
        }
    }

    companion object {
        private val worker = ThreadLocal<Boolean>()
        fun onWorker(): Boolean = worker.get() == true
        fun enter() = worker.set(true)
        fun leave() = worker.remove()
    }
}

internal class Scheduler(val limit: Int) : AutoCloseable {
    private val sequence = AtomicLong()
    private val nextThread = AtomicInteger()
    private val active = AtomicInteger()
    private val peak = AtomicInteger()
    private val inFlight = Semaphore(64)
    private val jobs = ConcurrentHashMap.newKeySet<Job<*>>()
    @Volatile private var playing = false

    fun playback(active: Boolean) {
        playing = active
        if (active) jobs.forEach(::cancel)
    }

    private val executor = ThreadPoolExecutor(
        limit, limit, 0, TimeUnit.SECONDS, PriorityBlockingQueue(),
        { action -> Thread(action, "fusion-ai-${nextThread.incrementAndGet()}") },
    )
    val peakWorkers get() = peak.get()

    internal class Job<T>(
        val context: WorkContext, private val priority: Priority, private val order: Long,
        private val finished: () -> Unit, action: Callable<T>,
    ) : FutureTask<T>(action), Comparable<Job<*>> {
        override fun compareTo(other: Job<*>): Int = compareValuesBy(this, other, { it.priority }, { it.order })
        override fun done() = finished()
    }

    fun <T> submit(priority: Priority, timeoutMs: Long, work: (WorkContext) -> T): Job<T> {
        if (playing) throw CancellationException("Playback has priority")
        if (!inFlight.tryAcquire()) throw RejectedExecutionException("Fusion Core queue full")
        val context = WorkContext(System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs))
        lateinit var job: Job<T>
        job = Job(context, priority, sequence.incrementAndGet(), { jobs.remove(job); inFlight.release() }, Callable {
            val running = active.incrementAndGet()
            peak.accumulateAndGet(running, ::maxOf)
            WorkContext.enter()
            try {
                context.check()
                work(context)
            } finally {
                WorkContext.leave()
                active.decrementAndGet()
            }
        })
        jobs.add(job)
        if (playing) {
            cancel(job)
            throw CancellationException("Playback has priority")
        }
        try {
            executor.execute(job)
        } catch (error: RejectedExecutionException) {
            job.cancel(false)
            throw error
        }
        return job
    }

    fun <T> await(job: Job<T>): T {
        try {
            return job.get(job.context.remaining().coerceAtLeast(0), TimeUnit.NANOSECONDS)
        } catch (error: TimeoutException) {
            cancel(job)
            throw error
        } catch (error: InterruptedException) {
            cancel(job)
            Thread.currentThread().interrupt()
            throw CancellationException()
        }
    }

    fun cancel(job: Job<*>) {
        job.context.cancel()
        job.cancel(true)
        executor.remove(job)
    }

    override fun close() {
        executor.shutdown()
        executor.awaitTermination(65, TimeUnit.SECONDS)
        check(executor.isTerminated) { "Fusion Core still has native work running" }
    }
}
