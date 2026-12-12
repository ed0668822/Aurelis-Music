# Aurelis Intelligence — Enterprise Studio V3 / A01

Status: A01 source audit and UI architecture. A02–A12 are not implemented by this document.
Audited main: e7cb0c254a1dbd45f2dbeeb760374da1634aca6f.

## Existing architecture and verified boundaries

- `app/src/main/java/com/music/aurelis/ui/screens/SettingsSheet.kt`: owns settings navigation, saved Intelligence page, lifecycle-aware settings/memory/diagnostic collection, back navigation, playback status and existing motion preferences. Keep it as the integration boundary; do not create a parallel settings route.
- `ui/screens/IntelligenceSettingsContent.kt`: existing Studio header/emblem, native footer, home metrics, music profile and Replay, learning, AutoPlay, AutoMix status, diagnostics and memory views. Existing entrance, count and coverage animations should be refined rather than duplicated.
- `ui/screens/IntelligenceModelCard.kt`: existing audit and performance screens; samples shared compute reservations and whole-process CPU/PSS only while visible. Existing sampling interval is 3 seconds for resources. Do not relabel process metrics as model-only usage.
- `intelligence/IntelligenceMemory.kt`: exposes snapshot, preparedProfile and diagnostics StateFlows; records plays, skips, ratings, acoustic evidence, recent Home/AutoPlay evaluation events; supports memory editing/undo and epoch-aware reset. Stored tracks are capped at 1,000. This is not the number of all library tracks or all listening events.
- `intelligence/IntelligenceSession.kt`: bounded in-memory recent events; no historical session count should be inferred from this.
- `intelligence/IntelligenceComputeBudget.kt`: maximum four shared compute reservation slots; reservedSlots is not a count of executing threads.
- `intelligence/IntelligenceProfileFacts.kt`: stored UTF-8 payload estimate, not RAM or filesystem usage.
- `intelligence/model/IntelligenceModelAudit.kt`: checks bundled asset size, SHA-256 and ONNX Runtime version. `ModelDownloadWorker.kt` is now a migration no-op. Model is bundled according to current source; do not bring back the old download flow or assert a newer Kaggle model is installed. Actual APK asset/runtime operation requires CI/device validation.
- `res/values/strings_intelligence_studio*.xml` and localized equivalents; `LocaleStringsTest.kt` checks existing Studio translations and formats. Extend coverage for any new resource set.
- `docs/intelligence/aurelis-intelligence.md` defines local decision bounds and low-priority fitting. Preserve them.

## V3 information architecture

Keep the existing SettingsSheet route and native footer, existing back-stack semantics and scroll restoration. Proposed destinations: Overview, Activity, Memory, Profile, Services/Advanced (adapt the existing five destinations rather than adding another footer). AutoPlay, AutoMix, learning, model audit and resource diagnostics remain reachable as detail screens. A02 must verify navigation, including nested Back behavior, before changing tabs.

Overview: compact existing emblem, Beta chip, actual state, primary enable switch, useful metric cards, links to activity/learning/services. Use existing MaterialTheme, app haze/Liquid Glass and AMOLED settings; no fixed corporate blue or separate theme. Responsive layout for landscape and large font scales.

Motion: 200–300 ms transitions and controls; up to 450 ms one-shot metric/chart entrances. Respect current reduce-motion settings, OS animation scale, lifecycle and power saving. No busy animation while idle, no fabricated waveform telemetry; decorative emblem motion must not imply inference. Keep the footer stationary. Avoid continuous recomposition or new processing on the playback path.

## Metric and state contract

| Display | Source / interpretation |
| --- | --- |
| Enabled, model ready, paused, storage error | Existing AppSettings, bundled runtime readiness and diagnostics; distinguish ready, enabled and currently working |
| Remembered tracks | snapshot.tracks.size, not library size |
| Acoustic coverage | remembered tracks with acoustic evidence divided by remembered tracks; empty denominator is unavailable, not model accuracy |
| Training examples and loss | diagnostics/prepared profile, label as local preference fitting, not base-model training; absent values unavailable |
| Home / AutoPlay evaluations | diagnostics counters; not all recommendations, not persistent lifetime totals unless verified |
| Recent activity | actual diagnostics events; other services only when real events are wired |
| AutoMix | existing enabled/mixing/bypass state; no fabricated confidence, cue or transition history |
| Compute | reserved slots out of four, not active thread count |
| CPU / memory | whole-process CPU cores and PSS; AI-only metrics unavailable unless independently instrumented and validated |
| Storage | learned UTF-8 payload estimate and separately verified model size |
| Model | bundled metadata and actual integrity result; unknown until audited |
| Profile | existing profile and supported Replay/taste evidence; no age/gender estimates, invented genres or inference of sensitive characteristics |

Distinguish loading, unavailable, zero, empty, error, paused and disabled. Do not present simulated data in production. Display graphs only from real samples; do not invent a percentage learned. Observe flows with lifecycle awareness and use immutable derived presentation state; do not store duplicate personal data or start new inference to populate UI.

## Delivery gates

A02 overview and visual components; A03 motion; A04 live activity; A05 learning; A06 memory; A07 profile; A08 service details; A09 performance; A10 model audit; A11 privacy/diagnostics; A12 accessibility, locale and regression validation.

Work on main only, re-read HEAD before edits, preserve concurrent changes. No modifications to model weights, training, model distribution, Kaggle, Vercel, audio/DSP algorithms, memory persistence format or permissions in A01. Subsequent UI changes should preserve explicit user preferences and playback priority. Test only in GitHub Actions: assemble, existing unit/locale tests and relevant navigation/UI regression tests; verify landscape, AMOLED, large fonts, reduced motion, model unavailable, empty memory, reset confirmation and playback during navigation. No build or runtime validation claimed by this documentation-only phase.
