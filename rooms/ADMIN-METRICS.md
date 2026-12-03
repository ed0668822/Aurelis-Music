# Aurelis Together provider routing and admin contract

New rooms prefer Cloudflare. Cloudflare admission stops at 40 allocated rooms (an operational threshold, not a platform quota). Render accepts up to 50 allocated rooms. Existing rooms are never moved solely due to capacity.

- Cloudflare: https://rooms.aurelis-together.workers.dev
- Render: https://aurelis-listen-together.onrender.com

Each exposes GET /healthz (availability), GET /capacity (schemaVersion: 1, provider, acceptingNewRooms, allocatedRooms, roomLimit, observedAtMs), GET /metrics (activeRooms, connectedMembers). All are aggregate-only. Active means at least one connected participant; allocated includes rooms awaiting connections and reconnection grace. Neither endpoint discloses song titles, artists, codes, participant names or membership tokens.

The Vercel panel should fetch both providers server-side with independent timeouts. Sum activeRooms and connectedMembers only when both respond successfully. If one is unavailable, display the known subtotal as partial, not zero or a complete total. Cache samples briefly, label stale readings and avoid frequent Render polling if suspension is desired. /capacity supplies the provider identity and observation timestamp. These endpoints currently return public aggregate statistics; access control for administrative dashboards belongs in the dashboard, and authenticated metrics would require a separate shared secret configuration.

Room codes beginning with 0 are Cloudflare-only; Render's alphabet excludes 0. Provider + code identifies the live room. Codes may be reused after expiry, so they are not permanent historical identifiers. Never fail over a join, control or reconnect to another provider. When Cloudflare returns an explicit HTTP 503 with code server_full and created:false before mutation, the Android client may create a new room on Render. A timed-out or ambiguous create is not retried on another provider automatically.

TLS protects traffic; Cloudflare stores room state encrypted at rest using AES-256-GCM. This is not end-to-end encryption. Render still holds room state in RAM. No Vercel deployment or dashboard change is required for the app routing.
