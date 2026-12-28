# SPDX-FileCopyrightText: © 2026 Aurelis
# SPDX-License-Identifier: LGPL-3.0-or-later
"""Unit tests for P0 measurement parsers, budget calculations, and safety invariants."""

from __future__ import annotations

import json
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent))
import p0_measure  # noqa: E402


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

        battery = "Current Battery Service state:\n  voltage: 4100\n  level: 85\n"
        self.assertAlmostEqual(p0_measure.parse_battery_voltage_v(battery), 4.1)

        bstats = "  Estimated power use (mAh):\n    Uid u0a241: 12.5 ( cpu=10 wifi=2.5 )\n"
        self.assertAlmostEqual(p0_measure.parse_batterystats_uid_mah(bstats), 12.5)
        self.assertAlmostEqual(p0_measure.compute_energy_mwh_per_30min(12.5, 4.0, 15.0), 100.0)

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
            "1735390000.100 1234 1234 I Aurelis: AurelisStartPlayback\n"
            "1735390000.620 1234 1234 I Aurelis: onAudioPositionAdvancing\n"
            "1735390005.000 1234 1234 I Aurelis: AurelisStartPlayback\n"
            "1735390005.900 1234 1234 I Aurelis: onAudioPositionAdvancing\n"
        )
        self.assertEqual(p0_measure.parse_first_audio_latencies_ms(logcat), [520.0, 900.0])

    def test_budgets_refuse_conformity_when_device_metrics_are_missing_or_emulator(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            apk_path = Path(tmp) / "apk.json"
            dev_path = Path(tmp) / "dev.json"
            out_path = Path(tmp) / "budgets.json"
            apk_path.write_text(
                json.dumps(
                    {
                        "apks": {
                            "arm64-v8a": {"source_type": "local_apk_file", "name": "a.apk", "size_bytes": 1000},
                            "armeabi-v7a": {"source_type": "local_apk_file", "name": "b.apk", "size_bytes": 800},
                        }
                    }
                ),
                encoding="utf-8",
            )
            dev_path.write_text(
                json.dumps({"device": {"is_emulator": True}, "metrics": {"cpu_ms_per_min": [100.0, 110.0]}}),
                encoding="utf-8",
            )
            args = p0_measure.build_parser().parse_args(
                ["budgets", "--apk", str(apk_path), "--device", str(dev_path), "--output", str(out_path)]
            )
            self.assertEqual(args.func(args), 0)
            result = json.loads(out_path.read_text(encoding="utf-8"))
            self.assertEqual(result["overall_conformity"], "INCOMPLETE_PENDING_DEVICE_MEASUREMENTS")
            self.assertEqual(result["budgets"]["apk_arm64-v8a"]["frozen_limit"], 1030)
            self.assertEqual(result["budgets"]["apk_armeabi-v7a"]["frozen_limit"], 824)
            self.assertEqual(result["budgets"]["energy"]["status"], "EMULATOR_UNSUPPORTED")
            # Only 2 rounds measured (< 3 required), so CPU must stay PENDING.
            self.assertEqual(result["budgets"]["cpu"]["status"], "PENDING")
            self.assertIsNone(result["budgets"]["cpu"]["frozen_limit"])

    def test_device_check_only_reports_blocked_when_no_adb_devices(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            out_path = Path(tmp) / "check.json"
            with mock.patch.object(p0_measure, "detect_adb_devices", return_value=[]):
                with mock.patch.object(p0_measure.os.path, "exists", return_value=False):
                    args = p0_measure.build_parser().parse_args(["device", "--check-only", "--output", str(out_path)])
                    self.assertEqual(args.func(args), 0)
            result = json.loads(out_path.read_text(encoding="utf-8"))
            self.assertEqual(result["status"], "BLOCKED_NO_DEVICE")
            self.assertFalse(result["kvm_available"])


if __name__ == "__main__":
    unittest.main()
