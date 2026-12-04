# Aurelis Stream Intelligence 1.0 — phase A

Standalone Kotlin/JVM module, with no production dependencies and no application wiring. This is an intentionally inactive boundary, not an inference engine or provider implementation.

- Engine version, asset directory, private storage directory and preferences namespace are distinct.
- Do not depend on `:app`, core model classes, core storage or central ONNX sessions.
- Future Android wiring must pass typed events through a bridge; do not transfer model objects, URLs, credentials or writable model paths across the bridge.
- An eventual ASI runtime may reuse the ONNX library/environment, never the central sessions or mutable state.
- No providers, model, training, telemetry or network calls are included in phase A.

Validation (GitHub Actions): `./gradlew :stream-intelligence:test`.
See [phase A audit](../docs/asi/phase-a.md) and [baseline inventory](../docs/asi/protected-baseline.tsv).
