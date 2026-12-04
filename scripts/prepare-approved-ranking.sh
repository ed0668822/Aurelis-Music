#!/usr/bin/env bash
set -euo pipefail
hash=5a95e4ccba5f1651f3a0bd40a671c1c9cf99a043d33d1ae8ea245c835b5c51c7
target=app/build/private-ranking/candidate.onnx
if [[ -f "$target" ]] && printf '%s  %s\n' "$hash" "$target" | sha256sum --check --status; then exit 0; fi
: "${KAGGLE_API_TOKEN:?Existing Kaggle read credential is required to assemble the approved model APK}"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
python3 -m venv "$tmp/venv"
"$tmp/venv/bin/pip" install --disable-pip-version-check 'kagglesdk==0.1.38' 'git+https://github.com/Kaggle/kaggle-cli.git@74904f95726eeeea87313d0d9c11a46590657ec8'
mkdir -p "$tmp/model"
"$tmp/venv/bin/kaggle" kernels output 'emmanuel503xd/aurelis-intelligence-final-368404ad3d85eaf58a81/1' -p "$tmp/model" --file-pattern '^candidate\.onnx$'
test "$(wc -c < "$tmp/model/candidate.onnx")" -le 1000000
printf '%s  %s\n' "$hash" "$tmp/model/candidate.onnx" | sha256sum --check --status
mkdir -p "$(dirname "$target")"
cp "$tmp/model/candidate.onnx" "$target"
