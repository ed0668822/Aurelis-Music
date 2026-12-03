"""Build a licensed, incremental feature corpus on Kaggle CPU."""
import hashlib
import json
import re
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

import numpy as np

from features import SHA, encoder
from fma import BASE, RemoteFile, select


def digest(data):
    return hashlib.sha256(data).hexdigest()


def ffmpeg(audio, *options):
    return subprocess.run(["ffmpeg", "-v", "error", "-i", "pipe:0", *options, "pipe:1"],
                          input=audio, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL,
                          timeout=20, check=True).stdout


def work(spec, model):
    inputs = Path("/kaggle/input")
    existing = list(inputs.rglob("data_manifest.json"))
    legacy, = list(inputs.rglob("dataset_manifest.json"))
    forbidden = {row["artist_id"] for row in json.loads(legacy.read_text())}
    rows, vectors, partitions = [], [], {}
    if existing:
        previous, = existing
        rows = json.loads(previous.read_text())
        partitions = json.loads(previous.with_name("partitions.json").read_text())
        data = previous.with_name("features.npz")
        if digest(data.read_bytes()) != spec["parent_hash"]:
            raise ValueError("Parent feature integrity check failed")
        with np.load(data, allow_pickle=False) as saved:
            if str(saved["encoder_sha"]) != SHA or str(saved["manifest_sha"]) != digest(previous.read_bytes()):
                raise ValueError("Parent audio provenance changed")
            vectors.extend(saved["vectors"])
    known = {row["id"] for row in rows}
    recordings = {row["sha256"] for row in rows}
    fingerprints = {row["fingerprint"] for row in rows}
    titles = {row["title_key"] for row in rows if row["title_key"]}
    artists = {row["artist_id"]: partitions[str(row["id"])] for row in rows}
    rejected = 0
    candidates = sorted(select(None, subset="large", excluded_artists=forbidden),
                        key=lambda row: digest(f'aurelis-intelligence:{row["id"]}'.encode()))
    initial = len(rows)
    with zipfile.ZipFile(RemoteFile(BASE + "fma_large.zip")) as tracks:
        for row in candidates:
            if len(rows) >= spec["target"]:
                break
            tid = row["id"]
            title = re.sub(r"\W+", "", row["title"].casefold())
            artist = row["artist_id"]
            if tid in known or title in titles or (existing and artists.get(artist) in {"validation", "test"}):
                continue
            key = f"{tid:06d}"
            try:
                audio = tracks.read(f"fma_large/{key[:3]}/{key}.mp3")
                decoded = ffmpeg(audio, "-af", "aformat=channel_layouts=mono", "-ar", "16000", "-f", "f32le")
                fp = ffmpeg(audio, "-f", "chromaprint", "-fp_format", "raw")
            except (KeyError, zipfile.BadZipFile, subprocess.CalledProcessError, subprocess.TimeoutExpired):
                rejected += 1
                continue
            pcm = np.frombuffer(decoded, dtype="<f4").clip(-1, 1)
            if pcm.size < 400000 or not np.isfinite(pcm).all() or len(fp) < 320:
                rejected += 1
                continue
            sha, fingerprint = digest(audio), digest(fp)
            if sha in recordings or fingerprint in fingerprints:
                continue
            slices = []
            for offset in row["offsets_seconds"]:
                clip = pcm[offset*16000:(offset+10)*16000][None, :]
                emb, = model.run(["embedding"], {"waveform": clip})
                if emb.shape != (1,256) or not np.isfinite(emb).all():
                    raise RuntimeError("Invalid CED-Mini output")
                slices.append(emb[0])
            if artist not in artists:
                bucket = int(digest(f"artist:{artist}".encode())[:8], 16) % 100
                artists[artist] = ("train" if existing or bucket < 70 else
                                   "validation" if bucket < 85 else "test")
            partitions[str(tid)] = artists[artist]
            recordings.add(sha)
            fingerprints.add(fingerprint)
            titles.add(title)
            rows.append(dict(row, sha256=sha, fingerprint=fingerprint, title_key=title))
            vectors.append(slices)
    if len(rows) == 0:
        raise ValueError("No verified FMA tracks found")
    counts = {part:list(partitions.values()).count(part) for part in ("train","validation","test")}
    if min(counts.values()) < 10:
        raise ValueError("Independent train, validation and test groups required")
    manifest = Path("data_manifest.json")
    manifest.write_text(json.dumps(rows, ensure_ascii=False, allow_nan=False))
    Path("partitions.json").write_text(json.dumps(partitions, sort_keys=True))
    np.savez("features.npz", vectors=np.asarray(vectors, dtype=np.float32), ids=[r["id"] for r in rows],
             manifest_sha=digest(manifest.read_bytes()), encoder_sha=SHA)
    Path("campaign_result.json").write_text(json.dumps(dict(
        tracks=len(rows), cached_tracks=initial, corrupt_or_incomplete=rejected,
        artist_split=counts, encoder_sha256=SHA)))


if __name__ == "__main__":
    subprocess.run(["ffmpeg", "-version"], stdout=subprocess.DEVNULL, check=True)
    ffmpeg_formats = subprocess.check_output(["ffmpeg", "-hide_banner", "-muxers"], text=True)
    if "chromaprint" not in ffmpeg_formats:
        raise RuntimeError("Chromaprint muxer unavailable")
    with tempfile.TemporaryDirectory() as directory:
        work(json.loads(Path(sys.argv[1]).read_text()), encoder(Path(directory) / "ced.onnx"))
