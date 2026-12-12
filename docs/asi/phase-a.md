# ASI01–ASI04 — audit and isolation

Baseline: `216ecddf592cdc0eef16a10fd7bb7280276058bf` (main).
Backup: `backup/asi-phase-a-216ecdd`.
Scope: static inspection only; preserve existing intelligence and playback behavior byte for byte.

## ASI01 — existing intelligence and ONNX
At this baseline the Android implementation is under `app/src/main/java/com/music/aurelis/intelligence/`. No paths named Fusion Core were present in the recursive tree; the separate Fusion Core 2.0 candidate cannot be assumed merged or validated here. Protect the actual existing central implementation and do not replace it with the candidate.
- `IntelligenceCore.kt` records worker activity; it is not itself an ONNX session.
- `model/ApprovedAcousticModel.kt` owns a locked encoder and ranker lifecycle, thread calibration and a separate `approved_acoustic_runtime` preference store. Closing/resetting the central sessions is its responsibility alone.
- `model/BalancedMusicRanker.kt` opens its own verified ONNX session with sequential execution.
- `model/BundledIntelligenceModel.kt`: CED-Mini, 9,560,704 parameters, 38,464,640 bytes, SHA-256 a5cbed99d4c99f5b30b43c6ce5a2d6b2c70833cc66885139f4f0d48c3a3b2929; runtimeReady flag is false in this source.
- `model/ApprovedRankingStore.kt`: 156,770 parameters, APK asset aurelis_models/ranking-fp32-v1.onnx, private noBackupFilesDir/intelligence/ranking-v1.onnx, pinned SHA-256 5a95e4ccba5f1651f3a0bd40a671c1c9cf99a043d33d1ae8ea245c835b5c51c7.
- `app/build.gradle.kts` already generates central assets at build time. Do not change this build pipeline or the pinned model artifacts. Future ASI may reuse the runtime library but must own its session, storage and independent lifecycle. No claim of real-device model readiness.

## ASI02 — resolver and playback
- `shared/src/jvmSharedMain/kotlin/com/music/aurelis/data/innertube/StreamResolver.kt` has cached URL resolution, adaptive routing, coalescing by video ID and a separate SupervisorJob/IO scope. Caller timeout cancels the wait, not necessarily the shared upstream work (lines 399–448); any future budget must account for active work and cancellation ownership rather than merely timeout the caller.
- `InnerTubeXResolver.kt` and NewPipe are existing extraction paths. Do not duplicate or enable additional providers in phase A. Restricted/authentication/rate-limit failures must retain their access semantics; no alternate path to evade restrictions.
- `app/src/main/java/com/music/aurelis/playback/PlaybackService.kt` already consumes resolver URLs with timeouts and has a format AnalyticsListener (1206–1329). onAudioPositionAdvancing currently early-returns if swapCutAt is null; it measures transition seams rather than general successful playback. onAudioDecoderInitialized and onAudioInputFormatChanged provide useful existing evidence; STATE_READY alone is insufficient.
- Analytics events can reference an outgoing track; correlate with event timeline media ID, playback attempt/generation, and source identity, not the player's current item alone. The listener is moved when active players swap (2742–2752, 3863–3872). Later phases must address stale callbacks and prepare-only/standby events.
- Existing recovery, precaching, local audio and playback paths are unchanged. No new audio requests or extractor activation in phase A.

## ASI03 — restoration baseline
The backup ref points to the original main commit. protected-baseline.tsv lists Git blob hashes of central code/tests, assets, native ONNX configuration, app build script, and the two audited playback/resolver entry points. This is source identity evidence, not a runtime model verification.

## ASI04 — isolated module
Add :stream-intelligence with a Kotlin/JVM plugin, Java 17 target/toolchain, independent identity/namespace constants and a unit test. Only root settings registration is needed. No app dependency, no model asset, no ONNX dependency, no initialization, no new providers, no server. Explicitly inactive until later validated integration.
Phase A source validation: compare the resulting commit against baseline and verify protected blob identities. Build/test status must be read from GitHub Actions; do not report passed tests before execution.
Future phases remain out of scope.
