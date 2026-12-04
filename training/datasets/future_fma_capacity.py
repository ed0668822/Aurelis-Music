"""Audit available FMA Large metadata for a future campaign without decoding or training."""
from collections import Counter
import hashlib
import json
from pathlib import Path
import re
import sys
import zipfile

from fma import BASE, RemoteFile, select
from jamendo_inventory import licenses, normalized_artist

FROZEN = {
    "data_manifest.json": "a1d6351fdc1168362eece920c2d6ccc8943bd323a08be877dc6bf3d9204ce5e3",
    "partitions.json": "cd2b63ceeb1fe8da1f86f4781a9b598a486c352b8e43054bfbc14f0571d8a79d",
    "verified_sample.json": "60ff7e5d555b52d3f9520a718b4fa5f08a49519eb4bb3160f53ace26d2166f11",
}


def title_key(title):
    return re.sub(r"\W+", "", title.casefold())


def main(root):
    inputs = {}
    for filename, digest in FROZEN.items():
        path = root / filename
        payload = path.read_bytes()
        if hashlib.sha256(payload).hexdigest() != digest:
            raise ValueError(f"Unexpected frozen input: {filename}")
        inputs[filename] = json.loads(payload)
    frozen = inputs["data_manifest.json"]
    folds = inputs["partitions.json"]
    known = {row["id"] for row in frozen}
    artist_titles = {(row["artist_id"], title_key(row["title"])) for row in frozen}
    reserved = {row["artist_id"] for row in frozen if folds[str(row["id"])] != "train"}
    blocked_names = {normalized_artist(row["artist"]) for row in frozen if row["artist_id"] in reserved}
    _, names, _ = licenses((root / "audio_licenses.txt").read_text())
    for row in inputs["verified_sample.json"]:
        # Every artist in the immutable external sample stays outside training.
        blocked_names.add(normalized_artist(names[row["path"]]))
    rows = select(None, "large", reserved)
    candidates = []
    drops = Counter()
    with zipfile.ZipFile(RemoteFile(BASE + "fma_large.zip")) as archive:
        for row in rows:
            track = f"{row['id']:06d}"
            name = normalized_artist(row["artist"])
            track_key = row["artist_id"], title_key(row["title"])
            if row["id"] in known:
                drops["already_in_corpus"] += 1
            elif not name or not track_key[1] or name in blocked_names:
                drops["missing_name_or_reserved_artist"] += 1
            elif track_key in artist_titles:
                drops["repeated_artist_title"] += 1
            elif f"fma_large/{track[:3]}/{track}.mp3" not in archive.NameToInfo:
                drops["absent_from_archive_index"] += 1
            else:
                artist_titles.add(track_key)
                candidates.append(row)
    candidates.sort(key=lambda row: hashlib.sha256(f"fma-capacity-v1:{row['id']}".encode()).digest())
    encoded = json.dumps(candidates, sort_keys=True, separators=(",", ":"))
    (root / "future-candidates.json").write_text(encoded)
    print(json.dumps({
        "stage": "metadata_and_archive_index",
        "existing_recordings": len(frozen),
        "candidate_recordings": len(candidates),
        "candidate_artists": len({r["artist_id"] for r in candidates}),
        "discarded": dict(drops),
        "candidate_sha256": hashlib.sha256(encoded.encode()).hexdigest(),
        "steps_for_promotion": "Audio and duplicate fingerprint validation, then artist-disjoint split.",
        "gpu_seconds": 0,
    }, indent=2))


if __name__ == "__main__":
    main(Path(sys.argv[1]))
