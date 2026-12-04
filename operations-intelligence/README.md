# Aurelis Operations Intelligence — blocks 1–6

Status: implemented source modules, not a production release. Isolated D1 schema created; real training is blocked until sufficient authenticated history exists.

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
Android playback errors, per-app load latency, model download failure counters, historical usage quotas and Vercel runtime usage require verified aggregate sources or instrumentation. Existing Android music report contract covers component success/failure/fallback and model readiness; do not infer unsupported statistics. Real availability, historical coverage, and permissions must be demonstrated before claiming completion. Neural model remains untrained on real history; exact 19,778 FP64 parameter architecture has passed numerical parity tests.

## Validation
Run the dedicated Operations Intelligence read-only checks in GitHub Actions, which uses synthetic fixtures only and no provider secrets. Production probes require separate validation; no payment or deployment changes are authorized by these tests.

## History and neural architecture
Dedicated Cloudflare D1 aurelis-operations, schema v1, five-minute slots. 40 stable aggregate features, explicit missingness, AES-256-GCM encrypted rows, HMAC authenticated ingress with idempotent slot writes. Ingress is not deployed and no automatic history collection is running. Keep history AES key in the trusted storage/export runtime, separate from HMAC. D1 database ID is not a secret. The separate runtime binding writes history; platform read tokens never gain write privileges.

## Blocks 5–6: training and inference
- Internal export-training.mjs streams only validated decrypted aggregate windows to an authenticated private sink; it is not exposed as an HTTP route. Real input must come from the trusted D1 export, not manually fabricated metrics.
- neural/train.py accepts a private JSONL input and writes an **unapproved candidate** in the trusted training environment. It requires at least 6,912 windows over a minimum 30-day span, at least 80% slot coverage and 75% feature coverage, plus target/sequence coverage. Split 60/20/20 chronologically; normalization fit only to training data. Missing inputs are neutral standardized values; masked targets and reconstruction loss.
- Six one-slot forecasts: active sessions, primary Worker requests/errors, active Cloudflare rooms, Render CPU and memory. Historical source windows have different native cadence; predictions represent the next observation, not all underlying events in exactly five minutes.
- One CPU thread, 12-step input, default 12 epochs, at most 24, bounded batches, validation early stopping, persistence and mean baselines. Validation and untouched chronological test must improve the corresponding baselines by 5% overall, with target regression bounded. These are proposed initial gates; they require review on real data.
- neural/inference.mjs validates Ed25519 signatures, exact architecture, schema order, FP64 and real-data evaluation gates; synthetic artifacts cannot be activated. A separately trusted review/signing process is still required. No private signing key belongs in Vercel. Use the trusted pinned public key, not one supplied by the model source. Only call loadModel from a trusted server-side adapter.
- The panel handler invokes the analysis adapter, default disabled; inject loadModel/readHistory and explicitly enable only after real evaluation. Without approved weights or adequate consecutive history it produces rule-based observations, no numeric neural forecasts. Anomaly scores are deviations, not root causes; the validation 99th percentile threshold is provisional and does not certify incident detection accuracy.
- GitHub Actions runs synthetic training and inference contract tests only. Do not upload real JSONL history or trained candidates as public GitHub artifacts. Private real training workflow, model signing and production deployment remain gated on secure history ingestion, enough real data and recovered panel source.
- Existing deployed panel package.json requires Node 22.x despite project setting 26.x; new module and CI require 26.x. Do not overwrite truncated deployment source to fix the old package.
