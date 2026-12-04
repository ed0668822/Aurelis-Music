"""Build and benchmark one installable, checksummed candidate package."""
import argparse
from pathlib import Path
import json
import os
import shutil
import statistics
import subprocess
import sys
import tarfile
import zipfile

from prepare import SOURCES, sha, write_json


def files(directory):
    return sorted(file for file in directory.rglob("*") if file.is_file())


def extract_zip(package, directory):
    with zipfile.ZipFile(package) as source:
        source.extractall(directory)


def zip_payload(package, directory):
    with zipfile.ZipFile(package, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=6) as output:
        for file in files(directory):
            output.write(file, file.relative_to(directory).as_posix())


def measure(command, timing, output=None, seconds=180):
    args = ["/usr/bin/time", "-f", "%e %M", "-o", str(timing),
            "timeout", "--kill-after=5s", f"{seconds}s", *command]
    if output:
        with output.open("wb") as stream:
            subprocess.run(args, stdout=stream, check=True)
    else:
        subprocess.run(args, check=True)
    elapsed, ram = timing.read_text().split()
    return {"seconds": float(elapsed), "peak_rss_kib": int(ram)}


def main(root):
    payload, evidence = root / "payload", root / "evidence"
    distribution = root / "distribution"
    distribution.mkdir(exist_ok=True)
    for entry in payload.iterdir():
        if entry.is_dir():
            shutil.rmtree(entry / "fixtures", ignore_errors=True)
    manifests = [json.loads(path.read_text()) for path in sorted(payload.glob("*/manifest.json"))]
    expected = {"beat", "ced", "musicnn", "pitch", "whisper", "yamnet", "fusion", "eq"}
    if SOURCES["ranker"]["redistribute"]:
        expected.add("ranker")
    if {row["id"] for row in manifests} != expected or any(not row["redistribute"] for row in manifests):
        raise ValueError("Component inventory or redistribution authorization is incomplete")
    digests = []
    for model in manifests:
        for graph in model["graphs"]:
            path = payload / model["id"] / graph["file"]
            if sha(path) != graph["sha256"] or path.stat().st_size != graph["bytes"]:
                raise ValueError(f"Graph differs from its manifest: {path.name}")
            digests.append(graph["sha256"])
    if len(digests) != len(set(digests)):
        raise ValueError("Duplicate ONNX graph")
    manifest = {"name": "Aurelis Intelligence", "engine": "Aurelis Fusion Core 2.0", "schema": 1,
                "status": "experimental", "precision": "FP32", "validated_expert_run": SOURCES["base_run"],
                "parameters": sum(m["parameters"] for m in manifests),
                "own_parameters": sum(m["parameters"] for m in manifests if m["id"] in ("fusion", "eq")),
                "components": [{"id": m["id"], "parameters": m["parameters"], "version": m["version"],
                                "contract": f"{m['id']}/manifest.json"} for m in manifests]}
    write_json(payload / "manifest.json", manifest)
    (payload / "SHA256SUMS").write_text("".join(f"{sha(file)}  {file.relative_to(payload).as_posix()}\n"
                                          for file in files(payload) if file.name != "SHA256SUMS"))
    plain_bytes = sum(file.stat().st_size for file in files(payload))
    write_json(distribution / "manifest.json", manifest | {"uncompressed_bytes": plain_bytes})
    bench = root / "compression"
    bench.mkdir(exist_ok=True)
    tar = bench / "payload.tar"
    with tarfile.open(tar, "w") as output:
        for item in files(payload):
            output.add(item, arcname=item.relative_to(payload), recursive=False)
    timing = bench / "time.txt"
    commands = {"zstandard": ["zstd", "-q", "-T1", "-6", "-c", str(tar)],
                "xz": ["xz", "-3", "-T1", "-c", str(tar)],
                "zip": [sys.executable, __file__, "--zip", str(payload)]}
    extraction = {"zstandard": "zstd -dc -- \"$1\" | tar -xf - -C \"$2\"",
                  "xz": "xz -dc -- \"$1\" | tar -xf - -C \"$2\""}
    benchmark, failures = {}, {}
    for codec, command in commands.items():
        packed = bench / codec
        unpacked = bench / "unpacked"
        print(f"Benchmarking {codec}", flush=True)
        try:
            if codec == "zip":
                compressed = measure([*command, str(packed)], timing)
            else:
                compressed = measure(command, timing, packed)
            results = []
            for _ in range(2):
                unpacked.mkdir()
                if codec == "zip":
                    run = [sys.executable, __file__, "--unzip", str(unpacked), str(packed)]
                else:
                    run = ["bash", "-euo", "pipefail", "-c", extraction[codec], "extract", str(packed), str(unpacked)]
                results.append(measure(run, timing, seconds=90))
                subprocess.run(["sha256sum", "--quiet", "-c", "SHA256SUMS"], cwd=unpacked, check=True)
                shutil.rmtree(unpacked)
            benchmark[codec] = {"compressed_bytes": packed.stat().st_size, "compression": compressed,
                                "median_extract_seconds": statistics.median(row["seconds"] for row in results),
                                "peak_extract_rss_kib": max(row["peak_rss_kib"] for row in results)}
        except (subprocess.CalledProcessError, OSError) as error:
            failures[codec] = {"type": type(error).__name__, "returncode": getattr(error, "returncode", None)}
            print(f"{codec} failed; excluded from selection: {error}", file=sys.stderr, flush=True)
            packed.unlink(missing_ok=True)
            shutil.rmtree(unpacked, ignore_errors=True)
    if not benchmark:
        raise RuntimeError(f"No compression format passed extraction and hash checks: {failures}")
    weights = {"compressed_bytes": .45, "median_extract_seconds": .40, "peak_extract_rss_kib": .15}
    minima = {key: min(max(.01, result[key]) for result in benchmark.values()) for key in weights}
    ranked = {}
    for codec, result in benchmark.items():
        ranked[codec] = sum(weight * max(.01, result[key]) / minima[key] for key, weight in weights.items())
    selected = min(ranked, key=ranked.get)
    aip = distribution / "AurelisIntelligence.aip"
    shutil.copyfile(bench / selected, aip)
    decision = {"selected": selected, "score_lower_is_better": ranked, "weights": weights,
                "uncompressed_bytes": plain_bytes, "benchmarks": benchmark, "failed_codecs": failures,
                "sha256": sha(aip), "compressed_bytes": aip.stat().st_size}
    for codec in commands:
        target = bench / codec
        if codec != selected:
            target.unlink(missing_ok=True)
    tar.unlink()
    write_json(distribution / "manifest.json", manifest | {"uncompressed_bytes": plain_bytes,
               "compressed_bytes": aip.stat().st_size, "archive": selected, "sha256": decision["sha256"]})
    write_json(distribution / "compression.json", decision)
    print(json.dumps(decision))
    shutil.copyfile(evidence / "training-and-evaluation.json", distribution / "training-and-evaluation.json")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("root", type=Path)
    parser.add_argument("archive", type=Path, nargs="?")
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--zip", action="store_true")
    mode.add_argument("--unzip", action="store_true")
    args = parser.parse_args()
    if args.zip:
        zip_payload(args.archive, args.root)
    elif args.unzip:
        extract_zip(args.archive, args.root)
    else:
        main(args.root.resolve())
