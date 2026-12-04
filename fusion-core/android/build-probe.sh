#!/usr/bin/env bash
set -euo pipefail

ort_version=1.20.0
ndk_version=27.2.12479018
source_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
sdk_root="${ANDROID_HOME:?Requires the Android SDK}"
ndk="$sdk_root/ndk/$ndk_version"
if [[ ! -x "$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android26-clang++" ]]; then
  "$sdk_root/cmdline-tools/latest/bin/sdkmanager" "ndk;$ndk_version"
fi
output="${1:?Output directory required}"
mkdir -p "$output"
output="$(cd -- "$output" && pwd)"
temporary="$(mktemp -d)"
trap 'rm -rf "$temporary"' EXIT
base="https://maven-central.storage-download.googleapis.com/maven2/com/microsoft/onnxruntime/onnxruntime-android/$ort_version"
curl -fsSL --retry 3 "$base/onnxruntime-android-$ort_version.aar" -o "$temporary/ort.aar"
curl -fsSL --retry 3 "$base/onnxruntime-android-$ort_version.aar.sha1" -o "$temporary/ort.sha1"
printf '%s  %s\n' "$(tr -d '[:space:]' < "$temporary/ort.sha1")" "$temporary/ort.aar" | sha1sum --check
unzip -q "$temporary/ort.aar" 'headers/*' 'jni/arm64-v8a/*' -d "$temporary"
cp "$temporary/jni/arm64-v8a/libonnxruntime.so" "$output/"
"$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android26-clang++" \
  -std=c++17 -O2 -static-libstdc++ -I"$temporary/headers" -L"$output" \
  "$source_dir/probe.cpp" -lonnxruntime -o "$output/fusion-onnx-probe"
cp "$source_dir/run-probe.sh" "$output/"
# Microsoft's same-version wheel distributes the upstream license and notices.
python3 -m pip download --no-deps --only-binary=:all: --dest "$temporary" "onnxruntime==$ort_version"
wheel=("$temporary"/*.whl)
unzip -p "${wheel[0]}" 'onnxruntime/LICENSE' > "$output/ORT-LICENSE.txt"
unzip -p "${wheel[0]}" 'onnxruntime/ThirdPartyNotices.txt' > "$output/ORT-THIRD-PARTY-NOTICES.txt"
file "$output/fusion-onnx-probe"
readelf -h "$output/fusion-onnx-probe" | grep 'AArch64'
