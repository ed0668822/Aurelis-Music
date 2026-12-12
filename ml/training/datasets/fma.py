"""Fetch selected members of the official FMA archives via HTTP range requests."""
import hashlib
import io
import json
import os
import re
import zipfile
from collections import defaultdict
import argparse
from pathlib import Path
from urllib.parse import urlparse

ROOT = Path("data")
MANIFEST = Path("dataset_manifest.json")
BASE = "https://os.unil.cloud.switch.ch/fma/"
LICENSE = re.compile(r"/(?:licenses/by/(?:1\.0|2\.0|2\.5|3\.0|4\.0)(?:/[a-z]{2})?|publicdomain/zero/1\.0)/?")


class RemoteFile(io.RawIOBase):
    def __init__(self, url):
        import requests
        from requests.adapters import HTTPAdapter
        from urllib3.util.retry import Retry

        self.url = url
        self.session = requests.Session()
        self.session.mount("https://", HTTPAdapter(max_retries=Retry(
            total=4, backoff_factor=1, status_forcelist=[429, 500, 502, 503, 504])))
        head = self.session.head(url, timeout=60)
        head.raise_for_status()
        self.size = int(head.headers["content-length"])
        self.pos = 0

    def tell(self):
        return self.pos

    def seek(self, offset, whence=os.SEEK_SET):
        self.pos = (0, self.pos, self.size)[whence] + offset
        return self.pos

    def read(self, n=-1):
        end = self.size if n < 0 else min(self.pos + n, self.size)
        if end <= self.pos:
            return b""
        start = self.pos
        r = self.session.get(self.url, headers={"Range": f"bytes={start}-{end-1}"}, timeout=120)
        if r.status_code != 206 or r.headers.get("Content-Range") != f"bytes {start}-{end-1}/{self.size}":
            raise IOError(f"Invalid range response for {self.url}: {r.status_code}")
        self.pos = end
        return r.content


def proportional_offsets(duration_seconds):
    """
    Selects two 10-second window starts matching Android ApprovedAcousticModel.selectWindowStarts:
    proportional 25% and 58% anchors for tracks >= 50s, falling back to [0.0, 15.0] on short clips.
    """
    import math

    if duration_seconds is None:
        return [0.0, 15.0]
    try:
        dur = float(duration_seconds)
    except (TypeError, ValueError):
        return [0.0, 15.0]
    if not math.isfinite(dur) or dur < 50.0:
        return [0.0, 15.0]
    max_start = max(dur - 11.5, 15.0)
    first = min(max(0.25 * dur - 5.0, 0.0), dur - 24.0)
    second = min(max(0.58 * dur - 5.0, first + 12.0), max_start)
    return [round(first, 2), round(second, 2)]


def select(per_genre, subset='small', excluded_artists=(), proportional_windows=False):
    import ast
    import math
    import pandas as pd

    with zipfile.ZipFile(RemoteFile(BASE + "fma_metadata.zip")) as archive:
        tracks = pd.read_csv(archive.open("fma_metadata/tracks.csv"), index_col=0, header=[0, 1], low_memory=False)
        raw = pd.read_csv(archive.open("fma_metadata/raw_tracks.csv"), index_col="track_id",
                          usecols=["track_id", "license_url", "track_url"])
    excluded = set([22774,19696,17332,9067,17198,14670,21394,11679,15495,6550,20823,14132,1433,23714,4271,15891,1977,13391,19671,19535,3228,18755,14026,14834,20475,23106,21076,22428,12347,17120,12271,2631,21484,22688,23527,6274,19803,23208,19058,13493,23212,19472,21803,19189,18673,22389,22014,20760,19692,1134,19607,11989,5798,21844,11431,19378,21081,129,21957,16630,15310,13115,19498,21287,21958,889,190,11018,19406,19164])  # Artists reserved for the earlier CED benchmark.
    excluded.update(excluded_artists)
    groups = defaultdict(list)
    if subset == "small-medium":
        inventory = tracks[tracks["set","subset"].isin(("small","medium"))]
    else:
        inventory = tracks if subset == "large" else tracks[tracks["set", "subset"] == subset]
    for tid, row in inventory.iterrows():
        if tid not in raw.index or pd.isna(row["artist", "id"]) or pd.isna(row["track", "title"]):
            continue
        if int(row["artist", "id"]) in excluded:
            continue
        license_url = urlparse(str(raw.at[tid, "license_url"]))
        if license_url.hostname != "creativecommons.org" or not LICENSE.fullmatch(license_url.path):
            continue
        tags = ast.literal_eval(row["track", "genres"])
        if not tags:
            continue
        raw_dur = row.get(("track", "duration"), None)
        dur = float(raw_dur) if raw_dur is not None and not pd.isna(raw_dur) else 30.0
        offsets = proportional_offsets(dur) if proportional_windows else [0, 15]
        entry = dict(
            id=int(tid), title=str(row["track", "title"]), artist=str(row["artist", "name"]),
            artist_id=int(row["artist", "id"]), license=license_url.geturl(),
            url=str(raw.at[tid, "track_url"]), tags=sorted(tags), offsets_seconds=offsets,
        )
        if math.isfinite(dur) and dur > 0:
            entry["duration_seconds"] = round(dur, 2)
        groups[str(row["track", "genre_top"])].append(entry)
    selected = []
    for genre, rows in sorted(groups.items()):
        artists = set()
        for row in sorted(rows, key=lambda r: hashlib.sha256(str(r["id"]).encode()).digest()):
            if subset == "small" and row["artist_id"] in artists:
                continue
            selected.append(dict(row, genre=genre))
            artists.add(row["artist_id"])
            if per_genre is not None and len(artists) == per_genre:
                break
    return selected


def _archive_spec(subset):
    if subset == "large":
        return "fma_large.zip", "fma_large"
    if subset == "small-medium":
        return "fma_medium.zip", "fma_medium"
    return "fma_small.zip", "fma_small"


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--per-genre", type=int, default=64)
    parser.add_argument("--subset", choices=("small", "small-medium", "large"), default="small")
    parser.add_argument("--proportional-offsets", action="store_true",
                        help="Use duration-proportional 25%/58% 10s windows matching Android v3")
    args = parser.parse_args()
    ROOT.mkdir(exist_ok=True)
    locked = MANIFEST.exists()
    tracks = (
        json.loads(MANIFEST.read_text())
        if locked
        else select(args.per_genre, subset=args.subset, proportional_windows=args.proportional_offsets)
    )
    if not tracks:
        raise ValueError("No eligible tracks")
    if locked and all((ROOT / f'{r["id"]:06d}.mp3').exists() for r in tracks):
        for r in tracks:
            path = ROOT / f'{r["id"]:06d}.mp3'
            if hashlib.sha256(path.read_bytes()).hexdigest() != r["sha256"]:
                raise ValueError(f"Changed recording {path.name}")
        return
    zip_name, prefix = _archive_spec(args.subset)
    with zipfile.ZipFile(RemoteFile(BASE + zip_name)) as archive:
        for row in tracks:
            tid = f'{row["id"]:06d}'
            path = ROOT / (tid + ".mp3")
            if not path.exists():
                path.write_bytes(archive.read(f"{prefix}/{tid[:3]}/{tid}.mp3"))
            digest = hashlib.sha256(path.read_bytes()).hexdigest()
            if locked and row["sha256"] != digest:
                raise ValueError(f"Changed recording {tid}")
            row["sha256"] = digest
    if not locked:
        MANIFEST.write_text(json.dumps(tracks, ensure_ascii=False, indent=2) + "\n")


if __name__ == "__main__":
    main()
