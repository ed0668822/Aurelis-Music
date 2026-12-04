#!/usr/bin/env bash
set -euo pipefail
folder="$RUNNER_TEMP/approved-ranking"
hash=5a95e4ccba5f1651f3a0bd40a671c1c9cf99a043d33d1ae8ea245c835b5c51c7
pkg=com.dev.aurelis
testpkg=com.dev.aurelis.test
run="acoustic-$(date +%s)-$$"
physical="${AURELIS_PHYSICAL:-false}"
mapfile -t app_apks < <(find app/build/outputs/apk/dev/debug -maxdepth 1 -type f -name '*.apk')
mapfile -t test_apks < <(find app/build/outputs/apk/androidTest/dev/debug -maxdepth 1 -type f -name '*.apk')
[[ ${#app_apks[@]} == 1 && ${#test_apks[@]} == 1 ]]
adb shell getprop ro.product.cpu.abilist | tr -d '\r' | grep -Eq '(^|,)arm64-v8a(,|$)'
method=verifiedCandidateMatchesReferenceInArm64Apk
if [[ "$physical" == true ]]; then
  [[ "$(adb shell getprop ro.product.cpu.abi | tr -d '\r')" == arm64-v8a ]]
  [[ "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" != 1 ]]
  method=verifiedCandidateMatchesReferenceOnArm64
fi
adb install --abi arm64-v8a -r -t "${app_apks[0]}"
adb install -r -t "${test_apks[0]}"
adb shell dumpsys package "$pkg" | grep -F 'primaryCpuAbi=arm64-v8a'
adb shell run-as "$pkg" mkdir -p files/ranking-verification
trap 'adb shell run-as "$pkg" rm -rf files/ranking-verification || true
      adb logcat -d -s AurelisRankingBench:I AurelisAcousticBench:I | grep -F "run=$run " > "$RUNNER_TEMP/ranking-benchmark.txt" || true' EXIT
for file in candidate.onnx fixture.json; do
  adb shell -T "run-as $pkg sh -c 'cat > files/ranking-verification/$file'" < "$folder/$file"
done
actual=$(adb shell run-as "$pkg" sha256sum files/ranking-verification/candidate.onnx | tr -d '\r')
echo "Device ranker checksum: $actual"
[[ ${actual%% *} == "$hash" ]]

instrument() {
  local label="$1" class="$2" threads="$3" arena="$4"
  local log="$RUNNER_TEMP/ranking-${label}.txt"
  adb shell am force-stop "$pkg"
  adb shell am instrument -w -r -e class "$class" -e aurelisRankerSha256 "$hash" \
    -e aurelisRun "$run" -e aurelisPhysical "$physical" -e aurelisThreads "$threads" -e aurelisArena "$arena" \
    "$testpkg/androidx.test.runner.AndroidJUnitRunner" | tee "$log"
  grep -F 'OK (1 test)' "$log"
}
klass="com.music.aurelis.intelligence.RankingOnnxArm64Test#$method"
instrument arena-reference "$klass" 2 true
for threads in 1 2 4; do
  instrument "ranker-$threads" "$klass" "$threads" false
done
instrument playback 'com.music.aurelis.intelligence.ApprovedAcousticPlaybackTest#playbackOverlapsRealLocalDecodeAndOnnx' 2 false
if [[ "$physical" != true ]]; then
  instrument navigation 'com.music.aurelis.SettingsNavigationInstrumentedTest#opensIntelligenceWithoutStartingDownload' 1 false
fi
cat "$RUNNER_TEMP"/ranking-{arena-reference,ranker-1,ranker-2,ranker-4,playback}.txt > "$RUNNER_TEMP/ranking-test-result.txt"
if [[ -f "$RUNNER_TEMP/ranking-navigation.txt" ]]; then cat "$RUNNER_TEMP/ranking-navigation.txt" >> "$RUNNER_TEMP/ranking-test-result.txt"; fi
adb logcat -d -s AurelisRankingBench:I AurelisAcousticBench:I | grep -F "run=$run " | tee "$RUNNER_TEMP/ranking-benchmark.txt"
grep -F 'p95Ms=' "$RUNNER_TEMP/ranking-benchmark.txt"
grep -F 'overlapMs=' "$RUNNER_TEMP/ranking-benchmark.txt"
if [[ -n "${GITHUB_STEP_SUMMARY:-}" ]]; then
  {
    echo '## Approved ranker: ARM64 APK compatibility'
    echo 'Android emulator on x86_64 with ARM64 APK translation.'
    echo '```'
    cat "$RUNNER_TEMP/ranking-benchmark.txt"
    echo '```'
  } >> "$GITHUB_STEP_SUMMARY"
fi
