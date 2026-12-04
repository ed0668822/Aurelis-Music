# Bundled Aurelis Intelligence Beta encoder

The Android APK includes the approved CED-Mini FP32 audio encoder, release 1.
Building any Android variant stages the model as a generated asset. No model
network request runs on the phone. An upgrade from the downloading Beta also
drains any queued legacy download jobs without accessing the network.

- Asset: `assets/aurelis_models/ced-mini-fp32-v1.onnx`
- Size: 38,464,640 bytes; SHA-256:
  `a5cbed99d4c99f5b30b43c6ce5a2d6b2c70833cc66885139f4f0d48c3a3b2929`
- The same asset directory contains the Apache 2.0 license and upstream
  attribution/change notice.
- The clean build uses the v1 immutable public Vercel Blob URL, validates
  against the values previously approved in the signed catalog and fails on
  retrieval or integrity errors. It does not follow redirects. Neither the
  ONNX file nor a credential is tracked in the app's Git repository.

To prepare assets directly, run `./gradlew :app:prepareBundledIntelligenceModel`.
The Android settings instrumentation test opens the actual installed asset,
verifies its length and SHA-256, checks both license files, and confirms the
Aurelis Intelligence screen appears without a download control.

Inclusion does not activate the model. The offline encoder is a candidate
until its ONNX runtime and audio input/output contract are integrated and
validated on target devices. The Studio switch enables the existing on-device
preference model independently of CED-Mini. First-time setup starts with
personalization off. The local learner and AutoMix share up to four compute
threads. The CED-Mini integrity check reads the installed asset and queries ONNX
Runtime without starting CED-Mini inference.

## Approved acoustic ranking delivery (FP32 v1)

The 156,770-parameter ranking head is separate from the bundled CED-Mini
encoder. The ranking head's pinned SHA-256 is
`5a95e4ccba5f1651f3a0bd40a671c1c9cf99a043d33d1ae8ea245c835b5c51c7`.
The approved artifact is still obtained privately from the existing Kaggle
verification workflow. Do not substitute a newer checkpoint or the CED asset.

To enable automatic delivery in production, publish the exact approved ranking
ONNX to the existing Vercel Blob distribution store under an immutable
`aurelis-music/…/*.onnx` pathname. A public Blob URL is accessible outside the
app, so publication is a separate release decision. Keep Kaggle and storage
credentials server-side; never embed them in Android. Verify the published
bytes against the pinned hash and the 1,000,000-byte maximum, then set the
GitHub Actions repository **variable** (not secret) `AURELIS_RANKING_URL` to
the resulting HTTPS URL. The signed-release workflow validates the remote
bytes before building. The debug/instrumentation build keeps the URL empty.
For a separately authorized build, the Gradle property `aurelis.rankingUrl`
is also supported.

A configured app schedules one unique WorkManager download at startup when
the ranking is missing or invalid and a network is available. It rejects
redirects, caps the transfer, retries transient errors at most twice per
work request, verifies the pinned SHA and ONNX contract through the existing
atomic importer, and preserves the manual import path. Downloading does not
activate personalization, send listening history, or start training. With
no configured URL, no download is scheduled and local fallbacks remain
available. Model update/version selection and native physical ARM64
validation remain separate release gates.
