#!/usr/bin/env bash
set -euo pipefail
archive=app/build/generated/aurelisIntelligence/assets/aurelis_models/AurelisIntelligence.aip
fixture="$RUNNER_TEMP/approved-ranking"
rank_hash=5a95e4ccba5f1651f3a0bd40a671c1c9cf99a043d33d1ae8ea245c835b5c51c7
mkdir -p "$fixture"
zstd -dc -- "$archive" | tar -xOf - ranker/ranker.onnx > "$fixture/ranker.onnx"
printf '%s  %s\n' "$rank_hash" "$fixture/ranker.onnx" | sha256sum --check
python3 -m pip install 'numpy==1.26.4' 'onnxruntime==1.20.1'
python3 training/android/ranking_fixture.py "$fixture/ranker.onnx" "$rank_hash" "$fixture/fixture.json"
