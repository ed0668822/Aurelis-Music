#!/usr/bin/env python3
# SPDX-FileCopyrightText: 2026 Aurelis
# SPDX-License-Identifier: LGPL-3.0-or-later
"""
Verifies the assembled Android APK (arm64-v8a or armeabi-v7a) for Aurelis Music:
- Confirms strict single-ABI isolation (no cross-ABI .so leakage)
- Confirms all required native libraries (AutoMix, DSP, FFmpeg, ONNX Runtime) are packaged
- Confirms zero legacy AurelisIntelligence.aip artifacts
- Verifies exact byte size and SHA-256 of bundled AutoMix & AUI 2.0 ONNX models
- Confirms AUI 2.0 manifest.json and NOTICES.txt are packaged
"""

from __future__ import annotations

import argparse
import hashlib
import json
import sys
import zipfile
from pathlib import Path

REQUIRED_AUTOMIX_ASSETS = {
    "assets/beat_this_final0_q8.onnx": (
        23_138_816,
        "7801f9c1adfd5ff193f37ececa3320bf1fda1ddee2bf7de341cea4c25ffd0acd",
    ),
    "assets/vocals_umxhq_int8.onnx": (
        9_054_206,
        "a2be987b55a29bc149d3a6ae99b08175d81f85ee292a8ea21f96c3a473bc94cb",
    ),
}

EXPECTED_ASSETS = {
    **REQUIRED_AUTOMIX_ASSETS,
    "assets/aurelis_models/ced_tiny_int8.onnx": (
        10_081_809,
        "f83bacdacef1cc4a0afd6d86bf5582f0ccaef297879937af2912a72d08fc017b",
    ),
    "assets/aurelis_models/balanced_music_ranker_fp32.onnx": (
        629_897,
        "5a95e4ccba5f1651f3a0bd40a671c1c9cf99a043d33d1ae8ea245c835b5c51c7",
    ),
}

REQUIRED_NATIVE_LIBS = (
    "libaurelis_analysis.so",
    "libaurelis_loopmix.so",
    "libaurelis_dsd.so",
    "libaurelis_dst.so",
    "libaurelis_exclusive.so",
    "libaurelis_usb.so",
    "libffmpegJNI.so",
    "libonnxruntime.so",
    "libonnxruntime4j_jni.so",
)

SMOLLM2_BRAIN_ASSETS = {
    "assets/aurelis_models/smollm2_135m_instruct_int8.onnx": (
        137_147_867,
        "a7c33f9ef85d06734cc9d1f943f7e2ba57c77e769df727f4d3e217d9f672b0cc",
    ),
    "assets/aurelis_models/smollm2_135m_tokenizer.json": (
        2_104_556,
        "9ca9acddb6525a194ec8ac7a87f24fbba7232a9a15ffa1af0c1224fcd888e47c",
    ),
}

FORBIDDEN_LEGACY = (
    "assets/aurelis_models/AurelisIntelligence.aip",
)

SUPPORTED_SCHEMAS = {"aurelis-aui2-catalog-v1", "aurelis-aui2-catalog-v2"}
SUPPORTED_ABIS = ("arm64-v8a", "armeabi-v7a", "x86_64")


def parse_args(argv: list[str]) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="Verify Aurelis Music APK ABI, native libs, and ONNX assets.")
    parser.add_argument("apk", type=Path, help="Path to the assembled APK")
    parser.add_argument(
        "--expected-abi",
        choices=SUPPORTED_ABIS,
        default="arm64-v8a",
        help="Expected single ABI packaged in the APK (default: arm64-v8a)",
    )
    parser.add_argument(
        "--require-all",
        action="store_true",
        help="Require all AUI 2.0 offline models and SmolLM2-135M brain (64-bit full-offline builds only)",
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    args = parse_args(sys.argv[1:] if argv is None else argv)
    apk_path: Path = args.apk
    expected_abi: str = args.expected_abi
    require_all: bool = args.require_all

    if not apk_path.is_file():
        print(f"ERROR: APK not found: {apk_path}", file=sys.stderr)
        return 1

    with zipfile.ZipFile(apk_path, "r") as zf:
        names = set(zf.namelist())
        abis = sorted({n.split("/")[1] for n in names if n.startswith("lib/") and n.count("/") >= 2})
        if abis != [expected_abi]:
            print(f"ERROR: Expected {expected_abi} only, found ABIs: {abis}", file=sys.stderr)
            return 1

        missing_libs = [
            lib for lib in REQUIRED_NATIVE_LIBS if f"lib/{expected_abi}/{lib}" not in names
        ]
        if missing_libs:
            print(f"ERROR: Missing required native libs for {expected_abi}: {missing_libs}", file=sys.stderr)
            return 1

        if expected_abi == "armeabi-v7a" and f"lib/{expected_abi}/libaurelis_discord.so" in names:
            print("ERROR: 64-bit-only libaurelis_discord.so should not be packaged in armeabi-v7a APK", file=sys.stderr)
            return 1

        for legacy in FORBIDDEN_LEGACY:
            if legacy in names:
                print(f"ERROR: Legacy AI artifact still bundled in APK: {legacy}", file=sys.stderr)
                return 1

        bundled_assets = 0
        unbundled_assets = 0
        for asset, (expected_size, expected_sha) in EXPECTED_ASSETS.items():
            if asset not in names:
                if require_all or asset in REQUIRED_AUTOMIX_ASSETS:
                    print(f"ERROR: Missing required asset in APK: {asset}", file=sys.stderr)
                    return 1
                unbundled_assets += 1
                continue
            data = zf.read(asset)
            actual_sha = hashlib.sha256(data).hexdigest()
            if len(data) != expected_size or actual_sha != expected_sha:
                print(
                    f"ERROR: Integrity mismatch for {asset}: size={len(data)} sha={actual_sha}",
                    file=sys.stderr,
                )
                return 1
            bundled_assets += 1

        bundled_brain = 0
        for asset, (expected_size, expected_sha) in SMOLLM2_BRAIN_ASSETS.items():
            if asset not in names:
                if require_all and expected_abi == "arm64-v8a":
                    print(f"ERROR: Missing SmolLM2-135M asset in APK: {asset}", file=sys.stderr)
                    return 1
                continue
            data = zf.read(asset)
            actual_sha = hashlib.sha256(data).hexdigest()
            if len(data) != expected_size or actual_sha != expected_sha:
                print(
                    f"ERROR: Integrity mismatch for {asset}: size={len(data)} sha={actual_sha}",
                    file=sys.stderr,
                )
                return 1
            bundled_brain += 1

        has_brain = bundled_brain == len(SMOLLM2_BRAIN_ASSETS)

        manifest_name = "assets/aurelis_models/manifest.json"
        if manifest_name not in names or "assets/aurelis_models/NOTICES.txt" not in names:
            print("ERROR: Missing AUI 2.0 manifest.json or NOTICES.txt in APK", file=sys.stderr)
            return 1
        manifest = json.loads(zf.read(manifest_name).decode("utf-8"))
        if manifest.get("schema") not in SUPPORTED_SCHEMAS:
            print(f"ERROR: Unexpected AUI 2.0 manifest schema: {manifest.get('schema')}", file=sys.stderr)
            return 1

    size_mb = apk_path.stat().st_size / (1024 * 1024)
    if expected_abi == "armeabi-v7a":
        mode_label = "32-bit APK (AutoMix ONNX active, Aurelis Intelligence locked to 64-bit)"
    else:
        mode_label = "on-demand lightweight APK" if (unbundled_assets > 0 or not has_brain) else "full offline bundle"
    brain_status = (
        "disabled (64-bit only)"
        if expected_abi == "armeabi-v7a"
        else ("bundled" if has_brain else "on-demand remote (lightweight fallback active)")
    )
    print(
        f"### AUI 2.0 APK Verification Passed\n"
        f"- APK: `{apk_path.name}` ({size_mb:.1f} MiB, mode: `{mode_label}`)\n"
        f"- ABI: `{expected_abi}` (strict single-ABI isolation verified)\n"
        f"- Core native libs verified: {len(REQUIRED_NATIVE_LIBS)}/{len(REQUIRED_NATIVE_LIBS)}\n"
        f"- Bundled verified assets: {bundled_assets}/{len(EXPECTED_ASSETS)} (unbundled: {unbundled_assets}; SmolLM2-135M: {brain_status})\n"
        f"- Legacy AIP artifacts: 0"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
