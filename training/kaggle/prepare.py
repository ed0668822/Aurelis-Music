"""Build a licensed, incremental feature corpus on Kaggle CPU."""
from concurrent.futures import ThreadPoolExecutor
from itertools import batched
from collections import Counter
from datetime import datetime, timezone
import hashlib
import json
import os
import re
import struct
from threading import local
import time
from urllib.parse import urlparse
import subprocess
import sys
import tempfile
import zipfile
import zlib
from pathlib import Path

import numpy as np

from features import SHA, encoder
from fma import BASE, LICENSE, RemoteFile, select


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


FOLDS = ("train","validation","test")
MIN_ARTISTS = 10


def name_for(row):
    key = f"{row['id']:06d}"
    return f"fma_large/{key[:3]}/{key}.mp3"


def normalized_title(row):
    return re.sub(r"\W+", "", row["title"].casefold())


def planned_folds(rows, artist_roles, previous):
    """Keep a stable reservation across partial shards, even for artists with no decoded track yet."""
    assignments = dict(previous)
    assignments.update({str(artist):role for artist,role in artist_roles.items()})
    available = {str(row["artist_id"]) for row in rows} - assignments.keys()
    if not previous:
        candidates = sorted(available,key=lambda artist:digest(f"scale-holdout-v2:{artist}".encode()))
        reserve = min(len(candidates)//3,max(MIN_ARTISTS,round(len(candidates)*.15)))
        assignments.update(dict.fromkeys(candidates[:reserve],"validation"))
        assignments.update(dict.fromkeys(candidates[reserve:2*reserve],"test"))
        assignments.update(dict.fromkeys(candidates[2*reserve:],"train"))
    else:
        # An artist added by an updated upstream catalogue can train only.
        assignments.update(dict.fromkeys(available,"train"))
    return assignments


def verify_partitions(rows, partitions):
    assignment = {}
    unique = {key:set() for key in ("id","sha256","fingerprint")}
    counts = Counter()
    for row in rows:
        track = str(row["id"])
        role = partitions[track]
        artist = row["artist_id"]
        if assignment.setdefault(artist,role) != role:
            raise ValueError("An artist crosses recording partitions")
        url = urlparse(row["license"])
        if url.hostname != "creativecommons.org" or not LICENSE.fullmatch(url.path):
            raise ValueError("Recording license differs from the eligible licence policy")
        for key,seen in unique.items():
            if row[key] in seen:
                raise ValueError(f"Duplicate {key} in the prepared corpus")
            seen.add(row[key])
        counts[role] += 1
    if len(partitions) != len(rows) or set(counts) - set((*FOLDS,"archive")):
        raise ValueError("Malformed recording partition")
    distinct = Counter(assignment.values())
    return ({role:counts[role] for role in FOLDS},
            {role:distinct[role] for role in FOLDS},
            counts["archive"])


def choose_reader(archive, candidates, read_fast):
    known = archive.NameToInfo
    probes = [row for row in candidates if name_for(row) in known][:5]
    checked = 0
    difference = False
    for row in probes:
        try:
            reference = archive.read(name_for(row))
        except (OSError,KeyError,zipfile.BadZipFile):
            continue
        checked += 1
        try:
            if read_fast(row) != reference:
                difference = True
        except (ValueError, OSError, KeyError, zipfile.BadZipFile, struct.error):
            difference = True
    # Use the reference path if accelerated reads disagree or no real audio was compared.
    return checked, difference or checked == 0


def work(spec, model):
    started = time.monotonic()
    incremental = spec.get("purpose")=="campaign-new-fma"
    inputs = Path("/kaggle/input")
    existing = list(inputs.rglob("data_manifest.json"))
    legacy, = list(inputs.rglob("dataset_manifest.json"))
    forbidden = {row["artist_id"] for row in json.loads(legacy.read_text())}
    rows, vectors, partitions, previous_folds = [], [], {}, {}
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
            if "artist_folds" in saved.files and not spec.get("fresh_split"):
                previous_folds = json.loads(str(saved["artist_folds"]))
            vectors.extend(saved["vectors"])
    fresh = spec.get("purpose") == "fresh-expansion"
    if spec.get("fresh_split"):
        partitions = {key:value if value == "train" else "archive" for key,value in partitions.items()}
    started_with = len(rows)
    known = {row["id"] for row in rows}
    recordings = {row["sha256"] for row in rows}
    fingerprints = {row["fingerprint"] for row in rows}
    titles = {row["title_key"] for row in rows if row["title_key"]}
    artists = {row["artist_id"]:partitions[str(row["id"])] for row in rows}
    inventory = sorted(select(None,subset="small-medium" if incremental else "large",excluded_artists=forbidden),
                       key=lambda row:digest(f'aurelis-intelligence:{row["id"]}'.encode()))
    artist_titles = {(row["artist_id"],normalized_title(row)) for row in rows}
    old_vectors = None
    new_vectors = []
    if incremental:
        old_vectors=np.asarray(vectors,dtype=np.float32).mean(axis=1)
        old_vectors/=np.maximum(np.linalg.norm(old_vectors,axis=1,keepdims=True),1e-8)
    def eligible(row):
        distinct_title = ((row["artist_id"],normalized_title(row)) not in artist_titles
                          if incremental else normalized_title(row) not in titles)
        return (row["id"] not in known and distinct_title
                and artists.get(row["artist_id"]) not in {"archive","validation","test"})
    candidates = [row for row in inventory if eligible(row)]
    counters = Counter(catalog_metadata=len(inventory), eligible_metadata=len(candidates))
    time_limited = False
    workers = min(2 if incremental else 4,len(os.sched_getaffinity(0)))
    with zipfile.ZipFile(RemoteFile(BASE+"fma_large.zip")) as archive, ThreadPoolExecutor(workers) as pool:
        candidates = [row for row in candidates if name_for(row) in archive.NameToInfo]
        counters["present_in_archive"] = len(candidates)
        counters["artists_in_archive"] = len({row["artist_id"] for row in candidates})
        roles = planned_folds(candidates,artists,previous_folds) if fresh else {}
        fast = remote_tracks(archive)
        checked, use_standard = choose_reader(archive,candidates,fast)
        counters["reader_probes"] = checked

        def extract(row):
            used_fallback = False
            try:
                if use_standard:
                    audio = archive.read(name_for(row))
                else:
                    try:
                        audio = fast(row)
                    except (ValueError,OSError,KeyError,zipfile.BadZipFile,struct.error):
                        used_fallback = True
                        audio = archive.read(name_for(row))
            except (OSError,KeyError,zipfile.BadZipFile):
                return "archive_rejected",used_fallback,None
            try:
                decoded = ffmpeg(audio,"-af","aformat=channel_layouts=mono","-ar","16000","-f","f32le")
                fp = ffmpeg(audio,"-f","chromaprint","-fp_format","raw")
            except (subprocess.CalledProcessError,subprocess.TimeoutExpired):
                return "decode_rejected",used_fallback,None
            pcm = np.frombuffer(decoded,dtype="<f4").clip(-1,1)
            minimum_samples = 320000 if incremental else 400000
            if pcm.size < minimum_samples or not np.isfinite(pcm).all() or len(fp) < 320:
                return "short_or_invalid",used_fallback,None
            slices = []
            offsets = [0,10] if incremental and pcm.size<400000 else row["offsets_seconds"]
            for offset in offsets:
                clip = pcm[offset*16000:(offset+10)*16000][None,:]
                emb, = model.run(["embedding"],{"waveform":clip})
                if emb.shape != (1,256) or not np.isfinite(emb).all():
                    raise RuntimeError("Invalid CED-Mini output")
                slices.append(emb[0])
            return "decoded",used_fallback,(digest(audio),digest(fp),slices,offsets)

        holdout = {"validation":set(),"test":set()}
        goal = max(MIN_ARTISTS,min(spec["target"]//10,200))
        for artist,role in artists.items():
            if role in holdout:
                holdout[role].add(artist)
        if fresh:
            # Attempt held-out artists first so they cannot be starved by earlier train recordings.
            candidates.sort(key=lambda row: roles[str(row["artist_id"])] == "train")
        queued = (row for row in candidates if eligible(row) and (
                  not fresh or roles[str(row["artist_id"])] == "train"
                  or len(holdout[roles[str(row["artist_id"])]]) < goal))
        for group in batched(queued,workers*2):
            counters["queued_tracks"] += len(group)
            if len(rows) >= spec["target"]:
                break
            if (time.monotonic()-started > spec.get("work_seconds",16200)
                or (incremental and datetime.now(timezone.utc)>=datetime.fromisoformat(spec["deadline"]))):
                time_limited = True
                break
            for row,(outcome,fallback,output) in zip(group,pool.map(extract,group),strict=True):
                if len(rows) >= spec["target"]:
                    break
                counters[outcome] += 1
                counters["archive_fallback"] += int(fallback)
                if output is None:
                    continue
                sha,fingerprint,slices,offsets = output
                title = normalized_title(row)
                if not eligible(row) or sha in recordings or fingerprint in fingerprints:
                    counters["duplicate_or_existing"] += 1
                    continue
                artist = row["artist_id"]
                if incremental:
                    vector = np.mean(slices,axis=0)
                    vector /= max(np.linalg.norm(vector),1e-8)
                    if np.max(old_vectors@vector)>=.9995 or any(float(v@vector)>=.9995 for v in new_vectors):
                        counters["near_embedding_duplicate"] += 1
                        continue
                    new_vectors.append(vector)
                    artist_titles.add((artist,title))
                if fresh:
                    role = roles[str(artist)]
                    if role in holdout and len(holdout[role]) >= goal:
                        continue
                elif artist in artists or existing:
                    role = artists.get(artist,"train")
                else:
                    bucket = int(digest(f"artist:{artist}".encode())[:8],16)%100
                    role = "train" if bucket < 70 else "validation" if bucket < 85 else "test"
                artists[artist] = role
                if role in holdout:
                    holdout[role].add(artist)
                partitions[str(row["id"])] = role
                known.add(row["id"])
                recordings.add(sha)
                fingerprints.add(fingerprint)
                titles.add(title)
                rows.append(dict(row,sha256=sha,fingerprint=fingerprint,title_key=title,offsets_seconds=offsets))
                vectors.append(slices)
    if not rows:
        raise ValueError("No verified FMA tracks found")
    counts, distinct, archived = verify_partitions(rows,partitions)
    ready = len(rows) == spec["target"] and min(distinct.values()) >= MIN_ARTISTS
    manifest = Path("data_manifest.json")
    manifest.write_text(json.dumps(rows,ensure_ascii=False,allow_nan=False))
    Path("partitions.json").write_text(json.dumps(partitions,sort_keys=True))
    np.savez("features.npz",vectors=np.asarray(vectors,dtype=np.float32),ids=[r["id"] for r in rows],
             manifest_sha=digest(manifest.read_bytes()),encoder_sha=SHA,artist_folds=json.dumps(roles,sort_keys=True))
    result = dict(tracks=len(rows),cached_tracks=started_with,archived_tracks=archived,
                  artist_split=counts,distinct_artists=distinct,ready=ready,
                  encoder_sha256=SHA,time_limited=time_limited,workers=workers,
                  execution_provider=model.get_providers()[0],
                  archive_reader="zipfile" if use_standard else "range", counters=dict(counters),
                  wall_seconds=time.monotonic()-started)
    Path("campaign_result.json").write_text(json.dumps(result,allow_nan=False))
    print(json.dumps(result))


if __name__ == "__main__":
    subprocess.run(["ffmpeg","-version"],stdout=subprocess.DEVNULL,check=True)
    ffmpeg_formats = subprocess.check_output(["ffmpeg","-hide_banner","-muxers"],text=True)
    if "chromaprint" not in ffmpeg_formats:
        raise RuntimeError("Chromaprint muxer unavailable")
    with tempfile.TemporaryDirectory() as directory:
        spec=json.loads(Path(sys.argv[1]).read_text())
        work(spec,encoder(Path(directory)/"ced.onnx",gpu=spec.get("device")=="cuda"))
