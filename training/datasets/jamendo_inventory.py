"""Budgeted, read-only source audit for an external MTG-Jamendo holdout."""
from collections import Counter
import csv
import hashlib
import json
from pathlib import Path
import re
import sys
import unicodedata
from urllib.parse import urlparse

sys.path.insert(0, str(Path(__file__).parent))
from fma import LICENSE


def licenses(text):
    accepted = {}
    names = {}
    seen = set()
    for block in re.split(r"(?m)(?=^[\t ]*\d{2}/\d+\.mp3[\t ]*$)", text):
        match = re.search(r"(?m)^\s*(\d{2}/\d+\.mp3)\s*$", block)
        if not match:
            continue
        path = match[1]
        urls = {urlparse(value) for value in re.findall(r"https?://creativecommons\.org/[^\s]+", block)}
        if path in seen:
            raise ValueError("Duplicate audio license entry")
        seen.add(path)
        if len(urls) == 1:
            url = urls.pop()
            if LICENSE.fullmatch(url.path):
                accepted[path] = url.geturl()
                matches = re.findall(r'(?m)^.* by (.+?) from Jamendo:', block)
                if len(matches) == 1:
                    names[path] = matches[0]
    return accepted, names, len(seen)


def inventory(folder):
    rights, names, listed = licenses((folder/"audio_licenses.txt").read_text())
    groups = {"validation": set(), "test": set()}
    counts = Counter()
    tag_counts = Counter()
    paths = set()
    rows = []
    with (folder/"raw_30s.tsv").open(newline="") as stream:
        lines = csv.reader(stream, delimiter="\t")
        if next(lines)[:6] != ["TRACK_ID", "ARTIST_ID", "ALBUM_ID", "PATH", "DURATION", "TAGS"]:
            raise ValueError("Unexpected Jamendo schema")
        for track, artist, album, path, duration, *tags in lines:
            if (path not in rights or not re.fullmatch(r"artist_\d+", artist)
                or not re.fullmatch(r"track_\d+", track) or not float(duration) >= 25 or not tags):
                continue
            if path in paths:
                raise ValueError("Duplicate track in Jamendo metadata")
            paths.add(path)
            artist_hash = hashlib.sha256(f"aurelis-jamendo-eval-v1:{artist}".encode()).digest()
            role = "validation" if artist_hash[0] < 128 else "test"
            counts[role] += 1
            groups[role].add(artist)
            tag_counts.update({tag.split("---")[0] for tag in tags if "---" in tag})
            rows.append([track, artist, album, path, rights[path], role])
    if groups["test"] & groups["validation"] or not all(groups.values()):
        raise ValueError("No artist-disjoint external candidate split")
    report = dict(source_revision="cafd8e20c265ed84f1e61f1c875327971f43a62f", listed_licenses=listed,
                eligible_licenses=len(rights), metadata_tracks=dict(counts),
                metadata_artists={role: len(artists) for role, artists in groups.items()},
                track_counts_by_tag_family=dict(tag_counts),
                manifest_sha256=hashlib.sha256(json.dumps(sorted(rows)).encode()).hexdigest(),
                readiness="metadata-only; verify audio and overlap with frozen FMA before qualification")
    return report, rows, names


def normalized_artist(name):
    text = unicodedata.normalize("NFKD",name.casefold())
    return "".join(c for c in text if c.isalnum())


if __name__ == "__main__":
    print(json.dumps(inventory(Path(sys.argv[1]))[0], indent=2, sort_keys=True))
