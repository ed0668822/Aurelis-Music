#!/usr/bin/env bash
set -euo pipefail
folder="$RUNNER_TEMP/approved-ranking"
hash=5a95e4ccba5f1651f3a0bd40a671c1c9cf99a043d33d1ae8ea245c835b5c51c7
pkg=com.dev.aurelis
testpkg=com.dev.aurelis.test
mapfile -t app_apks < <(find app/build/outputs/apk/dev/debug -maxdepth 1 -type f -name '*.apk')
mapfile -t test_apks < <(find app/build/outputs/apk/androidTest/dev/debug -maxdepth 1 -type f -name '*.apk')
[[ ${#app_apks[@]} == 1 && ${#test_apks[@]} == 1 ]]
adb shell getprop ro.product.cpu.abilist | tr -d '\r' | grep -Eq '(^|,)arm64-v8a(,|$)'
adb install --abi arm64-v8a -r -t "${app_apks[0]}"
adb install -r -t "${test_apks[0]}"
adb shell dumpsys package "$pkg" | grep -F 'primaryCpuAbi=arm64-v8a'
adb shell run-as "$pkg" mkdir -p files/ranking-verification
trap 'adb shell run-as "$pkg" rm -rf files/ranking-verification || true' EXIT
for file in candidate.onnx fixture.json; do
  echo "Copying fixture $file without a PTY"
  adb shell -T "run-as $pkg sh -c 'cat > files/ranking-verification/$file'" < "$folder/$file"
done
actual=$(adb shell run-as "$pkg" sha256sum files/ranking-verification/candidate.onnx | tr -d '\r')
echo "Device ranker checksum: $actual"
[[ ${actual%% *} == "$hash" ]]
adb logcat -c
adb shell am instrument -w -r \
  -e class 'com.music.aurelis.intelligence.RankingOnnxArm64Test#verifiedCandidateMatchesReferenceInArm64Apk' \
  -e aurelisRankerSha256 "$hash" "$testpkg/androidx.test.runner.AndroidJUnitRunner" | tee "$RUNNER_TEMP/ranking-test-result.txt"
grep -Eq 'INSTRUMENTATION_STATUS_CODE: 0' "$RUNNER_TEMP/ranking-test-result.txt"
if grep -Eq 'INSTRUMENTATION_STATUS_CODE: -[1-4]' "$RUNNER_TEMP/ranking-test-result.txt"; then exit 1; fi
adb logcat -d -s AurelisRankingBench:I | tee "$RUNNER_TEMP/ranking-benchmark.txt"
grep -F 'p95Ms=' "$RUNNER_TEMP/ranking-benchmark.txt"
{
  echo '## Approved ranker: ARM64 APK compatibility'
  echo 'The Android emulator uses an x86_64 host image; this is not native ARM64 performance.'
  echo '```'
  cat "$RUNNER_TEMP/ranking-benchmark.txt"
  echo '```'
} >> "$GITHUB_STEP_SUMMARY"
