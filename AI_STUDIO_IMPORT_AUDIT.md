# Aurelis Music — AI Studio import audit

Audit date: 2026-12-17
Source branch: `main`
Source commit: `55e971dd20e763bb7a76971d7c5b26371e05150f`
Import branch: `ai-studio-import`

## Scope and safety

This is a full Android/Kotlin project import, not a UI-only export. The audit is based on the Git tree and source/configuration references on `main`. No source files, model binaries, translations, build configuration, or application features are removed by this audit. `main` is unchanged.

## Required project content — retain

- `app/`: Android application, source sets, tests, resources, model assets, model notices, ProGuard rules and Gradle configuration.
- `shared/` and `sharedUi/`: Kotlin Multiplatform/shared playback, data, UI and tests.
- `native/`: C/C++ audio analysis, FFmpeg JNI, LoopMix, ONNX Runtime build configuration and third-party DSP headers/licenses.
- `stream-intelligence/`: isolated JVM intelligence/orchestration module; it is included by `settings.gradle.kts` and has its own tests and workflow.
- `wearos/`: shared Wear OS protocol source; retain even though it is not declared as a standalone Gradle module in the current settings file.
- Root Gradle wrapper/configuration, `.github/workflows/`, manifests, licenses, and all source/test trees.
- `.agents/`: repository-specific agent guidance; not a Gradle input, but useful for safe maintenance in AI Studio.

## ONNX/model audit

### Checked-in runtime assets

| Asset | Evidence in code | Integrity |
|---|---|---|
| `app/src/main/assets/beat_this_final0_q8.onnx` | AUI 2.0 catalog and AutoMix model catalog | 23,138,816 bytes; SHA-256 pinned in catalog and `tools/prepare-aui2-models.sh` |
| `app/src/main/assets/vocals_umxhq_int8.onnx` | AUI 2.0 catalog and AutoMix model catalog | 9,054,206 bytes; SHA-256 pinned in catalog and `tools/prepare-aui2-models.sh` |
| `app/src/main/assets/aurelis_stream_intelligence/asi_lab_fp32.onnx.gz` | `AsiExperimentalModel` opens the AAPT-expanded `.onnx` asset and performs SHA-256 + tensor-contract self-test | 77,552 expanded bytes; SHA-256 pinned in Kotlin |

The ASI artifact is explicitly marked experimental/simulation-only and not production-approved. Keep its binary, manifest, code and diagnostics together; do not promote it to a production routing model.

### On-demand AUI 2.0 catalog

The Kotlin catalog and model notices declare five model IDs: SmolLM2-135M-Instruct, CED-Tiny, Balanced Music Ranker, Beat This AutoMix and UMX-HQ Vocals. The first three are not checked in as model binaries under `app/aui2-models/` (that directory currently has only its placeholder); they are delivered/staged on demand or optionally bundled at build time. Their exact sizes/SHA-256 values, tokenizer integrity, licenses, manifest and verification-seal implementation are part of the project and must be retained.

### Important distinction

`BundledIntelligenceModel` is metadata for a CED-Mini candidate and declares `runtimeReady = false`; it is not evidence of a checked-in, active ONNX asset. The ASI simulation model is also not production-approved. Do not count either as a production-ready model merely because a Kotlin metadata class or binary exists.

## Localization audit

- Android `locales_config.xml` declares the app language tags.
- Android resource tree contains the base `values/strings.xml` and localized `strings.xml` resources, including Traditional Chinese aliases.
- `LocaleStringsTest` derives its test matrix from `SUPPORTED_LANGUAGES` and checks resource-key coverage, duplicate definitions, Intelligence Studio keys/placeholders, and Local Music keys.
- `tools/verify_b20_locales.py` validates Android and Compose resources across 20 Android resource variants and the corresponding Compose locale folders.
- `tools/verify_studio_locales.py` validates all configured Android locales for Studio strings and format placeholders.

Keep the Android and Compose locale trees, locale configuration, language picker source, and both locale verification scripts. Do not prune languages based only on folder names.

## Auxiliary directory classification

| Path | Audit result | Import decision |
|---|---|---|
| `.agents/` | Repository/agent guidance; not compiled | Retain |
| `docs/asi/` | Referenced by the ASI GitHub Actions workflow path filters and documents the isolated module phases | Retain |
| `docs/intelligence/` | Architecture, delivery, evaluation and audit documentation for the shipped intelligence code | Retain for maintenance; not a runtime dependency |
| `docs/architecture.md` | Architecture documentation | Retain for maintenance |
| `docs/MARKETING.md` | Marketing copy, not a build/runtime input | Candidate for exclusion from an Android-only transfer, not deleted |
| `patches/fast-google-signin-mainactivity-viewmodel.patch` | Standalone patch artifact; no workflow/build reference found in the inspected workflow | Candidate for exclusion after checking whether its changes are already present; not deleted |
| `tools/` | Multiple scripts are called directly by Android CI (NDK, Discord SDK, APK integrity, locale verification, ranking fixture/tests) | Retain active scripts |
| `ml/training/android/` | `ranking_fixture.py` and `verify_ranker_arm64.py` are used by the Android ranker validation/fixture workflow | Retain |
| `stream-intelligence/tools/` | Module-local APK size reporting utility | Retain pending usage review |
| `web/` | Separate Vite/TypeScript web application, not an Android Gradle module | Candidate for exclusion only from an Android-only transfer; retain in repository |

## Exclusion list

**No files have been excluded or deleted in this audit.** The patch file, marketing document and separate `web/` application are candidates only. They require a final import-scope decision and, for the patch, confirmation that its changes are already represented in current source.

## Validation limits

This was a source/tree/configuration audit through GitHub. It does not claim that an Android build, instrumented tests, model inference, or runtime behavior were executed in this session. The Android CI workflow is the authoritative build/test path; run it on this branch after any actual pruning.

## Next safe step

Review the three exclusion candidates, then make only evidence-backed exclusions on `ai-studio-import`. Keep the complete originals on `main`; compare the branch tree against the recorded source commit and run the Android GitHub Actions gates before calling the import ready.

## Integrity finding corrected on the import branch

The audit found one documentation checksum typo in `app/model-notices/aui2/NOTICES.txt`: the SmolLM2 model SHA-256 differed from the identical pinned value in `Aui2ModelCatalog.kt`, `app/model-notices/aui2/manifest.json`, and `tools/check-aui2-apk.py`. The notice file was corrected on `ai-studio-import` to match those three independent project references. No model binary was altered, and the remote model bytes were not independently downloaded or re-hashed in this audit.
