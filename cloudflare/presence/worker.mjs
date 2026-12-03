// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

import { DurableObject } from "cloudflare:workers";
import { dashboard } from "./dashboard.mjs";
import { evaluateIdentity } from "./identity.mjs";

const PRESENCE_PATH = "/v1/presence";
const STATS_PATH = "/v1/stats/live";
const STATS_CACHE_SECONDS = 20;
const METRICS_PATH = "/v2/stats";
const INSTALL_HEADER = "X-Aurelis-Installation";
const ACCOUNT_HEADER = "X-Aurelis-Signed-In";
const ACCOUNT_IN_HEADER = "X-Aurelis-Account-IN";
const IN_PATTERN = /^[0-9a-f]{64}$/;
const HISTORY_KEY = "history-v2";
const DOWNLOAD_KEY = "apk-downloads-v2";
const DOWNLOAD_TTL = 15 * 60 * 1000;
const HLL_SIZE = 4096;
const enc = new TextEncoder();

// Store a cardinality sketch, never an installation list.
export function addInstallation(registers, digest) {
  const index = (digest[0] << 4) | (digest[1] >>> 4);
  let rank = 1;
  for (let i = 12; i < digest.length * 8; i++, rank++) {
    if (digest[i >>> 3] & (128 >>> (i & 7))) break;
  }
  if (registers[index] >= rank) return false;
  registers[index] = rank;
  return true;
}
export function estimateInstallations(registers) {
  let sum = 0, empty = 0;
  for (const rank of registers) { sum += 2 ** -rank; if (!rank) empty++; }
  const m = registers.length;
  const estimate = (0.7213 / (1 + 1.079 / m)) * m * m / sum;
  return Math.round(empty && estimate <= 2.5 * m ? m * Math.log(m / empty) : estimate);
}

async function collectDownloads(env, previous) {
  const counts = { ...(previous?.counts || {}) };
  const headers = { "User-Agent": "Aurelis-Presence", Accept: "application/vnd.github+json" };
  if (env.GITHUB_RELEASES_TOKEN) headers.Authorization = "Bearer " + env.GITHUB_RELEASES_TOKEN;
  const base = "https://api.github.com/repos/ed0668822/Aurelis-Music";
  async function pages(path, consume) {
    for (let page = 1; page <= 100; page++) {
      const response = await fetch(base + path + "?per_page=100&page=" + page, { headers, redirect: "error", signal: AbortSignal.timeout(8000) });
      if (!response.ok) throw new Error("GitHub unavailable");
      const data = await response.json();
      if (!Array.isArray(data)) throw new Error("Invalid GitHub response");
      for (const item of data) await consume(item);
      if (data.length < 100 || !/rel="next"/.test(response.headers.get("Link") || "")) return;
    }
    throw new Error("GitHub pagination limit");
  }
  await pages("/releases", async release => {
    if (release.draft || !Number.isSafeInteger(release.id)) return;
    await pages("/releases/" + release.id + "/assets", asset => {
      if (!/\.apk$/i.test(asset.name || "") || !Number.isSafeInteger(asset.id) ||
          !Number.isSafeInteger(asset.download_count) || asset.download_count < 0) return;
      const key = String(asset.id);
      counts[key] = Math.max(counts[key] || 0, asset.download_count);
    });
  });
  return { counts, checkedAt: Date.now() };
}

const MAX_CONNECTIONS = 4096;
const SESSION_HEADER = "X-Aurelis-Session";
const SESSION_ID = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;
const SESSION_TIMEOUT_MS = 4 * 60 * 1000;

export default {
  async fetch(request, env, ctx) {
    const url = new URL(request.url);
    if (url.pathname === "/v2/identity") return evaluateIdentity(request, env);
    if (url.pathname !== "/" && url.pathname !== PRESENCE_PATH && url.pathname !== STATS_PATH && url.pathname !== METRICS_PATH) {
      return new Response(null, { status: 404 });
    }
    if (request.method !== "GET") {
      return new Response(null, { status: 405, headers: { Allow: "GET" } });
    }

    if (url.pathname === "/") {
      const nonce = crypto.randomUUID();
      return new Response(dashboard(nonce), {
        headers: {
          "Content-Type": "text/html; charset=utf-8",
          "Content-Security-Policy": `default-src 'none'; script-src 'nonce-${nonce}'; style-src 'nonce-${nonce}'; connect-src 'self'; base-uri 'none'; frame-ancestors 'none'`,
          "X-Content-Type-Options": "nosniff",
          "Referrer-Policy": "no-referrer",
          "Cache-Control": "no-store",
        },
      });
    }

    const presence = env.PRESENCE.getByName("aurelis-live");
    if (url.pathname === PRESENCE_PATH) {
      if (request.headers.get("Upgrade")?.toLowerCase() !== "websocket") {
        return new Response(null, { status: 426 });
      }
      // Browser pages only read the aggregate. Android's client has no Origin.
      if (request.headers.has("Origin")) {
        return new Response(null, { status: 403 });
      }
      const address = request.headers.get("CF-Connecting-IP") || "unknown";
      if (!(await env.PRESENCE_LIMIT.limit({ key: address })).success) {
        return new Response(null, { status: 429, headers: { "Retry-After": "60" } });
      }
      // Forward only validated statistics headers; never forward legacy account hashes,
      // cookies, or the client IP to the Durable Object.
      const headers = new Headers(request.headers);
      for (const name of [...headers.keys()]) {
        if (![SESSION_HEADER.toLowerCase(), INSTALL_HEADER.toLowerCase(), ACCOUNT_HEADER.toLowerCase(), ACCOUNT_IN_HEADER.toLowerCase(), "upgrade", "connection", "sec-websocket-key", "sec-websocket-version", "sec-websocket-extensions"].includes(name.toLowerCase())) headers.delete(name);
      }
      for (const name of [SESSION_HEADER, INSTALL_HEADER, ACCOUNT_HEADER, ACCOUNT_IN_HEADER]) {
        const value = request.headers.get(name);
        if (value !== null) headers.set(name, value);
      }
      return presence.fetch(new Request(request.url, { headers }));
    }

    if (url.pathname === METRICS_PATH) {
      const key = new Request(new URL(METRICS_PATH, url));
      const cached = await caches.default.match(key);
      if (cached) return cached;
      const response = Response.json(await presence.metrics(), {
        headers: { "Access-Control-Allow-Origin": "*", "Cache-Control": "public, max-age=20" },
      });
      ctx.waitUntil(caches.default.put(key, response.clone()));
      return response;
    }

    // A single cache entry per host and edge location, regardless of query params.
    const cacheKey = new Request(new URL(STATS_PATH, url));
    const cached = await caches.default.match(cacheKey);
    if (cached) return cached;
    const response = Response.json(
      { activeSessions: await presence.activeSessions() },
      {
        headers: {
          "Access-Control-Allow-Origin": "*",
          "Cache-Control": `public, max-age=${STATS_CACHE_SECONDS}`,
        },
      },
    );
    ctx.waitUntil(caches.default.put(cacheKey, response.clone()));
    return response;
  },
};

export class AurelisPresence extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env);
    this.ctx = ctx;
    this.env = env;
    ctx.setWebSocketAutoResponse(new WebSocketRequestResponsePair("ping", "pong"));
  }

  async fetch(request) {
    // Older Android builds omit the session header.
    const id = request.headers.get(SESSION_HEADER);
    if (id !== null && !SESSION_ID.test(id)) {
      return new Response(null, { status: 400 });
    }
    const previous = id === null ? [] : this.ctx.getWebSockets(id);
    if (previous.length === 0 && this.ctx.getWebSockets().length >= MAX_CONNECTIONS) {
      return new Response(null, { status: 503, headers: { "Retry-After": "60" } });
    }

    const installation = request.headers.get(INSTALL_HEADER);
    const signedIn = request.headers.get(ACCOUNT_HEADER) === "1";
    if (installation !== null && !SESSION_ID.test(installation)) return new Response(null, { status: 400 });
    const accountIn = request.headers.get(ACCOUNT_IN_HEADER);
    if (accountIn !== null && (!signedIn || !IN_PATTERN.test(accountIn))) return new Response(null, { status: 400 });
    // Only live socket attachments retain a domain-separated digest of the pseudonym.
    // No account history or per-account endpoint is maintained.
    const accountTag = accountIn ? Array.from(new Uint8Array(await crypto.subtle.digest("SHA-256",
      enc.encode("aurelis-live-account-v1:" + accountIn))), x => x.toString(16).padStart(2, "0")).join("") : null;
    let installationTag = null;
    if (installation !== null) {
      const digest = new Uint8Array(await crypto.subtle.digest("SHA-256", enc.encode("aurelis-install-v2:" + installation)));
      installationTag = Array.from(digest, x => x.toString(16).padStart(2, "0")).join("");
      await this.ctx.storage.transaction(async txn => {
        const registers = await txn.get(HISTORY_KEY) || new Uint8Array(HLL_SIZE);
        if (addInstallation(registers, digest)) await txn.put(HISTORY_KEY, registers);
      });
    }
    // Re-check the connection limit after async storage operations.
    const current = id === null ? [] : this.ctx.getWebSockets(id);
    if (current.length === 0 && this.ctx.getWebSockets().length >= MAX_CONNECTIONS) {
      return new Response(null, { status: 503, headers: { "Retry-After": "60" } });
    }
    const [client, server] = Object.values(new WebSocketPair());
    if (id === null) {
      this.ctx.acceptWebSocket(server);
    } else {
      this.ctx.acceptWebSocket(server, [id]);
      server.serializeAttachment({ connectedAt: Date.now(), installationTag, signedIn, accountTag });
      for (const socket of current) {
        if (socket.readyState === WebSocket.OPEN) socket.close(1000, "Session reconnected");
      }
    }
    if (id === null) server.serializeAttachment({ connectedAt: Date.now(), installationTag, signedIn, accountTag });
    return new Response(null, { status: 101, webSocket: client });
  }

  liveSockets() {
    const cutoff = Date.now() - SESSION_TIMEOUT_MS;
    return this.ctx.getWebSockets().filter((socket) => {
      if (socket.readyState !== WebSocket.OPEN) return false;
      const attachment = socket.deserializeAttachment();
      const connectedAt = typeof attachment === "number" ? attachment : attachment?.connectedAt;
      if (connectedAt == null) return true;
      const lastPing = this.ctx.getWebSocketAutoResponseTimestamp(socket)?.getTime();
      return (lastPing ?? connectedAt) > cutoff;
    });
  }

  activeSessions() { return this.liveSockets().length; }

  async metrics() {
    const sockets = this.liveSockets();
    const installs = new Set(), signedIn = new Set(), accounts = new Set(), identifiedInstalls = new Set();
    let unidentifiedSessions = 0;
    for (const socket of sockets) {
      const meta = socket.deserializeAttachment();
      if (!meta?.installationTag) { unidentifiedSessions++; continue; }
      installs.add(meta.installationTag);
      if (meta.signedIn) signedIn.add(meta.installationTag);
      if (meta.signedIn && meta.accountTag) { accounts.add(meta.accountTag); identifiedInstalls.add(meta.installationTag); }
    }
    const history = await this.ctx.storage.get(HISTORY_KEY);
    let downloads = await this.ctx.storage.get(DOWNLOAD_KEY);
    // Coalesce refresh requests and back off failures without returning a fake zero.
    if ((!downloads || Date.now() - downloads.checkedAt >= DOWNLOAD_TTL) &&
        (!this.lastDownloadAttempt || Date.now() - this.lastDownloadAttempt >= DOWNLOAD_TTL)) {
      this.lastDownloadAttempt = Date.now();
      try {
        downloads = await collectDownloads(this.env, downloads);
        await this.ctx.storage.put(DOWNLOAD_KEY, downloads);
      } catch { /* retain the last successful aggregate */ }
    }
    return {
      schemaVersion: 2, activeSessions: sockets.length,
      activeInstallations: installs.size,
      activeSignedInInstallations: signedIn.size,
      activeUniqueAccounts: accounts.size,
      signedInInstallationsWithoutAccountIN: [...signedIn].filter(x => !identifiedInstalls.has(x)).length,
      activeIdentitiesEstimate: accounts.size + [...installs].filter(x => !identifiedInstalls.has(x)).length,
      unidentifiedSessions,
      historicalInstallationsEstimate: history ? estimateInstallations(history) : 0,
      historicalInstallationsRelativeError: 1.04 / Math.sqrt(HLL_SIZE),
      apkDownloads: downloads ? Object.values(downloads.counts).reduce((a,b) => a+b,0) : null,
      apkDownloadsAsOf: downloads ? new Date(downloads.checkedAt).toISOString() : null,
      apkDownloadsStale: !downloads || Date.now() - downloads.checkedAt >= DOWNLOAD_TTL,
      asOf: new Date().toISOString()
    };
  }

  webSocketMessage(socket) {
    // Cloudflare answers the keepalive before dispatching to the object.
    socket.close(1008, "Presence sockets do not accept messages");
  }
}
