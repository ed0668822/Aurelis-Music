#!/usr/bin/env bash
set -euo pipefail

mkdir -p build/audio-device
capture_diagnostics() {
  adb logcat -d -t 3000 > build/audio-device/logcat.txt || true
  mkdir -p build/audio-device/studio-v3
  if adb shell test -d /data/local/tmp/aurelis-studio; then
    adb pull /data/local/tmp/aurelis-studio/. build/audio-device/studio-v3/ || true
  fi
}
trap capture_diagnostics EXIT
adb shell rm -rf /data/local/tmp/aurelis-studio
{
  adb shell getprop ro.product.model
  adb shell getprop ro.build.version.sdk
  adb shell getprop ro.product.cpu.abilist
} | tee build/audio-device/device.txt

if ! tr -d '\r' < build/audio-device/device.txt | tail -n 1 | grep -Eq '(^|,)arm64-v8a(,|$)'; then
  echo "::error::The emulator image does not advertise arm64-v8a support"
  exit 1
fi

classes=com.music.aurelis.LocalAutomixAudioInstrumentedTest,com.music.aurelis.NativeAutomixBindingsInstrumentedTest,com.music.aurelis.SettingsNavigationInstrumentedTest,com.music.aurelis.intelligence.UnifiedIntelligenceFacadeTest
timeout --kill-after=15s 5m ./gradlew :app:connectedDevDebugAndroidTest --build-cache -Paurelis.abis=arm64-v8a \
  "-Pandroid.testInstrumentationRunnerArguments.class=$classes"

for screenshot in 01-overview-paused 03-activity 04-profile 06-settings; do
  if ! adb shell test -s "/data/local/tmp/aurelis-studio/${screenshot}.png"; then
    echo "::error::Missing Studio screen capture: ${screenshot}.png"
    exit 1
  fi
done

adb logcat -d -s AurelisQueueBench:I | tee build/audio-device/queue-benchmark.txt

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
