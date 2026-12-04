# ASI13–ASI16 — existing provider compatibility

Baseline 9bc0d34d4f81769e4c9b3d8f2178df1ede81388d; backup/asi-phase-d-9bc0d34.
No modification to the application, central intelligence, existing resolver or Media3 bridge.

## Audit
- shared/build.gradle.kts pins InnerTubeX v0.7.0 and compile-only NewPipeExtractor v0.26.3. Android already repackages NewPipe with a stripped Utils class in app/build.gradle.kts; do not introduce a second runtime/dependency or alter this packaging.
- InnerTubeXResolver is a process-wide object with shared session/configuration and warm-up. StreamResolver.newPipeStream and innerTubeXStream are private; StreamResolver.resolve is a mixed route and is not an independently attributable, authorization-verifying backend.
- Do not call mixed routing from either adapter, misattribute results, add token or access workarounds, or shut down the application's shared resolver. A trusted host must supply independently authorized, provider-specific operations and their lifecycle. The existing source does not demonstrate that contract. Live activation therefore remains blocked.

## ASI13 and ASI14
Implement distinct typed adapter classes, pinned provider IDs/versions, explicit authorization gate, lifecycle, candidate identity consistency, and a disabled catalog. No real provider backend supplied; default-deny. No new dependencies. These are compatibility boundaries, not live extractors.

## ASI15
Eight synthetic JVM tests exercise identity/version, explicit permission, lifecycle, cancellation, restricted/401/403/429-equivalent outcomes, registry and metric aggregation. Android/live compatibility still needs authorized backend integration and device tests. No simulated result is a live result.

## ASI16
Reference benchmark aggregator reports nearest-rank p50/p95 and first-audio only for confirmed playback. Prior user logs cited NewPipe resolve durations of 687 and 1151 ms; not independently remeasured, not comparable first-audio data, not enough to establish provider reliability. No live reference sample in this phase: authorized content/individual backend not established. Actual comparative benchmark remains pending. Synthetic tests are not performance measurements.
