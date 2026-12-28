#!/usr/bin/env python3
# SPDX-FileCopyrightText: © 2026 Aurelis
# SPDX-License-Identifier: LGPL-3.0-or-later
"""Automated, local-only P0 measurement harness for Stream Intelligence V2.1.

Supports:
  - `apk`: Real APK size measurements from local APK files or GitHub Actions
    Release artifacts (explicitly tagged by source type).
  - `device`: Reproducible ADB collector for physical Android phones and
    emulators (first-audio latency p50/p95 cold/warm, CPU ms/min, max PSS MiB,
    energy mWh/30min on physical hardware only, network bytes/track).
  - `budgets`: Computes median B, variability (min..max, IQR), and frozen
    numeric limits strictly from real measured inputs. Missing metrics stay
    PENDING and never produce a passing conformity verdict.

Zero telemetry: no remote endpoints, no uploads, no cookies/tokens/URLs saved.
"""

from __future__ import annotations

import argparse
import json
import math
import os
import re
import statistics
import subprocess
import sys
import time
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

PACKAGE_NAME = "com.music.aurelis"
MIN_ROUNDS = 3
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
UID_BATTERY_RE = re.compile(r"Uid\s+u\d+a\d+:\s*([0-9]+(?:\.[0-9]+)?)\s*(?:\(|mAh)?", re.IGNORECASE)
LOGCAT_EPOCH_RE = re.compile(r"^\s*(\d+\.\d+)\s+")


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


def parse_batterystats_uid_mah(dumpsys_batterystats: str, uid_label: str | None = None) -> float | None:
    """Extract estimated UID consumption in mAh from `dumpsys batterystats`."""
    if uid_label:
        pattern = re.compile(rf"Uid\s+{re.escape(uid_label)}:\s*([0-9]+(?:\.[0-9]+)?)", re.IGNORECASE)
        match = pattern.search(dumpsys_batterystats)
        if match:
            return float(match.group(1))
    match = UID_BATTERY_RE.search(dumpsys_batterystats)
    return float(match.group(1)) if match else None


def compute_energy_mwh_per_30min(mah: float, voltage_v: float, elapsed_minutes: float) -> float:
    """Normalize measured mAh * V consumption to mWh per 30 minutes."""
    if elapsed_minutes <= 0 or voltage_v <= 0:
        raise ValueError("elapsed_minutes and voltage_v must be positive")
    return (max(0.0, mah) * voltage_v) * (30.0 / elapsed_minutes)


def parse_netstats_uid_bytes(dumpsys_netstats: str, uid: int, network_type: str | None = None) -> dict[str, int]:
    """Sum rxBytes and txBytes for a given UID from `dumpsys netstats detail`."""
    rx_total = 0
    tx_total = 0
    in_matching_block = False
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
                if rb:
                    rx_total += int(rb.group(1))
                if tb:
                    tx_total += int(tb.group(1))
            elif line.strip() and not line.startswith(" "):
                in_matching_block = False
    return {"rx_bytes": rx_total, "tx_bytes": tx_total, "total_bytes": rx_total + tx_total}


def parse_first_audio_latencies_ms(
    logcat_output: str,
    start_marker: str = "AurelisStartPlayback",
    audio_marker: str = "onAudioPositionAdvancing",
) -> list[float]:
    """Pair start and first-audio logcat epoch lines into latency deltas (ms)."""
    latencies: list[float] = []
    pending_start: float | None = None
    for line in logcat_output.splitlines():
        match = LOGCAT_EPOCH_RE.match(line)
        if not match:
            continue
        ts = float(match.group(1))
        if start_marker in line:
            pending_start = ts
        elif audio_marker in line and pending_start is not None:
            delta_ms = (ts - pending_start) * 1000.0
            if 0.0 <= delta_ms <= 60_000.0:
                latencies.append(round(delta_ms, 2))
            pending_start = None
    return latencies


def run_cmd(cmd: list[str], timeout: int = 30) -> subprocess.CompletedProcess[str]:
    return subprocess.run(cmd, capture_output=True, text=True, timeout=timeout, check=False)


def utc_now_iso() -> str:
    return datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def write_json(data: dict[str, Any], output_path: str | None) -> None:
    payload = json.dumps(data, indent=2, ensure_ascii=False) + "\n"
    if output_path:
        path = Path(output_path)
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(payload, encoding="utf-8")
    else:
        sys.stdout.write(payload)


def cmd_apk(args: argparse.Namespace) -> int:
    entries: dict[str, Any] = {}
    if args.arm64_apk or args.arm32_apk:
        for abi, apk_path in [("arm64-v8a", args.arm64_apk), ("armeabi-v7a", args.arm32_apk)]:
            if not apk_path:
                continue
            p = Path(apk_path)
            if not p.is_file():
                raise FileNotFoundError(f"APK file not found for {abi}: {p}")
            size = p.stat().st_size
            entries[abi] = {
                "source_type": "local_apk_file",
                "name": p.name,
                "size_bytes": size,
                "size_mib": round(size / MIB, 4),
                "max_allowed_bytes_1_03x": math.floor(size * 1.03),
            }
        source_meta: dict[str, Any] = {"mode": "local_apk_file"}
    elif args.gh_run_id:
        res = run_cmd(["gh", "api", f"repos/{args.repo}/actions/runs/{args.gh_run_id}/artifacts"])
        if res.returncode != 0:
            raise RuntimeError(f"gh api artifacts failed: {sanitize_text(res.stderr)}")
        artifacts = json.loads(res.stdout).get("artifacts", [])
        run_res = run_cmd(
            ["gh", "api", f"repos/{args.repo}/actions/runs/{args.gh_run_id}", "--jq", "{head_sha, conclusion, html_url}"]
        )
        run_meta = json.loads(run_res.stdout) if run_res.returncode == 0 else {}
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
            size = int(art["size_in_bytes"])
            entries[abi] = {
                "source_type": "github_actions_artifact_zip",
                "name": name,
                "size_bytes": size,
                "size_mib": round(size / MIB, 4),
                "max_allowed_bytes_1_03x": math.floor(size * 1.03),
            }
        source_meta = {
            "mode": "github_actions_artifact_zip",
            "repo": args.repo,
            "run_id": int(args.gh_run_id),
            "head_sha": run_meta.get("head_sha"),
            "conclusion": run_meta.get("conclusion"),
            "run_url": run_meta.get("html_url"),
            "note": "size_in_bytes reflects the GitHub Actions ZIP artifact container holding the signed APK.",
        }
    else:
        raise ValueError("Provide either --arm64-apk/--arm32-apk or --gh-run-id.")

    report = {
        "schema": "aurelis.si.v21.p0.apk_baseline.v1",
        "measured_at_utc": utc_now_iso(),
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


def cmd_device(args: argparse.Namespace) -> int:
    devices = detect_adb_devices()
    kvm_available = os.path.exists("/dev/kvm")
    online = [d for d in devices if d["state"] == "device"]

    if args.check_only or not online:
        status = "ENV_READY_DEVICE_CONNECTED" if online else "BLOCKED_NO_DEVICE"
        report = {
            "schema": "aurelis.si.v21.p0.device_check.v1",
            "checked_at_utc": utc_now_iso(),
            "status": status,
            "adb_devices": devices,
            "kvm_available": kvm_available,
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
    model = sanitize_text(adb_shell(serial, "getprop ro.product.model"))
    android_ver = sanitize_text(adb_shell(serial, "getprop ro.build.version.release"))
    abi = sanitize_text(adb_shell(serial, "getprop ro.product.cpu.abi"))
    pkg_dump = adb_shell(serial, f"dumpsys package {PACKAGE_NAME}")
    ver_name = re.search(r"versionName=([^\s]+)", pkg_dump)
    ver_code = re.search(r"versionCode=(\d+)", pkg_dump)
    uid_match = re.search(r"userId=(\d+)", pkg_dump)
    uid = int(uid_match.group(1)) if uid_match else None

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
            "schema": "aurelis.si.v21.p0.device_snapshot.v1",
            "measured_at_utc": utc_now_iso(),
            "device": {
                "serial_redacted": True,
                "is_emulator": is_emulator,
                "model": model,
                "android_version": android_ver,
                "abi": abi,
                "package": PACKAGE_NAME,
                "version_name": ver_name.group(1) if ver_name else None,
                "version_code": int(ver_code.group(1)) if ver_code else None,
            },
            "snapshot": {
                "total_pss_mib": round(pss_kib / 1024.0, 2) if pss_kib is not None else None,
                "battery_voltage_v": None if is_emulator else voltage_v,
                "energy_status": "emulator_unsupported" if is_emulator else "requires_30min_round",
                "network_uid_bytes": net_stats,
            },
            "status": "SINGLE_SNAPSHOT_NOT_SUFFICIENT_FOR_FROZEN_BUDGETS",
        }
        write_json(report, args.output)
        return 0

    # Full reproducible round loop across MIN_ROUNDS (or --rounds).
    rounds = max(1, args.rounds)
    cold_p50: list[float] = []
    cold_p95: list[float] = []
    warm_p50: list[float] = []
    warm_p95: list[float] = []
    cpu_ms_min: list[float] = []
    pss_max_mib: list[float] = []
    energy_mwh_30m: list[float] = []
    mobile_bytes_per_track: list[float] = []

    for r_idx in range(1, rounds + 1):
        sys.stderr.write(f"[p0_measure] Round {r_idx}/{rounds} (cold/warm mode={args.mode})\n")
        if args.mode in ("cold", "both"):
            adb_shell(serial, f"am force-stop {PACKAGE_NAME}")
        run_cmd(adb_prefix(serial) + ["logcat", "-c"])
        if not is_emulator:
            adb_shell(serial, "dumpsys batterystats --reset")

        net_start = (
            parse_netstats_uid_bytes(adb_shell(serial, "dumpsys netstats detail"), uid, args.network_type)
            if uid is not None
            else None
        )
        t_start = time.monotonic()
        pid_str = adb_shell(serial, f"pidof {PACKAGE_NAME}").strip().split()
        pid = pid_str[0] if pid_str else None
        start_ticks = parse_proc_stat_ticks(adb_shell(serial, f"cat /proc/{pid}/stat")) if pid else None

        peak_pss = 0.0
        deadline = t_start + args.duration_sec
        while time.monotonic() < deadline:
            mem = parse_meminfo_total_pss_kib(adb_shell(serial, f"dumpsys meminfo {PACKAGE_NAME}"))
            if mem is not None:
                peak_pss = max(peak_pss, mem / 1024.0)
            time.sleep(min(args.sample_interval_sec, max(0.2, deadline - time.monotonic())))

        elapsed_sec = max(0.1, time.monotonic() - t_start)
        if not pid:
            pid_str = adb_shell(serial, f"pidof {PACKAGE_NAME}").strip().split()
            pid = pid_str[0] if pid_str else None
        end_ticks = parse_proc_stat_ticks(adb_shell(serial, f"cat /proc/{pid}/stat")) if pid else None
        logcat_out = run_cmd(adb_prefix(serial) + ["logcat", "-d", "-v", "epoch"], timeout=60).stdout
        latencies = parse_first_audio_latencies_ms(logcat_out, args.start_marker, args.audio_marker)

        if latencies:
            if args.mode == "cold":
                cold_p50.append(percentile(latencies, 50.0))
                cold_p95.append(percentile(latencies, 95.0))
            else:
                warm_p50.append(percentile(latencies, 50.0))
                warm_p95.append(percentile(latencies, 95.0))
        if start_ticks is not None and end_ticks is not None:
            cpu_ms_min.append(round(compute_cpu_ms_per_min(start_ticks, end_ticks, elapsed_sec), 2))
        if peak_pss > 0.0:
            pss_max_mib.append(round(peak_pss, 2))
        if not is_emulator:
            bstats = adb_shell(serial, f"dumpsys batterystats {PACKAGE_NAME}")
            voltage = parse_battery_voltage_v(adb_shell(serial, "dumpsys battery"))
            mah = parse_batterystats_uid_mah(bstats)
            if voltage is not None and mah is not None:
                energy_mwh_30m.append(round(compute_energy_mwh_per_30min(mah, voltage, elapsed_sec / 60.0), 2))
        if net_start is not None and uid is not None and args.network_type == "mobile" and args.tracks > 0:
            net_end = parse_netstats_uid_bytes(adb_shell(serial, "dumpsys netstats detail"), uid, "mobile")
            delta_bytes = max(0, net_end["total_bytes"] - net_start["total_bytes"])
            mobile_bytes_per_track.append(round(delta_bytes / float(args.tracks), 2))

    report = {
        "schema": "aurelis.si.v21.p0.device_rounds.v1",
        "measured_at_utc": utc_now_iso(),
        "device": {
            "is_emulator": is_emulator,
            "model": model,
            "android_version": android_ver,
            "abi": abi,
            "version_name": ver_name.group(1) if ver_name else None,
            "version_code": int(ver_code.group(1)) if ver_code else None,
            "network_type": args.network_type,
        },
        "rounds_requested": rounds,
        "tracks_per_round": args.tracks,
        "energy_status": "emulator_unsupported" if is_emulator else ("measured" if energy_mwh_30m else "unavailable"),
        "metrics": {
            "first_audio_p50_cold_ms": cold_p50,
            "first_audio_p95_cold_ms": cold_p95,
            "first_audio_p50_warm_ms": warm_p50,
            "first_audio_p95_warm_ms": warm_p95,
            "cpu_ms_per_min": cpu_ms_min,
            "energy_mwh_per_30min": [] if is_emulator else energy_mwh_30m,
            "pss_max_mib": pss_max_mib,
            "mobile_data_bytes_per_track": mobile_bytes_per_track,
        },
    }
    write_json(report, args.output)
    return 0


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
    if override_status:
        return {
            "status": override_status,
            "unit": unit,
            "baseline_B": None,
            "variability": None,
            "coefficient_proposed": f"<= {multiplier} x B" if multiplier else f"<= B + {additive}",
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
            "coefficient_proposed": f"<= {multiplier} x B" if multiplier else f"<= B + {additive}",
            "frozen_limit": None,
            "source_note": source_note,
        }
    stats = summarize_rounds(values)
    b = stats["median_B"]
    if rule_type == "multiplier" and multiplier is not None:
        limit = math.floor(b * multiplier) if unit == "bytes" else round(b * multiplier, 2)
        coeff = f"<= {multiplier} x B"
    elif rule_type == "additive" and additive is not None:
        limit = round(b + additive, 2)
        coeff = f"<= B + {additive} {unit}"
    else:
        raise ValueError("Invalid budget rule")
    return {
        "status": "COMPUTED_FROM_REAL_DATA",
        "unit": unit,
        "rounds_measured": stats["count"],
        "baseline_B": b,
        "variability": {"min": stats["min"], "max": stats["max"], "iqr": stats["iqr"]},
        "coefficient_proposed": coeff,
        "frozen_limit": limit,
        "source_note": source_note,
    }


def cmd_budgets(args: argparse.Namespace) -> int:
    apk_data = json.loads(Path(args.apk).read_text(encoding="utf-8")) if args.apk else None
    device_data = json.loads(Path(args.device).read_text(encoding="utf-8")) if args.device else None
    dev_metrics = device_data.get("metrics", {}) if device_data else {}
    is_emulator = bool(device_data.get("device", {}).get("is_emulator", False)) if device_data else False

    budgets: dict[str, Any] = {
        "first_audio_p50_cold": build_budget_entry("ms", dev_metrics.get("first_audio_p50_cold_ms", []), "multiplier", multiplier=1.05),
        "first_audio_p95_cold": build_budget_entry("ms", dev_metrics.get("first_audio_p95_cold_ms", []), "multiplier", multiplier=1.05),
        "first_audio_p50_warm": build_budget_entry("ms", dev_metrics.get("first_audio_p50_warm_ms", []), "multiplier", multiplier=1.05),
        "first_audio_p95_warm": build_budget_entry("ms", dev_metrics.get("first_audio_p95_warm_ms", []), "multiplier", multiplier=1.05),
        "cpu": build_budget_entry("ms/min", dev_metrics.get("cpu_ms_per_min", []), "multiplier", multiplier=1.05),
        "energy": build_budget_entry(
            "mWh/30min",
            dev_metrics.get("energy_mwh_per_30min", []),
            "multiplier",
            multiplier=1.05,
            override_status="EMULATOR_UNSUPPORTED" if is_emulator else None,
            source_note="Energy requires a physical Android phone." if is_emulator else None,
        ),
        "pss_max": build_budget_entry("MiB", dev_metrics.get("pss_max_mib", []), "additive", additive=10.0),
        "mobile_data_per_track": build_budget_entry("bytes/track", dev_metrics.get("mobile_data_bytes_per_track", []), "multiplier", multiplier=1.02),
        "p2_observer_requests": {
            "status": "INVARIANT_FIXED",
            "unit": "requests",
            "baseline_B": 0,
            "frozen_limit": 0,
            "device_reconfirmation": "PENDING",
        },
        "p2_observer_bytes": {
            "status": "INVARIANT_FIXED",
            "unit": "bytes",
            "baseline_B": 0,
            "frozen_limit": 0,
            "device_reconfirmation": "PENDING",
        },
    }

    for abi in ("arm64-v8a", "armeabi-v7a"):
        apk_entry = apk_data.get("apks", {}).get(abi) if apk_data else None
        if apk_entry:
            size_vals = [float(apk_entry["size_bytes"])]
            note = f"{apk_entry.get('source_type')}: {apk_entry.get('name')}"
            budgets[f"apk_{abi}"] = build_budget_entry(
                "bytes",
                size_vals,
                "multiplier",
                multiplier=1.03,
                min_count=1,
                source_note=note,
            )
        else:
            budgets[f"apk_{abi}"] = build_budget_entry("bytes", [], "multiplier", multiplier=1.03, min_count=1)

    pending_keys = [
        k for k, v in budgets.items() if v.get("status") in ("PENDING", "EMULATOR_UNSUPPORTED")
    ]
    overall = (
        "ALL_BUDGETS_COMPUTED_READY_FOR_REVIEW"
        if not pending_keys
        else "INCOMPLETE_PENDING_DEVICE_MEASUREMENTS"
    )

    report = {
        "schema": "aurelis.si.v21.p0.budgets.v1",
        "computed_at_utc": utc_now_iso(),
        "overall_conformity": overall,
        "pending_metrics": pending_keys,
        "budgets": budgets,
    }
    write_json(report, args.output)
    return 0


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description="Local P0 benchmark and budget calculator (no telemetry).")
    sub = parser.add_subparsers(dest="command", required=True)

    apk = sub.add_parser("apk", help="Measure real APK sizes from local files or GitHub Actions artifacts.")
    apk.add_argument("--arm64-apk", help="Path to local signed arm64-v8a APK.")
    apk.add_argument("--arm32-apk", help="Path to local signed armeabi-v7a APK.")
    apk.add_argument("--gh-run-id", help="GitHub Actions workflow run ID to inspect Release artifact sizes.")
    apk.add_argument("--repo", default="ed0668822/Aurelis-Music", help="owner/repo for --gh-run-id.")
    apk.add_argument("--output", help="Optional output JSON path.")
    apk.set_defaults(func=cmd_apk)

    dev = sub.add_parser("device", help="Inspect ADB/KVM environment or collect metrics from phone/emulator.")
    dev.add_argument("--check-only", action="store_true", help="Only report environment capabilities and exit.")
    dev.add_argument("--collect-sample-only", action="store_true", help="Collect one read-only snapshot from connected device.")
    dev.add_argument("--serial", help="Specific ADB device serial.")
    dev.add_argument("--mode", choices=["cold", "warm", "both"], default="warm", help="Cold or warm launch mode.")
    dev.add_argument("--network-type", choices=["wifi", "mobile"], default="wifi", help="Network interface filter.")
    dev.add_argument("--rounds", type=int, default=MIN_ROUNDS, help="Number of comparable rounds (default 3).")
    dev.add_argument("--tracks", type=int, default=30, help="Number of tracks per round (default 30).")
    dev.add_argument("--duration-sec", type=int, default=180, help="Sampling duration per round in seconds.")
    dev.add_argument("--sample-interval-sec", type=int, default=10, help="meminfo sampling interval in seconds.")
    dev.add_argument("--start-marker", default="AurelisStartPlayback", help="Logcat start-of-playback marker.")
    dev.add_argument("--audio-marker", default="onAudioPositionAdvancing", help="Logcat first-audio marker.")
    dev.add_argument("--output", help="Optional output JSON path.")
    dev.set_defaults(func=cmd_device)

    bud = sub.add_parser("budgets", help="Compute median B and frozen limits strictly from real inputs.")
    bud.add_argument("--apk", help="Path to JSON output from `p0_measure.py apk`.")
    bud.add_argument("--device", help="Path to JSON output from `p0_measure.py device`.")
    bud.add_argument("--output", help="Optional output JSON path.")
    bud.set_defaults(func=cmd_budgets)

    return parser


def main() -> int:
    parser = build_parser()
    args = parser.parse_args()
    return args.func(args)


if __name__ == "__main__":
    raise SystemExit(main())
