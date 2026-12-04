# Aurelis Stream Intelligence micro-model and concurrent routing

Expanded candidate: 64 → 160 → 88 → 8, exactly 25,280 FP32 parameters (101,120 weight bytes). Existing bundled model is unchanged. The new GitHub workflow produces an experimental artifact only, with simulated data and ONNX parity checks; no production approval or real provider claims.

The new opt-in race accepts up to eight independent enabled and authorized providers, with global concurrency and attempt budgets, mandatory trusted candidate verifier, quality window, cancellation, and fail-closed access policy. For all eight use maxConcurrentRequests=8, maxAttempts=8, parallelProviders=true. Quality scores must derive from independently validated playable audio, not just URL availability. Existing sequential routing remains unchanged when the race is not enabled.

There are no approved live ASI backends in this repository at the time of this change. Do not enable or bypass any restricted provider, fabricate measurements, or replace the existing APK asset without real reviewed observations, Android tests and authorization. The application host must supply actual independent authorized adapters and verifier before runtime activation.
