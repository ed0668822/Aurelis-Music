"""Measure the frozen Android head and three existing checkpoints on the sealed external sample."""
from collections import defaultdict
from concurrent.futures import ThreadPoolExecutor
import hashlib
import json
from pathlib import Path
import re
import subprocess
import sys
import tarfile

import numpy as np
import onnxruntime as ort
import torch

from jamendo_verify_sample import download_archive, index_audio_members, read_checksums, sha

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "models"))
sys.path.insert(0, str(ROOT / "preprocessing"))
from ranking import Ranker
from features import encoder

SAMPLE_SHA = "60ff7e5d555b52d3f9520a718b4fa5f08a49519eb4bb3160f53ace26d2166f11"
MODEL_SHA = "5a95e4ccba5f1651f3a0bd40a671c1c9cf99a043d33d1ae8ea245c835b5c51c7"
SEEDS = {
    2601: "bbd96dbf97e3d51f2731ec6de9a257396b29a24b7b9c7652bd933d9a97238caf",
    2602: "19a8415973153f5f95d6bb9fed95dc939ad48c09ca12acdcf893685b8d56faac",
    2603: "aa9823fa90e55134c65502ffc52c1af1198e65cff7424834cca986cbef3d0e6d",
}


def recover_audio(folder, rows):
    groups = defaultdict(list)
    for row in rows:
        if not re.fullmatch(r"\d{2}/\d+\.mp3", row["path"]):
            raise ValueError("Invalid sealed catalogue path")
        track_name = row["path"].rsplit("/", 1)[-1].removesuffix(".mp3")
        if row["track"] not in (track_name, f"track_{track_name}"):
            # Jamendo's ID is padded in the catalogue, while the archive name is not.
            if int(row["track"].removeprefix("track_")) != int(track_name):
                raise ValueError("Sealed track ID does not match its path")
        groups[row["path"][:2]].append(row)
    checksums = read_checksums(folder / "sha256_tars.txt")
    audio_dir = folder / "verified_audio"
    audio_dir.mkdir(exist_ok=True)

    def acquire(item):
        prefix, selected = item
        archive = f"raw_30s_audio-low-{prefix}.tar"
        destination = folder / archive
        if all((audio_dir / f"{row['track']}.mp3").is_file() and
               sha(audio_dir / f"{row['track']}.mp3") == row["sha256"] for row in selected):
            return
        download_archive(f"https://cdn.freesound.org/mtg-jamendo/raw_30s/audio-low/{archive}", destination)
        if sha(destination) != checksums[archive]:
            raise ValueError(f"Invalid official archive: {archive}")
        with tarfile.open(destination) as tar:
            members, _ = index_audio_members(tar, {row["path"] for row in selected})
            for row in selected:
                with tar.extractfile(members[row["path"]]) as stream:
                    payload = stream.read()
                if hashlib.sha256(payload).hexdigest() != row["sha256"]:
                    raise ValueError("Sealed recording checksum mismatch")
                (audio_dir / f"{row['track']}.mp3").write_bytes(payload)
        destination.unlink()
        print(f"Verified {archive}: {len(selected)} sealed recordings", file=sys.stderr, flush=True)

    with ThreadPoolExecutor(max_workers=4) as pool:
        list(pool.map(acquire, sorted(groups.items())))


def load_model(path, checksum, seed):
    if sha(path) != checksum:
        raise ValueError("Frozen checkpoint checksum mismatch")
    checkpoint = torch.load(path, map_location="cpu", weights_only=True)
    generation = checkpoint["generation"]
    if generation["method"] != "balanced" or generation["seed"] != seed:
        raise ValueError("Frozen checkpoint identity mismatch")
    model = Ranker(len(checkpoint["tags"]), generation["method"], generation.get("width")).eval()
    model.load_state_dict(checkpoint["best"]["state"])
    if sum(parameter.numel() for parameter in model.parameters()) != 161139:
        raise ValueError("Frozen comparator architecture mismatch")
    return model


def per_artist(vectors, relevance):
    norm = np.linalg.norm(vectors, axis=1, keepdims=True)
    if not np.isfinite(vectors).all() or np.any(norm <= 1e-12):
        raise ValueError("Invalid acoustic vector")
    similarity = (vectors / norm) @ (vectors / norm).T
    np.fill_diagonal(similarity, -np.inf)
    order = np.argsort(-similarity, axis=1, kind="stable")
    ordered = np.take_along_axis(relevance, order, axis=1)
    ideal = np.sort(relevance, axis=1)[:, ::-1]
    totals = relevance.sum(axis=1)
    eligible = totals > 0
    if eligible.sum() < 32:
        raise ValueError("Fewer than 32 independent relevant retrieval queries")
    scores = {}
    for k in (5, 10):
        discount = 1.0 / np.log2(np.arange(2, k + 2))
        scores[f"ndcg_at_{k}"] = (ordered[eligible, :k] @ discount) / (ideal[eligible, :k] @ discount)
        scores[f"recall_at_{k}"] = ordered[eligible, :k].sum(axis=1) / totals[eligible]
    scores["mrr"] = 1.0 / (1 + ordered[eligible].argmax(axis=1))
    return eligible, scores


def interval(values, bootstrap):
    low, high = np.quantile(values[bootstrap].mean(axis=1), [.025, .975])
    return {"mean": float(values.mean()), "lower95": float(low), "upper95": float(high)}


def main(folder, unified_student_path=None):
    torch.set_num_threads(1)
    sample = folder / "verified_sample.json"
    if sha(sample) != SAMPLE_SHA:
        raise ValueError("External sample seal mismatch")
    rows = json.loads(sample.read_text())
    if (len(rows) != 128 or len({r["artist"] for r in rows}) != 128 or
            len({r["sha256"] for r in rows}) != 128 or len({r["fingerprint"] for r in rows}) != 128 or
            any(sum(row["role"] == role for row in rows) != 64 for role in ("validation", "test"))):
        raise ValueError("Expected 64 verified artists and recordings per fold")
    head = folder / "candidate.onnx"
    if sha(head) != MODEL_SHA:
        raise ValueError("Approved ONNX checksum mismatch")
    options = ort.SessionOptions()
    options.intra_op_num_threads = options.inter_op_num_threads = 1
    ranker = ort.InferenceSession(str(head), options, providers=["CPUExecutionProvider"])
    comparators = {seed: load_model(folder / f"checkpoint-{seed}.pt", checksum, seed)
                   for seed, checksum in SEEDS.items()}
    recover_audio(folder, rows)
    session = encoder(folder / "ced_mini.onnx")
    vectors = []
    for row in rows:
        path = folder / "verified_audio" / f"{row['track']}.mp3"
        raw = subprocess.check_output(["ffmpeg", "-nostdin", "-v", "error", "-t", "30", "-i",
                                       str(path), "-ac", "1", "-ar", "16000", "-f", "f32le", "-"])
        pcm = np.frombuffer(raw, dtype="<f4").clip(-1, 1)
        clips = []
        for offset in row["offsets_seconds"]:
            x = pcm[offset*16000:(offset+10)*16000][None, :]
            if x.shape != (1, 160000):
                raise ValueError("Incomplete external clip")
            y, = session.run(["embedding"], {"waveform": x})
            if y.shape != (1, 256) or not np.isfinite(y).all() or abs(np.linalg.norm(y)-1) > 1e-4:
                raise ValueError("Invalid CED embedding")
            clips.append(y[0])
        vectors.append(np.mean(clips, axis=0))
    ced = np.asarray(vectors, dtype=np.float32)
    approved = np.concatenate([ranker.run(["vector"], {"ced_embedding": x[None, :]})[0] for x in ced])
    with torch.inference_mode():
        models = {"ced_mini": ced, "approved_156770": approved}
        models.update({f"comparison_161139_seed_{seed}": model(torch.from_numpy(ced))[1].numpy()
                       for seed, model in comparators.items()})
    student_candidate = unified_student_path or (folder / "unified_student.onnx")
    student_sha = None
    if student_candidate is not None and Path(student_candidate).is_file():
        student_file = Path(student_candidate)
        student_sha = sha(student_file)
        student_sess = ort.InferenceSession(str(student_file), options, providers=["CPUExecutionProvider"])
        neutral_provider = np.zeros((1, 64), dtype=np.float32)
        neutral_provider[0, 6] = 1.0
        neutral_provider[0, 8] = 1.0
        neutral_provider[0, 13] = 1.0
        models["unified_student"] = np.concatenate([
            student_sess.run(["embedding_out"], {"acoustic_in": x[None, :], "provider_in": neutral_provider})[0]
            for x in ced
        ])
    reports = {}
    for role in ("validation", "test"):
        selected = [i for i, row in enumerate(rows) if row["role"] == role]
        tags = [set(rows[i]["genres"]) for i in selected]
        relevance = np.array([[a != b and bool(x & y) for b, y in enumerate(tags)]
                              for a, x in enumerate(tags)], dtype=np.int8)
        reports[role] = {}
        for name, vectors in models.items():
            eligible, metrics = per_artist(vectors[selected], relevance)
            count = int(eligible.sum())
            bootstrap = np.random.default_rng(802).integers(0, count, size=(2000, count))
            genre_results = {}
            for genre in sorted(set.union(*tags)):
                mask = np.array([genre in g for g in tags])[eligible]
                if mask.any():
                    genre_results[genre] = {"artists": int(mask.sum()), "ndcg_at_10": float(metrics["ndcg_at_10"][mask].mean())}
            reports[role][name] = {"artists": count,
                "overall": {k: interval(v, bootstrap) for k, v in metrics.items()}, "genres": genre_results}
    payload = {
        "sample_sha256": SAMPLE_SHA,
        "approved_sha256": MODEL_SHA,
        "classification": "No comparable label contract was established",
        "relevance": "shared MTG-Jamendo genre tags; one query per verified independent artist",
        "results": reports,
    }
    if student_sha is not None:
        payload["unified_student_sha256"] = student_sha
    print(json.dumps(payload, indent=2, allow_nan=False))


if __name__ == "__main__":
    import argparse

    cli = argparse.ArgumentParser(description="Evaluate frozen head, seed checkpoints, and optional Unified Student on sealed MTG-Jamendo")
    cli.add_argument("folder", type=Path)
    cli.add_argument("--unified-student", type=Path, default=None, help="Optional Unified Student ONNX path")
    parsed = cli.parse_args()
    main(parsed.folder, unified_student_path=parsed.unified_student)
