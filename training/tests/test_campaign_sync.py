import hashlib
import importlib.util
import json
import os
from pathlib import Path
import sys
import tempfile
from types import ModuleType, SimpleNamespace
import unittest
from unittest.mock import Mock, patch

KAGGLE_FILES = Path(__file__).resolve().parents[1] / "kaggle"
sys.path.insert(0, str(KAGGLE_FILES))
sdk_types = ModuleType("kagglesdk.kernels.types.kernels_api_service")
sdk_types.ApiGetKernelRequest = object
kaggle = ModuleType("kaggle")
kaggle.api = Mock(CONFIG_NAME_USER="username", config_values={"username": "owner"})
http_errors = ModuleType("requests.exceptions")
http_errors.HTTPError = type("HTTPError", (Exception,), {})
with patch.dict(sys.modules, {"kaggle": kaggle, sdk_types.__name__: sdk_types,
                              http_errors.__name__: http_errors}):
    module = importlib.util.spec_from_file_location("campaign_under_test", KAGGLE_FILES / "campaign.py")
    campaign = importlib.util.module_from_spec(module)
    module.loader.exec_module(campaign)


class CampaignSyncTests(unittest.TestCase):
    def test_complete_preparation_is_persisted_before_the_first_batch_submission(self):
        cfg = {"owner":"owner","targets":[1000],"seeds":[2601,2602,2603]}
        job = {"id":"prepare-id","ref":"owner/prepare/1","status":"RUNNING",
               "reserved_seconds":0,"spec":{"kind":"prepare","target":1000}}
        state = {"active":job,"jobs":{},"charged_gpu_seconds":1200,"phase":"prepare",
                 "dataset_level":0,"armed":True,"progress":{"automation":[]}}
        events = []
        def persist(current, message):
            self.assertEqual(current["phase"],"trial")
            self.assertIsNone(current["active"])
            self.assertIn("prepare-id", current["jobs"])
            events.append("persist")
        def launch(current, config, spec):
            self.assertEqual(events, ["persist"])
            self.assertEqual((spec["kind"],spec["device"]),("batch","cpu"))
            self.assertEqual([run["seed"] for run in spec["trials"]], [2601,2602,2603])
            self.assertEqual(spec["sources"],[job["ref"]])
            self.assertTrue(all(run["data_sha"] == "verified" for run in spec["trials"]))
            events.append("launch")
        api = Mock(CONFIG_NAME_USER="username", config_values={"username":"owner"})
        api.kernels_status.return_value.status.name = "COMPLETE"
        with patch.object(campaign,"api",api), patch.object(campaign,"require_private"), \
             patch.object(campaign,"listed_by_owner") as inventory, \
             patch.object(campaign,"fetch_outputs",return_value=({"tracks":1000},{"features.npz":"verified"})), \
             patch.object(campaign,"persist",side_effect=persist), patch.object(campaign,"launch",side_effect=launch), \
             patch.object(campaign,"CONFIG",SimpleNamespace(read_text=lambda:json.dumps(cfg))), \
             patch.object(campaign,"STATE",SimpleNamespace(read_text=lambda:json.dumps(state))), \
             patch.dict(os.environ,{"KAGGLE_API_TOKEN":"KGAT_test"}), patch.object(sys,"argv",["campaign.py","tick"]):
            campaign.main()
            api.kernels_status.assert_called_once_with(job["ref"])
            inventory.assert_not_called()
        self.assertEqual(events,["persist","launch"])

    def test_invalid_or_modified_report_cannot_progress(self):
        job = {"id":"expected","ref":"owner/prepare/1","spec":{"kind":"prepare","target":1000}}
        with tempfile.TemporaryDirectory() as folder:
            target = Path(folder)
            with patch.object(campaign,"require_private"), patch.object(campaign,"run"):
                invalid = b'{"job_id":"other"}'
                (target/"campaign_result.json").write_bytes(invalid)
                (target/"SHA256SUMS").write_text(f'{"0"*64}  campaign_result.json\n')
                with self.assertRaisesRegex(campaign.Blocked, "result SHA-256 mismatch"):
                    campaign.fetch_outputs(job,target)
                (target/"SHA256SUMS").write_text(f'{hashlib.sha256(invalid).hexdigest()}  campaign_result.json\n')
                with self.assertRaisesRegex(campaign.Blocked, "result job ID mismatch"):
                    campaign.fetch_outputs(job,target)
