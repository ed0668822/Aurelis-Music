# Aurelis Operations Intelligence — blocks 1–2

Status: implemented source modules, not a production release. No model training or storage migrations.

## Connection contract
Use existing Vercel environment names: CLOUDFLARE_PRIMARY_API_TOKEN, CLOUDFLARE_ROOMS_API_TOKEN, RENDER_API_KEY, GITHUB_TOKEN, VERCEL_TOKEN. Account IDs must differ. Verify effective read-only permissions in provider consoles before setting OPERATIONS_READ_ONLY_CONFIRMED to the comma-separated labels cloudflare_primary,cloudflare_rooms,render,github,vercel. Default none. The confirmation is an operator attestation, not a token-policy inspection; re-confirm after rotation. No administrative/write token is consumed. Successful requests verify individual capabilities only; 401, 403, 404, 429 and missing data are distinct.

## Collection
- Core collector: 16 scoped GET probes for Cloudflare inventory, GitHub Actions and releases, Render API metrics, and Vercel deployments.
- Additional collector: fixed read-only Cloudflare GraphQL query per account and worker; five-minute aggregates for requests/errors/subrequests and CPU quantiles (provider sampling may apply). POST is transport only, not a mutation.
- Existing public aggregate presence and Cloudflare room/capacity routes: no provider token is forwarded. Historical installation estimates and APK download staleness are preserved.
- Music intelligence and Render room counts use injected, authenticated existing server-side aggregate readers. Missing readers are connection_incomplete; no direct periodic requests to Render's free app. Reports preserve their 15-minute window, never fabricate five-minute telemetry. Partial room totals are explicitly labelled.
- No raw logs, tracks, personal identifiers or secret values are returned. No API endpoint for billing or secrets. No writes to provider resources.

## Integration gate
The authenticated panel adapter combines both collectors, coalesces requests and uses a minimum five-minute per-instance cache. Mount it only using the panel's existing server-side administrator authentication; inject existing aggregate report readers. The production panel source must be recovered in full before changes, because the deployment API returned truncated source. Do not replace it with these modules alone. Production verification requires valid read-only tokens and an authenticated smoke test. The Vercel serverless cache is per-instance, not a global budget guard; persistent storage/scheduling belongs to block 3. No periodic Render wake requests.

## Remaining data gaps
Android playback errors, per-app load latency, model download failure counters, historical usage quotas and Vercel runtime usage require verified aggregate sources or instrumentation. Existing Android music report contract covers component success/failure/fallback and model readiness; do not infer unsupported statistics. Real availability, historical coverage, and permissions must be demonstrated before claiming completion. Neural model remains untrained, planned 19,778 FP64 parameters.

## Validation
Run the dedicated Operations Intelligence read-only checks in GitHub Actions, which uses synthetic fixtures only and no provider secrets. Production probes require separate validation; no payment or deployment changes are authorized by these tests.
