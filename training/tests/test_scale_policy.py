import sys
from pathlib import Path
import unittest

sys.path.insert(0,str(Path(__file__).resolve().parents[1]/"kaggle"))
from scale_policy import approves_capacity, finished_campaign_capacity, holdout, initial_plan, jobs_for, stage_status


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

    def test_terminal_capacity_notebook_does_not_block_context_or_requeue(self):
        cfg = dict(acceleration=dict(base=1000,next=5000,selection="balanced",widths=[896,1792]),
                   seeds=[2601],minimum_delta=.01,maximum_recall_loss=.01,
                   legacy={"features":"owner/legacy/1"})
        state = dict(armed=True,phase="trial",context={"ref":"owner/context/1"},
                     acceleration_plan={"base":"base","selected":["parent"]},
                     progress={"training":[],"validation":[]},
                     jobs={
                         "base":dict(id="base", spec=dict(kind="prepare",target=1000),
                                     result=dict(tracks=1000),ref="owner/base/1"),
                         "expansion":dict(id="expansion", spec=dict(kind="prepare",purpose="fresh-expansion"),
                                          result=dict(tracks=5000,ready=True),ref="owner/expansion/1",
                                          sha256={"features.npz":"data"}),
                         "parent":dict(id="parent", spec=dict(kind="trial",seed=2601),
                                       ref="owner/warm/1",sha256={"checkpoint.pt":"checkpoint"}),
                         "heldout":dict(spec=dict(kind="final",purpose="balanced-base"),result=dict(passed=True)),
                     })
        # A batch at the first width may fail while the unrelated context job is still active.
        spec = dict(jobs_for(state,cfg))["parallel"]
        state["parallel_failure"] = dict(spec=spec,status="ERROR")
        self.assertEqual(list(jobs_for(state,cfg)),[])
        stage_status(state,cfg)
        self.assertTrue(state["armed"])
        state["context"] = None
        stage_status(state,cfg)
        self.assertEqual(state["phase"],"complete")
        self.assertFalse(state["armed"])
        self.assertIn("ERROR",state["reason"])
        state["parallel_failure"]["id"] = "failed"
        cfg["capacity_recovery"] = dict(failed_id="failed",tracks=5000,width=896)
        self.assertTrue(finished_campaign_capacity(state,cfg))
        repaired = dict(jobs_for(state,cfg))["parallel"]
        self.assertEqual(repaired["replaces_terminal_job"],"failed")
        state["parallel_failure"] = dict(id="repair",spec=repaired,status="ERROR")
        self.assertFalse(finished_campaign_capacity(state,cfg))
        self.assertEqual(list(jobs_for(state,cfg)),[])

    def test_expanded_holdout_freezes_parent_checkpoints_with_each_seed(self):
        data = dict(ref="owner/fresh/1",result=dict(tracks=3174),sha256={"features.npz":"data"})
        candidates = [dict(ref="owner/expanded/1",sha256={"checkpoint.pt":f"expanded-{seed}"})
                      for seed in (2601,2602,2603)]
        parents = [dict(ref="owner/balanced/1",sha256={"checkpoint.pt":f"parent-{seed}"})
                   for seed in (2601,2602,2603)]
        spec = holdout({},data,candidates,"expanded-ranking",parents)
        self.assertEqual(spec["sources"],["owner/fresh/1","owner/expanded/1","owner/balanced/1"])
        self.assertEqual(spec["parent_checkpoints"],["parent-2601","parent-2602","parent-2603"])
        self.assertEqual(spec["checkpoint_hashes"],["expanded-2601","expanded-2602","expanded-2603"])
