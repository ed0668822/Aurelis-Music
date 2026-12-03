"""Run independent seeded FP32 experiments within a single private Kaggle session."""
from concurrent.futures import ThreadPoolExecutor
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import time


def main(spec):
    started = time.monotonic()
    output = Path.cwd()
    device = spec["device"]
    workers = 1 if device == "cuda" else min(2, spec.get("workers", 2), len(os.sched_getaffinity(0)), len(spec["trials"]))
    deadline = started + spec["work_seconds"]

    def train(trial):
        seed = trial["seed"]
        directory = output / f"seed-{seed}"
        directory.mkdir()
        remaining = deadline - time.monotonic()
        if remaining < 30:
            return None
        # Leave room for slower seeds when sharing a single device.
        per_seed = remaining / (len(spec["trials"]) if workers == 1 and spec["target"] > 5000 else 1)
        child = dict(trial, device=device, work_seconds=max(10, int(per_seed - 15)))
        config = directory / "job.json"
        config.write_text(json.dumps(child))
        process = subprocess.run([sys.executable, str(Path(__file__).with_name("ranking.py")), str(config)],
                                 cwd=directory, capture_output=True, text=True, errors="replace")
        if process.returncode:
            # This is the private Kaggle notebook log, not the public Actions log.
            # Explicitly forward child stderr: an outer CalledProcessError alone
            # does not identify the failing operation.
            print(f"Ranking seed {seed} exited with {process.returncode}", flush=True)
            print(process.stdout[-8000:], flush=True)
            print(process.stderr[-16000:], file=sys.stderr, flush=True)
            process.check_returncode()
        result = json.loads((directory / "campaign_result.json").read_text())
        checkpoint = f"checkpoint-{seed}.pt"
        (directory / "checkpoint.pt").replace(output / checkpoint)
        shutil.rmtree(directory)
        return dict(seed=seed, checkpoint=checkpoint, result=result)

    with ThreadPoolExecutor(max_workers=workers) as pool:
        results = [result for result in pool.map(train, spec["trials"]) if result is not None]
    if not results:
        raise RuntimeError("Batch ended before a seed produced a checkpoint")
    Path("campaign_result.json").write_text(json.dumps(dict(
        results=results, device=device, workers=workers, wall_seconds=time.monotonic()-started,
        tracks=spec["target"])))


if __name__ == "__main__":
    main(json.loads(Path(sys.argv[1]).read_text()))
