"""Verify the exact assets and the release APK bytes without extracting the package."""
import hashlib
import json
from pathlib import Path
import re
import struct
import sys
import zipfile


ZSTD_INPUT_STREAM = b"Lcom/github/luben/zstd/ZstdInputStreamNoFinalizer;"


def dex_fields(data, descriptor):
    def uint(offset):
        return struct.unpack_from("<I", data, offset)[0]

    def uleb(offset):
        value = 0
        for shift in range(0, 35, 7):
            byte = data[offset]
            offset += 1
            value |= (byte & 127) << shift
            if byte < 128:
                return value, offset
        raise ValueError("Invalid DEX ULEB128")

    def string(index):
        _, start = uleb(uint(string_table + index * 4))
        return data[start:data.index(0, start)]

    def datatype(index):
        return string(uint(type_table + index * 4))

    assert data.startswith(b"dex\n"), "Invalid APK DEX header"
    string_table, type_table, field_table, classes = (uint(i) for i in (60, 68, 84, 100))
    for at in range(classes, classes + uint(96) * 32, 32):
        if datatype(uint(at)) != descriptor:
            continue
        offset = uint(at + 24)
        if not offset:
            return set()
        static_count, offset = uleb(offset)
        instance_count, offset = uleb(offset)
        _, offset = uleb(offset)  # direct methods
        _, offset = uleb(offset)  # virtual methods
        for _ in range(static_count):
            _, offset = uleb(offset)
            _, offset = uleb(offset)
        field = 0
        result = set()
        for _ in range(instance_count):
            delta, offset = uleb(offset)
            _, offset = uleb(offset)  # access flags
            field += delta
            _, field_type, field_name = struct.unpack_from("<HHI", data, field_table + field * 8)
            result.add((string(field_name), datatype(field_type)))
        return result
    return set()


def verify_native_runtime(archive):
    prefix = "lib/arm64-v8a/"
    libraries = [prefix + name for name in ("libonnxruntime.so", "libonnxruntime4j_jni.so")]
    zstd = [name for name in archive.namelist()
            if name.startswith(prefix + "libzstd-jni-") and name.endswith(".so")]
    assert len(zstd) == 1, "Missing or duplicate ARM64 Zstandard JNI library"
    for name in libraries + zstd:
        with archive.open(name) as library:
            header = library.read(20)
        assert header[:6] == b"\x7fELF\x02\x01" and header[18:20] == b"\xb7\x00", f"{name} is not AArch64 ELF"

    fields = set()
    for name in archive.namelist():
        if re.fullmatch(r"classes(?:[0-9]+)?\.dex", name):
            fields |= dex_fields(archive.read(name), ZSTD_INPUT_STREAM)
    missing = {(b"srcPos", b"J"), (b"dstPos", b"J")} - fields
    assert not missing, "Zstandard JNI fields missing from signed APK: " + ", ".join(
        name.decode() for name, _ in sorted(missing)
    )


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
        verify_native_runtime(archive)
    return {"apk": apk.name, "apk_bytes": apk.stat().st_size, "aip_bytes": package.file_size,
            "aip_sha256": expected["sha256"], "parameters": expected["parameters"], "abi": "arm64-v8a"}


if __name__ == "__main__":
    print(json.dumps(verify(Path(sys.argv[1])), ensure_ascii=False))
