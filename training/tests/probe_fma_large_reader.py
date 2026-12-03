"""Compare accelerated FMA reads against ZipFile on licensed, real audio."""
import hashlib
import json
from pathlib import Path
import zipfile

from fma import BASE, RemoteFile
from prepare import choose_reader, name_for, remote_tracks


if __name__ == "__main__":
    rows = json.loads(Path("dataset_manifest.json").read_text())
    with zipfile.ZipFile(RemoteFile(BASE+"fma_large.zip")) as archive:
        tested, fallback = choose_reader(archive,rows,remote_tracks(archive))
        if not tested:
            raise ValueError("No licensed reference recording in the large archive")
        sample = next(row for row in rows if name_for(row) in archive.NameToInfo)
        audio = archive.read(name_for(sample))
        if not audio:
            raise ValueError("Empty real FMA recording")
        print(json.dumps({"fma_reader_probes":tested,"standard_fallback_required":fallback,
                          "verified_fixture_sha256":hashlib.sha256(audio).hexdigest()}))
