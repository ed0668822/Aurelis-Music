"""Record observed GitHub Actions outcomes without mutating Kaggle decisions."""
from collections import Counter
import json
import os
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory

from campaign_policy import render


def main():
    root = Path("training")
    path = root/"status.json"
    run = int(os.environ["SOURCE_RUN"])
    kind = os.environ["SOURCE_KIND"]
    state = json.loads(path.read_text())
    campaign = state.get("two_hour_campaign")
    if not campaign:
        return
    evidence = campaign.setdefault("evidence",{})
    key = "android" if "Android compatibility" in kind else "external"
    if int(evidence.get(key,{}).get("run",0))>=run:
        return
    result = dict(run=run, conclusion=os.environ["SOURCE_CONCLUSION"])
    with TemporaryDirectory() as directory:
        if key=="external":
            fetch = subprocess.run(["gh","run","download",str(run),"-n","aurelis-external-campaign-inventory","-D",directory],
                                   stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
            sample=Path(directory)/"verified_sample.json"
            if fetch.returncode==0 and sample.is_file():
                counts=Counter(row["role"] for row in json.loads(sample.read_text()))
                result["verified_recordings"]={role:counts[role] for role in ("validation","test")}
                result["state"]="sealed" if all(counts[role]>=64 for role in ("validation","test")) and result["conclusion"]=="success" else "blocked"
            else:
                result["state"]="blocked_missing_verified_manifest"
        else:
            api=["gh","api",f"repos/{os.environ['GITHUB_REPOSITORY']}/actions/runs/{run}/jobs"]
            jobs=json.loads(subprocess.check_output(api))["jobs"]
            result.update({step["name"]:step["conclusion"] for job in jobs for step in job["steps"]
                           if "ARM64" in step["name"] or "unit tests" in step["name"]})
            result["physical_arm64"]="not_measured"
    evidence[key]=result
    path.write_text(json.dumps(state,indent=2,sort_keys=True,allow_nan=False)+"\n")
    (root/"STATUS.md").write_text(render(state))


if __name__=="__main__":
    main()
