# Advanced encoder distribution

The private model repository owns training, reproducibility and the approval
of release weights. The Android repository retains the on-device runtime,
recommendation fallback, settings and model download verifier. Nothing on the
phone needs access to a private repository or uploads a song or listening data.
The only public model assets are approved, redistributable release files.

## Before release

1. Produce and test a self-contained, licensed ONNX FP32 candidate around
   10 million parameters. Verify its operators, input/output contract,
   output equivalence, audio quality, compatibility, peak memory and CPU cost.
   The viewer should not infer compatibility from a filename or parameter count.
2. Place the immutable, versioned .onnx file on an approved direct HTTPS
   asset host (e.g. a public Vercel Blob store). Never proxy it through a
   Vercel Function or include a private GitHub token in an APK.
3. Encode the JSON descriptor below, sign the exact UTF-8 payload bytes with
   ECDSA P-256/SHA-256, then publish an envelope with standard Base64 `payload`
   and `signature` strings at a static Vercel catalog URL. Protect the
   signing private key outside both Git repositories; keep it separate from
   the APK signing key. The public value is Base64 of the DER SPKI.
4. Provide only public build config: `MODEL_CATALOG_URL`, `MODEL_CATALOG_HOST`,
   `MODEL_ASSET_HOST`, `MODEL_SIGNING_PUBLIC_KEY`. Missing signing key or asset host leaves network
   delivery off; the public catalogue URL defaults to the Aurelis Vercel project. Hosts are exact; catalogs and assets must be HTTPS and
   must not redirect. A missing catalog has no effect on the base app.

Illustrative signed payload shape (use actual byte size and hash):

```json
{
  "schema": 1,
  "version": 1,
  "url": "https://approved-asset-host.example/aurelis-encoder-v1.onnx",
  "bytes": 42000000,
  "sha256": "<64 lowercase hexadecimal characters from the actual ONNX>",
  "minAppVersionCode": 120,
  "parameters": 10000000,
  "precision": "FP32"
}
```

The Android work is queued on first launch and requires unmetered connectivity,
sufficient storage, and a non-low battery. Subsequent launches can discover
a new catalog version. A temporary file must pass the signed size and SHA-256
before it is stored under the app's no-backup directory. The download path
does **not** activate the candidate. Activation is separate and must validate
the actual ONNX runtime contract on the target device. Intelligence remains inactive, including on upgrades with previously enabled settings,
until the released encoder has a validated ONNX runtime. The profile and
download status remain visible. The download is independent of the inactive
Intelligence switch; normal AutoMix, AutoPlay and lyrics remain available.
