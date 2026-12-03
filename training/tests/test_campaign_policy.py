import json
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0,str(Path(__file__).resolve().parents[1]/"kaggle"))
from campaign_policy import next_job, phase_after, reserve
from notebook import build


class CampaignPolicyTests(unittest.TestCase):
    def setUp(self):
        self.config = json.loads(Path("training/configs/campaign.json").read_text())
        self.state = json.loads(Path("training/status.json").read_text())

    def test_reservation_respects_both_limits(self):
        self.assertFalse(reserve(self.config,self.state,10800,1))
        self.assertTrue(reserve(self.config,self.state,12000,1200))
        self.assertFalse(reserve(self.config,self.state,12000,1201))
        self.state["charged_gpu_seconds"] = 97100
        self.assertFalse(reserve(self.config,self.state,108000,101))
        self.assertTrue(reserve(self.config,self.state,108000,100))

    def test_verified_recovery_plans_a_cpu_job(self):
        self.state["phase"] = "recover"
        job = {"spec":next_job(self.state,self.config)}
        self.assertEqual(job["spec"]["input_hash"],self.config["legacy"]["sha256"])
        phase_after(self.state,self.config,job,{"resumed":True})
        spec = next_job(self.state,self.config)
        self.assertEqual((spec["kind"],spec["target"]),("prepare",1000))
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            first = build(self.config,spec,root)
            second = build(self.config,spec,root)
            self.assertEqual(first["id"],second["id"])
            self.assertEqual(first["reserved_seconds"],0)
            meta = json.loads((root/"kernel-metadata.json").read_text())
            self.assertIs(meta["is_private"],True)
            self.assertIs(meta["enable_gpu"],False)
            for cell in json.loads((root/"campaign.ipynb").read_text())["cells"]:
                compile("".join(cell["source"]),"<notebook>","exec")

    def test_expansion_is_incremental_and_keeps_private_parent(self):
        self.state.update(phase="prepare",dataset_level=1)
        self.state["jobs"]["old"] = dict(spec={"kind":"prepare","target":1000},
                                         result={"tracks":1000},ref="owner/old/1",
                                         sha256={"features.npz":"verified"})
        spec = next_job(self.state,self.config)
        self.assertEqual(spec["target"],2000)
        self.assertEqual(spec["sources"][-1],"owner/old/1")
        phase_after(self.state,self.config,{"spec":spec},{"tracks":2000})
        self.assertEqual(self.state["phase"],"prepare")

    def test_failed_recovery_disarms(self):
        self.state.update(phase="recover",armed=True)
        phase_after(self.state,self.config,{"spec":{"kind":"recover"}},{"resumed":False})
        self.assertFalse(self.state["armed"])
        self.assertEqual(self.state["phase"],"blocked")


if __name__ == "__main__":
    unittest.main()
