#!/usr/bin/env bash
set -euo pipefail

mkdir -p build/audio-device

adb_device_online() {
  local state
  state="$(timeout --kill-after=5s 10s adb get-state 2>/dev/null | tr -d '\r' || true)"
  [[ "$state" == "device" ]]
}

capture_diagnostics() {
  if ! adb_device_online; then
    echo "::warning::Skipping adb diagnostics because emulator is offline"
    return 0
  fi
  timeout --kill-after=5s 20s adb logcat -d -t 3000 > build/audio-device/logcat.txt || true
  mkdir -p build/audio-device/studio-v3
  if timeout --kill-after=5s 15s adb shell test -d /data/local/tmp/aurelis-studio 2>/dev/null; then
    timeout --kill-after=5s 30s adb pull /data/local/tmp/aurelis-studio/. build/audio-device/studio-v3/ || true
  fi
}
logcat_pid=""
finalize_diagnostics() {
  if [[ -n "$logcat_pid" ]]; then
    kill "$logcat_pid" 2>/dev/null || true
    wait "$logcat_pid" 2>/dev/null || true
  fi
  capture_diagnostics
}
trap finalize_diagnostics EXIT

timeout --kill-after=5s 30s adb wait-for-device

# Stream only the Crimson navigation markers and application crash messages so
# the last completed screen remains available even if the emulator disappears.
adb logcat -v threadtime -s AurelisCrimsonTest:I AndroidRuntime:E > build/audio-device/crimson-navigation.txt 2>&1 &
logcat_pid=$!

# A slow software-rendered emulator can raise "Pixel Launcher isn't responding" over the app, which
# hides it from the UI tests. Suppress system error dialogs (emulators only) and restart the launcher
# to dismiss one that is already on screen.
if [[ "$(timeout --kill-after=5s 10s adb get-serialno | tr -d '\r')" == emulator-* ]]; then
  timeout --kill-after=5s 15s adb shell settings put global hide_error_dialogs 1
  timeout --kill-after=5s 15s adb shell am force-stop com.google.android.apps.nexuslauncher || true
fi

timeout --kill-after=5s 15s adb shell rm -rf /data/local/tmp/aurelis-studio
{
  timeout --kill-after=5s 15s adb shell getprop ro.product.model
  timeout --kill-after=5s 15s adb shell getprop ro.build.version.sdk
  timeout --kill-after=5s 15s adb shell getprop ro.product.cpu.abilist
} | tee build/audio-device/device.txt

if ! tr -d '\r' < build/audio-device/device.txt | tail -n 1 | grep -Eq '(^|,)arm64-v8a(,|$)'; then
  echo "::error::The emulator image does not advertise arm64-v8a support"
  exit 1
fi

classes=com.music.aurelis.LocalAutomixAudioInstrumentedTest,com.music.aurelis.NativeAutomixBindingsInstrumentedTest,com.music.aurelis.SettingsNavigationInstrumentedTest,com.music.aurelis.intelligence.UnifiedIntelligenceFacadeTest

# Release any 4 GiB Gradle build daemon left over from APK assembly so the host has headroom for QEMU + SwiftShader.
./gradlew --stop >/dev/null 2>&1 || true

run_connected_tests() {
  timeout --kill-after=15s 9m ./gradlew :app:connectedDevDebugAndroidTest --no-daemon --build-cache \
    -Dorg.gradle.jvmargs=-Xmx1536m -Paurelis.abis=arm64-v8a \
    "-Pandroid.testInstrumentationRunnerArguments.class=$classes"
}

has_recorded_test_failures() {
  python3 - <<'PYTHON'
from pathlib import Path
import sys
import xml.etree.ElementTree as ET

results_dir = Path("app/build/outputs/androidTest-results/connected")
if not results_dir.exists():
    sys.exit(1)

for report in results_dir.rglob("TEST-*.xml"):
    try:
        root = ET.parse(report).getroot()
    except ET.ParseError:
        continue
    infra_markers = (
        "device offline",
        "not found",
        "AdbCommandRejectedException",
        "ShellCommandUnresponsiveException",
        "Test run failed to complete",
    )
    for case in root.iter("testcase"):
        for tag in ("failure", "error"):
            node = case.find(tag)
            if node is None:
                continue
            detail = f"{node.get('message', '')}\n{node.text or ''}"
            if any(marker in detail for marker in infra_markers):
                continue
            sys.exit(0)

sys.exit(1)
PYTHON
}

if ! run_connected_tests; then
  if has_recorded_test_failures; then
    exit 1
  fi
  echo "::warning::connectedDevDebugAndroidTest failed without recorded test assertions (possible transient adb/emulator drop); checking emulator recovery before retrying once"
  timeout --kill-after=5s 30s adb wait-for-device || true
  if ! adb_device_online; then
    echo "::error::Emulator did not recover after transient drop"
    exit 1
  fi
  timeout --kill-after=5s 15s adb shell rm -rf /data/local/tmp/aurelis-studio || true
  run_connected_tests
fi

for screenshot in 01-overview-paused 02-resources 05-overview-active settings-01-home settings-02-lock-screen settings-03-fonts; do
  if ! timeout --kill-after=5s 15s adb shell test -s "/data/local/tmp/aurelis-studio/${screenshot}.png"; then
    echo "::error::Missing Settings or Studio screen capture: ${screenshot}.png"
    exit 1
  fi
done

# Each of the three existing palette sequences must still produce all five captures.
for palette in light dark amoled; do
  for screen in home explore radio library search; do
    screenshot="crimson-${palette}-${screen}"
    if ! timeout --kill-after=5s 15s adb shell test -s "/data/local/tmp/aurelis-studio/${screenshot}.png"; then
      echo "::error::Missing Crimson screen capture: ${screenshot}.png"
      exit 1
    fi
  done
done

timeout --kill-after=5s 20s adb logcat -d -s AurelisQueueBench:I | tee build/audio-device/queue-benchmark.txt

python3 - <<'PYTHON'
from pathlib import Path
import xml.etree.ElementTree as ET

expected = {
    "measuresStandbyQueuePreparation",
    "localWavCanBeReadAndReplacementGetsANewRevision",
    "savedPairRestoresWhileTheDecoderIsBusy",
    "playbackServiceAdvancesThroughLocalWav",
    "beatAndVocalAnalyzerNativeMethodsResolve",
    "loopMixRendererNativeMethodsResolve",
    "optionalDsdAndBitPerfectLibrariesLoad",
    "opensAndClosesSettingsWithLiquidGlass",
    "navigatesCrimsonScreensInLightPalette",
    "navigatesCrimsonScreensInDarkPalette",
    "navigatesCrimsonScreensInAmoledPalette",
    "opensIntelligenceWithoutStartingDownload",
    "unifiedFacadeWrapsAsiAndNeverFabricatesStudentReadiness",
    "unifiedFacadeRanksLyricsAndMusicProvidersDynamically",
    "unifiedFacadeTracksConsumerLanesWithinThreadBudget",
    "correctsAndDeletesIndividualIntelligenceMemories",
    "showsLocalMusicInsideLibraryWithoutSecondSearch",
}
passed = set()
for report in Path("app/build/outputs/androidTest-results/connected").rglob("TEST-*.xml"):
    for case in ET.parse(report).iter("testcase"):
        if all(case.find(tag) is None for tag in ("failure", "error", "skipped")):
            passed.add(case.get("name"))
missing = expected - passed
if missing:
    raise SystemExit("Missing passing Android cases: " + ", ".join(sorted(missing)))
PYTHON
