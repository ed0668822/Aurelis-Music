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
