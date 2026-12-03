"""Verify and continue the original optimizer, scheduler and RNG checkpoint."""
import hashlib
import json
import shutil
import subprocess
import sys
from pathlib import Path

import torch


def source(name):
    paths = list(Path("/kaggle/input").rglob(name))
    if len(paths) != 1:
        raise ValueError(f"Expected exactly one private input {name}")
    return paths[0]


def main():
    spec = json.loads(Path(sys.argv[1]).read_text())
    checkpoint = source("checkpoint.pt")
    with checkpoint.open("rb") as stream:
        if hashlib.file_digest(stream, "sha256").hexdigest() != spec["input_hash"]:
            raise ValueError("Legacy checkpoint SHA-256 mismatch")
    for filename in ("features.npz", "dataset_manifest.json"):
        shutil.copyfile(source(filename), filename)
    original = torch.load(checkpoint, map_location="cpu", weights_only=True)
    if not {"model", "optimizer", "scheduler", "rng", "cuda_rng", "epoch", "manifest"} <= original.keys():
        raise ValueError("Legacy checkpoint cannot provide a full resume")
    script = Path(__file__).with_name("pilot.py")
    trial = [sys.executable, str(script), "--resume", str(checkpoint), "--epochs", str(original["epoch"] + 1)]
    subprocess.run(trial, check=True, timeout=150)
    observed = torch.load("checkpoint.pt", map_location="cpu", weights_only=True)
    subprocess.run(trial, check=True, timeout=150)
    repeat = torch.load("checkpoint.pt", map_location="cpu", weights_only=True)
    steps = lambda checkpoint: {index: int(item["step"])
                                for index, item in checkpoint["optimizer"]["state"].items()}
    if observed["epoch"] != original["epoch"] + 1 or repeat["epoch"] != observed["epoch"]:
        raise ValueError("Checkpoint epoch did not advance")
    if observed["manifest"] != original["manifest"] or repeat["manifest"] != original["manifest"]:
        raise ValueError("Checkpoint data revision changed")
    if steps(observed) != steps(repeat) or any(n <= steps(original)[i] for i,n in steps(observed).items()):
        raise ValueError("AdamW steps did not resume reproducibly")
    if observed["scheduler"] != repeat["scheduler"] or observed["scheduler"] == original["scheduler"]:
        raise ValueError("Scheduler did not resume reproducibly")
    for key, value in observed["model"].items():
        torch.testing.assert_close(value, repeat["model"][key], atol=1e-6, rtol=1e-5)
    report = json.loads(Path("metrics.json").read_text())
    last = report["history"][-1]
    Path("campaign_result.json").write_text(json.dumps(dict(
        resumed=True, epoch=repeat["epoch"], optimizer_steps=max(steps(repeat).values()),
        tracks=sum(report["samples"]), parameters=report["parameters"],
        ndcg10=last["ndcg10"], baseline_ndcg10=report["validation_baseline"]["ndcg10"],
        train_loss=last["train_loss"], val_loss=last["val_loss"],
        torch=report["torch"], cuda=report["cuda"], devices=report["devices"],
        parent_sha256=spec["input_hash"])))
    for filename in ("features.npz", "dataset_manifest.json", "metrics.json", "pilot-candidate.onnx"):
        Path(filename).unlink(missing_ok=True)


if __name__ == "__main__":
    main()
