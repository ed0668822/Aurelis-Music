// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

import { DurableObject } from "cloudflare:workers";
import { dashboard } from "./dashboard.mjs";
import { observeAccountHistory } from "./account-history.mjs";
import { evaluateIdentity } from "./identity.mjs";
import {
  aggregateReports, decodeReport, INTELLIGENCE_REPORT, mergeDeviceReports,
  REPORT_OBJECT_PREFIX, REPORT_WINDOW_MS,
} from "./intelligence-reports.mjs";

const PRESENCE_PATH = "/v1/presence";
const STATS_PATH = "/v1/stats/live";
const STATS_CACHE_SECONDS = 20;
const METRICS_PATH = "/v2/stats";
const PANEL_PATH = "/v1/panel";
const HISTORY_SEED_KEY = "history-v2-seed";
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
const REPORT_MINIMUM_INTERVAL_MS = 75_000;
const REPORT_RETRY_MS = 120_000;
const REPORT_MAX_RETRY_AGE_MS = 30 * 60_000;
const REPORT_MAX_INSTALLATIONS = 8_192;
const REPORT_RECEIVER = "https://aurelis-control-center.vercel.app/api/intelligence-reports";

export default {
  async fetch(request, env, ctx) {
    const url = new URL(request.url);
    if (url.pathname === "/healthz") {
      if (request.method !== "GET") return new Response(null,{status:405,headers:{Allow:"GET"}});
      return Response.json({ok:true,provider:"presence",healthSchema:1,release:/^[a-f0-9]{40}$/i.test(env.AURELIS_RELEASE_SHA||"")?env.AURELIS_RELEASE_SHA:null},{headers:{"Cache-Control":"no-store"}});
    }
    if (url.pathname === "/v2/identity") return evaluateIdentity(request, env);
    if (url.pathname !== "/" && url.pathname !== PRESENCE_PATH && url.pathname !== STATS_PATH && url.pathname !== METRICS_PATH && url.pathname !== PANEL_PATH) {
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
          "Content-Security-Policy": `default-src 'none'; script-src 'nonce-${nonce}'; style-src 'nonce-${nonce}'; img-src https://avatars.githubusercontent.com; connect-src 'self' wss://${url.host}; base-uri 'none'; frame-ancestors 'none'`,
          "X-Content-Type-Options": "nosniff",
          "Referrer-Policy": "no-referrer",
          "Cache-Control": "no-store",
        },
      });
    }

    // Keep the deployed dashboard transport compatible; the dashboard itself is not modified.
    if (url.pathname === PANEL_PATH) {
      if (request.headers.get("Upgrade")?.toLowerCase() !== "websocket") return new Response(null, {status:426});
      if (request.headers.get("Origin") !== url.origin) return new Response(null, {status:403});
      return env.PRESENCE.getByName("dashboard-viewers").fetch(request);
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
    if (new URL(request.url).pathname === PANEL_PATH) {
      if (this.ctx.getWebSockets().length >= MAX_CONNECTIONS) return new Response(null, {status:503});
      const [client, server] = Object.values(new WebSocketPair());
      this.ctx.acceptWebSocket(server, ["viewer"]);
      await this.ctx.blockConcurrencyWhile(async () => {
        const previous = await this.ctx.storage.get("reading");
        if (previous && Date.now() - previous.time < 20000) server.send(JSON.stringify(previous));
        else await this.broadcastReading();
        if (!await this.ctx.storage.getAlarm()) await this.ctx.storage.setAlarm(Date.now()+20000);
      });
      return new Response(null,{status:101,webSocket:client});
    }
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
    // Historical counting stores aggregate cardinality registers, not per-account records.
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
    if (accountTag) await observeAccountHistory(this.ctx.storage, [accountTag]);
    if (installationTag && this.env.INTELLIGENCE_REPORT_TOKEN) server.send(INTELLIGENCE_REPORT);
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
  activeInstallations() {
    return new Set(this.liveSockets().map(s => {
      const a=s.deserializeAttachment();
      return a?.installationTag ?? a?.installation;
    }).filter(Boolean)).size;
  }
  activeIdentities() {
    const accounts=new Set(), linked=new Set(), installs=new Set();
    for(const socket of this.liveSockets()){
      const a=socket.deserializeAttachment();
      const install=a?.installationTag ?? a?.installation;
      if(!install) continue;
      installs.add(install);
      if(a.accountTag){accounts.add(a.accountTag);linked.add(install);}
    }
    return accounts.size+[...installs].filter(i=>!linked.has(i)).length;
  }
  async broadcastReading() {
    const live=this.env.PRESENCE.getByName("aurelis-live");
    let usage=null;
    const cached=await this.ctx.storage.get("usage-summary");
    if(cached && Date.now()-cached.time<60000) usage=cached.value;
    else if(this.env.USAGE) {
      try {
        usage=await this.env.USAGE.prepare("SELECT t.installations,t.sessions,a.accounts,a.linked_installations,MAX(0,t.installations-a.linked_installations) AS anonymous_installations FROM totals t JOIN account_totals a ON a.id=t.id WHERE t.id=1").first();
        await this.ctx.storage.put("usage-summary",{time:Date.now(),value:usage});
      } catch { usage=cached?.value??null; }
    }
    const reading={activeSessions:await live.activeSessions(),activeInstallations:await live.activeInstallations(),
      activeIdentities:await live.activeIdentities(),usage,time:Date.now()};
    await this.ctx.storage.put("reading",reading);
    for(const socket of this.ctx.getWebSockets("viewer")) if(socket.readyState===WebSocket.OPEN) socket.send(JSON.stringify(reading));
  }
  async alarm() {
    const name = this.ctx.id.name;
    if (name?.startsWith(REPORT_OBJECT_PREFIX)) {
      await this.flushIntelligenceReports(Number(name.slice(REPORT_OBJECT_PREFIX.length)));
      return;
    }
    if(!this.ctx.getWebSockets("viewer").length) return;
    await this.broadcastReading();
    await this.ctx.storage.setAlarm(Date.now()+20000);
  }

  // Import the old random installation IDs into the aggregate sketch, in bounded
  // batches. Existing D1 data is read-only; no new installation/account links are written.
  async seedHistory() {
    if(!this.env.USAGE) return {complete:true,source:"v2_only"};
    const state=await this.ctx.storage.get(HISTORY_SEED_KEY);
    if(state?.complete) return state;
    if(this.seeding) return state ?? {complete:false,source:"legacy_import"};
    this.seeding=true;
    try {
      const cursor=state?.cursor??"";
      const {results}=await this.env.USAGE.prepare("SELECT lower(hex(id)) AS id FROM installations WHERE id > unhex(?) ORDER BY id LIMIT 250").bind(cursor).all();
      const digests=await Promise.all(results.map(async row=>{
        const v=row.id;
        const id=v.slice(0,8)+"-"+v.slice(8,12)+"-"+v.slice(12,16)+"-"+v.slice(16,20)+"-"+v.slice(20);
        return new Uint8Array(await crypto.subtle.digest("SHA-256",enc.encode("aurelis-install-v2:"+id)));
      }));
      const next={complete:results.length<250,source:"legacy_import",cursor:results.at(-1)?.id??cursor};
      await this.ctx.storage.transaction(async txn=>{
        const registers=await txn.get(HISTORY_KEY)||new Uint8Array(HLL_SIZE);
        for(const digest of digests) addInstallation(registers,digest);
        await txn.put(HISTORY_KEY,registers);
        await txn.put(HISTORY_SEED_KEY,next);
      });
      return next;
    } catch { return {complete:false,source:"legacy_import_unavailable"}; }
    finally {this.seeding=false;}
  }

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
    const accountHistory = await observeAccountHistory(this.ctx.storage, accounts);
    const historySeed = await this.seedHistory();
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
      schemaVersion: 2, ...accountHistory, activeSessions: sockets.length,
      activeInstallations: installs.size,
      activeSignedInInstallations: signedIn.size,
      activeUniqueAccounts: accounts.size,
      signedInInstallationsWithoutAccountIN: [...signedIn].filter(x => !identifiedInstalls.has(x)).length,
      activeIdentitiesEstimate: accounts.size + [...installs].filter(x => !identifiedInstalls.has(x)).length,
      unidentifiedSessions,
      historicalInstallationsEstimate: history ? estimateInstallations(history) : 0,
      historicalInstallationsComplete: historySeed.complete,
      historicalInstallationsSource: historySeed.source,
      historicalInstallationsRelativeError: 1.04 / Math.sqrt(HLL_SIZE),
      apkDownloads: downloads ? Object.values(downloads.counts).reduce((a,b) => a+b,0) : null,
      apkDownloadsAsOf: downloads ? new Date(downloads.checkedAt).toISOString() : null,
      apkDownloadsStale: !downloads || Date.now() - downloads.checkedAt >= DOWNLOAD_TTL,
      asOf: new Date().toISOString()
    };
  }

  async webSocketMessage(socket, message) {
    const state = socket.deserializeAttachment();
    if (!this.env.INTELLIGENCE_REPORT_TOKEN || !state?.installationTag) {
      socket.close(1008, "Unsupported presence message");
      return;
    }
    const now = Date.now();
    if (now - (state.lastIntelligenceReportAt ?? 0) < REPORT_MINIMUM_INTERVAL_MS) return;
    socket.serializeAttachment({ ...state, lastIntelligenceReportAt: now });
    const report = decodeReport(message, now);
    if (!report) return;
    // The report object only sees a window-scoped deduplication key.
    const digest = new Uint8Array(await crypto.subtle.digest("SHA-256",
      enc.encode(INTELLIGENCE_REPORT + ":" + report.windowStart + ":" + state.installationTag)));
    const key = Array.from(digest, byte => byte.toString(16).padStart(2, "0")).join("");
    try {
      await this.env.PRESENCE.getByName(REPORT_OBJECT_PREFIX + report.windowStart).saveIntelligenceReport(key, report);
    } catch {
      // Presence stays up. The next snapshot carries the same cumulative counters.
    }
  }

  async saveIntelligenceReport(key, report) {
    if (this.ctx.id.name !== REPORT_OBJECT_PREFIX + report.windowStart) return;
    await this.ctx.storage.transaction(async transaction => {
      const windowEnd = report.windowStart + REPORT_WINDOW_MS;
      if (Date.now() >= windowEnd) return;
      const entry = "device:" + key;
      const previous = await transaction.get(entry);
      if (!previous) {
        const total = await transaction.get("device-count") ?? 0;
        if (total >= REPORT_MAX_INSTALLATIONS) return;
        await transaction.put("device-count", total + 1);
        if (total === 0) await transaction.setAlarm(windowEnd);
      }
      const next = mergeDeviceReports(previous, report);
      if (JSON.stringify(previous) !== JSON.stringify(next)) await transaction.put(entry, next);
    });
  }

  async flushIntelligenceReports(windowStart) {
    const windowEnd = windowStart + REPORT_WINDOW_MS;
    if (Date.now() - windowEnd >= REPORT_MAX_RETRY_AGE_MS) {
      await this.ctx.storage.deleteAll();
      return;
    }
    await this.ctx.storage.setAlarm(Date.now() + REPORT_RETRY_MS);
    const token = this.env.INTELLIGENCE_REPORT_TOKEN;
    if (!token) return;
    const reports = await this.ctx.storage.list({ prefix: "device:", limit: REPORT_MAX_INSTALLATIONS });
    if (reports.size > 0) {
      const aggregate = aggregateReports(windowStart, reports.values());
      const response = await fetch(REPORT_RECEIVER, {
        method: "POST",
        headers: { Authorization: "Bearer " + token, "Content-Type": "application/json" },
        body: JSON.stringify(aggregate),
        redirect: "error",
        signal: AbortSignal.timeout(8000),
      }).catch(() => null);
      if (!response?.ok) return;
    }
    await this.ctx.storage.deleteAll();
    await this.ctx.storage.deleteAlarm();
  }
}
