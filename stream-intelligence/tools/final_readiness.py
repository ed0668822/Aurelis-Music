"""Compare protected central files with historical or explicitly reviewed blobs."""
import json
from pathlib import Path
import subprocess

root = Path(__file__).resolve().parents[2]
exceptions = {"app/build.gradle.kts", "app/src/main/java/com/music/aurelis/playback/PlaybackService.kt"}

def read_tsv(name, columns):
    rows = {}
    for line in (root / "docs/asi" / name).read_text().splitlines():
        if not line or line.startswith("#"):
            continue
        parts = line.split("\t")
        if len(parts) != columns or parts[-1] in rows:
            raise ValueError(f"Invalid or duplicate row in {name}")
        rows[parts[-1]] = parts[:-1]
    return rows

def blob(path):
    result = subprocess.run(["git", "rev-parse", "--verify", f"HEAD:{path}"], cwd=root,
                            text=True, capture_output=True)
    return result.stdout.strip() if result.returncode == 0 else None

baseline = read_tsv("protected-baseline.tsv", 2)
reviews = read_tsv("protected-reviewed.tsv", 4)
changed = []
reviewed = []
checked = 0
for path, (original, current, reason) in reviews.items():
    if path not in baseline or baseline[path] != [original] or path in exceptions or not reason:
        raise ValueError(f"Invalid protected review: {path}")
    if len(current) != 40 or any(c not in "0123456789abcdef" for c in current):
        raise ValueError(f"Invalid reviewed blob: {path}")
for path, (original,) in baseline.items():
    if path in exceptions:
        continue
    checked += 1
    actual = blob(path)
    expected = reviews[path][1] if path in reviews else original
    if actual != expected:
        changed.append({"path": path, "expected": expected, "actual": actual})
    elif path in reviews:
        reviewed.append({"path": path, "sha": actual, "reason": reviews[path][2]})
print(json.dumps({
    "central_protected_files_checked": checked,
    "reviewed_changes": reviewed,
    "existing_explicit_exceptions": sorted(exceptions),
    "unexpected_changes": changed,
    "production_approved": False,
    "remaining": ["authorized provider backends", "real dataset and trained ONNX",
                  "actual playback bindings", "authenticated Vercel deployment",
                  "physical ARM64 tests and user approval"],
}, indent=2))
if changed:
    raise SystemExit(1)
