# SPDX-FileCopyrightText: © 2026 Aurelis
# SPDX-License-Identifier: LGPL-3.0-or-later
"""Unit tests for non-destructive P0 measurement harness, APK inspection, and budget invariants."""

from __future__ import annotations

import json
import subprocess
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent))
import p0_measure  # noqa: E402


def _make_fake_apk(path: Path, payload_bytes: bytes) -> None:
    with zipfile.ZipFile(path, "w", compression=zipfile.ZIP_STORED) as zf:
        zf.writestr("AndroidManifest.xml", b"<manifest/>")
        zf.writestr("classes.dex", payload_bytes)


def _make_logcat_for_tracks(track_ids: list[str], base_epoch: float = 1735390000.0, latency_sec: float = 0.5) -> str:
    lines: list[str] = []
    for idx, tid in enumerate(track_ids):
        t0 = base_epoch + idx * 5.0
        t1 = t0 + latency_sec
        lines.append(f"{t0:.3f} 1234 1234 I Aurelis: AurelisStartPlayback trackId={tid}")
        lines.append(f"{t1:.3f} 1234 1234 I Aurelis: onAudioPositionAdvancing")
    return "\n".join(lines) + "\n"


def _make_valid_round(phase: str, idx: int, *, p50: float, p95: float, cpu: float, pss: float, energy: float, mobile_bpt: float | None = None) -> dict:
    return {
        "round": idx,
        "phase": phase,
        "status": "VALID_30_PLAYBACKS",
        "invalid_reason": None,
        "playback_verification": {
            "valid": True,
            "status": "VALID_30_PLAYBACKS",
            "verified_playbacks": 30,
            "distinct_track_ids": 30,
            "required_tracks": 30,
            "missing_manifest_tracks": [],
            "invalid_reason": None,
        },
        "energy_status": "MEASURED",
        "charging_detected": False,
        "first_audio_p50_ms": p50,
        "first_audio_p95_ms": p95,
        "cpu_ms_per_min": cpu,
        "pss_max_mib": pss,
        "energy_mwh_per_30min": energy,
        "mobile_data_bytes_per_track": mobile_bpt,
    }


class P0MeasureTest(unittest.TestCase):
    def test_sanitize_text_redacts_urls_cookies_and_tokens(self) -> None:
        raw = (
            "Cookie: SAPISID=topsecret Authorization: Bearer abc.def.ghi "
            "url=https://rr1.example.invalid/videoplayback?sig=999&expire=1234"
        )
        cleaned = p0_measure.sanitize_text(raw)
        self.assertNotIn("topsecret", cleaned)
        self.assertNotIn("abc.def.ghi", cleaned)
        self.assertNotIn("rr1.example.invalid", cleaned)
        self.assertNotIn("sig=999", cleaned)
        self.assertIn("[REDACTED]", cleaned)

    def test_percentiles_and_round_summary(self) -> None:
        vals = [100.0, 200.0, 300.0, 400.0, 500.0]
        self.assertAlmostEqual(p0_measure.percentile(vals, 50.0), 300.0)
        self.assertAlmostEqual(p0_measure.percentile(vals, 95.0), 480.0)
        summary = p0_measure.summarize_rounds([10.0, 12.0, 14.0])
        self.assertEqual(summary["count"], 3)
        self.assertAlmostEqual(summary["median_B"], 12.0)
        self.assertAlmostEqual(summary["min"], 10.0)
        self.assertAlmostEqual(summary["max"], 14.0)
        self.assertAlmostEqual(summary["iqr"], 2.0)

    def test_parsers_meminfo_proc_stat_battery_netstats_and_logcat(self) -> None:
        meminfo = "  App Summary\n        TOTAL PSS:   184320            TOTAL RSS:   250000\n"
        self.assertEqual(p0_measure.parse_meminfo_total_pss_kib(meminfo), 184320)

        stat = "1234 (com.music.aurel) S 1 1 1 0 -1 4194304 100 0 0 0 250 150 0 0 20 0 10 0 1000"
        self.assertEqual(p0_measure.parse_proc_stat_ticks(stat), 400)
        self.assertAlmostEqual(p0_measure.compute_cpu_ms_per_min(400, 1000, 60.0, clk_tck=100), 6000.0)

        battery = "Current Battery Service state:\n  AC powered: false\n  USB powered: false\n  status: 3\n  voltage: 4100\n"
        self.assertAlmostEqual(p0_measure.parse_battery_voltage_v(battery), 4.1)
        self.assertFalse(p0_measure.is_battery_charging(battery))
        self.assertTrue(p0_measure.is_battery_charging("  USB powered: true\n  status: 2\n"))

        bstats = "  Estimated power use (mAh):\n    Uid u0a241: 12.5 ( cpu=10 wifi=2.5 )\n"
        self.assertAlmostEqual(p0_measure.parse_batterystats_uid_mah(bstats), 12.5)
        self.assertAlmostEqual(p0_measure.compute_energy_mwh_per_30min(12.5, 4.0, 15.0), 100.0)

        delta_ok = p0_measure.compute_energy_delta(10.0, 16.0, 4.0, 4.0, 30.0, False, False)
        self.assertEqual(delta_ok["status"], "MEASURED")
        self.assertAlmostEqual(delta_ok["delta_mah"], 6.0)
        self.assertAlmostEqual(delta_ok["energy_mwh_per_30min"], 24.0)

        delta_charging = p0_measure.compute_energy_delta(10.0, 16.0, 4.0, 4.0, 30.0, False, True)
        self.assertEqual(delta_charging["status"], "INVALID_CHARGING")
        self.assertIsNone(delta_charging["energy_mwh_per_30min"])

        netstats = (
            "  ident=[{type=MOBILE, subType=COMBINED, metered=true}] uid=10241 set=FOREGROUND tag=0x0\n"
            "    st=100 rb=1024000 rp=800 tb=24000 tp=120 op=0\n"
            "  ident=[{type=WIFI}] uid=10241 set=FOREGROUND tag=0x0\n"
            "    st=100 rb=9999999 rp=999 tb=9999 tp=99 op=0\n"
        )
        parsed = p0_measure.parse_netstats_uid_bytes(netstats, 10241, "mobile")
        self.assertEqual(parsed["rx_bytes"], 1024000)
        self.assertEqual(parsed["tx_bytes"], 24000)
        self.assertEqual(parsed["total_bytes"], 1048000)

        logcat = (
            "1735389990.000 1234 1234 I Aurelis: AurelisStartPlayback trackId=old\n"
            "1735389990.500 1234 1234 I Aurelis: onAudioPositionAdvancing\n"
            "1735390000.100 1234 1234 I Aurelis: AurelisStartPlayback trackId=t1\n"
            "1735390000.620 1234 1234 I Aurelis: onAudioPositionAdvancing\n"
            "1735390005.000 1234 1234 I Aurelis: AurelisStartPlayback trackId=t2\n"
            "1735390005.900 1234 1234 I Aurelis: onAudioPositionAdvancing\n"
        )
        # Window filtering must ignore the event before start_epoch.
        self.assertEqual(
            p0_measure.parse_first_audio_latencies_ms(logcat, start_epoch=1735390000.0, end_epoch=1735390010.0),
            [520.0, 900.0],
        )

    def test_verify_round_playbacks_rejects_under_30_duplicates_and_missing_manifest(self) -> None:
        ids_30 = [f"trk-{i}" for i in range(1, 31)]
        events_29 = p0_measure.parse_playback_events(_make_logcat_for_tracks(ids_30[:29]))
        res_29 = p0_measure.verify_round_playbacks(events_29, required_tracks=30)
        self.assertFalse(res_29["valid"])
        self.assertEqual(res_29["status"], "INVALID_INCOMPLETE_PLAYBACKS")

        events_dup = p0_measure.parse_playback_events(_make_logcat_for_tracks(["dup-1"] * 30))
        res_dup = p0_measure.verify_round_playbacks(events_dup, required_tracks=30)
        self.assertFalse(res_dup["valid"])

        events_30 = p0_measure.parse_playback_events(_make_logcat_for_tracks(ids_30))
        res_30 = p0_measure.verify_round_playbacks(events_30, required_tracks=30, manifest_track_ids=ids_30)
        self.assertTrue(res_30["valid"])
        self.assertEqual(res_30["status"], "VALID_30_PLAYBACKS")
        self.assertEqual(res_30["distinct_track_ids"], 30)

        wrong_manifest = ids_30[:29] + ["missing-track"]
        res_missing = p0_measure.verify_round_playbacks(events_30, required_tracks=30, manifest_track_ids=wrong_manifest)
        self.assertFalse(res_missing["valid"])
        self.assertIn("missing-track", res_missing["missing_manifest_tracks"])

    def test_device_both_mode_separates_cold_warm_and_is_non_destructive(self) -> None:
        recorded_cmds: list[list[str]] = []
        epochs = iter([1735390000.0, 1735390200.0, 1735390300.0, 1735390500.0])
        ids_30 = [f"trk-{i}" for i in range(1, 31)]
        cold_log = _make_logcat_for_tracks(ids_30, base_epoch=1735390001.0, latency_sec=0.8)
        warm_log = _make_logcat_for_tracks(ids_30, base_epoch=1735390301.0, latency_sec=0.3)
        bstat_seq = iter(["Uid u0a241: 10.0\n", "Uid u0a241: 15.0\n", "Uid u0a241: 15.0\n", "Uid u0a241: 18.0\n"])
        proc_seq = iter([
            "123 (com.music.aurel) S 1 1 1 0 -1 0 0 0 0 0 100 50 0 0 20 0 1 0 1000",
            "123 (com.music.aurel) S 1 1 1 0 -1 0 0 0 0 0 400 150 0 0 20 0 1 0 1000",
            "123 (com.music.aurel) S 1 1 1 0 -1 0 0 0 0 0 400 150 0 0 20 0 1 0 1000",
            "123 (com.music.aurel) S 1 1 1 0 -1 0 0 0 0 0 550 200 0 0 20 0 1 0 1000",
        ])
        net_seq = iter([
            "ident=[{type=MOBILE}] uid=10241\n  st=1 rb=1000 tb=200\n",
            "ident=[{type=MOBILE}] uid=10241\n  st=1 rb=31000 tb=200\n",
            "ident=[{type=MOBILE}] uid=10241\n  st=1 rb=31000 tb=200\n",
            "ident=[{type=MOBILE}] uid=10241\n  st=1 rb=61000 tb=200\n",
        ])

        def fake_run_cmd(cmd: list[str], timeout: int = 30) -> subprocess.CompletedProcess[str]:
            recorded_cmds.append(cmd)
            joined = " ".join(cmd)
            if "adb devices" in joined:
                return subprocess.CompletedProcess(cmd, 0, "List of devices attached\nSER123\tdevice\n", "")
            if "logcat" in cmd:
                return subprocess.CompletedProcess(cmd, 0, cold_log + warm_log, "")
            if "getprop ro.kernel.qemu" in joined:
                return subprocess.CompletedProcess(cmd, 0, "0\n", "")
            if "getprop ro.product.model" in joined:
                return subprocess.CompletedProcess(cmd, 0, "TestPhone\n", "")
            if "getprop ro.build.version.release" in joined:
                return subprocess.CompletedProcess(cmd, 0, "15\n", "")
            if "getprop ro.product.cpu.abi" in joined:
                return subprocess.CompletedProcess(cmd, 0, "arm64-v8a\n", "")
            if "dumpsys package" in joined:
                return subprocess.CompletedProcess(cmd, 0, "versionName=2.2\nversionCode=1050\nuserId=10241\n", "")
            if "date +%s.%N" in joined:
                return subprocess.CompletedProcess(cmd, 0, f"{next(epochs)}\n", "")
            if "dumpsys connectivity" in joined:
                return subprocess.CompletedProcess(
                    cmd,
                    0,
                    "Active default network: 100\nNetworkAgentInfo{100 ... transports: CELLULAR CONNECTED}\n",
                    "",
                )
            if "dumpsys battery" in joined and "batterystats" not in joined:
                return subprocess.CompletedProcess(
                    cmd, 0, "AC powered: false\nUSB powered: false\nstatus: 3\nvoltage: 4000\n", ""
                )
            if "dumpsys batterystats" in joined:
                return subprocess.CompletedProcess(cmd, 0, next(bstat_seq), "")
            if "dumpsys netstats" in joined:
                return subprocess.CompletedProcess(cmd, 0, next(net_seq), "")
            if "dumpsys meminfo" in joined:
                return subprocess.CompletedProcess(cmd, 0, "TOTAL PSS: 153600\n", "")
            if "pidof" in joined:
                return subprocess.CompletedProcess(cmd, 0, "123\n", "")
            if "/proc/123/stat" in joined:
                return subprocess.CompletedProcess(cmd, 0, next(proc_seq), "")
            return subprocess.CompletedProcess(cmd, 0, "", "")

        with tempfile.TemporaryDirectory() as tmp:
            out_path = Path(tmp) / "both.json"
            with mock.patch.object(p0_measure, "run_cmd", side_effect=fake_run_cmd):
                with mock.patch.object(p0_measure.time, "sleep", return_value=None):
                    args = p0_measure.build_parser().parse_args(
                        [
                            "device",
                            "--mode", "both",
                            "--allow-app-stop",
                            "--network-type", "mobile",
                            "--rounds", "1",
                            "--duration-sec", "1",
                            "--git-sha", "abc123",
                            "--output", str(out_path),
                        ]
                    )
                    self.assertEqual(args.func(args), 0)

            report = json.loads(out_path.read_text(encoding="utf-8"))

        # Assert zero destructive ADB calls were executed.
        for cmd in recorded_cmds:
            joined = " ".join(cmd)
            self.assertNotIn("logcat -c", joined)
            self.assertNotIn("--reset", joined)
            self.assertNotIn("pm clear", joined)

        # `am force-stop` executed exactly once (for the 1 cold round, never for the warm round).
        force_stops = [c for c in recorded_cmds if "am force-stop" in " ".join(c)]
        self.assertEqual(len(force_stops), 1)

        # Strict cold vs warm separation.
        self.assertEqual(len(report["rounds_cold"]), 1)
        self.assertEqual(len(report["rounds_warm"]), 1)
        self.assertTrue(report["rounds_cold"][0]["app_stop_executed"])
        self.assertFalse(report["rounds_warm"][0]["app_stop_executed"])
        self.assertEqual(report["metrics"]["first_audio_p50_cold_ms"], [800.0])
        self.assertEqual(report["metrics"]["first_audio_p50_warm_ms"], [300.0])
        self.assertEqual(report["provenance"]["git_sha"], "abc123")
        self.assertEqual(report["provenance"]["abi"], "arm64-v8a")
        self.assertEqual(report["provenance"]["version_name"], "2.2")
        self.assertEqual(report["provenance"]["version_code"], 1050)
        self.assertTrue(report["non_destructive"])

    def test_incomplete_cold_round_does_not_emit_metrics(self) -> None:
        ids_20 = [f"trk-{i}" for i in range(1, 21)]
        short_log = _make_logcat_for_tracks(ids_20, base_epoch=1735390001.0)
        epochs = iter([1735390000.0, 1735390200.0])

        def fake_run_cmd(cmd: list[str], timeout: int = 30) -> subprocess.CompletedProcess[str]:
            joined = " ".join(cmd)
            if "adb devices" in joined:
                return subprocess.CompletedProcess(cmd, 0, "List of devices attached\nSER123\tdevice\n", "")
            if "logcat" in cmd:
                return subprocess.CompletedProcess(cmd, 0, short_log, "")
            if "getprop ro.kernel.qemu" in joined:
                return subprocess.CompletedProcess(cmd, 0, "0\n", "")
            if "getprop ro.product.cpu.abi" in joined:
                return subprocess.CompletedProcess(cmd, 0, "arm64-v8a\n", "")
            if "dumpsys package" in joined:
                return subprocess.CompletedProcess(cmd, 0, "versionName=2.2\nversionCode=1050\nuserId=10241\n", "")
            if "date +%s.%N" in joined:
                return subprocess.CompletedProcess(cmd, 0, f"{next(epochs)}\n", "")
            if "dumpsys connectivity" in joined:
                return subprocess.CompletedProcess(cmd, 0, "Active default network: 1\nNetworkAgentInfo{1 transports: WIFI CONNECTED}\n", "")
            if "dumpsys battery" in joined and "batterystats" not in joined:
                return subprocess.CompletedProcess(cmd, 0, "status: 3\nvoltage: 4000\n", "")
            return subprocess.CompletedProcess(cmd, 0, "", "")

        with tempfile.TemporaryDirectory() as tmp:
            out_path = Path(tmp) / "short.json"
            with mock.patch.object(p0_measure, "run_cmd", side_effect=fake_run_cmd):
                with mock.patch.object(p0_measure.time, "sleep", return_value=None):
                    args = p0_measure.build_parser().parse_args(
                        ["device", "--mode", "cold", "--rounds", "1", "--duration-sec", "1", "--output", str(out_path)]
                    )
                    self.assertEqual(args.func(args), 0)
            report = json.loads(out_path.read_text(encoding="utf-8"))

        # App had no pidof running so cold check passed, then < 30 playbacks rejected round.
        self.assertEqual(report["rounds_cold"][0]["status"], "INVALID_INCOMPLETE_PLAYBACKS")
        self.assertIsNone(report["rounds_cold"][0]["first_audio_p50_ms"])
        self.assertEqual(report["metrics"]["first_audio_p50_cold_ms"], [])
        self.assertEqual(report["metrics"]["cpu_ms_per_min"], [])

    def test_apk_command_measures_inner_apk_not_outer_zip(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            inner_apk = tmp_path / "app-arm64-v8a-release.apk"
            _make_fake_apk(inner_apk, b"A" * 50_000)
            real_apk_size = inner_apk.stat().st_size

            outer_zip = tmp_path / "artifact-arm64.zip"
            with zipfile.ZipFile(outer_zip, "w", compression=zipfile.ZIP_STORED) as zf:
                zf.write(inner_apk, arcname=inner_apk.name)
                zf.writestr("extra-padding.txt", b"Z" * 12_345)
            outer_zip_size = outer_zip.stat().st_size
            self.assertGreater(outer_zip_size, real_apk_size)

            out_path = tmp_path / "apk.json"
            with mock.patch.object(p0_measure, "find_aapt2", return_value=None):
                args = p0_measure.build_parser().parse_args(
                    [
                        "apk",
                        "--arm64-apk", str(outer_zip),
                        "--git-sha", "sha1",
                        "--output", str(out_path),
                    ]
                )
                self.assertEqual(args.func(args), 0)
            result = json.loads(out_path.read_text(encoding="utf-8"))
            entry = result["apks"]["arm64-v8a"]
            self.assertEqual(entry["size_bytes"], real_apk_size)
            self.assertNotEqual(entry["size_bytes"], outer_zip_size)
            self.assertEqual(entry["outer_zip_size_bytes_reference_only"], outer_zip_size)
            self.assertEqual(entry["source_type"], "unpacked_apk_from_local_zip")
            self.assertEqual(len(entry["sha256"]), 64)

    def test_budgets_never_freeze_incomplete_data_and_freeze_only_when_complete(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            apk_path = Path(tmp) / "apk.json"
            dev_path = Path(tmp) / "dev.json"
            out_incomplete = Path(tmp) / "budgets_incomplete.json"
            out_complete = Path(tmp) / "budgets_complete.json"
            out_mismatch = Path(tmp) / "budgets_mismatch.json"

            apk_payload = {
                "provenance": {"git_sha": "sha-ok", "version_name": "2.2", "version_code": 1050, "abis": ["arm64-v8a", "armeabi-v7a"]},
                "apks": {
                    "arm64-v8a": {"source_type": "unpacked_apk_from_gh_artifact", "name": "a.apk", "size_bytes": 1000, "sha256": "abc"},
                    "armeabi-v7a": {"source_type": "unpacked_apk_from_gh_artifact", "name": "b.apk", "size_bytes": 800, "sha256": "def"},
                },
            }
            apk_path.write_text(json.dumps(apk_payload), encoding="utf-8")

            # 1. Incomplete: emulator + missing cold/warm rounds -> NOTHING frozen!
            dev_incomplete = {
                "provenance": {"git_sha": "sha-ok", "version_name": "2.2", "version_code": 1050, "abi": "arm64-v8a", "network_type": "mobile"},
                "device": {"is_emulator": True, "abi": "arm64-v8a"},
                "rounds_cold": [],
                "rounds_warm": [],
            }
            dev_path.write_text(json.dumps(dev_incomplete), encoding="utf-8")
            args = p0_measure.build_parser().parse_args(
                ["budgets", "--apk", str(apk_path), "--device", str(dev_path), "--output", str(out_incomplete)]
            )
            self.assertEqual(args.func(args), 0)
            res_inc = json.loads(out_incomplete.read_text(encoding="utf-8"))
            self.assertFalse(res_inc["budgets_frozen"])
            self.assertEqual(res_inc["overall_conformity"], "INCOMPLETE_NOT_FROZEN")
            for key, entry in res_inc["budgets"].items():
                self.assertIsNone(entry["frozen_limit"], f"{key} must NOT be frozen when data is incomplete")
            self.assertEqual(res_inc["budgets"]["apk_arm64-v8a"]["status"], "MEASURED_NOT_FROZEN")
            self.assertEqual(res_inc["budgets"]["apk_arm64-v8a"]["provisional_reference_limit"], 1030)

            # 2. Complete physical phone with 3 valid cold + 3 valid warm 30-playback rounds -> frozen!
            dev_complete = {
                "provenance": {"git_sha": "sha-ok", "version_name": "2.2", "version_code": 1050, "abi": "arm64-v8a", "network_type": "mobile"},
                "device": {"is_emulator": False, "abi": "arm64-v8a"},
                "rounds_cold": [
                    _make_valid_round("cold", i, p50=700 + i * 10, p95=1200 + i * 10, cpu=500, pss=150, energy=20, mobile_bpt=3_000_000)
                    for i in range(1, 4)
                ],
                "rounds_warm": [
                    _make_valid_round("warm", i, p50=300 + i * 10, p95=600 + i * 10, cpu=400, pss=140, energy=18, mobile_bpt=3_000_000)
                    for i in range(1, 4)
                ],
            }
            dev_path.write_text(json.dumps(dev_complete), encoding="utf-8")
            args = p0_measure.build_parser().parse_args(
                ["budgets", "--apk", str(apk_path), "--device", str(dev_path), "--output", str(out_complete)]
            )
            self.assertEqual(args.func(args), 0)
            res_ok = json.loads(out_complete.read_text(encoding="utf-8"))
            self.assertTrue(res_ok["budgets_frozen"])
            self.assertEqual(res_ok["overall_conformity"], "ALL_BUDGETS_FROZEN_READY_FOR_REVIEW")
            self.assertEqual(res_ok["budgets"]["apk_arm64-v8a"]["frozen_limit"], 1030)
            self.assertEqual(res_ok["budgets"]["first_audio_p50_cold"]["frozen_limit"], round(720 * 1.05, 2))
            self.assertEqual(res_ok["budgets"]["first_audio_p50_warm"]["frozen_limit"], round(320 * 1.05, 2))
            self.assertEqual(res_ok["budgets"]["p2_observer_requests"]["frozen_limit"], 0)

            # 3. Provenance mismatch -> refuse to freeze!
            dev_bad_sha = dict(dev_complete)
            dev_bad_sha["provenance"] = {
                "git_sha": "sha-different",
                "version_name": "2.2",
                "version_code": 1050,
                "abi": "arm64-v8a",
                "network_type": "mobile",
            }
            dev_path.write_text(json.dumps(dev_bad_sha), encoding="utf-8")
            args = p0_measure.build_parser().parse_args(
                ["budgets", "--apk", str(apk_path), "--device", str(dev_path), "--output", str(out_mismatch)]
            )
            self.assertEqual(args.func(args), 0)
            res_mm = json.loads(out_mismatch.read_text(encoding="utf-8"))
            self.assertFalse(res_mm["budgets_frozen"])
            self.assertEqual(res_mm["overall_conformity"], "INVALID_PROVENANCE_MISMATCH")

    def test_device_check_only_reports_blocked_when_no_adb_devices(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            out_path = Path(tmp) / "check.json"
            with mock.patch.object(p0_measure, "detect_adb_devices", return_value=[]):
                with mock.patch.object(p0_measure.os.path, "exists", return_value=False):
                    args = p0_measure.build_parser().parse_args(
                        ["device", "--check-only", "--git-sha", "abc123", "--output", str(out_path)]
                    )
                    self.assertEqual(args.func(args), 0)
            result = json.loads(out_path.read_text(encoding="utf-8"))
            self.assertEqual(result["status"], "BLOCKED_NO_DEVICE")
            self.assertFalse(result["kvm_available"])
            self.assertEqual(result["provenance"]["git_sha"], "abc123")


if __name__ == "__main__":
    unittest.main()
