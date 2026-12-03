"""Validate the FP32 encoder and extract acoustic features from licensed FMA clips."""
import hashlib
import json
import subprocess
from pathlib import Path

import numpy as np
import onnxruntime as ort
import requests

URL = "https://3xgw9rgxhqmc3cof.public.blob.vercel-storage.com/aurelis-music/beta/1/aurelis-music-ced-mini-fp32.onnx"
SHA = "a5cbed99d4c99f5b30b43c6ce5a2d6b2c70833cc66885139f4f0d48c3a3b2929"


def encoder(model, gpu=False):
    model.parent.mkdir(parents=True, exist_ok=True)
    if not model.exists():
        r = requests.get(URL, timeout=90)
        r.raise_for_status()
        if hashlib.sha256(r.content).hexdigest() != SHA:
            raise ValueError("Downloaded CED-Mini checksum differs from the Android contract")
        model.write_bytes(r.content)
    if hashlib.sha256(model.read_bytes()).hexdigest() != SHA:
        raise ValueError("Cached CED-Mini checksum mismatch")
    opts = ort.SessionOptions()
    opts.intra_op_num_threads = opts.inter_op_num_threads = 1
    providers = ["CPUExecutionProvider"]
    if gpu:
        ort.preload_dlls(directory="")
        if "CUDAExecutionProvider" not in ort.get_available_providers():
            raise RuntimeError("CUDA ONNX Runtime provider unavailable")
        providers.insert(0, "CUDAExecutionProvider")
    runtime = ort.InferenceSession(str(model), opts, providers=providers)
    if gpu and runtime.get_providers()[0] != "CUDAExecutionProvider":
        raise RuntimeError("CED-Mini could not initialize CUDA inference")
    return runtime


def main():
    session = encoder(Path("data/ced_mini.onnx"))
    rows = json.loads(Path("dataset_manifest.json").read_text())
    vectors = []
    for r in rows:
        audio = Path("data") / f'{r["id"]:06d}.mp3'
        if hashlib.sha256(audio.read_bytes()).hexdigest() != r["sha256"]:
            raise ValueError(f"Recording checksum mismatch: {audio.name}")
        raw = subprocess.check_output(["ffmpeg", "-v", "error", "-i", str(audio), "-af",
                                       "aformat=channel_layouts=mono", "-ar", "16000", "-f", "f32le", "-"])
        pcm = np.frombuffer(raw, dtype="<f4").clip(-1,1)
        clips = []
        for offset in r["offsets_seconds"]:
            x = pcm[offset*16000:(offset+10)*16000][None,:]
            if x.shape != (1,160000):
                raise ValueError(f"Incomplete cut: {audio.name}")
            y, = session.run(["embedding"], {"waveform": x})
            if y.shape != (1,256) or not np.isfinite(y).all() or abs(np.linalg.norm(y)-1)>1e-4:
                raise ValueError("Invalid embedding")
            clips.append(y[0])
        vectors.append(clips)
    np.savez("features.npz", vectors=vectors, ids=[r["id"] for r in rows],
             manifest_sha=hashlib.sha256(Path("dataset_manifest.json").read_bytes()).hexdigest(), encoder_sha=SHA)
    print(json.dumps({"encoder_sha256":SHA,"tracks":len(rows),"vectors":sum(map(len,vectors))}))


if __name__ == "__main__":
    main()
