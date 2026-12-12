#!/usr/bin/env bash
# SPDX-FileCopyrightText: 2026 Aurelis
# SPDX-License-Identifier: LGPL-3.0-or-later
#
# Build the numerical CPU reference from the checksum-pinned ranker
# (local staging in app/aui2-models/ or on-demand remote delivery via AUI 2.0 hub).
set -euo pipefail

expected_sha="5a95e4ccba5f1651f3a0bd40a671c1c9cf99a043d33d1ae8ea245c835b5c51c7"
expected_ced_sha="f83bacdacef1cc4a0afd6d86bf5582f0ccaef297879937af2912a72d08fc017b"
hub_base="${AUI2_MODELS_BASE_URL:-https://aurelis-model-hub.vercel.app}"
release_tag="${AUI2_RELEASE_TAG:-v2.0.0}"
ranker="${RANKER_PATH:-app/aui2-models/balanced_music_ranker_fp32.onnx}"
ced="${CED_PATH:-app/aui2-models/ced_tiny_int8.onnx}"
out_dir="${RUNNER_TEMP:?RUNNER_TEMP must be set}/approved-ranking"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT

mkdir -p "$out_dir"

fetch_verified_model() {
  local local_path="$1"
  local file_name="$2"
  local sha="$3"
  local dest="$out_dir/$file_name"

  if [[ -s "$local_path" ]]; then
    cp -- "$local_path" "$dest"
  else
    local url="${hub_base%/}/api/aui2/download?file=${file_name}&tag=${release_tag}"
    echo "Fetching ${file_name} from ${hub_base} (tag=${release_tag})..."
    curl -fsSL --retry 3 --retry-delay 2 -o "$dest" "$url"
  fi
  test -s "$dest"
  printf '%s  %s\n' "$sha" "$dest" | sha256sum --check
}

fetch_verified_model "$ranker" "balanced_music_ranker_fp32.onnx" "$expected_sha"
fetch_verified_model "$ced" "ced_tiny_int8.onnx" "$expected_ced_sha"

python3 -m venv "$tmp/venv"
"$tmp/venv/bin/python" -m pip install --disable-pip-version-check --no-cache-dir \
  numpy==1.26.4 onnxruntime==1.20.1

"$tmp/venv/bin/python" ml/training/android/ranking_fixture.py \
  "$out_dir/balanced_music_ranker_fp32.onnx" "$expected_sha" "$out_dir/fixture.json"
cp -- "$out_dir/fixture.json" "$out_dir/reference.json"
