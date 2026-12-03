import sys
from pathlib import Path
import unittest

sys.path.insert(0,str(Path(__file__).resolve().parents[1]/"kaggle"))
from scale_policy import approves_capacity, initial_plan, jobs_for


class ScalePolicyTests(unittest.TestCase):
    def test_freezes_balanced_without_waiting_for_the_control_or_accessing_test(self):
        cfg = dict(acceleration=dict(base=1000,next=5000,selection="balanced",comparison="wider",widths=[896]),
                   seeds=[1,2,3], legacy={"features":"owner/legacy/1"},
                   minimum_delta=.01, maximum_recall_loss=.01)
        base = dict(id="base", spec=dict(kind="prepare",target=1000), result=dict(tracks=1000),
                    ref="owner/base/1", sha256={"features.npz":"data-hash"})
        original = dict(ref="owner/pending/1",spec=dict(kind="trial",method="control",seed=3))
        state = dict(jobs={"base":base},active=original)
        for method, score in (("balanced",.497),("wider",.495)):
            for seed in cfg["seeds"]:
                key = f"{method}-{seed}"
                state["jobs"][key] = dict(id=key,ref=f"owner/{method}/1",
                    spec=dict(kind="trial",target=1000,method=method,seed=seed),
                    result=dict(converged=True,epoch=24,ndcg10=score,delta_ndcg10=score-.448,
                                baseline_ndcg10=.448,delta_recall10=.02,lower95=.015),
                    sha256={"checkpoint.pt":key})
        state["acceleration_plan"] = initial_plan(state,cfg)
        scheduled = dict(jobs_for(state,cfg))
        self.assertEqual(set(scheduled),{"evaluation","expansion"})
        self.assertEqual(scheduled["evaluation"]["checkpoint_hashes"],["balanced-1","balanced-2","balanced-3"])
        self.assertEqual(scheduled["evaluation"]["comparison_checkpoints"],["wider-1","wider-2","wider-3"])
        self.assertTrue(scheduled["expansion"]["fresh_split"])
        self.assertIs(state["active"],original)
        state.update(evaluation=scheduled["evaluation"],expansion=scheduled["expansion"])
        self.assertEqual(list(jobs_for(state,cfg)),[])


    def test_capacity_must_improve_over_parent_as_well_as_ced(self):
        cfg = {"minimum_delta":.01,"maximum_recall_loss":.01}
        result = dict(ndcg10=.50, lower95=.02, delta_ndcg10=.05,delta_recall10=.02,
                      parent_lower95=-.01,parent_delta_ndcg10=-.01,parent_delta_recall10=0.)
        self.assertFalse(approves_capacity([{"result":result}]*3,cfg))
        result.update(parent_lower95=.001,parent_delta_ndcg10=.007)
        self.assertTrue(approves_capacity([{"result":result}]*3,cfg))
