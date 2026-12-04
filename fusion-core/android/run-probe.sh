#!/usr/bin/env bash
set -euo pipefail

here="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
packages="${1:?Directory containing extracted model packages}"
target="/data/local/tmp/aurelis-fusion-$$"
[[ "$(adb shell getprop ro.product.cpu.abi | tr -d '\r')" == arm64-v8a ]]
adb shell mkdir -p "$target"
trap 'adb shell rm -rf "$target" >/dev/null 2>&1 || true' EXIT
adb push "$here/fusion-onnx-probe" "$here/libonnxruntime.so" "$target/" >&2
adb shell chmod 700 "$target/fusion-onnx-probe"
for package in "$packages"/*; do
  [[ -d "$package/fixtures" ]] || continue
  name="$(basename "$package")"
  [[ "$name" =~ ^[a-z][a-z0-9_-]+$ ]]
  adb push "$package" "$target/$name" >&2
  for graph in "$package"/*.onnx; do
    graph="$(basename "$graph")"
    [[ "$graph" =~ ^[a-z][a-z0-9_-]+\.onnx$ ]]
    adb shell "LD_LIBRARY_PATH=$target $target/fusion-onnx-probe $target/$name/$graph $target/$name/fixtures/${graph%.onnx}"
  done
done
