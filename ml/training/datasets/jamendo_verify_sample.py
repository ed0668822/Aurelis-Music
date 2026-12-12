"""Verify a bounded multi-shard independent sample against the frozen FMA catalogue."""
from collections import defaultdict
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timezone
from itertools import batched
import os
import hashlib
import csv
import json
from pathlib import Path, PurePosixPath
import re
import subprocess
import sys
import tarfile
import time

from jamendo_inventory import inventory, normalized_artist


def sha(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream,"sha256").hexdigest()


def download_archive(address, destination, attempts=3):
    """Resume interrupted transfers rather than downloading the verified shard again."""
    for attempt in range(attempts):
        command = ["curl", "-fsSL", "--connect-timeout", "30", "--max-time", "600"]
        if destination.exists() and destination.stat().st_size:
            command += ["--continue-at", "-"]
        command += [address, "-o", str(destination)]
        result = subprocess.run(command, check=False)
        if result.returncode == 0:
            return
        # No fallback to an unverified mirror or to an unchecked partial file.
        # A server that refuses byte ranges requires explicit operator review.
        if result.returncode not in {6, 7, 18, 22, 28, 52, 55, 56} or attempt + 1 == attempts:
            result.check_returncode()
        time.sleep(5 * (attempt + 1))


SAMPLE_PER_ROLE = 64
MAX_SHARDS = 15
AUDIO_PATH = re.compile(r"\d{2}/\d+(?:\.low)?\.mp3\Z")


def published_audio_path(path):
    if not re.fullmatch(r"\d{2}/\d+\.mp3", path):
        raise ValueError("Unexpected catalogue path")
    return path.removesuffix(".mp3") + ".low.mp3"


def read_checksums(path):
    checksums = {}
    for line in path.read_text().splitlines():
        digest, name = line.split()
        if not re.fullmatch(r"[a-f0-9]{64}", digest) or name in checksums:
            raise ValueError("Invalid published checksum list")
        checksums[name] = digest
    return checksums


def index_audio_members(tar, expected_paths):
    """Match exact catalogue suffixes within the verified archive, never extract paths."""
    matched = {}
    ambiguous = set()
    regular_audio = 0
    examples = []
    for member in tar:
        if not member.isfile() or member.size <= 0:
            continue
        path = PurePosixPath(member.name)
        if path.is_absolute() or ".." in path.parts or len(path.parts) < 2:
            continue
        suffix = "/".join(path.parts[-2:])
        if not AUDIO_PATH.fullmatch(suffix):
            continue
        regular_audio += 1
        if len(examples) < 5:
            examples.append(member.name)
        suffix = suffix.replace(".low.mp3", ".mp3")
        if suffix not in expected_paths:
            continue
        if suffix in matched or suffix in ambiguous:
            matched.pop(suffix, None)
            ambiguous.add(suffix)
        else:
            matched[suffix] = member
    return matched, {
        "regular_audio_members": regular_audio,
        "expected_paths": len(expected_paths),
        "matched_paths": len(matched),
        "ambiguous_paths": len(ambiguous),
        "missing_paths": len(expected_paths - set(matched) - ambiguous),
        "sample_member_names": examples,
    }


def matched_candidates(candidates, members):
    """Keep deterministic artist ordering; consider only licensed, unambiguous members."""
    for name, tracks in sorted(candidates.items()):
        for track, artist, path, license_url in sorted(tracks):
            if path in members:
                yield name, track, artist, path, license_url, members[path]


def main(folder, fma):
    report, catalogue, names = inventory(folder)
    frozen = json.loads(fma.read_text())
    old_names = {normalized_artist(row["artist"]) for row in frozen}
    old_audio = {row["sha256"] for row in frozen}
    fingerprints = {row["fingerprint"] for row in frozen}
    sums = read_checksums(folder/"sha256_tars.txt")
    track_sums = read_checksums(folder/"sha256_tracks.txt")
    genres = {}
    with (folder/"raw_30s.tsv").open(newline="") as stream:
        for track, artist, album, path, duration, *tags in list(csv.reader(stream, delimiter="\t"))[1:]:
            genres[path] = sorted({tag.removeprefix("genre---") for tag in tags if tag.startswith("genre---")})
    groups = defaultdict(lambda: defaultdict(lambda: defaultdict(list)))
    for track,artist,album,path,license_url,role in sorted(catalogue):
        name = normalized_artist(names.get(path,""))
        if (name and name not in old_names and genres.get(path) and
                published_audio_path(path) in track_sums):
            groups[path[:2]][role][name].append((track,artist,path,license_url))
    # Fixed ordering uses catalogue coverage only, not neural scores.
    ordered = sorted(groups.items(), key=lambda item: (-min(len(item[1][r])
                     for r in ("validation","test")), item[0]))[:MAX_SHARDS]
    rows, audits, discarded = [], [], []
    deadline = os.environ.get("AURELIS_CAMPAIGN_DEADLINE")
    def before_deadline():
        return not deadline or datetime.now(timezone.utc)<datetime.fromisoformat(deadline)
    def acquire(prefix):
        archive = f"raw_30s_audio-low-{prefix}.tar"
        path = folder/archive
        try:
            download_archive(f"https://cdn.freesound.org/mtg-jamendo/raw_30s/audio-low/{archive}",path)
            if sha(path)!=sums[archive]:
                raise ValueError("MTG-Jamendo archive differs from the published SHA-256")
        except (OSError,ValueError,subprocess.SubprocessError):
            path.unlink(missing_ok=True)
            return None
        return path
    def save():
        content=json.dumps(rows,sort_keys=True)
        (folder/"verified_sample.json").write_text(content)
        (folder/"discarded_sample.json").write_text(json.dumps(discarded,sort_keys=True))
        return content
    def groups_in_order():
        # Preserve the six previously attempted shards in the original order.
        with ThreadPoolExecutor(max_workers=3) as pool:
            for batch in batched(ordered,3):
                if not before_deadline() or all(n>=SAMPLE_PER_ROLE for n in counts.values()):
                    return
                pending=[pool.submit(acquire,prefix) for prefix,_ in batch]
                for (prefix,roles),future in zip(batch,pending,strict=True):
                    yield prefix,roles,future.result()
    counts = dict(validation=0,test=0)
    seen, seen_artist_ids = set(), set()
    audio_dir = folder/"verified_audio"
    audio_dir.mkdir(exist_ok=True)
    for prefix, roles, destination in groups_in_order():
        if destination is None:
            print(json.dumps({"shard_unavailable":prefix}),flush=True)
            continue
        archive = destination.name
        if all(n>=SAMPLE_PER_ROLE for n in counts.values()):
            destination.unlink()
            continue
        expected = {entry[2] for role in ("validation","test")
                    for tracks in roles[role].values() for entry in tracks}
        with tarfile.open(destination) as tar:
            members, audit = index_audio_members(tar, expected)
            audit.update(archive=archive, archive_sha256=sums[archive],
                matched_artists={role: len({candidate[0] for candidate in
                     matched_candidates(roles[role], members)}) for role in counts},
                requested_track_present="20/1077720.mp3" in members if prefix=="20" else None)
            audits.append(audit)
            print(json.dumps({"archive_path_audit": audit}, sort_keys=True), flush=True)
            for role in ("validation","test"):
                for tracks in roles[role].values():
                    for track,artist,path,license_url in tracks:
                        if path not in members:
                            discarded.append(dict(track=track,artist=artist,path=path,license=license_url,role=role,
                                archive=archive,sha256=track_sums[published_audio_path(path)],reason="missing_or_ambiguous_archive_path"))
                for name,track,artist,path,license_url,member in matched_candidates(roles[role], members):
                    if counts[role] >= SAMPLE_PER_ROLE:
                        break
                    entry=dict(track=track,artist=artist,path=path,license=license_url,role=role,
                               archive=archive,sha256=track_sums[published_audio_path(path)])
                    if name in seen or artist in seen_artist_ids:
                        discarded.append(dict(entry,reason="artist_already_selected"))
                        continue
                    source = tar.extractfile(member)
                    if source is None:
                        raise ValueError("Unexpected non-audio archive member")
                    with source:
                        audio = source.read()
                    binary = hashlib.sha256(audio).hexdigest()
                    if binary != track_sums[published_audio_path(path)]:
                        raise ValueError("Audio track differs from official SHA-256")
                    if binary in old_audio:
                        discarded.append(dict(entry,reason="duplicate_audio"))
                        continue
                    args = ["ffmpeg","-nostdin","-v","error","-t","30","-i","pipe:0"]
                    fp = subprocess.run([*args,"-f","chromaprint","-fp_format","raw","pipe:1"],
                                        input=audio,capture_output=True,timeout=20)
                    if fp.returncode or len(fp.stdout)<320:
                        discarded.append(dict(entry,reason="invalid_chromaprint"))
                        continue
                    key = hashlib.sha256(fp.stdout).hexdigest()
                    if key in fingerprints:
                        discarded.append(dict(entry,reason="duplicate_fingerprint"))
                        continue
                    clip = subprocess.run([*args,"-ac","1","-ar","16000","-f","f32le","pipe:1"],
                                          input=audio,capture_output=True,timeout=20)
                    if clip.returncode or len(clip.stdout) < 25*16000*4:
                        discarded.append(dict(entry,reason="invalid_or_short_decode"))
                        continue
                    fingerprints.add(key)
                    old_audio.add(binary)
                    seen.add(name)
                    seen_artist_ids.add(artist)
                    counts[role] += 1
                    (audio_dir/f"{track}.mp3").write_bytes(audio)
                    rows.append(dict(track=track,artist=artist,path=path,license=license_url,role=role,
                                     genres=genres[path],sha256=binary,fingerprint=key,offsets_seconds=[0,15]))
        destination.unlink()
        save()
        print(json.dumps({"verified_audio_so_far":counts}),flush=True)
    content = save()
    if any(n != SAMPLE_PER_ROLE for n in counts.values()):
        print(json.dumps({"status":"blocked","verified_audio":counts,"minimum":SAMPLE_PER_ROLE}),flush=True)
        raise ValueError("Insufficient verified audio: " + json.dumps(counts, sort_keys=True))
    print(json.dumps(dict(source_revision=report["source_revision"],archives=audits,
                          verified_audio=counts,sample_sha256=hashlib.sha256(content.encode()).hexdigest(),
                          overlap_screen="normalized artist and exact audio/fingerprint; aliases and near duplicates unverified"),
                     indent=2))


if __name__ == "__main__":
    main(Path(sys.argv[1]),Path(sys.argv[2]))
