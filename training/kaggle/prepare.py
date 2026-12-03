"""Build a licensed, incremental feature corpus on Kaggle CPU."""
from concurrent.futures import ThreadPoolExecutor
from itertools import batched
import hashlib
import json
import os
import re
import struct
from threading import local
import time
import subprocess
import sys
import tempfile
import zipfile
import zlib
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


def remote_tracks(archive):
    info = {file.filename:file for file in archive.infolist() if file.filename.endswith(".mp3")}
    workers = local()

    def read(row):
        key = f"{row['id']:06d}"
        entry = info[f"fma_large/{key[:3]}/{key}.mp3"]
        if not hasattr(workers, "stream"):
            workers.stream = RemoteFile(BASE + "fma_large.zip")
        reader = workers.stream
        reader.seek(entry.header_offset)
        packet = reader.read(30 + len(entry.filename.encode()) + len(entry.extra) + entry.compress_size + 4096)
        if packet[:4] != b"PK\x03\x04":
            raise zipfile.BadZipFile("Bad FMA local header")
        name_len, extra_len = struct.unpack_from("<HH",packet,26)
        start = 30 + name_len + extra_len
        end = start + entry.compress_size
        block = packet[start:end]
        if len(block) < entry.compress_size:
            reader.seek(entry.header_offset + start)
            block = reader.read(entry.compress_size)
        if entry.compress_type == zipfile.ZIP_DEFLATED:
            try:
                block = zlib.decompress(block,-zlib.MAX_WBITS)
            except zlib.error as exc:
                raise zipfile.BadZipFile("Corrupt FMA audio") from exc
        elif entry.compress_type != zipfile.ZIP_STORED:
            raise zipfile.BadZipFile("Unsupported FMA compression")
        if len(block)!=entry.file_size or zlib.crc32(block)!=entry.CRC:
            raise zipfile.BadZipFile("FMA recording CRC mismatch")
        return block

    return read


def work(spec, model):
    started = time.monotonic()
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
            if (str(saved["encoder_sha"]) != SHA or str(saved["manifest_sha"]) != digest(previous.read_bytes())
                or saved["ids"].tolist() != [row["id"] for row in rows]):
                raise ValueError("Parent audio provenance changed")
            vectors.extend(saved["vectors"])
    fresh = spec.get("purpose") == "fresh-expansion"
    if spec.get("fresh_split"):
        partitions = {key:value if value == "train" else "archive" for key,value in partitions.items()}
    known = {row["id"] for row in rows}
    recordings = {row["sha256"] for row in rows}
    fingerprints = {row["fingerprint"] for row in rows}
    titles = {row["title_key"] for row in rows if row["title_key"]}
    artists = {row["artist_id"]: partitions[str(row["id"])] for row in rows}
    rejected = 0
    candidates = sorted(select(None, subset="large", excluded_artists=forbidden),
                        key=lambda row: digest(f'aurelis-intelligence:{row["id"]}'.encode()))
    initial = len(rows)
    time_limited = False

    def title_key(row):
        return re.sub(r"\W+", "", row["title"].casefold())

    def allowed(row):
        return (row["id"] not in known and title_key(row) not in titles
                and artists.get(row["artist_id"]) not in {"archive","validation","test"})

    def extract(row):
        try:
            audio = read(row)
            decoded = ffmpeg(audio, "-af", "aformat=channel_layouts=mono", "-ar", "16000", "-f", "f32le")
            fp = ffmpeg(audio, "-f", "chromaprint", "-fp_format", "raw")
        except (KeyError, zipfile.BadZipFile, subprocess.CalledProcessError, subprocess.TimeoutExpired):
            return None
        pcm = np.frombuffer(decoded, dtype="<f4").clip(-1, 1)
        if pcm.size < 400000 or not np.isfinite(pcm).all() or len(fp) < 320:
            return None
        slices = []
        for offset in row["offsets_seconds"]:
            clip = pcm[offset*16000:(offset+10)*16000][None, :]
            emb, = model.run(["embedding"], {"waveform": clip})
            if emb.shape != (1,256) or not np.isfinite(emb).all():
                raise RuntimeError("Invalid CED-Mini output")
            slices.append(emb[0])
        return digest(audio),digest(fp),slices

    workers = min(4,len(os.sched_getaffinity(0)))
    with zipfile.ZipFile(RemoteFile(BASE + "fma_large.zip")) as tracks, ThreadPoolExecutor(workers) as pool:
        read = remote_tracks(tracks)
        for group in batched((row for row in candidates if allowed(row)),workers * 2):
            if len(rows) >= spec["target"]:
                break
            if time.monotonic()-started > 16200:
                time_limited = True
                break
            for row, audio in zip(group,pool.map(extract,group),strict=True):
                if len(rows) >= spec["target"]:
                    break
                if audio is None:
                    rejected += 1
                    continue
                sha,fingerprint,slices = audio
                title = title_key(row)
                if sha in recordings or fingerprint in fingerprints or title in titles:
                    continue
                artist = row["artist_id"]
                if artist not in artists:
                    seed = "aurelis-scale-5000" if fresh else "artist"
                    bucket = int(digest(f"{seed}:{artist}".encode())[:8],16)%100
                    artists[artist] = ("train" if (existing and not fresh) or bucket < 70 else
                                       "validation" if bucket < 85 else "test")
                partitions[str(row["id"])] = artists[artist]
                recordings.add(sha)
                fingerprints.add(fingerprint)
                titles.add(title)
                rows.append(dict(row,sha256=sha,fingerprint=fingerprint,title_key=title))
                vectors.append(slices)
    if not rows:
        raise ValueError("No verified FMA tracks found")
    counts = {part:list(partitions.values()).count(part) for part in ("train","validation","test")}
    if min(counts.values()) < 10:
        raise ValueError("Independent train, validation and test groups required")
    manifest = Path("data_manifest.json")
    manifest.write_text(json.dumps(rows,ensure_ascii=False,allow_nan=False))
    Path("partitions.json").write_text(json.dumps(partitions,sort_keys=True))
    np.savez("features.npz", vectors=np.asarray(vectors,dtype=np.float32), ids=[r["id"] for r in rows],
             manifest_sha=digest(manifest.read_bytes()), encoder_sha=SHA)
    Path("campaign_result.json").write_text(json.dumps(dict(
        tracks=len(rows),cached_tracks=initial,corrupt_or_incomplete=rejected,
        archived_tracks=list(partitions.values()).count("archive"),artist_split=counts,
        encoder_sha256=SHA,time_limited=time_limited,workers=workers,wall_seconds=time.monotonic()-started)))


if __name__ == "__main__":
    subprocess.run(["ffmpeg","-version"],stdout=subprocess.DEVNULL,check=True)
    ffmpeg_formats = subprocess.check_output(["ffmpeg","-hide_banner","-muxers"],text=True)
    if "chromaprint" not in ffmpeg_formats:
        raise RuntimeError("Chromaprint muxer unavailable")
    with tempfile.TemporaryDirectory() as directory:
        work(json.loads(Path(sys.argv[1]).read_text()),encoder(Path(directory)/"ced.onnx"))
