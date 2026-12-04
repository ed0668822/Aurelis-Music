# ASI17–ASI20 — candidate assessment and compressed distribution

Baseline 74beaf522db6630bd21da00f5d6dcf39dfb02c7f; backup/asi-phase-e-74beaf5. No app, model, native runtime or existing resolver changes.

| Candidate | Upstream/runtime review | Decision |
| --- | --- | --- |
| YTDLPDroid | Kotlin + bundled QuickJS JNI; existing app already uses QuickJS 1.0.14. Upstream README does not establish a complete redistribution grant for its own code. | Hold; authorization, licensing, duplicate JNI and ABI audit |
| yt-dlp Android | Python wrapper, GPL-3.0 repository; optional FFmpeg/aria2 modules increase footprint. | Hold; authorization, license and runtime footprint |
| RustyPipe | Rust; upstream moved to Codeberg; GPL license; no verified Android JNI integration. | Hold; authorization, license, NDK and size |
| YouTube.js | MIT; Node/Deno/browser host requirements; Android QuickJS compatibility not established. | Hold; authorization and compatibility |

Sources: https://github.com/HLahwani/yt-dlp-android/blob/main/README.md ; https://github.com/yausername/youtubedl-android ; https://codeberg.org/ThetaDev/rustypipe ; https://ytjs.dev/guide/getting-started ; https://github.com/LuanRT/YouTube.js .
No candidate approved, downloaded, built, bundled, enabled or registered. Live extraction and authorization evidence are missing. These are source-level assessments, not completed device compatibility tests. Keep ASI17–ASI20 open for empirical validation.

## APK strategy
- Preserve existing arm64-v8a targeting and R8; do not duplicate the current QuickJS, FFmpeg or ONNX dependencies.
- Java/Kotlin code: standard DEX/R8/APK ZIP packaging. Native .so: Android Gradle Plugin standard native-library packaging with ELF 16 KiB alignment; evaluate compressed useLegacyPackaging only after measuring the *entire* app, since the option is global and changes central native library delivery. Not changed here to preserve the central IA. Android extracts compressed native libraries at installation; compressed native packaging may increase installed storage. https://developer.android.com/guide/practices/page-sizes ; https://developer.android.com/guide/topics/manifest/application-element#extractNativeLibs .
- Non-executable ASI data: GZIP streaming helper with pinned SHA-256, exact expanded size, 32 MiB maximum per payload and 16 KiB buffer. Use a disposable private staging file, discard failures and publish atomically only after verification in future Android first-launch integration. Ordinary APK assets cannot run application code during system installation; first-launch preparation is distinct from OS install. No app hook or actual payload exists yet. Do not unpack or dynamically load executable code from this helper.
- Do not double-compress assets unless measured savings justify it. No runtime downloads. APK remains signed as normal.
- Measure compressed APK vs baseline and per-category ZIP sizes with python3 stream-intelligence/tools/apk_size_report.py candidate.apk --baseline baseline.apk. Installed space, cold launch time and peak RAM require physical device measurements.
- Five synthetic JVM tests validate compression integrity, bound, truncation and inactive catalog. No real savings claimed; fixture compression is not runtime compression evidence.
