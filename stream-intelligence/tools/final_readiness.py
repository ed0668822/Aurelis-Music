import json
from pathlib import Path
import subprocess
root=Path(__file__).resolve().parents[2]
exceptions={"app/build.gradle.kts","app/src/main/java/com/music/aurelis/playback/PlaybackService.kt"}
checked=0
changed=[]
for line in (root/"docs/asi/protected-baseline.tsv").read_text().splitlines():
    if "\t" not in line: continue
    sha,path=line.split("\t",1)
    if path in exceptions: continue
    checked+=1
    if subprocess.check_output(["git","rev-parse",f"HEAD:{path}"],cwd=root,text=True).strip()!=sha: changed.append(path)
print(json.dumps({"central_protected_files_checked":checked,"unexpected_changes":changed,"production_approved":False,
    "remaining":["authorized provider backends","real dataset and trained ONNX","actual playback bindings","authenticated Vercel deployment","physical ARM64 tests and user approval"]},indent=2))
if changed: raise SystemExit(1)
