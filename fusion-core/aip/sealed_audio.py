"""Recover only the sealed FFmpeg inputs, using at most six concurrent CDN transfers."""
from concurrent.futures import ThreadPoolExecutor
import hashlib
import os
from pathlib import Path
import re
import subprocess
import sys
import tarfile
import urllib.request

from prepare import sha

CDN = "https://cdn.freesound.org/mtg-jamendo/raw_30s/audio-low"


def length(url):
    request = urllib.request.Request(url, method="HEAD", headers={"Accept-Encoding": "identity"})
    with urllib.request.urlopen(request, timeout=45) as response:
        size = int(response.headers["Content-Length"])
    if not 0 < size < 2 * 1024**3:
        raise ValueError("Unexpected publisher archive size")
    return size


def fetch_range(url, path, begin, end, size):
    next_byte = begin
    for attempt in range(3):
        try:
            if next_byte > end:
                return
            request = urllib.request.Request(url, headers={
                "Range": f"bytes={next_byte}-{end}", "Accept-Encoding": "identity",
            })
            with urllib.request.urlopen(request, timeout=40) as response, path.open("r+b") as target:
                if response.status != 206 or response.headers.get("Content-Range") != f"bytes {next_byte}-{end}/{size}":
                    raise ValueError("Publisher refused the requested audio range")
                target.seek(next_byte)
                while next_byte <= end:
                    block = response.read(min(4 * 1024**2, end - next_byte + 1))
                    if not block:
                        raise OSError("Incomplete audio range")
                    target.write(block)
                    next_byte += len(block)
            return
        except OSError:
            if attempt == 2:
                raise


def recover(folder, rows, index_audio_members, read_checksums):
    selected = {}
    for row in rows:
        if not re.fullmatch(r"track_\d+", row["track"]) or not re.fullmatch(r"\d{2}/\d+\.mp3", row["path"]):
            raise ValueError("Invalid path in the sealed catalogue")
        archive = f"raw_30s_audio-low-{row['path'][:2]}.tar"
        selected.setdefault(archive, []).append(row)
    checksums = read_checksums(folder / "sha256_tars.txt")
    audio = folder / "verified_audio"
    audio.mkdir(exist_ok=True)
    with ThreadPoolExecutor(max_workers=6) as pool:
        futures = {}
        for name in selected:
            url = f"{CDN}/{name}"
            path = folder / name
            try:
                size = length(url)
            except (TypeError, OSError, ValueError):
                futures[name] = [pool.submit(recover_sequential, url, path)]
                continue
            with path.open("wb") as file:
                file.truncate(size)
            midpoint = size // 2
            futures[name] = [pool.submit(fetch_range, url, path, 0, midpoint - 1, size),
                             pool.submit(fetch_range, url, path, midpoint, size - 1, size)]
        for name, wanted in selected.items():
            path = folder / name
            errors = [job.exception() for job in futures[name]]
            if any(errors):
                path.unlink(missing_ok=True)
                recover_sequential(f"{CDN}/{name}", path)
            if sha(path) != checksums[name]:
                raise ValueError(f"Publisher archive SHA-256 mismatch: {name}")
            with tarfile.open(path) as archive:
                members, _ = index_audio_members(archive, {item["path"] for item in wanted})
                for row in wanted:
                    with archive.extractfile(members[row["path"]]) as member:
                        content = member.read()
                    if hashlib.sha256(content).hexdigest() != row["sha256"]:
                        raise ValueError("Sealed recording SHA-256 mismatch")
                    (audio / f"{row['track']}.mp3").write_bytes(content)
            path.unlink()
            print(f"Verified {name}: {len(wanted)} sealed tracks", file=sys.stderr, flush=True)


def recover_sequential(url, target: Path):
    subprocess.run(["curl", "-fsSL", "--connect-timeout", "30", "--max-time", "1100",
                    "--retry", "1", "-o", str(target), url], check=True)
