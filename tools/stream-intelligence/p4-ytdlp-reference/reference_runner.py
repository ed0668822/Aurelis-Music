#!/usr/bin/env python3
# SPDX-FileCopyrightText: © 2026 Aurelis
# SPDX-License-Identifier: LGPL-3.0-or-later
"""External yt-dlp reference harness (strictly outside the Android APK, D01).

Template mode performs zero network requests and emits PENDING entries so no
measurements are ever fabricated.
"""

from __future__ import annotations

import argparse
import json
from pathlib import Path


def build_report(tracks: list[dict]) -> dict:
    return {
        "tool": "p4-ytdlp-reference",
        "mode": "EXTERNAL_REFERENCE_OUT_OF_APK",
        "status": "TEMPLATE_ONLY_NOT_MEASURED",
        "total_tracks": len(tracks),
        "extractor_summary": {
            "covered": 0,
            "catalogue_absent": 0,
            "technical_error": 0,
            "pending": len(tracks),
        },
        "results": [
            {
                "track_id": str(item.get("id", "UNKNOWN")),
                "status": "PENDING_EXTERNAL_RUN",
                "codec": None,
                "effective_bitrate_kbps": None,
                "first_audio_ms": None,
            }
            for item in tracks
        ],
    }


def main() -> int:
    parser = argparse.ArgumentParser(description="External yt-dlp reference template (D01).")
    parser.add_argument("--manifest", required=True, help="Path to authorized tracks JSON array.")
    parser.add_argument("--output", help="Optional path to write JSON report.")
    args = parser.parse_args()

    tracks = json.loads(Path(args.manifest).read_text(encoding="utf-8"))
    if not isinstance(tracks, list):
        raise ValueError("Manifest must be a JSON array.")

    report = build_report(tracks)
    serialized = json.dumps(report, indent=2, ensure_ascii=False) + "\n"
    if args.output:
        Path(args.output).write_text(serialized, encoding="utf-8")
    else:
        print(serialized, end="")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
