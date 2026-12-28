"""Run only in a clean GitHub Actions emulator after the existing DevDebug suite."""
import hashlib
import json
import math
import os
import re
import struct
import subprocess
import sys
import time
import wave
import xml.etree.ElementTree as ET
from pathlib import Path

PKG = "com.music.aurelis"
HOME = "/data/user/0/" + PKG
MAIN = PKG + "/.MainActivity"
MODE = sys.argv[1]
OUT = Path("build/audio-device")
OUT.mkdir(parents=True, exist_ok=True)

def adb(*args):
    return subprocess.check_output(["adb", *args], timeout=100).decode().strip()

def shell(command):
    return adb("shell", command)

def install(which, update=False):
    apk = Path("build/official", which, "Aurelis Music V2.2_arm64-v8a.apk")
    print(MODE, which, hashlib.sha256(apk.read_bytes()).hexdigest(), flush=True)
    result = adb("install", *(["-r"] if update else []), "-g", str(apk))
    assert "Success" in result, result
    descriptor = shell("dumpsys package " + PKG)
    expected = 1300 if which == "previous" else 1000 + int(os.environ["GITHUB_RUN_NUMBER"])
    assert re.search(r"versionCode=" + str(expected) + r"\b", descriptor)
    print("Installed", PKG, expected, "in-place" if update else "fresh", flush=True)

def start(tag):
    result = shell("am start -W -n " + MAIN)
    assert "Status: ok" in result, result
    time.sleep(8)
    activities = shell("dumpsys activity activities")
    active = [line for line in activities.splitlines()
              if "ResumedActivity" in line and PKG + "/" in line and ".MainActivity" in line]
    assert active, "MainActivity not resumed"
    print(tag, active[0].strip(), flush=True)

assert os.environ.get("GITHUB_ACTIONS") == "true" and os.environ.get("RUNNER_ENVIRONMENT","github-hosted") == "github-hosted"
assert MODE in ("fresh","upgrade") and adb("get-serialno").startswith("emulator-")
assert shell("getprop ro.kernel.qemu") == "1" or shell("getprop ro.boot.qemu") == "1"
assert "package:" + PKG not in shell("pm list packages --user 0").splitlines()
# Isolate before installing. No sign-in or online provider use in this test.
shell("cmd connectivity airplane-mode enable")
shell("svc data disable")
shell("svc wifi disable")
time.sleep(4)
assert shell("settings get global airplane_mode_on") == "1"
assert not re.search(r"^default .*dev (?:wlan|eth|rmnet)", shell("ip route show table all"), re.M)
if MODE == "fresh":
    install("candidate")
    start("Fresh signed candidate")
    sys.exit(0)

# The Google APIs userdebug emulator allows inspecting our own synthetic fixture
# without making the signed application debuggable or changing its manifest.
adb("root")
time.sleep(3)
adb("wait-for-device")
assert shell("id -u") == "0"
install("previous")
uid = shell("stat -c %u " + HOME)
assert uid.isdigit() and int(uid) >= 10000
prefs = HOME + "/shared_prefs"
shell("mkdir -p " + prefs + " && chown " + uid + ":" + uid + " " + prefs)
playlist = [{"id":"qa-local","title":"Aurelis QA","songs":[{"videoId":"fixture001","title":"Tone","artist":"QA"}]}]
fixture = {
    "aurelis_settings":{"onboarding_complete":True,"share_usage_data":False,"skip_silence":False},
    "aurelis_local_profile":{"display_name":"AurelisQA"},
    "aurelis_local_playlists":{"playlists_json":json.dumps(playlist,separators=(",",":"))},
}
for name, fields in fixture.items():
    doc = ET.Element("map")
    for key, value in fields.items():
        if isinstance(value,bool):
            ET.SubElement(doc,"boolean",name=key,value=str(value).lower())
        else:
            ET.SubElement(doc,"string",name=key).text=value
    path = prefs + "/" + name + ".xml"
    assert shell("if [ -e "+path+" ]; then echo occupied; fi") == ""
    tmp = Path(os.environ["RUNNER_TEMP"], "qa-pref.xml")
    ET.ElementTree(doc).write(tmp,encoding="utf-8",xml_declaration=True)
    adb("push",str(tmp),path)
    shell("chown "+uid+":"+uid+" "+path+" && chmod 600 "+path)
shell("restorecon -R " + prefs)

def snapshot(tag):
    assert shell("stat -c %u " + HOME) == uid
    for name, fields in fixture.items():
        tree = ET.fromstring(shell("cat "+prefs+"/"+name+".xml"))
        for key,value in fields.items():
            entry = tree.find("./*[@name='"+key+"']")
            assert entry is not None, (tag,key)
            if isinstance(value,bool):
                assert entry.get("value") == str(value).lower(), key
            else:
                assert entry.text == value, key
    monthly = shell("ls "+HOME+"/files/listening/*.json").splitlines()
    assert monthly
    sums = {}
    total = 0
    for file in monthly:
        assert re.fullmatch(HOME+r"/files/listening/\d{4}-\d{2}\.json",file)
        raw = shell("cat "+file)
        data = json.loads(raw)
        assert data.get("version",1)==1
        total += sum(data["days"].values())
        sums[file] = hashlib.sha256(raw.encode()).hexdigest()
    assert total >= 25000, total
    evidence = dict(uid=uid, ms=total, monthly=sums, profile=True, settings=True, library=True)
    (OUT/("official-"+tag+".json")).write_text(json.dumps(evidence))
    print(tag, evidence, flush=True)
    return evidence

start("Previous release")
tone = Path(os.environ["RUNNER_TEMP"],"aurelis-qa.wav")
with wave.open(str(tone),"wb") as wav:
    wav.setparams((1,2,16000,0,"NONE",""))
    second=b"".join(struct.pack("<h",int(12000*math.sin(i*math.tau*330/16000))) for i in range(16000))
    wav.writeframes(second*100)
adb("push",str(tone),"/sdcard/Music/aurelis-qa.wav")
shell("am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Music/aurelis-qa.wav")
for attempt in range(12):
    time.sleep(2)
    row = shell("content query --uri content://media/external/audio/media --projection _id:_display_name")
    match = re.search(r"_id=(\d+), _display_name=aurelis-qa\.wav",row)
    if match: break
assert match, "Missing synthetic MediaStore item"
shell("am start -W -a android.intent.action.VIEW -d content://media/external/audio/media/"+match[1]+" -t audio/wav -n "+MAIN)
time.sleep(45)
sessions=shell("dumpsys media_session")
assert any(b.startswith(PKG+"\n") and "state=PLAYING" in b for b in re.split(r"(?m)^\s*package=",sessions)[1:])
shell("input keyevent KEYCODE_MEDIA_PAUSE")
time.sleep(8)
shell("am force-stop "+PKG)
before = snapshot("before")
install("candidate",update=True)
assert snapshot("installed")==before
start("Updated release")
assert snapshot("reopened")==before
print("PASS signed upgrade, same UID, monthly bytes, counters, local profile, settings and playlist")
