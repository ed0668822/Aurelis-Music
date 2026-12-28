#!/usr/bin/env bash
# Read-only verification of the exact Actions artifacts, outside build/signing.
set -euo pipefail
mkdir -p build/audio-device
tool_dir=$(dirname "$(ls "$ANDROID_HOME"/build-tools/*/apksigner | sort -V | tail -1)")
cert=b5d209182d303afc76112e7482e33dafc4316ea9e025627ce66fcd6c19b242b7
for abi in arm64-v8a armeabi-v7a; do
  for which in previous candidate; do
    apk="build/official/$which/Aurelis Music V2.2_$abi.apk"
    test -s "$apk"
    sha256sum "$apk"
    if [[ $which == previous ]]; then
      expected=e4422ee6e74394afbe0541e61fab7bf9e46a8cf96c840642ae7f6c2abd93097d
      if [[ $abi == armeabi-v7a ]]; then
        expected=2ad4989cfed5f401fb65f1bde30d8dffa6a1be6e198ca0f2fa860508ccc990c0
      fi
      printf '%s  %s\n' "$expected" "$apk" | sha256sum -c -
      code=1300
    else
      code=$((1000 + GITHUB_RUN_NUMBER))
      test "$code" -gt 1300
    fi
    "$tool_dir/apksigner" verify --verbose --print-certs "$apk" > "$RUNNER_TEMP/verify-official"
    grep -Fi "certificate SHA-256 digest: $cert" "$RUNNER_TEMP/verify-official"
    badging="build/audio-device/$which-$abi.txt"
    "$tool_dir/aapt" dump badging "$apk" > "$badging"
    grep -F "package: name='com.music.aurelis' versionCode='$code' versionName='2.2'" "$badging"
    grep -F "launchable-activity: name='com.music.aurelis.MainActivity'" "$badging"
    grep -F "application-label:'Aurelis Music'" "$badging"
    grep -F "native-code: '$abi'" "$badging"
    "$tool_dir/aapt" dump xmltree "$apk" AndroidManifest.xml > "$badging.manifest"
    grep -F 'PlaybackService' "$badging.manifest"
    grep -F 'android:allowBackup' "$badging.manifest"
    if grep -Eq 'RankLabActivity|\.staging|\.p6a|staging_network' "$badging.manifest"; then exit 1; fi
    unzip -p "$apk" 'classes*.dex' > "$RUNNER_TEMP/check-official.dex"
    if grep -aEq 'rank-lab-8d5caa9b25d1|RankLabActivity|BetaPanel|p6_rank' "$RUNNER_TEMP/check-official.dex"; then exit 1; fi
    truncate -s 0 "$RUNNER_TEMP/check-official.dex"
  done
done
