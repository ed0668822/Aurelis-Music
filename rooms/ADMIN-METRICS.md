# Aurelis Together provider routing and admin contract

New rooms prefer Cloudflare. Cloudflare admission stops at 40 allocated rooms (an operational threshold, not a platform quota). Render accepts up to 50 allocated rooms. Existing rooms are never moved solely due to capacity.

- Cloudflare: https://rooms.aurelis-together.workers.dev
- Render: https://aurelis-listen-together.onrender.com

Each exposes GET /healthz (availability), GET /capacity (schemaVersion: 1, provider, acceptingNewRooms, allocatedRooms, roomLimit, observedAtMs), GET /metrics (activeRooms, connectedMembers). All are aggregate-only. Active means at least one connected participant; allocated includes rooms awaiting connections and reconnection grace. Neither endpoint discloses song titles, artists, codes, participant names or membership tokens.

The Vercel panel should fetch both providers server-side with independent timeouts. Sum activeRooms and connectedMembers only when both respond successfully. If one is unavailable, display the known subtotal as partial, not zero or a complete total. Cache samples briefly, label stale readings and avoid frequent Render polling if suspension is desired. /capacity supplies the provider identity and observation timestamp. These endpoints currently return public aggregate statistics; access control for administrative dashboards belongs in the dashboard, and authenticated metrics would require a separate shared secret configuration.

Room codes beginning with 0 are Cloudflare-only; Render's alphabet excludes 0. Provider + code identifies the live room. Codes may be reused after expiry, so they are not permanent historical identifiers. Never fail over a join, control or reconnect to another provider. When Cloudflare returns an explicit HTTP 503 with code server_full and created:false before mutation, the Android client may create a new room on Render. A timed-out or ambiguous create is not retried on another provider automatically.

TLS protects traffic; Cloudflare stores room state encrypted at rest using AES-256-GCM. This is not end-to-end encryption. Render still holds room state in RAM. No Vercel deployment or dashboard change is required for the app routing.

## C03 — Authenticated metrics migration

Both room providers expose GET /admin/metrics (same aggregate schema as /metrics).
Set a separate random 32-byte base64url secret (43+ characters) as ROOMS_METRICS_TOKEN
in each server; do not share credentials between providers. Missing or malformed
configuration fails closed with 503; absent/incorrect bearer receives 401.
The Vercel server must use the matching credential for each provider, over HTTPS
without redirects. Never embed it in Android or the browser. /healthz and
/capacity stay public for Android admission. Existing public /metrics remains
compatible until the panel and its collectors are updated; only then set
REQUIRE_ROOMS_METRICS_AUTH=true on each room service to protect the old route too.
Verify authorized and unauthorized reads in preview and production before enabling
enforcement. Presence public aggregate and its existing dashboard are unchanged.

## C04 — Client admission circuit breakers

New-room admission uses independent in-memory circuits for Cloudflare and Render.
Two consecutive failed capacity checks open a circuit for 15 seconds; repeated
failed recovery checks increase delay to 30 and at most 60 seconds. A valid full
or available response resets failures. Capacity responses must match schema v1,
the expected provider and a JSON boolean; unknown responses cannot authorize
creation. Existing-room traffic does not use these circuits. No automatic
replay of ambiguous creation POSTs or live room migration is added.

## C08/C09 — Deployment identity and local diagnostics
Health responses add healthSchema:1 and release (40-digit Git SHA or null). Render reads RENDER_GIT_COMMIT; Cloudflare requires AURELIS_RELEASE_SHA explicitly set by the deployer to the exact reviewed commit. Never treat missing release as current or compare whole-repo HEAD with unrelated changes; compare explicit component release targets. Presence /healthz confirms Worker response, not Durable Object or identity readiness. Android manual tests contact only the selected rooms provider, report HTTP status and elapsed device time, and never create rooms, send account identifiers, or change routing. Render manual checks can wake the service. A timeout means not confirmed. Existing health checks remain unchanged.

## C10 — Verification and release gate
The listening-rooms workflow runs local server and authentication integration tests before deployed Render and Cloudflare room lifecycle tests. The private Cloudflare production check is opt-in via the matching GitHub Actions secret; without it the legacy migration route is exercised and private authentication is explicitly not tested. The Render HTTP contract test uses only synthetic local credentials. No tests rotate credentials or change deployment settings. Before enforcing legacy authentication, configure the panel and scheduled collectors, verify authorized/unauthorized requests for each provider, set and check deployed release metadata, and review Android Actions. Passing smoke tests on older deployments does not prove the new server changes are deployed. The additive Vercel monitor remains separate from the original source until an authenticated preview has been verified; do not overwrite the current project with the module alone.
