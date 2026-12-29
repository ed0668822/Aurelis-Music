#!/usr/bin/env python3
# SPDX-FileCopyrightText: © 2026 Aurelis
# SPDX-License-Identifier: LGPL-3.0-or-later
"""Automated, local-only, non-destructive P0 measurement harness (SI V2.1).

Supports:
  - `apk`: Real unpacked APK byte-size, SHA-256, and `aapt2` metadata
    measurements from local `.apk` files, local `.zip` archives holding an
    `.apk`, or downloaded GitHub Actions Release artifacts (cleaned up via
    temporary directory). Outer ZIP container size is recorded as reference
    only and is never treated as the real APK size.
  - `device`: Reproducible, non-destructive ADB collector for physical Android
    phones and emulators:
      * Never clears logcat buffers and never resets global battery stats.
      * Uses device epoch timestamp windows for logcat parsing.
      * Uses before/after deltas for `dumpsys batterystats` and checks charging
        state (marks charging rounds INVALID_CHARGING).
      * Keeps cold and warm rounds strictly separated (including `--mode both`).
      * Guards `am force-stop` behind explicit `--allow-app-stop` (cold mode only).
      * Requires 30 verified real playbacks per round before computing metrics.
      * Links every report to exact git SHA, device, ABI, versionName, versionCode.
  - `budgets`: Aggregates verified rounds across comparable files for the same
    provenance. Never freezes any budget (`budgets_frozen: false`, every
    `frozen_limit: null`) when any required metric or APK is incomplete,
    emulator-only, unverified, or has mismatched provenance.

Zero telemetry: no remote endpoints, no uploads, no cookies/tokens/URLs saved.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import math
import os
import re
import shutil
import statistics
import subprocess
import sys
import tempfile
import time
import zipfile
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

PACKAGE_NAME = "com.music.aurelis"
MIN_ROUNDS = 3
REQUIRED_TRACKS_PER_ROUND = 30
MIB = 1024 * 1024

URL_RE = re.compile(r"https?://\S+", re.IGNORECASE)
BEARER_RE = re.compile(r"(?i)\b(authorization\s*[:=]\s*bearer|bearer)\s+[^\s;,&]+")
SENSITIVE_KV_RE = re.compile(
    r"(?i)\b(cookie|set-cookie|authorization|token|sig|signature|sapisid|sid|expire|pot|po_token)\s*[:=]\s*[^\s;,&]+"
)
QUERY_RE = re.compile(r"\?[^\s]+")
TOTAL_PSS_RE = re.compile(r"TOTAL\s+PSS:\s*(\d+)", re.IGNORECASE)
TOTAL_LEGACY_RE = re.compile(r"^\s*TOTAL\s+(\d+)\s+", re.MULTILINE)
BATTERY_VOLTAGE_RE = re.compile(r"voltage:\s*(\d+)", re.IGNORECASE)
BATTERY_STATUS_RE = re.compile(r"status:\s*(\d+)", re.IGNORECASE)
POWERED_TRUE_RE = re.compile(r"(AC|USB|Wireless)\s+powered:\s*true", re.IGNORECASE)
UID_BATTERY_RE = re.compile(r"Uid\s+u\d+a\d+:\s*([0-9]+(?:\.[0-9]+)?)\s*(?:\(|mAh)?", re.IGNORECASE)
LOGCAT_EPOCH_RE = re.compile(r"^\s*(\d+\.\d+)\s+(\d+)\s+\d+\s+")
TRACK_ID_RE = re.compile(r"\b(?:trackId|mediaId|id)\s*[:=]\s*([^\s,;|]+)", re.IGNORECASE)
AAPT_PACKAGE_RE = re.compile(
    r"package:\s*name='([^']+)'\s+versionCode='([^']+)'\s+versionName='([^']*)'"
)
AAPT_NATIVE_CODE_RE = re.compile(r"native-code:\s*(.+)")
SINGLE_QUOTED_RE = re.compile(r"'([^']+)'")


def sanitize_text(raw: str) -> str:
    """Redact URLs, query strings, cookies, and auth tokens from diagnostics."""
    cleaned = URL_RE.sub("[REDACTED]", raw)
    cleaned = BEARER_RE.sub(r"\1=[REDACTED]", cleaned)
    cleaned = SENSITIVE_KV_RE.sub(r"\1=[REDACTED]", cleaned)
    cleaned = QUERY_RE.sub("[REDACTED]", cleaned)
    return " ".join(cleaned.split()).strip()


def percentile(values: list[float], pct: float) -> float:
    """Linear-interpolated percentile (0..100) matching standard reporting."""
    if not values:
        raise ValueError("Cannot compute percentile of empty list")
    if not (0.0 <= pct <= 100.0):
        raise ValueError("pct must be within 0..100")
    ordered = sorted(values)
    if len(ordered) == 1:
        return float(ordered[0])
    pos = (len(ordered) - 1) * (pct / 100.0)
    low = math.floor(pos)
    high = math.ceil(pos)
    if low == high:
        return float(ordered[low])
    frac = pos - low
    return float(ordered[low] + (ordered[high] - ordered[low]) * frac)


def summarize_rounds(values: list[float]) -> dict[str, Any]:
    """Summarize numeric round measurements with median B, min, max, and IQR."""
    if not values:
        return {
            "count": 0,
            "median_B": None,
            "min": None,
            "max": None,
            "iqr": None,
        }
    ordered = sorted(float(v) for v in values)
    q1 = percentile(ordered, 25.0)
    q3 = percentile(ordered, 75.0)
    return {
        "count": len(ordered),
        "median_B": float(statistics.median(ordered)),
        "min": ordered[0],
        "max": ordered[-1],
        "iqr": q3 - q1,
    }


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as fh:
        for chunk in iter(lambda: fh.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def parse_meminfo_total_pss_kib(output: str) -> int | None:
    """Extract TOTAL PSS in KiB from `adb shell dumpsys meminfo <pkg>` output."""
    match = TOTAL_PSS_RE.search(output)
    if match:
        return int(match.group(1))
    match_legacy = TOTAL_LEGACY_RE.search(output)
    if match_legacy:
        return int(match_legacy.group(1))
    return None


def parse_proc_stat_ticks(stat_line: str) -> int | None:
    """Parse utime + stime CPU ticks from `/proc/<pid>/stat`."""
    closing = stat_line.rfind(")")
    if closing == -1:
        return None
    fields = stat_line[closing + 1 :].split()
    # After `(comm)`, index 11 is utime (field 14) and index 12 is stime (field 15).
    if len(fields) <= 12:
        return None
    try:
        utime = int(fields[11])
        stime = int(fields[12])
        return utime + stime
    except ValueError:
        return None


def compute_cpu_ms_per_min(
    start_ticks: int,
    end_ticks: int,
    elapsed_seconds: float,
    clk_tck: int = 100,
) -> float:
    """Convert `/proc/<pid>/stat` tick delta into CPU milliseconds per minute."""
    if elapsed_seconds <= 0 or clk_tck <= 0:
        raise ValueError("elapsed_seconds and clk_tck must be positive")
    delta_ticks = max(0, end_ticks - start_ticks)
    cpu_ms = (delta_ticks / float(clk_tck)) * 1000.0
    elapsed_min = elapsed_seconds / 60.0
    return cpu_ms / elapsed_min


def parse_battery_voltage_v(dumpsys_battery: str) -> float | None:
    """Extract battery voltage in Volts from `dumpsys battery` (reported in mV)."""
    match = BATTERY_VOLTAGE_RE.search(dumpsys_battery)
    if not match:
        return None
    mv = int(match.group(1))
    return mv / 1000.0 if mv > 0 else None


def is_battery_charging(dumpsys_battery: str) -> bool:
    """Return True if the battery service reports AC/USB/Wireless power or CHARGING status."""
    if POWERED_TRUE_RE.search(dumpsys_battery):
        return True
    status_match = BATTERY_STATUS_RE.search(dumpsys_battery)
    # BatteryManager.BATTERY_STATUS_CHARGING == 2
    return bool(status_match and int(status_match.group(1)) == 2)


def parse_batterystats_uid_mah(dumpsys_batterystats: str, uid_label: str | None = None) -> float | None:
    """Extract estimated UID consumption in mAh from `dumpsys batterystats`."""
    if uid_label:
        pattern = re.compile(rf"Uid\s+{re.escape(uid_label)}:\s*([0-9]+(?:\.[0-9]+)?)", re.IGNORECASE)
        match = pattern.search(dumpsys_batterystats)
        return float(match.group(1)) if match else None
    match = UID_BATTERY_RE.search(dumpsys_batterystats)
    return float(match.group(1)) if match else None


def compute_energy_mwh_per_30min(mah: float, voltage_v: float, elapsed_minutes: float) -> float:
    """Normalize measured mAh * V consumption to mWh per 30 minutes."""
    if elapsed_minutes <= 0 or voltage_v <= 0:
        raise ValueError("elapsed_minutes and voltage_v must be positive")
    return (max(0.0, mah) * voltage_v) * (30.0 / elapsed_minutes)


def compute_energy_delta(
    mah_before: float | None,
    mah_after: float | None,
    voltage_before_v: float | None,
    voltage_after_v: float | None,
    elapsed_minutes: float,
    charging_before: bool,
    charging_after: bool,
) -> dict[str, Any]:
    """Compute non-destructive batterystats energy delta without resetting phone stats."""
    if charging_before or charging_after:
        return {
            "status": "INVALID_CHARGING",
            "charging_detected": True,
            "delta_mah": None,
            "energy_mwh_per_30min": None,
        }
    if mah_before is None or mah_after is None:
        return {
            "status": "UNAVAILABLE_BASELINE",
            "charging_detected": False,
            "delta_mah": None,
            "energy_mwh_per_30min": None,
        }
    if mah_after < mah_before:
        return {
            "status": "INVALID_COUNTER_RESET",
            "charging_detected": False,
            "delta_mah": None,
            "energy_mwh_per_30min": None,
        }
    voltages = [v for v in (voltage_before_v, voltage_after_v) if v is not None and v > 0]
    if not voltages or elapsed_minutes <= 0:
        return {
            "status": "UNAVAILABLE_VOLTAGE",
            "charging_detected": False,
            "delta_mah": None,
            "energy_mwh_per_30min": None,
        }
    avg_voltage = sum(voltages) / float(len(voltages))
    delta_mah = mah_after - mah_before
    return {
        "status": "MEASURED",
        "charging_detected": False,
        "delta_mah": round(delta_mah, 4),
        "avg_voltage_v": round(avg_voltage, 4),
        "energy_mwh_per_30min": round(compute_energy_mwh_per_30min(delta_mah, avg_voltage, elapsed_minutes), 2),
    }


def parse_netstats_uid_bytes(dumpsys_netstats: str, uid: int, network_type: str | None = None) -> dict[str, int] | None:
    """Sum rxBytes and txBytes for a given UID from `dumpsys netstats detail`."""
    rx_total = 0
    tx_total = 0
    in_matching_block = False
    saw_counters = False
    for line in dumpsys_netstats.splitlines():
        if "ident=" in line:
            uid_match = re.search(rf"\buid={uid}\b", line)
            net_ok = True
            if network_type == "mobile":
                net_ok = "type=MOBILE" in line or "type=0" in line or "rmnet" in line
            elif network_type == "wifi":
                net_ok = "type=WIFI" in line or "type=1" in line or "wlan" in line
            in_matching_block = bool(uid_match and net_ok)
            continue
        if in_matching_block:
            rb = re.search(r"\brb=(\d+)", line)
            tb = re.search(r"\btb=(\d+)", line)
            if rb or tb:
                saw_counters = True
                if rb:
                    rx_total += int(rb.group(1))
                if tb:
                    tx_total += int(tb.group(1))
            elif line.strip() and not line.startswith(" "):
                in_matching_block = False
    return {"rx_bytes": rx_total, "tx_bytes": tx_total, "total_bytes": rx_total + tx_total} if saw_counters else None


def detect_active_network_type(dumpsys_connectivity: str, dumpsys_wifi: str = "") -> str:
    """Best-effort detection of active default transport (`wifi`, `mobile`, `none`, or `unknown`)."""
    # Prefer `Active default network:` section from `dumpsys connectivity`.
    active_match = re.search(r"Active default network:\s*(\d+|none)", dumpsys_connectivity, re.IGNORECASE)
    if active_match and active_match.group(1).lower() == "none":
        return "none"
    if active_match:
        net_id = active_match.group(1)
        for line in dumpsys_connectivity.splitlines():
            if f"NetworkAgentInfo" in line and f"{{{net_id}" in line:
                upper = line.upper()
                if "WIFI" in upper:
                    return "wifi"
                if "MOBILE" in upper or "CELLULAR" in upper:
                    return "mobile"
    # Fallback: check NetworkInfo / Transports lines mentioning CONNECTED.
    for line in dumpsys_connectivity.splitlines():
        upper = line.upper()
        if "CONNECTED" in upper and "DISCONNECTED" not in upper:
            if "TYPE: WIFI" in upper or "TRANSPORTS: WIFI" in upper:
                return "wifi"
            if "TYPE: MOBILE" in upper or "TRANSPORTS: CELLULAR" in upper:
                return "mobile"
    if re.search(r"mNetworkInfo.*type:\s*WIFI.*CONNECTED", dumpsys_wifi, re.IGNORECASE):
        return "wifi"
    return "unknown"


def parse_playback_events(
    logcat_output: str,
    start_epoch: float | None = None,
    end_epoch: float | None = None,
    start_marker: str = "AurelisStartPlayback",
    audio_marker: str = "onAudioPositionAdvancing",
) -> list[dict[str, Any]]:
    """Pair start and first-audio logcat epoch lines inside [start_epoch, end_epoch + 1.0]."""
    events: list[dict[str, Any]] = []
    pending_start: float | None = None
    pending_track_id: str | None = None
    pending_pid: str | None = None
    upper_bound = end_epoch
    for line in logcat_output.splitlines():
        match = LOGCAT_EPOCH_RE.match(line)
        if not match:
            continue
        ts = float(match.group(1))
        if start_epoch is not None and ts < start_epoch:
            continue
        if upper_bound is not None and ts > upper_bound:
            continue
        if start_marker in line:
            pending_start = ts
            pending_pid = match.group(2)
            id_match = TRACK_ID_RE.search(line)
            pending_track_id = id_match.group(1) if id_match else None
        elif audio_marker in line and pending_start is not None and pending_pid == match.group(2):
            delta_ms = (ts - pending_start) * 1000.0
            if 0.0 <= delta_ms <= 60_000.0:
                events.append(
                    {
                        "start_ts": pending_start,
                        "audio_ts": ts,
                        "latency_ms": round(delta_ms, 2),
                        "track_id": pending_track_id,
                    }
                )
            pending_start = None
            pending_track_id = None
    return events


def parse_first_audio_latencies_ms(
    logcat_output: str,
    start_marker: str = "AurelisStartPlayback",
    audio_marker: str = "onAudioPositionAdvancing",
    start_epoch: float | None = None,
    end_epoch: float | None = None,
) -> list[float]:
    """Return paired first-audio latency deltas (ms) for compatibility with callers."""
    return [
        float(ev["latency_ms"])
        for ev in parse_playback_events(
            logcat_output,
            start_epoch=start_epoch,
            end_epoch=end_epoch,
            start_marker=start_marker,
            audio_marker=audio_marker,
        )
    ]


def load_manifest_track_ids(manifest_path: str) -> list[str]:
    """Load authorized track IDs from a JSON manifest file."""
    data = json.loads(Path(manifest_path).read_text(encoding="utf-8"))
    if isinstance(data, dict):
        if isinstance(data.get("track_ids"), list):
            return [str(x).strip() for x in data["track_ids"]]
        if isinstance(data.get("tracks"), list):
            ids: list[str] = []
            for entry in data["tracks"]:
                if isinstance(entry, dict):
                    ids.append(str(entry.get("track_id", "")).strip())
                else:
                    ids.append(str(entry).strip())
            return ids
    raise ValueError("Manifest JSON must contain a 'tracks' or 'track_ids' array.")


def verify_round_playbacks(
    events: list[dict[str, Any]],
    required_tracks: int = REQUIRED_TRACKS_PER_ROUND,
    manifest_track_ids: list[str] | None = None,
) -> dict[str, Any]:
    """Verify all required real playbacks occurred before accepting a round."""
    observed_ids = [str(ev["track_id"]).strip() for ev in events if ev.get("track_id")]
    distinct_observed = sorted(set(observed_ids))
    missing_manifest: list[str] = []
    invalid_reason: str | None = None

    if manifest_track_ids is not None:
        cleaned_manifest = [tid.strip() for tid in manifest_track_ids]
        pending_entries = [tid for tid in cleaned_manifest if not tid or tid.upper() == "PENDING"]
        distinct_manifest = sorted(set(cleaned_manifest))
        if pending_entries:
            invalid_reason = f"Manifest contains {len(pending_entries)} PENDING or blank track IDs."
        elif len(distinct_manifest) < required_tracks:
            invalid_reason = (
                f"Manifest lists only {len(distinct_manifest)} distinct tracks (< {required_tracks} required)."
            )
        else:
            observed_set = set(distinct_observed)
            missing_manifest = [tid for tid in distinct_manifest if tid not in observed_set]
            if missing_manifest:
                invalid_reason = (
                    f"Missing {len(missing_manifest)} manifest track(s) in observed playbacks."
                )
            elif len(events) < required_tracks:
                invalid_reason = (
                    f"Observed {len(events)} verified playback(s) (< {required_tracks} required)."
                )
    else:
        if len(events) < required_tracks:
            invalid_reason = (
                f"Observed {len(events)} verified playback(s) (< {required_tracks} required)."
            )
        elif len(distinct_observed) < required_tracks:
            invalid_reason = (
                f"Only {len(distinct_observed)} distinct track ID(s) across {len(events)} playback(s) "
                f"(< {required_tracks} distinct required)."
            )

    valid = invalid_reason is None
    return {
        "valid": valid,
        "status": "VALID_30_PLAYBACKS" if valid else "INVALID_INCOMPLETE_PLAYBACKS",
        "verified_playbacks": len(events),
        "distinct_track_ids": len(distinct_observed),
        "required_tracks": required_tracks,
        "missing_manifest_tracks": missing_manifest,
        "invalid_reason": invalid_reason,
    }


def run_cmd(cmd: list[str], timeout: int = 30) -> subprocess.CompletedProcess[str]:
    return subprocess.run(cmd, capture_output=True, text=True, timeout=timeout, check=False)


def utc_now_iso() -> str:
    return datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def detect_git_sha() -> str | None:
    res = run_cmd(["git", "rev-parse", "HEAD"], timeout=10)
    if res.returncode == 0:
        sha = res.stdout.strip()
        return sha if sha else None
    return None


def write_json(data: dict[str, Any], output_path: str | None) -> None:
    payload = json.dumps(data, indent=2, ensure_ascii=False) + "\n"
    if output_path:
        path = Path(output_path)
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(payload, encoding="utf-8")
    else:
        sys.stdout.write(payload)


def find_aapt2() -> str | None:
    on_path = shutil.which("aapt2")
    if on_path:
        return on_path
    sdk_root = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or "/opt/android-sdk"
    build_tools = Path(sdk_root) / "build-tools"
    if build_tools.is_dir():
        candidates = sorted(build_tools.glob("*/aapt2"), reverse=True)
        for cand in candidates:
            if cand.is_file() and os.access(cand, os.X_OK):
                return str(cand)
    return None


def parse_aapt2_badging(output: str) -> dict[str, Any]:
    pkg_match = AAPT_PACKAGE_RE.search(output)
    native_match = AAPT_NATIVE_CODE_RE.search(output)
    abis = SINGLE_QUOTED_RE.findall(native_match.group(1)) if native_match else []
    version_code: int | None = None
    if pkg_match:
        try:
            version_code = int(pkg_match.group(2))
        except ValueError:
            version_code = None
    return {
        "package_name": pkg_match.group(1) if pkg_match else None,
        "version_code": version_code,
        "version_name": pkg_match.group(3) if pkg_match else None,
        "native_code_abis": abis,
    }


def inspect_apk_file(apk_path: Path, aapt2_bin: str | None = None) -> dict[str, Any]:
    """Measure exact real unpacked APK byte count, SHA-256, and optional aapt2 metadata."""
    if not apk_path.is_file():
        raise FileNotFoundError(f"APK file not found: {apk_path}")
    if not zipfile.is_zipfile(apk_path):
        raise ValueError(f"File is not a valid APK archive: {apk_path}")
    with zipfile.ZipFile(apk_path, "r") as zf:
        if "AndroidManifest.xml" not in zf.namelist():
            raise ValueError(f"Archive does not contain AndroidManifest.xml (not an APK): {apk_path}")
    size_bytes = apk_path.stat().st_size
    info: dict[str, Any] = {
        "name": apk_path.name,
        "size_bytes": size_bytes,
        "size_mib": round(size_bytes / MIB, 4),
        "sha256": sha256_file(apk_path),
        "provisional_max_allowed_bytes_1_03x": math.floor(size_bytes * 1.03),
        "package_name": None,
        "version_name": None,
        "version_code": None,
        "native_code_abis": [],
    }
    if aapt2_bin:
        res = run_cmd([aapt2_bin, "dump", "badging", str(apk_path)], timeout=30)
        if res.returncode == 0:
            info.update(parse_aapt2_badging(res.stdout))
    return info


def extract_single_apk_from_zip(zip_path: Path, dest_dir: Path, expected_abi: str | None = None) -> Path:
    """Extract the real `.apk` entry inside a wrapper `.zip`, never measuring the outer ZIP."""
    with zipfile.ZipFile(zip_path, "r") as zf:
        apk_entries = [
            member for member in zf.infolist()
            if not member.is_dir() and member.filename.lower().endswith(".apk")
        ]
        if expected_abi and len(apk_entries) > 1:
            filtered = [m for m in apk_entries if expected_abi in m.filename]
            if filtered:
                apk_entries = filtered
        if len(apk_entries) != 1:
            raise ValueError(
                f"Expected exactly 1 .apk inside {zip_path.name}, found {len(apk_entries)}"
            )
        target_member = apk_entries[0]
        dest_dir.mkdir(parents=True, exist_ok=True)
        dest_path = dest_dir / Path(target_member.filename).name
        with zf.open(target_member, "r") as src, dest_path.open("wb") as dst:
            shutil.copyfileobj(src, dst)
        return dest_path


def inspect_local_apk_or_zip(
    path: Path,
    tmp_dir: Path,
    expected_abi: str,
    aapt2_bin: str | None,
) -> dict[str, Any]:
    if not path.is_file():
        raise FileNotFoundError(f"File not found for {expected_abi}: {path}")
    if path.suffix.lower() == ".zip":
        outer_zip_size = path.stat().st_size
        extracted = extract_single_apk_from_zip(path, tmp_dir, expected_abi=expected_abi)
        meta = inspect_apk_file(extracted, aapt2_bin=aapt2_bin)
        meta["source_type"] = "unpacked_apk_from_local_zip"
        meta["outer_zip_size_bytes_reference_only"] = outer_zip_size
        return meta
    meta = inspect_apk_file(path, aapt2_bin=aapt2_bin)
    meta["source_type"] = "local_apk_file"
    return meta


def find_apksigner() -> str | None:
    on_path = shutil.which("apksigner")
    if on_path:
        return on_path
    sdk_root = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or "/opt/android-sdk"
    build_tools = Path(sdk_root) / "build-tools"
    if build_tools.is_dir():
        candidates = sorted(build_tools.glob("*/apksigner"), reverse=True)
        for cand in candidates:
            if cand.is_file() and os.access(cand, os.X_OK):
                return str(cand)
    return None


def verify_apk_signature(apk_path: Path, apksigner_bin: str | None) -> bool | None:
    if not apksigner_bin:
        return None
    res = run_cmd([apksigner_bin, "verify", str(apk_path)], timeout=60)
    return res.returncode == 0


def is_direct_apk(path: Path) -> bool:
    if not zipfile.is_zipfile(path):
        return False
    with zipfile.ZipFile(path, "r") as zf:
        return "AndroidManifest.xml" in zf.namelist()


def download_gh_artifact_raw(repo: str, artifact_id: int, dest_path: Path, timeout: int = 300) -> None:
    """Download raw artifact bytes via `gh api` without auto-unzipping APKs."""
    cmd = ["gh", "api", f"repos/{repo}/actions/artifacts/{artifact_id}/zip"]
    with dest_path.open("wb") as out_fh:
        res = subprocess.run(cmd, stdout=out_fh, stderr=subprocess.PIPE, timeout=timeout, check=False)
    if res.returncode != 0:
        stderr_text = res.stderr.decode("utf-8", errors="replace") if isinstance(res.stderr, (bytes, bytearray)) else str(res.stderr)
        raise RuntimeError(f"gh api artifact download failed for id={artifact_id}: {sanitize_text(stderr_text)}")


def locate_apk_in_download_dir(download_dir: Path, tmp_extract_dir: Path, expected_abi: str) -> Path:
    apks = sorted(p for p in download_dir.rglob("*") if p.is_file() and p.suffix.lower() == ".apk")
    if len(apks) > 1:
        filtered = [p for p in apks if expected_abi in p.name]
        if filtered:
            apks = filtered
    if len(apks) == 1:
        return apks[0]
    if not apks:
        zips = sorted(p for p in download_dir.rglob("*") if p.is_file() and p.suffix.lower() == ".zip")
        if len(zips) == 1:
            return extract_single_apk_from_zip(zips[0], tmp_extract_dir, expected_abi=expected_abi)
    raise ValueError(
        f"Expected exactly 1 unpacked .apk in downloaded artifact for {expected_abi}, found {len(apks)}"
    )


def build_provenance(
    git_sha: str | None = None,
    device_model: str | None = None,
    android_version: str | None = None,
    abi: str | None = None,
    version_name: str | None = None,
    version_code: int | None = None,
    network_type: str | None = None,
    abis: list[str] | None = None,
) -> dict[str, Any]:
    prov: dict[str, Any] = {
        "git_sha": git_sha,
        "device_model": device_model,
        "android_version": android_version,
        "abi": abi,
        "version_name": version_name,
        "version_code": version_code,
        "network_type": network_type,
    }
    if abis is not None:
        prov["abis"] = abis
    return prov


def cmd_apk(args: argparse.Namespace) -> int:
    aapt2_bin = find_aapt2()
    apksigner_bin = find_apksigner()
    entries: dict[str, Any] = {}
    git_sha = args.git_sha or detect_git_sha()
    with tempfile.TemporaryDirectory(prefix="aurelis-p0-apk-") as tmp:
        tmp_path = Path(tmp)
        if args.arm64_apk or args.arm32_apk:
            for abi, apk_path in [("arm64-v8a", args.arm64_apk), ("armeabi-v7a", args.arm32_apk)]:
                if not apk_path:
                    continue
                meta = inspect_local_apk_or_zip(
                    Path(apk_path),
                    tmp_path / abi,
                    expected_abi=abi,
                    aapt2_bin=aapt2_bin,
                )
                meta["apksigner_verified"] = (
                    verify_apk_signature(Path(apk_path), apksigner_bin)
                    if Path(apk_path).suffix.lower() == ".apk"
                    else verify_apk_signature(tmp_path / abi / meta["name"], apksigner_bin)
                )
                entries[abi] = meta
            source_meta: dict[str, Any] = {
                "mode": "local_unpacked_apk",
                "aapt2_available": bool(aapt2_bin),
                "apksigner_available": bool(apksigner_bin),
                "note": "size_bytes reflects the real unpacked .apk file, never an outer ZIP container.",
            }
        elif args.gh_run_id:
            res = run_cmd(["gh", "api", f"repos/{args.repo}/actions/runs/{args.gh_run_id}/artifacts"])
            if res.returncode != 0:
                raise RuntimeError(f"gh api artifacts failed: {sanitize_text(res.stderr)}")
            artifacts = json.loads(res.stdout).get("artifacts", [])
            run_res = run_cmd(
                [
                    "gh",
                    "api",
                    f"repos/{args.repo}/actions/runs/{args.gh_run_id}",
                    "--jq",
                    "{head_sha, conclusion, html_url}",
                ]
            )
            run_meta = json.loads(run_res.stdout) if run_res.returncode == 0 else {}
            if run_meta.get("head_sha"):
                git_sha = run_meta["head_sha"]

            for art in artifacts:
                name = art.get("name", "")
                if art.get("expired"):
                    continue
                if "arm64-v8a.apk" in name:
                    abi = "arm64-v8a"
                elif "armeabi-v7a.apk" in name:
                    abi = "armeabi-v7a"
                else:
                    continue
                art_dir = tmp_path / f"dl-{abi}"
                extract_dir = tmp_path / f"ex-{abi}"
                art_dir.mkdir(parents=True, exist_ok=True)
                extract_dir.mkdir(parents=True, exist_ok=True)
                raw_path = art_dir / (name if name.lower().endswith(".apk") else f"{name}.bin")
                download_gh_artifact_raw(args.repo, int(art["id"]), raw_path)
                if is_direct_apk(raw_path):
                    real_apk = raw_path
                    source_type = "verified_signed_apk_from_gh_artifact"
                    archive_mode = "archive_false_direct_apk"
                else:
                    real_apk = extract_single_apk_from_zip(raw_path, extract_dir, expected_abi=abi)
                    source_type = "unpacked_apk_from_gh_artifact_zip"
                    archive_mode = "archive_true_wrapped_zip"
                meta = inspect_apk_file(real_apk, aapt2_bin=aapt2_bin)
                meta["name"] = name
                meta["source_type"] = source_type
                meta["archive_mode"] = archive_mode
                meta["artifact_id"] = int(art["id"])
                meta["apksigner_verified"] = verify_apk_signature(real_apk, apksigner_bin)
                meta["github_artifact_zip_size_bytes_reference_only"] = int(art["size_in_bytes"])
                entries[abi] = meta

            source_meta = {
                "mode": "verified_apk_from_gh_artifact",
                "repo": args.repo,
                "run_id": int(args.gh_run_id),
                "head_sha": run_meta.get("head_sha"),
                "conclusion": run_meta.get("conclusion"),
                "run_url": run_meta.get("html_url"),
                "aapt2_available": bool(aapt2_bin),
                "apksigner_available": bool(apksigner_bin),
                "note": (
                    "Each artifact is downloaded raw into a temporary directory (deleted immediately after inspection). "
                    "When uploaded with archive:false, AndroidManifest.xml and APK Signature Scheme v2 are verified directly "
                    "on the .apk; when wrapped in a ZIP, the inner .apk is extracted and measured. "
                    "github_artifact_zip_size_bytes_reference_only is secondary reference metadata only."
                ),
            }
        else:
            raise ValueError("Provide either --arm64-apk/--arm32-apk or --gh-run-id.")

    version_names = sorted({e["version_name"] for e in entries.values() if e.get("version_name")})
    version_codes = sorted({e["version_code"] for e in entries.values() if e.get("version_code") is not None})
    report = {
        "schema": "aurelis.si.v21.p0.apk_baseline.v2",
        "measured_at_utc": utc_now_iso(),
        "provenance": build_provenance(
            git_sha=git_sha,
            device_model=None,
            android_version=None,
            abi=None,
            version_name=version_names[0] if len(version_names) == 1 else None,
            version_code=version_codes[0] if len(version_codes) == 1 else None,
            network_type=None,
            abis=sorted(entries.keys()),
        ),
        "source": source_meta,
        "apks": entries,
    }
    write_json(report, args.output)
    return 0


def detect_adb_devices() -> list[dict[str, str]]:
    res = run_cmd(["adb", "devices", "-l"])
    if res.returncode != 0:
        return []
    devices: list[dict[str, str]] = []
    for line in res.stdout.splitlines()[1:]:
        line = line.strip()
        if not line:
            continue
        parts = line.split()
        if len(parts) >= 2:
            devices.append({"serial": parts[0], "state": parts[1], "detail": " ".join(parts[2:])})
    return devices


def adb_prefix(serial: str | None) -> list[str]:
    return ["adb", "-s", serial] if serial else ["adb"]


def adb_shell(serial: str | None, cmd: str, timeout: int = 30) -> str:
    res = run_cmd(adb_prefix(serial) + ["shell", cmd], timeout=timeout)
    return res.stdout


def read_device_epoch(serial: str | None) -> float:
    raw = adb_shell(serial, "date +%s.%N").strip()
    try:
        return float(raw)
    except ValueError:
        raw_sec = adb_shell(serial, "date +%s").strip()
        try:
            return float(raw_sec)
        except ValueError:
            return time.time()


def execute_single_round(
    *,
    serial: str,
    phase: str,
    round_index: int,
    rounds_total: int,
    is_emulator: bool,
    uid: int | None,
    network_type: str,
    required_tracks: int,
    manifest_track_ids: list[str] | None,
    duration_sec: int,
    sample_interval_sec: int,
    round_wait_mode: str,
    start_marker: str,
    audio_marker: str,
    allow_app_stop: bool,
) -> dict[str, Any]:
    """Run one non-destructive measurement round for a single launch phase (`cold` or `warm`)."""
    sys.stderr.write(
        f"[p0_measure] Phase={phase} Round {round_index}/{rounds_total} (network={network_type})\n"
    )
    app_stop_executed = False
    cold_state_verified = True
    cold_invalid_reason: str | None = None

    if phase == "cold":
        if allow_app_stop:
            # Explicit opt-in only: stops the process without clearing data or user DB.
            adb_shell(serial, f"am force-stop {PACKAGE_NAME}")
            app_stop_executed = True
            time.sleep(0.5)
        else:
            existing_pid = adb_shell(serial, f"pidof {PACKAGE_NAME}").strip()
            if existing_pid:
                cold_state_verified = False
                cold_invalid_reason = (
                    "App process was already running at start of cold round and --allow-app-stop was not passed."
                )

    # Read-only baseline snapshots (NEVER clear logcat, NEVER reset global batterystats).
    detected_net_start = detect_active_network_type(
        adb_shell(serial, "dumpsys connectivity"),
        adb_shell(serial, "dumpsys wifi"),
    )
    battery_before_raw = adb_shell(serial, "dumpsys battery")
    charging_before = is_battery_charging(battery_before_raw)
    voltage_before = parse_battery_voltage_v(battery_before_raw)
    uid_label = f"u{uid // 100000}a{uid % 100000 - 10000}" if uid is not None and uid % 100000 >= 10000 else None
    mah_before = (
        None if is_emulator or uid_label is None else
        parse_batterystats_uid_mah(adb_shell(serial, f"dumpsys batterystats {PACKAGE_NAME}"), uid_label)
    )
    net_start = (
        parse_netstats_uid_bytes(adb_shell(serial, "dumpsys netstats detail"), uid, network_type)
        if uid is not None
        else None
    )
    start_epoch = read_device_epoch(serial)
    t_start = time.monotonic()

    pid_str = adb_shell(serial, f"pidof {PACKAGE_NAME}").strip().split()
    pid = pid_str[0] if pid_str else None
    start_ticks = parse_proc_stat_ticks(adb_shell(serial, f"cat /proc/{pid}/stat")) if pid else None

    peak_pss = 0.0
    if round_wait_mode == "manual":
        mem = parse_meminfo_total_pss_kib(adb_shell(serial, f"dumpsys meminfo {PACKAGE_NAME}"))
        if mem is not None:
            peak_pss = max(peak_pss, mem / 1024.0)
        sys.stderr.write(
            f"[p0_measure] Play the {required_tracks} authorized tracks now (phase={phase}), then press Enter...\n"
        )
        input()
    else:
        deadline = t_start + duration_sec
        while time.monotonic() < deadline:
            mem = parse_meminfo_total_pss_kib(adb_shell(serial, f"dumpsys meminfo {PACKAGE_NAME}"))
            if mem is not None:
                peak_pss = max(peak_pss, mem / 1024.0)
            time.sleep(min(sample_interval_sec, max(0.2, deadline - time.monotonic())))

    elapsed_sec = max(0.1, time.monotonic() - t_start)
    end_epoch = read_device_epoch(serial)
    if not pid:
        pid_str = adb_shell(serial, f"pidof {PACKAGE_NAME}").strip().split()
        pid = pid_str[0] if pid_str else None
    end_ticks = parse_proc_stat_ticks(adb_shell(serial, f"cat /proc/{pid}/stat")) if pid else None
    mem_end = parse_meminfo_total_pss_kib(adb_shell(serial, f"dumpsys meminfo {PACKAGE_NAME}"))
    if mem_end is not None:
        peak_pss = max(peak_pss, mem_end / 1024.0)

    # Read-only logcat dump filtered strictly to the device epoch window.
    logcat_out = run_cmd(adb_prefix(serial) + ["logcat", "-d", "-v", "epoch"], timeout=60).stdout
    events = parse_playback_events(
        logcat_out,
        start_epoch=start_epoch,
        end_epoch=end_epoch,
        start_marker=start_marker,
        audio_marker=audio_marker,
    )
    playback_check = verify_round_playbacks(
        events,
        required_tracks=required_tracks,
        manifest_track_ids=manifest_track_ids,
    )

    detected_net_end = detect_active_network_type(
        adb_shell(serial, "dumpsys connectivity"),
        adb_shell(serial, "dumpsys wifi"),
    )
    net_mismatch = (
        detected_net_start != network_type or detected_net_end != network_type
    )

    battery_after_raw = adb_shell(serial, "dumpsys battery")
    charging_after = is_battery_charging(battery_after_raw)
    voltage_after = parse_battery_voltage_v(battery_after_raw)
    mah_after = (
        None if is_emulator or uid_label is None else
        parse_batterystats_uid_mah(adb_shell(serial, f"dumpsys batterystats {PACKAGE_NAME}"), uid_label)
    )
    energy_info: dict[str, Any] = (
        {"status": "EMULATOR_UNSUPPORTED", "charging_detected": False, "delta_mah": None, "energy_mwh_per_30min": None}
        if is_emulator
        else compute_energy_delta(
            mah_before=mah_before,
            mah_after=mah_after,
            voltage_before_v=voltage_before,
            voltage_after_v=voltage_after,
            elapsed_minutes=elapsed_sec / 60.0,
            charging_before=charging_before,
            charging_after=charging_after,
        )
    )

    if not cold_state_verified:
        status = "INVALID_APP_NOT_COLD"
        invalid_reason = cold_invalid_reason
    elif net_mismatch:
        status = "INVALID_NETWORK_MISMATCH"
        invalid_reason = (
            f"Expected network '{network_type}', detected start='{detected_net_start}', end='{detected_net_end}'."
        )
    elif not playback_check["valid"]:
        status = "INVALID_INCOMPLETE_PLAYBACKS"
        invalid_reason = playback_check["invalid_reason"]
    else:
        status = "VALID_30_PLAYBACKS"
        invalid_reason = None

    round_record: dict[str, Any] = {
        "round": round_index,
        "phase": phase,
        "status": status,
        "invalid_reason": invalid_reason,
        "start_epoch": round(start_epoch, 3),
        "end_epoch": round(end_epoch, 3),
        "elapsed_sec": round(elapsed_sec, 2),
        "app_stop_executed": app_stop_executed,
        "detected_network_start": detected_net_start,
        "detected_network_end": detected_net_end,
        "playback_verification": playback_check,
        "energy_status": energy_info["status"],
        "charging_detected": energy_info["charging_detected"],
        "first_audio_p50_ms": None,
        "first_audio_p95_ms": None,
        "cpu_ms_per_min": None,
        "pss_max_mib": None,
        "energy_mwh_per_30min": None,
        "mobile_data_bytes_per_track": None,
    }

    # Only compute and expose round metrics when all 30 real playbacks and phase/network checks passed.
    if status == "VALID_30_PLAYBACKS":
        latencies = [float(ev["latency_ms"]) for ev in events]
        round_record["first_audio_p50_ms"] = round(percentile(latencies, 50.0), 2)
        round_record["first_audio_p95_ms"] = round(percentile(latencies, 95.0), 2)
        if start_ticks is not None and end_ticks is not None:
            round_record["cpu_ms_per_min"] = round(
                compute_cpu_ms_per_min(start_ticks, end_ticks, elapsed_sec), 2
            )
        if peak_pss > 0.0:
            round_record["pss_max_mib"] = round(peak_pss, 2)
        if not is_emulator and energy_info["status"] == "MEASURED":
            round_record["energy_mwh_per_30min"] = energy_info["energy_mwh_per_30min"]
        if net_start is not None and uid is not None and network_type == "mobile":
            net_end = parse_netstats_uid_bytes(adb_shell(serial, "dumpsys netstats detail"), uid, "mobile")
            if net_end is not None and net_end["total_bytes"] >= net_start["total_bytes"]:
                delta_bytes = net_end["total_bytes"] - net_start["total_bytes"]
                round_record["mobile_data_bytes_per_track"] = round(
                    delta_bytes / float(playback_check["verified_playbacks"]), 2
                )

    return round_record


def cmd_device(args: argparse.Namespace) -> int:
    devices = detect_adb_devices()
    kvm_available = os.path.exists("/dev/kvm")
    online = [d for d in devices if d["state"] == "device"]
    git_sha = args.git_sha or detect_git_sha()

    if args.check_only or not online:
        status = "ENV_READY_DEVICE_CONNECTED" if online else "BLOCKED_NO_DEVICE"
        report = {
            "schema": "aurelis.si.v21.p0.device_check.v2",
            "checked_at_utc": utc_now_iso(),
            "status": status,
            "provenance": build_provenance(
                git_sha=git_sha,
                device_model=None,
                android_version=None,
                abi=None,
                version_name=None,
                version_code=None,
                network_type=None,
            ),
            "adb_devices": devices,
            "kvm_available": kvm_available,
            "non_destructive_guarantees": [
                "Never executes logcat -c.",
                "Never executes dumpsys batterystats --reset.",
                "Never executes pm clear.",
            ],
            "limitations": [
                *([] if online else ["No physical Android phone or running emulator connected via ADB."]),
                *([] if kvm_available else ["/dev/kvm is not available; hardware-accelerated Android emulator cannot run in this VM."]),
                "No latency, CPU, RAM, energy, or network metrics were fabricated.",
            ],
        }
        write_json(report, args.output)
        return 0

    serial = args.serial or online[0]["serial"]
    qemu = adb_shell(serial, "getprop ro.kernel.qemu").strip()
    is_emulator = qemu == "1"
    model = sanitize_text(adb_shell(serial, "getprop ro.product.model")) or None
    android_ver = sanitize_text(adb_shell(serial, "getprop ro.build.version.release")) or None
    abi = sanitize_text(adb_shell(serial, "getprop ro.product.cpu.abi")) or None
    pkg_dump = adb_shell(serial, f"dumpsys package {PACKAGE_NAME}")
    ver_name_m = re.search(r"versionName=([^\s]+)", pkg_dump)
    ver_code_m = re.search(r"versionCode=(\d+)", pkg_dump)
    uid_match = re.search(r"userId=(\d+)", pkg_dump)
    ver_name = ver_name_m.group(1) if ver_name_m else None
    ver_code = int(ver_code_m.group(1)) if ver_code_m else None
    uid = int(uid_match.group(1)) if uid_match else None

    provenance = build_provenance(
        git_sha=git_sha,
        device_model=model,
        android_version=android_ver,
        abi=abi,
        version_name=ver_name,
        version_code=ver_code,
        network_type=args.network_type,
    )

    if args.collect_sample_only:
        mem_out = adb_shell(serial, f"dumpsys meminfo {PACKAGE_NAME}")
        pss_kib = parse_meminfo_total_pss_kib(mem_out)
        battery_out = adb_shell(serial, "dumpsys battery")
        voltage_v = parse_battery_voltage_v(battery_out)
        net_stats = (
            parse_netstats_uid_bytes(adb_shell(serial, "dumpsys netstats detail"), uid, args.network_type)
            if uid is not None
            else None
        )
        report = {
            "schema": "aurelis.si.v21.p0.device_snapshot.v2",
            "measured_at_utc": utc_now_iso(),
            "provenance": provenance,
            "device": {
                "serial_redacted": True,
                "is_emulator": is_emulator,
                "model": model,
                "android_version": android_ver,
                "abi": abi,
                "package": PACKAGE_NAME,
                "version_name": ver_name,
                "version_code": ver_code,
                "network_type": args.network_type,
            },
            "snapshot": {
                "total_pss_mib": round(pss_kib / 1024.0, 2) if pss_kib is not None else None,
                "battery_voltage_v": None if is_emulator else voltage_v,
                "charging_detected": is_battery_charging(battery_out),
                "energy_status": "EMULATOR_UNSUPPORTED" if is_emulator else "REQUIRES_30MIN_ROUND",
                "network_uid_bytes": net_stats,
            },
            "status": "SINGLE_SNAPSHOT_NOT_SUFFICIENT_FOR_FROZEN_BUDGETS",
        }
        write_json(report, args.output)
        return 0

    manifest_track_ids = load_manifest_track_ids(args.manifest) if args.manifest else None
    rounds_count = max(1, args.rounds)
    phases = ["cold", "warm"] if args.mode == "both" else [args.mode]

    rounds_cold: list[dict[str, Any]] = []
    rounds_warm: list[dict[str, Any]] = []

    for phase in phases:
        for r_idx in range(1, rounds_count + 1):
            rec = execute_single_round(
                serial=serial,
                phase=phase,
                round_index=r_idx,
                rounds_total=rounds_count,
                is_emulator=is_emulator,
                uid=uid,
                network_type=args.network_type,
                required_tracks=args.tracks,
                manifest_track_ids=manifest_track_ids,
                duration_sec=args.duration_sec,
                sample_interval_sec=args.sample_interval_sec,
                round_wait_mode=args.round_wait_mode,
                start_marker=args.start_marker,
                audio_marker=args.audio_marker,
                allow_app_stop=bool(args.allow_app_stop),
            )
            if phase == "cold":
                rounds_cold.append(rec)
            else:
                rounds_warm.append(rec)

    valid_cold = [r for r in rounds_cold if r["status"] == "VALID_30_PLAYBACKS"]
    valid_warm = [r for r in rounds_warm if r["status"] == "VALID_30_PLAYBACKS"]
    all_valid = valid_cold + valid_warm

    cold_p50 = [float(r["first_audio_p50_ms"]) for r in valid_cold if r["first_audio_p50_ms"] is not None]
    cold_p95 = [float(r["first_audio_p95_ms"]) for r in valid_cold if r["first_audio_p95_ms"] is not None]
    warm_p50 = [float(r["first_audio_p50_ms"]) for r in valid_warm if r["first_audio_p50_ms"] is not None]
    warm_p95 = [float(r["first_audio_p95_ms"]) for r in valid_warm if r["first_audio_p95_ms"] is not None]
    cpu_ms_min = [float(r["cpu_ms_per_min"]) for r in all_valid if r["cpu_ms_per_min"] is not None]
    pss_max_mib = [float(r["pss_max_mib"]) for r in all_valid if r["pss_max_mib"] is not None]
    energy_mwh_30m = (
        [] if is_emulator else [float(r["energy_mwh_per_30min"]) for r in all_valid if r["energy_mwh_per_30min"] is not None]
    )
    mobile_bytes_per_track = [
        float(r["mobile_data_bytes_per_track"])
        for r in all_valid
        if r["mobile_data_bytes_per_track"] is not None
    ]

    report = {
        "schema": "aurelis.si.v21.p0.device_rounds.v2",
        "measured_at_utc": utc_now_iso(),
        "provenance": provenance,
        "device": {
            "serial_redacted": True,
            "is_emulator": is_emulator,
            "model": model,
            "android_version": android_ver,
            "abi": abi,
            "package": PACKAGE_NAME,
            "version_name": ver_name,
            "version_code": ver_code,
            "network_type": args.network_type,
        },
        "mode": args.mode,
        "rounds_requested_per_phase": rounds_count,
        "tracks_required_per_round": args.tracks,
        "manifest_used": bool(manifest_track_ids is not None),
        "non_destructive": True,
        "energy_status": (
            "EMULATOR_UNSUPPORTED" if is_emulator else ("MEASURED" if energy_mwh_30m else "UNAVAILABLE")
        ),
        "rounds_cold": rounds_cold,
        "rounds_warm": rounds_warm,
        "metrics": {
            "first_audio_p50_cold_ms": cold_p50,
            "first_audio_p95_cold_ms": cold_p95,
            "first_audio_p50_warm_ms": warm_p50,
            "first_audio_p95_warm_ms": warm_p95,
            "cpu_ms_per_min": cpu_ms_min,
            "energy_mwh_per_30min": energy_mwh_30m,
            "pss_max_mib": pss_max_mib,
            "mobile_data_bytes_per_track": mobile_bytes_per_track,
        },
    }
    write_json(report, args.output)
    return 0


def is_verified_round(round_obj: dict[str, Any]) -> bool:
    if round_obj.get("status") != "VALID_30_PLAYBACKS":
        return False
    pv = round_obj.get("playback_verification") or {}
    return (int(pv.get("verified_playbacks") or 0) >= REQUIRED_TRACKS_PER_ROUND
            and int(pv.get("distinct_track_ids") or 0) >= REQUIRED_TRACKS_PER_ROUND
            and bool(pv.get("valid", False)))


def compute_rule_limit(unit: str, baseline: float, rule_type: str, multiplier: float | None, additive: float | None) -> tuple[float | int, str]:
    if rule_type == "multiplier" and multiplier is not None:
        limit: float | int = math.floor(baseline * multiplier) if unit in ("bytes", "bytes/track") else round(baseline * multiplier, 2)
        return limit, f"<= {multiplier} x B"
    if rule_type == "additive" and additive is not None:
        return round(baseline + additive, 2), f"<= B + {additive} {unit}"
    raise ValueError("Invalid budget rule")


def build_budget_entry(
    unit: str,
    values: list[float],
    rule_type: str,
    multiplier: float | None = None,
    additive: float | None = None,
    min_count: int = MIN_ROUNDS,
    source_note: str | None = None,
    override_status: str | None = None,
) -> dict[str, Any]:
    coeff = f"<= {multiplier} x B" if multiplier is not None else f"<= B + {additive} {unit}"
    if override_status:
        return {
            "status": override_status,
            "unit": unit,
            "rounds_measured": len(values),
            "rounds_required": min_count,
            "baseline_B": None,
            "variability": None,
            "coefficient_proposed": coeff,
            "provisional_reference_limit": None,
            "frozen_limit": None,
            "source_note": source_note,
        }
    if len(values) < min_count:
        return {
            "status": "PENDING",
            "unit": unit,
            "rounds_measured": len(values),
            "rounds_required": min_count,
            "baseline_B": None,
            "variability": None,
            "coefficient_proposed": coeff,
            "provisional_reference_limit": None,
            "frozen_limit": None,
            "source_note": source_note,
        }
    stats = summarize_rounds(values)
    b = float(stats["median_B"])
    provisional_limit, coeff = compute_rule_limit(unit, b, rule_type, multiplier, additive)
    return {
        "status": "MEASURED_NOT_FROZEN",
        "unit": unit,
        "rounds_measured": stats["count"],
        "rounds_required": min_count,
        "baseline_B": b,
        "variability": {"min": stats["min"], "max": stats["max"], "iqr": stats["iqr"]},
        "coefficient_proposed": coeff,
        "provisional_reference_limit": provisional_limit,
        "frozen_limit": None,
        "source_note": source_note,
    }


def check_provenance_consistency(
    apk_data: dict[str, Any] | None,
    device_reports: list[dict[str, Any]],
) -> list[str]:
    mismatches: list[str] = []
    sha_values: set[str] = set()
    ver_names: set[str] = set()
    ver_codes: set[int] = set()

    def record(prov: dict[str, Any], label: str) -> None:
        if prov.get("git_sha"):
            sha_values.add(str(prov["git_sha"]))
        if prov.get("version_name"):
            ver_names.add(str(prov["version_name"]))
        if prov.get("version_code") is not None:
            ver_codes.add(int(prov["version_code"]))
        _ = label

    if apk_data:
        record(apk_data.get("provenance") or {}, "apk")
    for idx, dev in enumerate(device_reports):
        prov = dev.get("provenance") or {}
        record(prov, f"device[{idx}]")
        abi = prov.get("abi") or (dev.get("device") or {}).get("abi")
        if apk_data and abi and abi not in (apk_data.get("apks") or {}):
            mismatches.append(f"device[{idx}] ABI '{abi}' is not present in measured APKs.")

    if len(sha_values) > 1:
        mismatches.append(f"git_sha mismatch across inputs: {sorted(sha_values)}")
    if len(ver_names) > 1:
        mismatches.append(f"version_name mismatch across inputs: {sorted(ver_names)}")
    if len(ver_codes) > 1:
        mismatches.append(f"version_code mismatch across inputs: {sorted(ver_codes)}")
    return mismatches


def cmd_budgets(args: argparse.Namespace) -> int:
    apk_data = json.loads(Path(args.apk).read_text(encoding="utf-8")) if args.apk else None
    device_paths = args.device or []
    device_reports = [json.loads(Path(p).read_text(encoding="utf-8")) for p in device_paths]

    cold_p50: list[float] = []
    cold_p95: list[float] = []
    warm_p50: list[float] = []
    warm_p95: list[float] = []
    cpu_vals: list[float] = []
    pss_vals: list[float] = []
    energy_vals: list[float] = []
    mobile_bytes_vals: list[float] = []
    saw_emulator = False
    device_provenances: list[dict[str, Any]] = []

    for dev in device_reports:
        is_emu = bool((dev.get("device") or {}).get("is_emulator", False))
        if is_emu:
            saw_emulator = True
        net_type = (dev.get("provenance") or {}).get("network_type") or (dev.get("device") or {}).get("network_type")
        device_provenances.append(dev.get("provenance") or {})

        for r in dev.get("rounds_cold") or []:
            if not is_verified_round(r) or r.get("phase") != "cold":
                continue
            if r.get("first_audio_p50_ms") is not None:
                cold_p50.append(float(r["first_audio_p50_ms"]))
            if r.get("first_audio_p95_ms") is not None:
                cold_p95.append(float(r["first_audio_p95_ms"]))
            if r.get("cpu_ms_per_min") is not None:
                cpu_vals.append(float(r["cpu_ms_per_min"]))
            if r.get("pss_max_mib") is not None:
                pss_vals.append(float(r["pss_max_mib"]))
            if not is_emu and r.get("energy_status") == "MEASURED" and not r.get("charging_detected") and r.get("energy_mwh_per_30min") is not None:
                energy_vals.append(float(r["energy_mwh_per_30min"]))
            if net_type == "mobile" and r.get("mobile_data_bytes_per_track") is not None:
                mobile_bytes_vals.append(float(r["mobile_data_bytes_per_track"]))

        for r in dev.get("rounds_warm") or []:
            if not is_verified_round(r) or r.get("phase") != "warm":
                continue
            if r.get("first_audio_p50_ms") is not None:
                warm_p50.append(float(r["first_audio_p50_ms"]))
            if r.get("first_audio_p95_ms") is not None:
                warm_p95.append(float(r["first_audio_p95_ms"]))
            if r.get("cpu_ms_per_min") is not None:
                cpu_vals.append(float(r["cpu_ms_per_min"]))
            if r.get("pss_max_mib") is not None:
                pss_vals.append(float(r["pss_max_mib"]))
            if not is_emu and r.get("energy_status") == "MEASURED" and not r.get("charging_detected") and r.get("energy_mwh_per_30min") is not None:
                energy_vals.append(float(r["energy_mwh_per_30min"]))
            if net_type == "mobile" and r.get("mobile_data_bytes_per_track") is not None:
                mobile_bytes_vals.append(float(r["mobile_data_bytes_per_track"]))

    provenance_mismatches = check_provenance_consistency(apk_data, device_reports)

    budgets: dict[str, Any] = {
        "first_audio_p50_cold": build_budget_entry("ms", cold_p50, "multiplier", multiplier=1.05),
        "first_audio_p95_cold": build_budget_entry("ms", cold_p95, "multiplier", multiplier=1.05),
        "first_audio_p50_warm": build_budget_entry("ms", warm_p50, "multiplier", multiplier=1.05),
        "first_audio_p95_warm": build_budget_entry("ms", warm_p95, "multiplier", multiplier=1.05),
        "cpu": build_budget_entry("ms/min", cpu_vals, "multiplier", multiplier=1.05),
        "energy": build_budget_entry(
            "mWh/30min",
            energy_vals,
            "multiplier",
            multiplier=1.05,
            override_status="EMULATOR_UNSUPPORTED" if (saw_emulator and len(energy_vals) < MIN_ROUNDS) else None,
            source_note="Energy requires a physical Android phone unplugged from charging." if saw_emulator else None,
        ),
        "pss_max": build_budget_entry("MiB", pss_vals, "additive", additive=10.0),
        "mobile_data_per_track": build_budget_entry("bytes/track", mobile_bytes_vals, "multiplier", multiplier=1.02),
        "p2_observer_requests": {
            "status": "INVARIANT_PENDING_DEVICE_RECONFIRMATION",
            "unit": "requests",
            "contract_invariant": 0,
            "baseline_B": None,
            "provisional_reference_limit": 0,
            "frozen_limit": None,
            "device_reconfirmation": "PENDING",
        },
        "p2_observer_bytes": {
            "status": "INVARIANT_PENDING_DEVICE_RECONFIRMATION",
            "unit": "bytes",
            "contract_invariant": 0,
            "baseline_B": None,
            "provisional_reference_limit": 0,
            "frozen_limit": None,
            "device_reconfirmation": "PENDING",
        },
    }

    accepted_apk_types = {
        "local_apk_file",
        "unpacked_apk_from_local_zip",
        "unpacked_apk_from_gh_artifact",
        "unpacked_apk_from_gh_artifact_zip",
        "verified_signed_apk_from_gh_artifact",
    }
    for abi in ("arm64-v8a", "armeabi-v7a"):
        apk_entry = (apk_data or {}).get("apks", {}).get(abi)
        if apk_entry and apk_entry.get("source_type") in accepted_apk_types and apk_entry.get("apksigner_verified") is True:
            size_vals = [float(apk_entry["size_bytes"])]
            note = f"{apk_entry.get('source_type')}: {apk_entry.get('name')} (sha256={apk_entry.get('sha256')})"
            budgets[f"apk_{abi}"] = build_budget_entry(
                "bytes",
                size_vals,
                "multiplier",
                multiplier=1.03,
                min_count=1,
                source_note=note,
            )
        elif apk_entry:
            budgets[f"apk_{abi}"] = build_budget_entry(
                "bytes",
                [],
                "multiplier",
                multiplier=1.03,
                min_count=1,
                override_status="INVALID_ZIP_CONTAINER_ONLY",
                source_note="Reject an outer ZIP or an APK without successful signature verification.",
            )
        else:
            budgets[f"apk_{abi}"] = build_budget_entry("bytes", [], "multiplier", multiplier=1.03, min_count=1)

    pending_keys = [
        k for k, v in budgets.items()
        if v.get("status") in ("PENDING", "EMULATOR_UNSUPPORTED", "INVALID_ZIP_CONTAINER_ONLY")
    ]
    # The exporter only computes provisional references. A signed-off, device-and-network
    # specific benchmark and independent P2 observation are still required; a pooled
    # report must never masquerade as evidence of either. This delivery has no such data.
    can_freeze = False

    if can_freeze:
        for k, entry in budgets.items():
            if k in ("p2_observer_requests", "p2_observer_bytes"):
                entry["status"] = "INVARIANT_FIXED"
                entry["baseline_B"] = 0
                entry["frozen_limit"] = 0
                entry["device_reconfirmation"] = "CONFIRMED_BY_COMPLETE_P0_RUN"
            else:
                entry["status"] = "FROZEN_FROM_COMPLETE_REAL_DATA"
                entry["frozen_limit"] = entry["provisional_reference_limit"]
        overall = "ALL_BUDGETS_FROZEN_READY_FOR_REVIEW"
    elif provenance_mismatches:
        overall = "INVALID_PROVENANCE_MISMATCH"
    else:
        overall = "INCOMPLETE_NOT_FROZEN"

    report = {
        "schema": "aurelis.si.v21.p0.budgets.v2",
        "computed_at_utc": utc_now_iso(),
        "budgets_frozen": can_freeze,
        "overall_conformity": overall,
        "provenance": {
            "apk": (apk_data or {}).get("provenance"),
            "devices": device_provenances,
            "mismatches": provenance_mismatches,
        },
        "pending_metrics": pending_keys,
        "budgets": budgets,
    }
    write_json(report, args.output)
    return 0


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Local, non-destructive P0 benchmark and budget calculator (no telemetry)."
    )
    sub = parser.add_subparsers(dest="command", required=True)

    apk = sub.add_parser(
        "apk",
        help="Measure real unpacked APK sizes from local APKs/ZIPs or downloaded GitHub Actions artifacts.",
    )
    apk.add_argument("--arm64-apk", help="Path to local signed arm64-v8a APK (or ZIP containing one).")
    apk.add_argument("--arm32-apk", help="Path to local signed armeabi-v7a APK (or ZIP containing one).")
    apk.add_argument("--gh-run-id", help="GitHub Actions workflow run ID to download & unpack Release APKs.")
    apk.add_argument("--repo", default="ed0668822/Aurelis-Music", help="owner/repo for --gh-run-id.")
    apk.add_argument("--git-sha", help="Explicit git SHA provenance override (auto-detected if omitted).")
    apk.add_argument("--output", help="Optional output JSON path.")
    apk.set_defaults(func=cmd_apk)

    dev = sub.add_parser(
        "device",
        help="Inspect ADB/KVM environment or collect non-destructive metrics from phone/emulator.",
    )
    dev.add_argument("--check-only", action="store_true", help="Only report environment capabilities and exit.")
    dev.add_argument("--collect-sample-only", action="store_true", help="Collect one read-only snapshot from connected device.")
    dev.add_argument("--serial", help="Specific ADB device serial.")
    dev.add_argument("--git-sha", help="Explicit git SHA provenance override (auto-detected if omitted).")
    dev.add_argument("--mode", choices=["cold", "warm", "both"], default="warm", help="Cold, warm, or separated both phases.")
    dev.add_argument("--network-type", choices=["wifi", "mobile"], default="wifi", help="Expected active network transport.")
    dev.add_argument("--rounds", type=int, default=MIN_ROUNDS, help="Comparable rounds per phase (default 3).")
    dev.add_argument("--tracks", type=int, default=REQUIRED_TRACKS_PER_ROUND, help="Verified playbacks required per round (default 30).")
    dev.add_argument("--manifest", help="Optional JSON manifest listing the 30 authorized track IDs.")
    dev.add_argument("--round-wait-mode", choices=["duration", "manual"], default="duration", help="Wait for duration-sec or manual Enter per round.")
    dev.add_argument("--duration-sec", type=int, default=1800, help="Sampling duration per round in seconds (duration mode).")
    dev.add_argument("--sample-interval-sec", type=int, default=10, help="meminfo sampling interval in seconds.")
    dev.add_argument("--start-marker", default="AurelisStartPlayback", help="Logcat start-of-playback marker.")
    dev.add_argument("--audio-marker", default="onAudioPositionAdvancing", help="Logcat first-audio marker.")
    dev.add_argument(
        "--allow-app-stop",
        action="store_true",
        help="Explicit opt-in to run `am force-stop` before cold rounds only (never clears app data).",
    )
    dev.add_argument("--output", help="Optional output JSON path.")
    dev.set_defaults(func=cmd_device)

    bud = sub.add_parser("budgets", help="Compute median B and refuse to freeze budgets with incomplete data.")
    bud.add_argument("--apk", help="Path to JSON output from `p0_measure.py apk`.")
    bud.add_argument("--device", action="append", help="Path to JSON output from `p0_measure.py device` (repeatable).")
    bud.add_argument("--output", help="Optional output JSON path.")
    bud.set_defaults(func=cmd_budgets)

    return parser


def main() -> int:
    parser = build_parser()
    args = parser.parse_args()
    return args.func(args)


if __name__ == "__main__":
    raise SystemExit(main())
