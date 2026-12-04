"""Verify packaged FP32 inference against stored upstream reference tensors."""
import argparse
import json
from pathlib import Path
import platform
import shutil
import subprocess
import wave

import numpy as np

from convert import cpu_session
from registry import sha256


def verify(package):
    manifest = json.loads((package / "manifest.json").read_text())
    for name, digest in (manifest["additional_files"] | manifest.get("fixture_files", {})).items():
        if sha256(package / name) != digest:
            raise ValueError(f"Modified extra file: {name}")
    result = []
    for graph in manifest["graphs"]:
        path = package / graph["file"]
        if path.stat().st_size != graph["bytes"] or sha256(path) != graph["sha256"]:
            raise ValueError(f"Modified graph: {path}")
        directory = package / "fixtures" / path.stem
        data = {"input": {}, "output": {}}
        for row in (directory / "tensors.tsv").read_text().splitlines():
            kind, name, dtype, shape, file = row.split("\t")
            dimensions = tuple(int(x) for x in shape.split(",") if x)
            data[kind][name] = np.fromfile(directory / file, dtype=dtype).reshape(dimensions)
        session = cpu_session(path)
        names = list(data["output"])
        outputs = session.run(names, data["input"])
        max_error = 0.0
        for name, output in zip(names, outputs, strict=True):
            np.testing.assert_allclose(output, data["output"][name], atol=0.0005, rtol=0.003, equal_nan=False)
            max_error = max(max_error, float(np.max(np.abs(output - data["output"][name]))))
        result.append({"graph": path.name, "max_absolute_error": max_error})
    return {"id": manifest["id"], "graphs": result, "parameters": manifest["parameters"]}


def waves(directory):
    directory.mkdir(parents=True, exist_ok=True)
    rate = 16000
    length = rate * 4
    time = np.arange(length) / rate
    for i in range(16):
        base = (0.2 * np.sin(2 * np.pi * 440 * time) + 0.06 * np.sin(2 * np.pi * (550 + 17 * i) * time))
        pulse = np.exp(-((time % (0.4 + 0.01 * i)) / 0.018) ** 2)
        audio = base * (0.55 + 0.4 * pulse)
        with wave.open(str(directory / f"probe-{i:02d}.wav"), "wb") as output:
            output.setparams((1, 2, rate, 0, "NONE", "not compressed"))
            output.writeframes(np.asarray(audio * 32767, dtype="<i2").tobytes())


def test_approved(ranking_path, models_root, cli, wave_a, wave_b):
    """Check that the candidate reuses the approved pipeline on identical audio."""
    from registry import models
    model = models()["ranker"]
    expected_hash = model["inputs"][0]["sha256"]
    if sha256(ranking_path) != expected_hash:
        raise ValueError("Approved ranking checkpoint hash mismatch")
    package = models_root / "ranker"
    package.mkdir(exist_ok=True)
    candidate_path = package / "candidate.onnx"
    shutil.copyfile(ranking_path, candidate_path)
    try:
        encoder = cpu_session(models_root / "ced" / "ced.onnx")
        ranker = cpu_session(candidate_path)
        graph = {"file": candidate_path.name, "sha256": expected_hash, "bytes": candidate_path.stat().st_size,
                 "inputs": [{"name": entry.name} for entry in ranker.get_inputs()],
                 "outputs": [{"name": entry.name} for entry in ranker.get_outputs()]}
        (package / "manifest.json").write_text(json.dumps(
            {"id": "ranker", "version": model["version"], "parameters": model["parameters"], "graphs": [graph]}
        ))
        vectors = []
        for audio in (wave_a, wave_b):
            with wave.open(str(audio), "rb") as recording:
                pcm = np.frombuffer(recording.readframes(recording.getnframes()), dtype="<i2")
            fp32 = np.pad(pcm.astype(np.float32) / 32768, (0, 160000 - pcm.size))
            encoded, = encoder.run(None, {encoder.get_inputs()[0].name: fp32[None, :]})
            ranked, = ranker.run(["vector"], {"ced_embedding": encoded})
            vectors.append(ranked.ravel())
        a, b = vectors
        reference = float(a @ b / (np.linalg.norm(a) * np.linalg.norm(b)))
        output = subprocess.check_output(
            ["bash", cli, models_root, "balanced", "compare", wave_a, wave_b], text=True
        )
        decision, = json.loads(output)["decisions"]
        if decision["status"] != "READY" or decision["expert"] != "ranker":
            raise ValueError("The candidate did not run the approved ranker")
        delta = abs(decision["similarity"] - reference)
        if delta > 1e-5:
            raise ValueError(f"Approved ranking pipeline changed: {delta}")
        return {"checkpoint_sha256": expected_hash, "parameters": model["parameters"],
                "reference_cosine": reference, "candidate_cosine": decision["similarity"],
                "absolute_error": delta, "comparison": "deterministic approved graph-chain parity",
                "public_performance_evaluation": "pending licensed independent relevance labels"}
    finally:
        shutil.rmtree(package)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("task", choices=["verify", "waves", "approved"])
    parser.add_argument("paths", nargs="+", type=Path)
    args = parser.parse_args()
    if args.task == "waves":
        waves(args.paths[0])
    elif args.task == "approved":
        print(json.dumps(test_approved(*args.paths), sort_keys=True))
    else:
        results = [verify(path) for path in args.paths]
        print(json.dumps({"architecture": platform.machine(), "models": results}, sort_keys=True))


if __name__ == "__main__":
    main()
