#!/usr/bin/env bash
# SPDX-FileCopyrightText: 2026 Aurelis
# SPDX-License-Identifier: LGPL-3.0-or-later
#
# Verifies bundled AutoMix ONNX models and AUI 2.0 catalog notices/manifest offline.
# Zero runtime downloads; fails immediately on any SHA-256 or byte-size mismatch.
set -euo pipefail

BEAT_THIS="app/src/main/assets/beat_this_final0_q8.onnx"
VOCALS="app/src/main/assets/vocals_umxhq_int8.onnx"
MANIFEST="app/model-notices/aui2/manifest.json"
NOTICES="app/model-notices/aui2/NOTICES.txt"

printf '%s  %s\n' '7801f9c1adfd5ff193f37ececa3320bf1fda1ddee2bf7de341cea4c25ffd0acd' "$BEAT_THIS" | sha256sum --check --status
printf '%s  %s\n' 'a2be987b55a29bc149d3a6ae99b08175d81f85ee292a8ea21f96c3a473bc94cb' "$VOCALS" | sha256sum --check --status

test "$(stat -c '%s' "$BEAT_THIS")" -eq 23138816
test "$(stat -c '%s' "$VOCALS")" -eq 9054206
test -s "$MANIFEST"
test -s "$NOTICES"

python3 -c 'import json, sys; data=json.load(open(sys.argv[1])); assert data["schema"]=="aurelis-aui2-catalog-v2" and data["mode"]=="on_demand_remote" and data["zero_runtime_downloads"] is False and len(data["models"])==8' "$MANIFEST"

echo "AUI 2.0 offline models and manifest verified (beat_this + vocals_umxhq + manifest.json)."
