#!/usr/bin/env python3
"""Read-only APK ZIP inventory; never extracts or executes binaries."""
import argparse
import json
import os
import zipfile

def report(path):
    with zipfile.ZipFile(path) as archive:
        groups = {}
        abis = set()
        for item in archive.infolist():
            name = item.filename
            if name.startswith("lib/") and name.endswith(".so"):
                abi = name.split("/")[1]
                abis.add(abi)
                group = "native/" + abi
            elif name.startswith("assets/aurelis_stream_intelligence/"):
                group = "asi-data"
            elif name.startswith("assets/aurelis_models/"):
                group = "central-models"
            elif name.endswith(".dex"):
                group = "dex"
            else:
                group = "other"
            value = groups.setdefault(group, {"stored_bytes": 0, "expanded_bytes": 0, "entries": 0})
            value["stored_bytes"] += item.compress_size
            value["expanded_bytes"] += item.file_size
            value["entries"] += 1
        return {"apk_bytes": os.path.getsize(path), "abis": sorted(abis), "groups": groups,
                "note": "ZIP entry sizes, not measured installed disk use or RAM"}

if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("apk")
    parser.add_argument("--baseline")
    args = parser.parse_args()
    result = report(args.apk)
    if args.baseline:
        old = report(args.baseline)
        result["apk_delta_bytes"] = result["apk_bytes"] - old["apk_bytes"]
    print(json.dumps(result, indent=2, sort_keys=True))
