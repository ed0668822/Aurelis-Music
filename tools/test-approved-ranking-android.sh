#!/usr/bin/env bash
set -euo pipefail
folder="$RUNNER_TEMP/approved-ranking"
hash=5a95e4ccba5f1651f3a0bd40a671c1c9cf99a043d33d1ae8ea245c835b5c51c7
pkg=com.dev.aurelis
testpkg=com.dev.aurelis.test
run="acoustic-$(date +%s)-$$"
physical="${AURELIS_PHYSICAL:-false}"
unified_bundle="${AURELIS_UNIFIED_BUNDLE_DIR:-}"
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
adb shell run-as "$pkg" mkdir -p files/ranking-verification no_backup/aui2_models
trap 'adb shell run-as "$pkg" rm -rf files/ranking-verification no_backup/aui2_models || true
      if [[ -n "$unified_bundle" ]]; then adb shell run-as "$pkg" rm -rf no_backup/aurelis-unified || true; fi
      adb logcat -d -s AurelisRankingBench:I AurelisAcousticBench:I AurelisUnifiedBench:I | grep -F "run=$run " > "$RUNNER_TEMP/ranking-benchmark.txt" || true' EXIT
# Stage the numerical reference and, for lightweight on-demand APKs, the SHA-256-verified ONNX models.
adb shell -T "run-as $pkg sh -c 'cat > files/ranking-verification/fixture.json'" < "$folder/fixture.json"
if [[ -s "$folder/balanced_music_ranker_fp32.onnx" ]]; then
  adb shell -T "run-as $pkg sh -c 'cat > no_backup/aui2_models/balanced_music_ranker_fp32.onnx'" < "$folder/balanced_music_ranker_fp32.onnx"
fi
if [[ -s "$folder/ced_tiny_int8.onnx" ]]; then
  adb shell -T "run-as $pkg sh -c 'cat > no_backup/aui2_models/ced_tiny_int8.onnx'" < "$folder/ced_tiny_int8.onnx"
fi

if [[ -n "$unified_bundle" ]]; then
  [[ -f "$unified_bundle/manifest.json" ]]
  adb shell run-as "$pkg" mkdir -p no_backup/aurelis-unified
  adb shell -T "run-as $pkg sh -c 'cat > no_backup/aurelis-unified/manifest.json'" < "$unified_bundle/manifest.json"
  model_file="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["file"])' "$unified_bundle/manifest.json")"
  [[ -f "$unified_bundle/$model_file" ]]
  adb shell -T "run-as $pkg sh -c 'cat > no_backup/aurelis-unified/$model_file'" < "$unified_bundle/$model_file"
fi

instrument() {
  local label="$1" class="$2" threads="$3" arena="$4"
  local log="$RUNNER_TEMP/ranking-${label}.txt"
  adb shell am force-stop "$pkg"
  adb shell am instrument -w -r -e class "$class" -e aurelisRankerSha256 "$hash" \
    -e aurelisRun "$run" -e aurelisPhysical "$physical" -e aurelisThreads "$threads" -e aurelisArena "$arena" \
    "$testpkg/androidx.test.runner.AndroidJUnitRunner" | tee "$log"
  grep -F 'OK (' "$log"
}
klass="com.music.aurelis.intelligence.RankingOnnxArm64Test#$method"
instrument arena-reference "$klass" 2 true
for threads in 1 2 4; do
  instrument "ranker-$threads" "$klass" "$threads" false
done
instrument playback 'com.music.aurelis.intelligence.ApprovedAcousticPlaybackTest#playbackOverlapsRealLocalDecodeAndOnnx' 2 false
if [[ "$physical" == true || -n "$unified_bundle" ]]; then
  instrument unified 'com.music.aurelis.intelligence.UnifiedIntelligenceFacadeTest#unifiedFacadeWrapsAsiAndNeverFabricatesStudentReadiness' 2 false
fi
if [[ "$physical" != true ]]; then
  instrument navigation 'com.music.aurelis.SettingsNavigationInstrumentedTest#opensIntelligenceWithoutStartingDownload' 1 false
fi
cat "$RUNNER_TEMP"/ranking-{arena-reference,ranker-1,ranker-2,ranker-4,playback}.txt > "$RUNNER_TEMP/ranking-test-result.txt"
if [[ -f "$RUNNER_TEMP/ranking-unified.txt" ]]; then cat "$RUNNER_TEMP/ranking-unified.txt" >> "$RUNNER_TEMP/ranking-test-result.txt"; fi
if [[ -f "$RUNNER_TEMP/ranking-navigation.txt" ]]; then cat "$RUNNER_TEMP/ranking-navigation.txt" >> "$RUNNER_TEMP/ranking-test-result.txt"; fi
adb logcat -d -s AurelisRankingBench:I AurelisAcousticBench:I AurelisUnifiedBench:I | grep -F "run=$run " | tee "$RUNNER_TEMP/ranking-benchmark.txt"
grep -F 'p95Ms=' "$RUNNER_TEMP/ranking-benchmark.txt"
grep -F 'overlapMs=' "$RUNNER_TEMP/ranking-benchmark.txt"

device_model="$(adb shell getprop ro.product.model | tr -d '\r')"
device_abi="$(adb shell getprop ro.product.cpu.abi | tr -d '\r')"
device_qemu="$(adb shell getprop ro.kernel.qemu | tr -d '\r')"
python3 - "$RUNNER_TEMP/arm64-certification.json" "$physical" "$device_model" "$device_abi" "$device_qemu" "$hash" "$unified_bundle" "$RUNNER_TEMP/ranking-benchmark.txt" <<'PY'
import json, pathlib, sys
out, physical, model, abi, qemu, sha, bundle, bench_file = sys.argv[1:]
lines = pathlib.Path(bench_file).read_text().splitlines() if pathlib.Path(bench_file).is_file() else []
pathlib.Path(out).write_text(json.dumps({
    "physical_arm64_certified": physical == "true" and abi == "arm64-v8a" and qemu != "1",
    "device_model": model,
    "primary_cpu_abi": abi,
    "qemu_flag": qemu,
    "approved_ranker_sha256": sha,
    "unified_bundle_staged": bool(bundle),
    "benchmark_lines": lines,
}, indent=2) + "\n")
PY

if [[ -n "${GITHUB_STEP_SUMMARY:-}" ]]; then
  {
    echo '## Approved ranker: ARM64 APK compatibility'
    if [[ "$physical" == true ]]; then
      echo "Physical ARM64 hardware (${device_model}, ${device_abi})."
    else
      echo 'Android emulator on x86_64 with ARM64 APK translation.'
    fi
    echo '```'
    cat "$RUNNER_TEMP/ranking-benchmark.txt"
    echo '```'
  } >> "$GITHUB_STEP_SUMMARY"
fi
