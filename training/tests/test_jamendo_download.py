import io
import tarfile
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "datasets"))
from jamendo_verify_sample import download_archive, index_audio_members, matched_candidates, published_audio_path, read_checksums


class ArchiveDownloadTests(unittest.TestCase):
    def test_retry_resumes_partial_transfer(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "sample.tar"
            commands = []

            def download(command, check):
                commands.append(command)
                path.write_bytes(b"partial" if len(commands) == 1 else b"complete")
                return subprocess.CompletedProcess(command, 28 if len(commands) == 1 else 0)

            with patch("jamendo_verify_sample.subprocess.run", side_effect=download), patch("jamendo_verify_sample.time.sleep"):
                download_archive("https://example.invalid/sample.tar", path)
            self.assertNotIn("--continue-at", commands[0])
            self.assertIn("--continue-at", commands[1])
            self.assertEqual(path.read_bytes(), b"complete")

    def test_range_rejection_does_not_restart_full_transfer(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "sample.tar"
            path.write_bytes(b"partial")
            with patch("jamendo_verify_sample.subprocess.run",
                       return_value=subprocess.CompletedProcess(["curl"], 33)) as run:
                with self.assertRaises(subprocess.CalledProcessError):
                    download_archive("https://example.invalid/sample.tar", path)
                self.assertEqual(run.call_count, 1)


class ArchivePathTests(unittest.TestCase):
    def test_index_matches_relative_and_prefixed_catalogue_paths(self):
        buffer = io.BytesIO()
        with tarfile.open(fileobj=buffer, mode="w") as archive:
            for name in ("20/12320.mp3", "./raw_30s/audio-low/20/45620.low.mp3",
                         "one/20/78920.mp3", "two/20/78920.mp3",
                         "../20/11120.mp3", "/20/22220.mp3", "20/99920.mp3"):
                member = tarfile.TarInfo(name)
                member.size = 3
                archive.addfile(member, io.BytesIO(b"mp3"))
            link = tarfile.TarInfo("20/33320.mp3")
            link.type = tarfile.SYMTYPE
            link.linkname = "20/12320.mp3"
            archive.addfile(link)
        buffer.seek(0)
        expected = {f"20/{number}.mp3" for number in
                    (12320, 45620, 78920, 11120, 22220, 33320, 55520)}
        with tarfile.open(fileobj=buffer, mode="r") as archive:
            index, audit = index_audio_members(archive, expected)
            self.assertEqual(set(index), {"20/12320.mp3", "20/45620.mp3"})
            self.assertEqual(audit["matched_paths"], 2)
            self.assertEqual(audit["ambiguous_paths"], 1)
            self.assertEqual(audit["missing_paths"], 4)
            self.assertEqual(archive.extractfile(index["20/45620.mp3"]).read(), b"mp3")

    def test_fallback_uses_only_present_licensed_candidates(self):
        member = tarfile.TarInfo("prefix/20/45620.mp3")
        entries = {"artist": [("track_1", "artist_1", "20/12320.mp3", "license"),
                              ("track_2", "artist_1", "20/45620.mp3", "license")]}
        result = list(matched_candidates(entries, {"20/45620.mp3": member}))
        self.assertEqual(len(result), 1)
        self.assertEqual(result[0][1], "track_2")
        self.assertIs(result[0][-1], member)

    def test_catalogue_low_quality_suffix(self):
        self.assertEqual(published_audio_path("20/1077720.mp3"),"20/1077720.low.mp3")
        with self.assertRaises(ValueError):
            published_audio_path("../20/1077720.mp3")
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder)/"checksums.txt"
            path.write_text("a"*64+" 20/1077720.low.mp3\n")
            self.assertEqual(read_checksums(path)["20/1077720.low.mp3"],"a"*64)
