# ASI21–ASI24 — experimental providers and release evidence

Baseline eaf714f4570235b6e849e8fe438f29264aa9bc00. Changes are directly on main; no new backup branch. Existing phase-E commit is the restore point. Central intelligence, Android packaging, existing resolver and playback behavior are unchanged in this phase.

## Experimental runtime review
- ASI21 YoutubeExplode: upstream MIT, .NET library; NuGet lists computed Android framework compatibility. That is not proof of JNI/Android host compatibility or a small standalone runtime. No approved backend, runtime or APK measurement. Defer integration rather than ship .NET merely for one candidate.
- ASI22 KMEP: pub.dev lists v0.3.0, Dart/Flutter and Android, GPL-3.0. It still needs a host runtime in this Kotlin app; upstream platform claims are not local integration evidence. No approved backend or measured size. Defer; no Flutter/Dart runtime added.
- Sources: https://github.com/Tyrrrz/YoutubeExplode ; https://www.nuget.org/packages/YoutubeExplode ; https://pub.dev/packages/kmep ; https://github.com/dipodev20/kmep ; https://developer.android.com/guide/practices/page-sizes

## ASI23 and ASI24: joint decision
| Candidate | Runtime | ASI distribution status |
| --- | --- | --- |
| InnerTubeX | Existing Kotlin/QuickJS | Hold; existing app dependency unchanged |
| NewPipeExtractor | Existing JVM | Hold; existing app dependency unchanged |
| YTDLPDroid | Kotlin/QuickJS JNI | Hold; duplicate runtime and legal/authorization review |
| yt-dlp Android | Python | Hold; runtime size and legal/authorization review |
| RustyPipe | Rust JNI | Hold; Android ABI, alignment and legal/authorization review |
| YouTube.js | JavaScript | Hold; host compatibility and authorization |
| YoutubeExplode | .NET | Hold; runtime size and authorization |
| KMEP | Dart/JS host | Hold; runtime size and legal/authorization review |

All eight remain not approved for ASI live operation. This is not a claim that existing app providers are disabled. No new binaries included, no compression savings measured. Final approvals require independently verified playback authorization, exact-version licensing and dependencies, pinned source/integrity, device/ABI tests, cancellation, rate limits, confirmed playback, actual APK and installed storage measurements, CPU/RAM and measurable comparative benefit. License alone is not playback authorization. Native alignment evidence must include the applicable 16 KiB requirement (or documented not-applicable for non-native code).

ProviderReleaseGate evaluates the supplied review facts fail-closed, without activating providers. Synthetic review fixtures cannot establish real evidence. The APK cap is supplied by the caller; no arbitrary production budget is imposed. Six new JVM tests. Real Android tests and license/security audits remain open; ASI21–ASI24 are not fully validated. Do not bundle Python, .NET, Dart, Flutter or duplicate native libraries by default. Continue the independent neural work with synthetic tests for plumbing only, and train only on verified observations; do not fabricate the real dataset.
