"""Prepare reviewed pilot drafts for the existing measured-only dataset gate.

The review is external. Running this tool does not authorize data for publication.
"""
import argparse
import hashlib
import json
import math
from pathlib import Path
import tempfile

from schema import FEATURES, OUTPUTS, load_observations


def reviewed_row(draft, review):
    keys = {"observation_id", "recording_group", "session_group", "day_group",
            "provider", "provider_version", "features", "labels"}
    if set(draft) != keys:
        raise ValueError("Invalid pilot draft fields")
    provider = draft["provider"]
    if review["authorized_providers"].get(provider) != draft["provider_version"]:
        raise ValueError("Provider or version is absent from the authorized review")
    arm = "is_" + provider.replace("-", "_")
    provider_fields = {f["name"] for f in FEATURES if f["name"] in {
        "is_innertubex", "is_newpipe", "is_ytdlpdroid", "is_ytdlp_android",
        "is_rustypipe", "is_youtube_js", "is_youtube_explode", "is_kmep",
    }}
    if arm not in provider_fields:
        raise ValueError("Unknown provider arm")
    values = draft["features"]
    if not isinstance(values, list) or len(values) != len(FEATURES):
        raise ValueError("Expected the 64 normalized pre-attempt features")
    features = {}
    for field, value in zip(FEATURES, values):
        if isinstance(value, bool) or not isinstance(value, (int, float)) or not math.isfinite(value) or not 0 <= value <= 1:
            raise ValueError("Invalid normalized feature")
        name = field["name"]
        if name in provider_fields and value != (1 if name == arm else 0):
            raise ValueError("Provider feature does not match the authorized provider")
        features[name] = value * field["max"]
    labels = draft["labels"]
    if not isinstance(labels, list) or len(labels) != len(OUTPUTS):
        raise ValueError("Invalid outcome label vector")
    return {
        "schemaVersion": 1, "origin": "measured", "authorized": True, "observed": True,
        **{k: draft[k] for k in ("observation_id", "recording_group", "session_group", "day_group")},
        "split": review["split_by_observation"][draft["observation_id"]],
        "features": features,
        "labels": {field["name"]: value for field, value in zip(OUTPUTS, labels)},
    }


def prepare(paths, review, output):
    if review["dataset_publication_approved"] is not True:
        raise ValueError("Publication review required for the public GitHub repository")
    if output.exists():
        raise FileExistsError(output)
    with tempfile.TemporaryDirectory(dir=output.parent) as work:
        candidate = Path(work) / "reviewed.jsonl"
        with candidate.open("w", encoding="utf-8") as result:
            for path in paths:
                contents = path.read_bytes()
                digest = hashlib.sha256(contents).hexdigest()
                if digest not in review["reviewed_draft_sha256"]:
                    raise ValueError("Draft SHA-256 has not been reviewed")
                for line in contents.splitlines():
                    result.write(json.dumps(reviewed_row(json.loads(line), review), allow_nan=False) + "\n")
        load_observations(candidate)
        digest = hashlib.sha256(candidate.read_bytes()).hexdigest()
        candidate.replace(output)
    return digest


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("drafts", nargs="+", type=Path)
    parser.add_argument("--review", required=True, type=Path)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    review = json.loads(args.review.read_text(encoding="utf-8"))
    print(prepare(args.drafts, review, args.output))


if __name__ == "__main__":
    main()
