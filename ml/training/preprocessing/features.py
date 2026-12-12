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
EQ_CROSSOVERS_HZ = (125.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0)


def spectral_bands_db(waveform: np.ndarray, sample_rate: int = 16000) -> np.ndarray:
    """
    Computes the 7 octave-band RMS energy levels in dBFS (<125, 125..250, 250..500,
    500..1k, 1k..2k, 2k..4k, 4k..8k Hz) matching Android's Experts.bands() 1-pole
    cascade transfer function via Parseval's theorem.
    """
    x = np.asarray(waveform, dtype=np.float64).reshape(-1)
    n = x.size
    if n == 0:
        return np.full(7, -100.0, dtype=np.float32)

    spectrum = np.fft.rfft(x)
    # Weight interior rfft bins by 2 to account for conjugate negative frequencies
    bin_weights = np.full(spectrum.size, 2.0, dtype=np.float64)
    bin_weights[0] = 1.0
    if n % 2 == 0:
        bin_weights[-1] = 1.0
    power_per_bin = (np.abs(spectrum) ** 2) * bin_weights / float(n * n)

    omega = 2.0 * np.pi * np.fft.rfftfreq(n, d=1.0 / float(sample_rate))
    exp_neg_j_omega = np.exp(-1j * omega)

    lowpass_responses = []
    for fc in EQ_CROSSOVERS_HZ:
        alpha = 1.0 - np.exp(-2.0 * np.pi * fc / float(sample_rate))
        h = alpha / (1.0 - (1.0 - alpha) * exp_neg_j_omega)
        lowpass_responses.append(h)

    bands_db = np.empty(7, dtype=np.float32)
    for idx in range(7):
        if idx == 0:
            band_tf = lowpass_responses[0]
        elif idx < 6:
            band_tf = lowpass_responses[idx] - lowpass_responses[idx - 1]
        else:
            band_tf = 1.0 - lowpass_responses[5]
        band_power = float(np.sum((np.abs(band_tf) ** 2) * power_per_bin))
        bands_db[idx] = np.float32(10.0 * np.log10(max(band_power, 1e-10)))
    return bands_db


def eq_teacher_features_14d(bands_db: np.ndarray) -> np.ndarray:
    """Builds the [..., 14] input feature vector consumed by Aurelis eq/eq.onnx."""
    arr = np.asarray(bands_db, dtype=np.float32)
    median = np.median(arr, axis=-1, keepdims=True)
    rel = (arr - median) / 24.0
    abs_lvl = (arr + 45.0) / 40.0
    return np.concatenate([rel, abs_lvl], axis=-1).astype(np.float32)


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
    band_profiles = []
    artist_ids = []
    for r in rows:
        audio = Path("data") / f'{r["id"]:06d}.mp3'
        if hashlib.sha256(audio.read_bytes()).hexdigest() != r["sha256"]:
            raise ValueError(f"Recording checksum mismatch: {audio.name}")
        raw = subprocess.check_output(["ffmpeg", "-v", "error", "-i", str(audio), "-af",
                                       "aformat=channel_layouts=mono", "-ar", "16000", "-f", "f32le", "-"])
        pcm = np.frombuffer(raw, dtype="<f4").clip(-1, 1)
        clips = []
        clip_bands = []
        for offset in r["offsets_seconds"]:
            start_sample = int(round(float(offset) * 16000))
            x = pcm[start_sample : start_sample + 160000][None, :]
            if x.shape != (1, 160000):
                raise ValueError(f"Incomplete cut: {audio.name}")
            y, = session.run(["embedding"], {"waveform": x})
            if y.shape != (1, 256) or not np.isfinite(y).all() or abs(np.linalg.norm(y) - 1) > 1e-4:
                raise ValueError("Invalid embedding")
            clips.append(y[0])
            clip_bands.append(spectral_bands_db(x[0], sample_rate=16000))
        vectors.append(clips)
        band_profiles.append(clip_bands)
        artist_ids.append(str(r.get("artist_id", f"artist_{r['id']}")))
    np.savez(
        "features.npz",
        vectors=vectors,
        spectral_bands_db=np.asarray(band_profiles, dtype=np.float32),
        ids=[r["id"] for r in rows],
        artist_ids=artist_ids,
        manifest_sha=hashlib.sha256(Path("dataset_manifest.json").read_bytes()).hexdigest(),
        encoder_sha=SHA,
    )
    print(json.dumps({
        "encoder_sha256": SHA,
        "tracks": len(rows),
        "vectors": sum(map(len, vectors)),
        "spectral_bands": 7,
    }))


if __name__ == "__main__":
    main()
