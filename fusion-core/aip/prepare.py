"""Recover existing release artifacts by SHA-256. The external experts are immutable."""
import argparse
import hashlib
import json
from pathlib import Path
import shutil
import subprocess
import tarfile

HERE = Path(__file__).resolve().parent
SOURCES = json.loads((HERE / "sources.json").read_text())
KG_USER = "emmanuel503xd/aurelis-intelligence-final-368404ad3d85eaf58a81/1"


def sha(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def write_json(path, value):
    path.write_text(json.dumps(value, indent=2, sort_keys=True, allow_nan=False) + "\n")


def fetch_base(destination, release_dir, probe_only=False):
    destination.mkdir(parents=True, exist_ok=True)
    release_dir.mkdir(parents=True, exist_ok=True)
    for name, digest in SOURCES["assets"].items():
        probe = name.startswith("fusion-android-")
        if probe_only != probe:
            continue
        archive = release_dir / name
        if not archive.is_file() or sha(archive) != digest:
            archive.unlink(missing_ok=True)
            subprocess.run(["gh", "release", "download", SOURCES["base_tag"], "--repo",
                            "ed0668822/Aurelis-Music", "--pattern", name, "--dir", str(release_dir)], check=True)
        if sha(archive) != digest:
            raise ValueError(f"Reference release asset changed: {name}")
        if probe:
            shutil.copyfile(archive, destination / archive.name)
            continue
        expert = name.removeprefix("fusion-").removesuffix("-fp32.tar.gz")
        target = destination / expert
        target.mkdir(exist_ok=True)
        with tarfile.open(archive) as source:
            # The production payload needs the graphs, model contracts and inference assets.
            for member in source:
                path = Path(member.name)
                if member.isfile() and len(path.parts) == 1:
                    with source.extractfile(member) as stream, (target / path.name).open("wb") as output:
                        shutil.copyfileobj(stream, output)
        manifest = json.loads((target / "manifest.json").read_text())
        if manifest["id"] != expert or manifest.get("redistribute") is not True:
            raise ValueError(f"Missing redistribution evidence for {expert}")
        hashes = manifest["additional_files"] | {entry["file"]: entry["sha256"] for entry in manifest["graphs"]}
        for file, expected in hashes.items():
            if sha(target / file) != expected:
                raise ValueError(f"Invalid publisher payload: {expert}/{file}")
        manifest.pop("fixture_files", None)
        write_json(target / "manifest.json", manifest)


def stage_ranker(directory):
    directory.mkdir(parents=True, exist_ok=True)
    file = directory / "candidate.onnx"
    if not file.is_file():
        subprocess.run(["kaggle", "kernels", "output", KG_USER, "-p", str(directory),
                        "--file-pattern", "^candidate\\.onnx$"], check=True)
    if sha(file) != SOURCES["ranker"]["sha256"]:
        raise ValueError("Private ranker SHA-256 mismatch")
    return file


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("destination", type=Path)
    parser.add_argument("release_dir", type=Path)
    parser.add_argument("--probe", action="store_true")
    args = parser.parse_args()
    fetch_base(args.destination, args.release_dir, args.probe)
