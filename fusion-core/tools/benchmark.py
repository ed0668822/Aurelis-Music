"""Sample actual Linux AI and process threads while running the independent CLI."""
import argparse
import json
from pathlib import Path
import subprocess
import tempfile
import time


def threads(pid):
    samples = {}
    for task in Path(f"/proc/{pid}/task").glob("*"):
        try:
            comm = (task / "comm").read_text().strip()
            fields = (task / "stat").read_text().rsplit(")", 1)[1].split()
            samples[task.name] = (comm, int(fields[11]) + int(fields[12]))
        except (FileNotFoundError, ProcessLookupError):
            continue
    return samples


def benchmark(cli, models, mode, audio):
    peak_workers = 0
    peak_threads = 0
    busiest_interval = 0
    with tempfile.TemporaryFile(mode="w+") as output:
        command = ["bash", cli, models, mode, "bench", *audio]
        with subprocess.Popen(command, stdout=output, text=True) as process:
            previous = {}
            while process.poll() is None:
                current = threads(process.pid)
                worker_count = sum(name.startswith("fusion-ai-") for name, _ in current.values())
                active = sum(name.startswith("fusion-ai-") and task in previous and ticks > previous[task][1]
                             for task, (name, ticks) in current.items())
                peak_workers = max(peak_workers, worker_count)
                peak_threads = max(peak_threads, len(current))
                busiest_interval = max(busiest_interval, active)
                previous = current
                time.sleep(0.025)
            if process.returncode:
                raise RuntimeError(f"Fusion benchmark exited with {process.returncode}")
        output.seek(0)
        result = json.load(output)
    if max(result["peakWorkers"], peak_workers) > result["workerLimit"]:
        raise ValueError("AI worker limit exceeded")
    result.update({"osPeakAiWorkerThreads": peak_workers, "osPeakProcessThreads": peak_threads,
                   "osPeakAiWorkersWithCpuTime": busiest_interval, "threadSamplingMs": 25})
    return result


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("cli", type=Path)
    parser.add_argument("models", type=Path)
    parser.add_argument("mode")
    parser.add_argument("audio", type=Path, nargs="+")
    args = parser.parse_args()
    print(json.dumps(benchmark(args.cli, args.models, args.mode, args.audio), sort_keys=True))
