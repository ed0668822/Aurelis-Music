"""Audit and acoustically validate FMA Large capacity with strict artist-disjoint splits."""
import argparse
from collections import Counter, defaultdict
import hashlib
import json
import math
from pathlib import Path
import re
import subprocess
import sys
import zipfile

from fma import BASE, RemoteFile, proportional_offsets, select
from jamendo_inventory import licenses, normalized_artist

FROZEN = {
    "data_manifest.json": "a1d6351fdc1168362eece920c2d6ccc8943bd323a08be877dc6bf3d9204ce5e3",
    "partitions.json": "cd2b63ceeb1fe8da1f86f4781a9b598a486c352b8e43054bfbc14f0571d8a79d",
    "verified_sample.json": "60ff7e5d555b52d3f9520a718b4fa5f08a49519eb4bb3160f53ace26d2166f11",
}


def title_key(title):
    return re.sub(r"\W+", "", title.casefold())


def assign_expanded_partitions(frozen_rows, frozen_partitions, validated_candidates):
    """
    Extends frozen partitions with new validated FMA Large tracks while strictly enforcing:
      1. Every frozen track keeps its exact original fold ('train' / 'validation' / 'test').
      2. Existing artists in frozen 'train' stay in 'train'; existing 'validation'/'test'
         artists were already excluded upstream and are rejected if ever encountered.
      3. Brand-new artists are deterministically assigned by artist_id hash (~80% train,
         ~10% validation, ~10% test) so zero artist_id ever crosses folds.
    """
    merged = {str(k): str(v) for k, v in frozen_partitions.items()}
    frozen_artist_fold = {}
    for row in frozen_rows:
        tid = str(row["id"])
        aid = int(row["artist_id"])
        fold = merged[tid]
        prev = frozen_artist_fold.get(aid)
        if prev is not None and prev != fold:
            raise ValueError(f"Frozen partition artist leakage detected for artist_id={aid}")
        frozen_artist_fold[aid] = fold

    by_new_artist = defaultdict(list)
    for row in validated_candidates:
        tid = str(row["id"])
        if tid in merged:
            raise ValueError(f"Duplicate track id in expansion: {tid}")
        aid = int(row["artist_id"])
        existing_fold = frozen_artist_fold.get(aid)
        if existing_fold in ("validation", "test"):
            raise ValueError(f"Reserved held-out artist {aid} cannot enter FMA Large expansion")
        if existing_fold == "train":
            merged[tid] = "train"
        else:
            by_new_artist[aid].append(tid)

    for aid in sorted(by_new_artist):
        bucket = int.from_bytes(
            hashlib.sha256(f"aurelis-fma-large-split-v1:{aid}".encode()).digest()[:4],
            "big",
        ) % 100
        fold = "train" if bucket < 80 else ("validation" if bucket < 90 else "test")
        for tid in by_new_artist[aid]:
            merged[tid] = fold

    # Verify zero artist overlap across folds
    all_rows = list(frozen_rows) + list(validated_candidates)
    fold_artists = {"train": set(), "validation": set(), "test": set()}
    for row in all_rows:
        fold = merged[str(row["id"])]
        fold_artists[fold].add(int(row["artist_id"]))
    if (fold_artists["train"] & fold_artists["validation"]
        or fold_artists["train"] & fold_artists["test"]
        or fold_artists["validation"] & fold_artists["test"]):
        raise AssertionError("Artist leakage detected in expanded partitions")
    return merged


def _pcm_fingerprint_and_offsets(mp3_bytes, use_proportional=True):
    """Decodes MP3 bytes to 16 kHz mono PCM, validates duration/RMS, and computes a quantized envelope hash."""
    import numpy as np

    proc = subprocess.run(
        ["ffmpeg", "-nostdin", "-v", "error", "-i", "pipe:0",
         "-af", "aformat=channel_layouts=mono", "-ar", "16000", "-f", "f32le", "-"],
        input=mp3_bytes,
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        check=False,
    )
    if proc.returncode != 0 or not proc.stdout:
        return None, "decode_failed"
    pcm = np.frombuffer(proc.stdout, dtype="<f4")
    if pcm.size < 25 * 16000 or not np.isfinite(pcm).all():
        return None, "too_short_or_non_finite"
    pcm = np.clip(pcm, -1.0, 1.0)
    duration_sec = pcm.size / 16000.0
    offsets = proportional_offsets(duration_sec) if use_proportional else [0.0, 15.0]
    for start in offsets:
        s0 = int(round(start * 16000))
        clip = pcm[s0 : s0 + 160000]
        if clip.size != 160000:
            return None, "incomplete_window"
        rms = float(math.sqrt(float(np.mean(clip.astype(np.float64) ** 2))))
        if rms < 1e-3:
            return None, "silent_window"

    # 32-segment log-RMS acoustic envelope fingerprint for duplicate recording detection
    trimmed = pcm[: (pcm.size // 32) * 32].reshape(32, -1)
    seg_rms = np.sqrt(np.mean(trimmed.astype(np.float64) ** 2, axis=1) + 1e-12)
    centered = np.log10(seg_rms) - np.mean(np.log10(seg_rms))
    quantized = np.clip(np.round(centered * 20.0), -120, 120).astype(np.int16).tobytes()
    fp_hash = hashlib.sha256(quantized).hexdigest()[:32]
    return {
        "duration_seconds": round(duration_sec, 2),
        "offsets_seconds": offsets,
        "fingerprint": fp_hash,
    }, None


def main(root, validate_audio=False, limit=None, proportional=True, audio_out_dir=None):
    inputs = {}
    for filename, digest in FROZEN.items():
        path = root / filename
        payload = path.read_bytes()
        if hashlib.sha256(payload).hexdigest() != digest:
            raise ValueError(f"Unexpected frozen input: {filename}")
        inputs[filename] = json.loads(payload)
    frozen = inputs["data_manifest.json"]
    folds = inputs["partitions.json"]
    known = {row["id"] for row in frozen}
    seen_sha256 = {row["sha256"] for row in frozen if "sha256" in row}
    seen_fingerprints = {row["fingerprint"] for row in frozen if "fingerprint" in row}
    artist_titles = {(row["artist_id"], title_key(row["title"])) for row in frozen}
    reserved = {row["artist_id"] for row in frozen if folds[str(row["id"])] != "train"}
    blocked_names = {normalized_artist(row["artist"]) for row in frozen if row["artist_id"] in reserved}
    _, names, _ = licenses((root / "audio_licenses.txt").read_text())
    for row in inputs["verified_sample.json"]:
        # Every artist in the immutable external sample stays outside training.
        blocked_names.add(normalized_artist(names[row["path"]]))
    rows = select(None, "large", reserved, proportional_windows=proportional)
    candidates = []
    drops = Counter()
    with zipfile.ZipFile(RemoteFile(BASE + "fma_large.zip")) as archive:
        for row in rows:
            track = f"{row['id']:06d}"
            name = normalized_artist(row["artist"])
            track_key = row["artist_id"], title_key(row["title"])
            member_name = f"fma_large/{track[:3]}/{track}.mp3"
            if row["id"] in known:
                drops["already_in_corpus"] += 1
            elif not name or not track_key[1] or name in blocked_names:
                drops["missing_name_or_reserved_artist"] += 1
            elif track_key in artist_titles:
                drops["repeated_artist_title"] += 1
            elif member_name not in archive.NameToInfo:
                drops["absent_from_archive_index"] += 1
            else:
                artist_titles.add(track_key)
                candidates.append(row)
        candidates.sort(key=lambda row: hashlib.sha256(f"fma-capacity-v1:{row['id']}".encode()).digest())

        if not validate_audio:
            encoded = json.dumps(candidates, sort_keys=True, separators=(",", ":"))
            (root / "future-candidates.json").write_text(encoded)
            print(json.dumps({
                "stage": "metadata_and_archive_index",
                "existing_recordings": len(frozen),
                "candidate_recordings": len(candidates),
                "candidate_artists": len({r["artist_id"] for r in candidates}),
                "discarded": dict(drops),
                "candidate_sha256": hashlib.sha256(encoded.encode()).hexdigest(),
                "steps_for_promotion": "Run with --validate-audio to stream, fingerprint, and emit artist-disjoint partitions.",
                "gpu_seconds": 0,
            }, indent=2))
            return

        validated = []
        if audio_out_dir is not None:
            audio_out_dir.mkdir(parents=True, exist_ok=True)
        pool = candidates if limit is None else candidates[:limit]
        for row in pool:
            tid = f"{row['id']:06d}"
            member_name = f"fma_large/{tid[:3]}/{tid}.mp3"
            mp3_bytes = archive.read(member_name)
            digest = hashlib.sha256(mp3_bytes).hexdigest()
            if digest in seen_sha256:
                drops["duplicate_sha256"] += 1
                continue
            acoustic_meta, err = _pcm_fingerprint_and_offsets(mp3_bytes, use_proportional=proportional)
            if err is not None:
                drops[err] += 1
                continue
            if acoustic_meta["fingerprint"] in seen_fingerprints:
                drops["duplicate_acoustic_fingerprint"] += 1
                continue
            seen_sha256.add(digest)
            seen_fingerprints.add(acoustic_meta["fingerprint"])
            enriched = dict(
                row,
                sha256=digest,
                duration_seconds=acoustic_meta["duration_seconds"],
                offsets_seconds=acoustic_meta["offsets_seconds"],
                fingerprint=acoustic_meta["fingerprint"],
            )
            if audio_out_dir is not None:
                (audio_out_dir / f"{tid}.mp3").write_bytes(mp3_bytes)
            validated.append(enriched)

    expanded_manifest = list(frozen) + validated
    expanded_partitions = assign_expanded_partitions(frozen, folds, validated)
    (root / "expanded_manifest.json").write_text(json.dumps(expanded_manifest, ensure_ascii=False, indent=2) + "\n")
    (root / "partitions-expanded.json").write_text(json.dumps(expanded_partitions, sort_keys=True, indent=2) + "\n")
    report = {
        "stage": "acoustic_validated_artist_disjoint_ready",
        "existing_recordings": len(frozen),
        "validated_new_recordings": len(validated),
        "total_expanded_recordings": len(expanded_manifest),
        "validated_new_artists": len({r["artist_id"] for r in validated}),
        "partition_counts": dict(Counter(expanded_partitions.values())),
        "discarded": dict(drops),
        "proportional_offsets": proportional,
        "gpu_seconds": 0,
    }
    (root / "expansion_audit_report.json").write_text(json.dumps(report, indent=2) + "\n")
    print(json.dumps(report, indent=2))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description="Audit and acoustically validate FMA Large expansion")
    parser.add_argument("root", type=Path, help="Directory containing frozen manifests and licenses")
    parser.add_argument("--validate-audio", action="store_true",
                        help="Stream MP3s via HTTP Range, validate PCM/fingerprints, and emit expanded manifest + partitions")
    parser.add_argument("--limit", type=int, default=None, help="Optional cap on candidate tracks to validate")
    parser.add_argument("--legacy-offsets", action="store_true", help="Use [0, 15]s instead of proportional v3 windows")
    parser.add_argument("--audio-out", type=Path, default=None, help="Optional directory to persist validated MP3 files")
    cli_args = parser.parse_args()
    main(
        cli_args.root,
        validate_audio=cli_args.validate_audio,
        limit=cli_args.limit,
        proportional=not cli_args.legacy_offsets,
        audio_out_dir=cli_args.audio_out,
    )
