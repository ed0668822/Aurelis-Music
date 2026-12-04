"""Fetch pinned publisher inputs. Model downloads belong to GitHub Actions."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import sys
import tempfile
import urllib.parse
import urllib.request
from urllib.error import URLError

LOCK = Path(__file__).resolve().parents[1] / "models.lock.json"
LIMIT = 256 * 1024 * 1024
PUBLIC_LICENSES = {"Apache-2.0", "ISC", "MIT"}
LICENSE_MARKERS = {"MIT": "permission is hereby granted, free of charge", "ISC": "with or without fee",
                   "Apache-2.0": "apache license"}
SHA256 = re.compile(r"[0-9a-f]{64}")


def sha256(path):
    with path.open("rb") as file:
        return hashlib.file_digest(file, "sha256").hexdigest()


def git_blob(path):
    digest = hashlib.sha1(f"blob {path.stat().st_size}\0".encode())
    with path.open("rb") as file:
        for block in iter(lambda: file.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest()


def raw(model, path):
    return (f"https://raw.githubusercontent.com/{model['repository']}/{model['revision']}/"
            + urllib.parse.quote(path, safe="/"))


def download(url, path, digest=None, blob=None, *, allow_empty=False):
    if urllib.parse.urlsplit(url).scheme != "https":
        raise ValueError("Only HTTPS publisher URLs are accepted")
    if path.is_file() and (digest or blob):
        if (not digest or sha256(path) == digest) and (not blob or git_blob(path) == blob):
            return
        path.unlink()
    path.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile(dir=path.parent, delete=False) as pending:
        temporary = Path(pending.name)
        try:
            request = urllib.request.Request(url, headers={"User-Agent": "Aurelis-Fusion-CI/1"})
            with urllib.request.urlopen(request, timeout=45) as remote:
                if urllib.parse.urlsplit(remote.geturl()).scheme != "https":
                    raise ValueError("Publisher redirected outside HTTPS")
                count = 0
                for block in iter(lambda: remote.read(1024 * 1024), b""):
                    count += len(block)
                    if count > LIMIT:
                        raise ValueError("Publisher asset exceeds maximum download size")
                    pending.write(block)
            pending.flush()
            if (not count and not allow_empty) or (digest and sha256(temporary) != digest) or (blob and git_blob(temporary) != blob):
                raise ValueError(f"Publisher asset failed integrity check: {path.name}")
            pending.close()
            temporary.replace(path)
        finally:
            temporary.unlink(missing_ok=True)


def models():
    data = json.loads(LOCK.read_text())
    if data["schema"] != 1:
        raise ValueError("Unknown source registry schema")
    return data["models"]


def license_files(model, directory):
    license_path = directory / "LICENSE.txt"
    download(raw(model, model["license_file"]), license_path)
    marker = LICENSE_MARKERS[model["code_license"]]
    if marker not in license_path.read_text().lower():
        raise ValueError("Upstream license does not match its reviewed identifier")
    if notice := model.get("notice"):
        download(raw(model, notice), directory / "NOTICE.txt")
    if model["code_license"] != model["weights_license"] or model["weights_license"] not in PUBLIC_LICENSES:
        raise ValueError("Weight license has no supported approval record")
    if not model.get("license_evidence"):
        raise ValueError("Missing license evidence")


def inventory(name, directory):
    model = models()[name]
    assets = []
    for asset in model["inputs"]:
        url = asset.get("url") or raw(model, asset["path"])
        path = directory / asset["name"]
        try:
            download(url, path, asset["sha256"], asset.get("git_blob"))
            assets.append({"name": asset["name"], "sha256": sha256(path), "bytes": path.stat().st_size})
        except (URLError, OSError, ValueError) as error:
            assets.append({"name": asset["name"], "error": str(error)})
    return {"model": name, "files": assets}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=["check", "inventory", "prepare"])
    parser.add_argument("model", nargs="?")
    parser.add_argument("work", nargs="?", type=Path)
    args = parser.parse_args()
    entries = models()
    if args.action == "check":
        for model in entries.values():
            for asset in model["inputs"]:
                digest = asset["sha256"]
                if digest is not None and not SHA256.fullmatch(digest):
                    raise ValueError(f"Invalid SHA-256 for {asset['name']}")
            if model["redistribute"] and model.get("weights_license") not in PUBLIC_LICENSES:
                raise ValueError("Redistribution entry has no recognized license")
        return
    if os.environ.get("GITHUB_ACTIONS") != "true":
        parser.error("Publisher downloads and conversions run in GitHub Actions")
    model = entries[args.model]
    inputs = args.work / "inputs"
    if args.model in {"eq", "ranker"}:
        parser.error("Component has no public publisher download")
    if args.action == "inventory":
        print(json.dumps(inventory(args.model, inputs), sort_keys=True))
        return
    if any(not asset["sha256"] for asset in model["inputs"]):
        raise ValueError("The source registry requires SHA-256 pins before preparation")
    result = inventory(args.model, inputs)
    if any("error" in entry for entry in result["files"]):
        raise ValueError(json.dumps(result))
    package = args.work / "package"
    if package.exists():
        shutil.rmtree(package)
    package.mkdir(parents=True)
    license_files(model, package)
    from convert import prepare
    prepare(args.model, model, inputs, args.work / "upstream", package, result["files"])


if __name__ == "__main__":
    main()
