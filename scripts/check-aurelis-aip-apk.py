"""Verify the exact assets and the release APK bytes without extracting the package."""
import hashlib
import json
from pathlib import Path
import sys
import zipfile


def verify(apk):
    manifest = Path("app/model-notices/aurelis-intelligence/manifest.json")
    expected = json.loads(manifest.read_text())
    with zipfile.ZipFile(apk) as archive:
        root = "assets/aurelis_models/"
        assert {entry for entry in archive.namelist() if entry.startswith(root) and not entry.endswith("/")} == {
            root + "AurelisIntelligence.aip", root + "manifest.json"
        }, "Duplicate or missing model assets"
        assert archive.read(root + "manifest.json") == manifest.read_bytes()
        package = archive.getinfo(root + "AurelisIntelligence.aip")
        assert package.compress_type == zipfile.ZIP_STORED, "Zstandard AIP was compressed again"
        assert package.file_size == expected["compressed_bytes"], "AIP size differs from the release manifest"
        with archive.open(package) as stream:
            sha = hashlib.sha256()
            for chunk in iter(lambda: stream.read(1024 * 1024), b""):
                sha.update(chunk)
        assert sha.hexdigest() == expected["sha256"]
        abis = {name.split("/")[1] for name in archive.namelist() if name.startswith("lib/") and name.endswith(".so")}
        assert abis == {"arm64-v8a"}, f"Unexpected native ABIs: {abis}"
    return {"apk": apk.name, "apk_bytes": apk.stat().st_size, "aip_bytes": package.file_size,
            "aip_sha256": expected["sha256"], "parameters": expected["parameters"], "abi": "arm64-v8a"}


if __name__ == "__main__":
    print(json.dumps(verify(Path(sys.argv[1])), ensure_ascii=False))
