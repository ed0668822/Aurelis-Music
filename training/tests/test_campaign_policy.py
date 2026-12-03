import json
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0,str(Path(__file__).resolve().parents[1]/"kaggle"))
from campaign_policy import independent_batch, next_job, phase_after, reserve
from notebook import build


class CampaignPolicyTests(unittest.TestCase):
    def setUp(self):
        self.config = json.loads(Path("training/configs/campaign.json").read_text())
        self.state = dict(phase="preflight", active=None, armed=False, charged_gpu_seconds=0,
                          dataset_level=0, experiment=0, jobs={}, progress={
                              "automation": [], "training": [], "validation": [], "integration": []})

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

    def test_independent_cpu_batch_never_replaces_an_active_gpu(self):
        self.state.update(phase="trial",dataset_level=0,experiment=0)
        active = dict(ref="owner/third/1", reserved_seconds=3600,
                      spec=dict(kind="trial",method="control",seed=2603,target=1000))
        self.state["active"] = active
        self.state["jobs"] = {"prepared": dict(spec=dict(kind="prepare",target=1000),
                                                ref="owner/prepared/1",
                                                sha256={"features.npz":"verified"})}
        spec = independent_batch(self.state,self.config)
        self.assertEqual((spec["kind"],spec["method"],spec["device"]),("batch","residual","cpu"))
        self.assertEqual([trial["seed"] for trial in spec["trials"]],self.config["seeds"])
        self.assertIs(self.state["active"],active)
        self.state["parallel"] = dict(ref="owner/residual/1")
        self.assertIsNone(independent_batch(self.state,self.config))
        del self.state["parallel"]
        for seed in self.config["seeds"]:
            self.state["jobs"][str(seed)] = dict(
                spec=dict(kind="trial", target=1000, method="residual", seed=seed),
                result=dict(epoch=24, converged=True))
        following = independent_batch(self.state,self.config)
        self.assertEqual(following["method"],"contrastive")
        self.assertEqual(self.state["experiment"],0)
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            built = build(self.config,spec,root)
            self.assertEqual(built["reserved_seconds"],0)
            for cell in json.loads((root/"campaign.ipynb").read_text())["cells"]:
                compile("".join(cell["source"]),"<batch notebook>","exec")
        self.state["jobs"]["prepared"]["spec"]["target"] = 10000
        self.state.update(dataset_level=2,active=None)
        gpu = next_job(self.state,self.config)
        self.assertEqual(gpu["device"],"cuda")
        with tempfile.TemporaryDirectory() as directory:
            built = build(self.config,gpu,Path(directory))
            self.assertEqual(built["reserved_seconds"],1200)

    def test_failed_recovery_disarms(self):
        self.state.update(phase="recover",armed=True)
        phase_after(self.state,self.config,{"spec":{"kind":"recover"}},{"resumed":False})
        self.assertFalse(self.state["armed"])
        self.assertEqual(self.state["phase"],"blocked")


if __name__ == "__main__":
    unittest.main()
