"""Verify one budgeted shard against the frozen FMA catalogue."""
from collections import defaultdict
import hashlib
import json
from pathlib import Path
import subprocess
import sys
import tarfile

from jamendo_inventory import inventory, normalized_artist


def sha(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream,"sha256").hexdigest()


def main(folder, fma):
    report, rows, names = inventory(folder)
    frozen = json.loads(fma.read_text())
    old_names = {normalized_artist(row["artist"]) for row in frozen}
    old_audio = {row["sha256"] for row in frozen}
    fingerprints = {row["fingerprint"] for row in frozen}
    groups = defaultdict(lambda: defaultdict(dict))
    for track,artist,album,path,license_url,role in sorted(rows):
        name = normalized_artist(names.get(path,""))
        if name and name not in old_names:
            groups[path[:2]][role].setdefault(name,(track,artist,path,license_url))
    prefix, roles = max(sorted(groups.items()),
        key=lambda item:min(len(item[1][role]) for role in ("validation","test")))
    archive = f"raw_30s_audio-low-{prefix}.tar"
    sums = dict((parts[1],parts[0]) for parts in
                (line.split() for line in (folder/"sha256_tars.txt").read_text().splitlines()))
    destination = folder/archive
    address = f"https://cdn.freesound.org/mtg-jamendo/raw_30s/audio-low/{archive}"
    subprocess.run(["curl","-fsSL","--retry","2","--max-time","540",address,"-o",str(destination)],check=True)
    if sha(destination) != sums[archive]:
        raise ValueError("MTG-Jamendo archive differs from the published SHA-256")
    rows = []
    counts = {}
    seen = set()
    with tarfile.open(destination) as tar:
        for role in ("validation","test"):
            counts[role] = 0
            for name,(track,artist,path,license_url) in sorted(roles[role].items()):
                if counts[role] == 32:
                    break
                if name in seen:
                    continue
                source = tar.extractfile(path)
                if source is None:
                    raise ValueError("Unexpected non-audio archive member")
                with source:
                    audio = source.read()
                binary = hashlib.sha256(audio).hexdigest()
                if binary in old_audio:
                    continue
                args = ["ffmpeg","-nostdin","-v","error","-t","30","-i","pipe:0"]
                fp = subprocess.run([*args,"-f","chromaprint","-fp_format","raw","pipe:1"],
                                    input=audio,capture_output=True,timeout=20)
                if fp.returncode or len(fp.stdout)<320:
                    continue
                key = hashlib.sha256(fp.stdout).hexdigest()
                if key in fingerprints:
                    continue
                clip = subprocess.run([*args,"-ac","1","-ar","16000","-f","f32le","pipe:1"],
                                      input=audio,capture_output=True,timeout=20)
                if clip.returncode or len(clip.stdout) < 25*16000*4:
                    continue
                fingerprints.add(key)
                old_audio.add(binary)
                seen.add(name)
                counts[role] += 1
                rows.append(dict(track=track,artist=artist,path=path,license=license_url,role=role,
                                 sha256=binary,fingerprint=key,offsets_seconds=[0,15]))
    if not all(counts.values()):
        raise ValueError("No verified audio in one of the external cohorts")
    content = json.dumps(rows,sort_keys=True)
    (folder/"verified_sample.json").write_text(content)
    print(json.dumps(dict(source_revision=report["source_revision"],archive=archive,
                          archive_sha256=sums[archive],verified_audio=counts,
                          sample_sha256=hashlib.sha256(content.encode()).hexdigest(),
                          overlap_screen="normalized artist and exact audio/fingerprint; aliases and near duplicates unverified"),
                     indent=2))


if __name__ == "__main__":
    main(Path(sys.argv[1]),Path(sys.argv[2]))
