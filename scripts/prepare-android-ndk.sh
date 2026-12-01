#!/usr/bin/env bash
# SPDX-License-Identifier: LGPL-3.0-or-later
set -euo pipefail

# Match the pinned ndkVersion in app/build.gradle.kts.
version=28.2.13676358
sdk_root="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
if [[ -z "$sdk_root" || ! -d "$sdk_root" ]]; then
  echo "::error::Android SDK root is missing" >&2
  exit 1
fi
ndk_dir="$sdk_root/ndk/$version"
valid_ndk() {
  [[ -f "$ndk_dir/source.properties" && -x "$ndk_dir/toolchains/llvm/prebuilt/linux-x86_64/bin/clang" ]] &&
    awk -F= -v expected="$version" '$1 ~ /^[[:space:]]*Pkg\.Revision[[:space:]]*$/ {gsub(/[[:space:]]/, "", $2); if ($2 == expected) ok=1} END {exit !ok}' "$ndk_dir/source.properties"
}
if valid_ndk; then
  echo "NDK $version already installed and validated."
  exit 0
fi
if command -v sdkmanager >/dev/null 2>&1; then
  sdkmanager_bin="$(command -v sdkmanager)"
else
  sdkmanager_bin="$sdk_root/cmdline-tools/latest/bin/sdkmanager"
fi
[[ -x "$sdkmanager_bin" ]] || { echo "::error::sdkmanager not available" >&2; exit 1; }
for attempt in 1 2 3; do
  # Remove only this incomplete NDK installation, never other SDK packages.
  rm -rf -- "$ndk_dir"
  if timeout 240s "$sdkmanager_bin" --sdk_root="$sdk_root" --install "ndk;$version" </dev/null && valid_ndk; then
    echo "NDK $version installed and validated on attempt $attempt."
    exit 0
  fi
  echo "::warning::NDK $version installation/validation failed (attempt $attempt of 3)"
  if [[ "$attempt" != 3 ]]; then sleep "$((attempt * 10))"; fi
done
echo "::error::Unable to install and validate NDK $version after three attempts" >&2
exit 1
