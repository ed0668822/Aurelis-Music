import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "datasets"))
from jamendo_verify_sample import download_archive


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
