#!/usr/bin/env bash
set -euo pipefail

mkdir -p build/audio-device
trap 'adb logcat -d -t 3000 > build/audio-device/logcat.txt || true' EXIT
{
  adb shell getprop ro.product.model
  adb shell getprop ro.build.version.sdk
  adb shell getprop ro.product.cpu.abi
} | tee build/audio-device/device.txt

classes=com.music.aurelis.LocalAutomixAudioInstrumentedTest,com.music.aurelis.NativeAutomixBindingsInstrumentedTest
./gradlew :app:connectedDevDebugAndroidTest --build-cache -Paurelis.abis=x86_64 \
  "-Pandroid.testInstrumentationRunnerArguments.class=$classes"

python3 - <<'PYTHON'
from pathlib import Path
import xml.etree.ElementTree as ET

expected = {
    "localWavCanBeReadAndReplacementGetsANewRevision",
    "savedPairRestoresWhileTheDecoderIsBusy",
    "playbackServiceAdvancesThroughLocalWav",
    "beatAndVocalAnalyzerNativeMethodsResolve",
    "loopMixRendererNativeMethodsResolve",
    "optionalDsdAndBitPerfectLibrariesLoad",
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
