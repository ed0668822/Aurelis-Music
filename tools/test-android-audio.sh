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
trap capture_diagnostics EXIT

timeout --kill-after=5s 30s adb wait-for-device
# Suppress Android system ANR/crash popups (e.g. com.google.android.googlesdksetup)
# so background emulator services cannot cover the app window during UI tests.
timeout --kill-after=5s 15s adb shell settings put global hide_error_dialogs 1 || true
timeout --kill-after=5s 15s adb shell settings put secure anr_show_background 0 || true
timeout --kill-after=5s 15s adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null 2>&1 || true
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
  timeout --kill-after=15s 5m ./gradlew :app:connectedDevDebugAndroidTest --no-daemon --build-cache \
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
  timeout --kill-after=5s 15s adb shell settings put global hide_error_dialogs 1 || true
  timeout --kill-after=5s 15s adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null 2>&1 || true
  run_connected_tests
fi

for screenshot in 01-overview-paused 03-activity 04-profile 06-settings; do
  if ! timeout --kill-after=5s 15s adb shell test -s "/data/local/tmp/aurelis-studio/${screenshot}.png"; then
    echo "::error::Missing Studio screen capture: ${screenshot}.png"
    exit 1
  fi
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
