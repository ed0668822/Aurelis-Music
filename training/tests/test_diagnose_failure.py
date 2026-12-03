import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "kaggle"))
from diagnose_failure import classify, safe_probe


class FailureDiagnosticsTests(unittest.TestCase):
    def test_known_checkpoint_failure(self):
        result = classify("Traceback\nValueError: Expected one verified checkpoint.pt input")
        self.assertEqual(result["signatures"], ["parent_checkpoint_missing_or_ambiguous"])
        self.assertEqual(result["exception_types"], ["ValueError"])
        self.assertTrue(result["traceback_present"])

    def test_opaque_private_data_never_emitted(self):
        secret = "private-example-token"
        result = classify("RuntimeError: " + secret)
        self.assertNotIn(secret, str(result))
        self.assertEqual(result["signatures"], [])
        self.assertEqual(result["exception_types"], ["RuntimeError"])

    def test_missing_log_not_a_success(self):
        self.assertFalse(classify("  ")["log_available"])

    def test_exit_status_and_stage_without_command_arguments(self):
        result = classify("CalledProcessError: Command ['/private/ranking.py', 'secret'] returned non-zero exit status 1.")
        self.assertEqual(result["exit_statuses"], [1])
        self.assertEqual(result["process_stages"], ["ranking_worker"])
        self.assertNotIn("secret", str(result))

    def test_probe_summary_does_not_publish_private_fields(self):
        result = safe_probe(dict(passed=False, optimizer_steps=0, checks=[
            dict(seed=2601, passed=False, stage="data", error_type="ValueError",
                 private="not published")]))
        self.assertEqual(result["checks"][0]["stage"], "data")
        self.assertEqual(result["checks"][0]["error_type"], "ValueError")
        self.assertNotIn("private", str(result))

    def test_name_error_reports_only_known_symbols(self):
        result = classify("NameError: name 'np' is not defined")
        self.assertEqual(result["undefined_symbols"], ["np"])
        self.assertEqual(result["exception_types"], ["NameError"])
        self.assertEqual(classify("NameError: name 'private_secret' is not defined")["undefined_symbols"], [])
