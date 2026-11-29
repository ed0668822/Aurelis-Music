// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

import { DurableObject } from "cloudflare:workers";
import { dashboard } from "./dashboard.mjs";

const PRESENCE_PATH = "/v1/presence";
const STATS_PATH = "/v1/stats/live";
const STATS_CACHE_SECONDS = 20;
const MAX_CONNECTIONS = 4096;
const SESSION_HEADER = "X-Aurelis-Session";
const SESSION_ID = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;
const SESSION_TIMEOUT_MS = 4 * 60 * 1000;

export default {
  async fetch(request, env, ctx) {
    const url = new URL(request.url);
    if (url.pathname !== "/" && url.pathname !== PRESENCE_PATH && url.pathname !== STATS_PATH) {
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
      return presence.fetch(request);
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
    ctx.setWebSocketAutoResponse(new WebSocketRequestResponsePair("ping", "pong"));
  }

  fetch(request) {
    // Older Android builds omit the session header.
    const id = request.headers.get(SESSION_HEADER);
    if (id !== null && !SESSION_ID.test(id)) {
      return new Response(null, { status: 400 });
    }
    const previous = id === null ? [] : this.ctx.getWebSockets(id);
    if (previous.length === 0 && this.ctx.getWebSockets().length >= MAX_CONNECTIONS) {
      return new Response(null, { status: 503, headers: { "Retry-After": "60" } });
    }

    const [client, server] = Object.values(new WebSocketPair());
    if (id === null) {
      this.ctx.acceptWebSocket(server);
    } else {
      this.ctx.acceptWebSocket(server, [id]);
      server.serializeAttachment(Date.now());
      for (const socket of previous) {
        if (socket.readyState === WebSocket.OPEN) socket.close(1000, "Session reconnected");
      }
    }
    return new Response(null, { status: 101, webSocket: client });
  }

  activeSessions() {
    const cutoff = Date.now() - SESSION_TIMEOUT_MS;
    return this.ctx.getWebSockets().filter((socket) => {
      if (socket.readyState !== WebSocket.OPEN) return false;
      const connectedAt = socket.deserializeAttachment();
      if (connectedAt == null) return true;
      const lastPing = this.ctx.getWebSocketAutoResponseTimestamp(socket)?.getTime();
      return (lastPing ?? connectedAt) > cutoff;
    }).length;
  }

  webSocketMessage(socket) {
    // Cloudflare answers the keepalive before dispatching to the object.
    socket.close(1008, "Presence sockets do not accept messages");
  }
}
