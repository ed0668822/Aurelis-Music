import sys
from pathlib import Path
import unittest

sys.path.insert(0,str(Path(__file__).resolve().parents[1]/"kaggle"))
from scale_policy import approves_capacity, finished_campaign_capacity, holdout, initial_plan, jobs_for, stage_status, low_rate_job, refinement_passes, verify_refinement, intensive_jobs, intensive_time_available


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

    def test_rejected_wider_cohort_resumes_once_with_compact_parent(self):
        cfg = dict(acceleration=dict(base=1000,next=5000,selection="balanced",widths=[896,1920]),
                   seeds=[2601],minimum_delta=.01,maximum_recall_loss=.01,
                   legacy={"features":"owner/legacy/1"},
                   capacity_recovery=dict(failed_id="failed",tracks=5000,width=896))
        state = dict(armed=False,phase="complete",blocked=False,
                     acceleration_plan={"base":"base","selected":["parent"]},
                     progress={"training":[],"validation":[]},
                     jobs={
                         "base":dict(id="base",spec=dict(kind="prepare",target=1000),
                                     result=dict(tracks=1000),ref="owner/base/1"),
                         "expansion":dict(id="expansion",spec=dict(kind="prepare",purpose="fresh-expansion"),
                                          result=dict(tracks=5000,ready=True),ref="owner/expansion/1",
                                          sha256={"features.npz":"data"}),
                         "parent":dict(id="parent",spec=dict(kind="trial",seed=2601),
                                       ref="owner/warm/1",sha256={"checkpoint.pt":"parent"}),
                         "heldout":dict(spec=dict(kind="final",purpose="balanced-base"),result=dict(passed=True)),
                         "wide":dict(id="wide",spec=dict(kind="trial",target=5000,method="balanced",
                                    seed=2601,width=896),result=dict(epoch=13,converged=True,ndcg10=.48,
                                    lower95=.01,delta_ndcg10=.02,delta_recall10=0.,
                                    parent_lower95=-.02,parent_delta_ndcg10=-.01,parent_delta_recall10=0.)),
                     })
        self.assertTrue(finished_campaign_capacity(state,cfg))
        job = dict(jobs_for(state,cfg))["parallel"]
        self.assertEqual(job["device"],"cpu")
        self.assertEqual(job["refines_rejected_width"],896)
        self.assertEqual(job["trials"][0]["width"],256)
        self.assertEqual(job["trials"][0]["warm_sha"],"parent")
        self.assertIsNone(job["trials"][0]["checkpoint_sha"])
        state["reason"] = "Paused by maintainer"
        self.assertFalse(finished_campaign_capacity(state,cfg))
        state.pop("reason")
        state["parallel_failure"] = dict(id="compact-failed",spec=job,status="ERROR")
        self.assertFalse(finished_campaign_capacity(state,cfg))
        self.assertEqual(list(jobs_for(state,cfg)),[])
        # Enable only the exact failed immutable notebook, not any other failure.
        cfg["compact_recovery"] = dict(failed_id="compact-failed", tracks=5000)
        probe = dict(jobs_for(state,cfg))["parallel"]
        self.assertEqual(probe["kind"],"probe")
        self.assertEqual(probe["diagnoses"],"compact-failed")
        self.assertTrue(finished_campaign_capacity(state,cfg))
        state["jobs"]["probe"] = dict(id="probe", spec=probe, result=dict(passed=False))
        self.assertEqual(list(jobs_for(state,cfg)),[])
        self.assertFalse(finished_campaign_capacity(state,cfg))
        # A verified NameError is eligible for one corrected preflight, not a
        # direct training retry. Any other error or a failed repair stops.
        cfg["compact_recovery"]["repair_probe_id"] = "probe"
        state["jobs"]["probe"]["result"] = dict(passed=False, optimizer_steps=0,
            device="cpu", target=5000, checks=[dict(seed=2601, passed=False,
                stage="validation_forward", error_type="NameError")])
        repaired = dict(jobs_for(state,cfg))["parallel"]
        self.assertEqual(repaired["kind"], "probe")
        self.assertEqual(repaired["repairs_probe"], "probe")
        state["jobs"]["repaired"] = dict(id="repaired", spec=repaired, result=dict(passed=False))
        self.assertEqual(list(jobs_for(state,cfg)), [])
        state["jobs"]["repaired"]["result"]["passed"] = True
        self.assertEqual(dict(jobs_for(state,cfg))["parallel"]["preflight"],"repaired")
        state["jobs"].pop("repaired")
        cfg["compact_recovery"].pop("repair_probe_id")
        state["jobs"]["probe"]["result"]["passed"] = True
        retry = dict(jobs_for(state,cfg))["parallel"]
        self.assertEqual(retry["retry_of"],"compact-failed")
        self.assertEqual(retry["workers"],1)
        self.assertEqual(retry["preflight"],"probe")
        state["parallel_failure"] = dict(id="retry-failed",spec=retry,status="ERROR")
        self.assertEqual(list(jobs_for(state,cfg)),[])
        self.assertFalse(finished_campaign_capacity(state,cfg))
        state["parallel_failure"] = dict(id="probe-failed",spec=probe,status="ERROR")
        self.assertEqual(list(jobs_for(state,cfg)),[])
        cfg.pop("compact_recovery")
        state["jobs"].pop("probe")
        state.pop("parallel_failure")
        state["jobs"]["compact"] = dict(id="compact",ref="owner/compact/1",
            spec=job["trials"][0],sha256={"checkpoint.pt":"compact"},
            result=dict(state["jobs"]["wide"]["result"]))
        self.assertFalse(finished_campaign_capacity(state,cfg))
        self.assertEqual(list(jobs_for(state,cfg)),[])
        state["parallel_failure"] = dict(id="historical-error", spec=job, status="ERROR")
        stage_status(state,cfg)
        self.assertEqual(state["reason"],"Compact refinement completed below the promotion gate; independently approved ranking retained")
        self.assertEqual(state["parallel_failure"]["id"],"historical-error")
        self.assertFalse(state["armed"])
        state.pop("parallel_failure")
        state["jobs"]["compact"]["result"].update(parent_lower95=.01,parent_delta_ndcg10=.015)
        final = dict(jobs_for(state,cfg))["evaluation"]
        self.assertEqual(final["checkpoint_hashes"],["compact"])
        self.assertEqual(final["parent_checkpoints"],["parent"])
        self.assertEqual(final["purpose"],"expanded-ranking")

    def test_low_rate_promotion_preserves_existing_gate(self):
        spec = dict(minimum_delta=.01, maximum_recall_loss=.01)
        ced = dict(ndcg10=.50, delta_ndcg10=.04, delta_recall10=0., lower95=.01)
        parent = dict(delta_ndcg10=.006, delta_recall10=0., lower95=.001)
        result = dict(results=[dict(candidate_vs_ced=ced, candidate_vs_parent=parent)]*3)
        self.assertTrue(refinement_passes(result,spec))
        parent["lower95"] = 0.
        self.assertFalse(refinement_passes(result,spec))

    def test_continuation_reuses_intensive_weights_but_keeps_approved_reference(self):
        from unittest.mock import patch
        cfg = dict(intensive_training=dict(after="intensive", deadline="2099-01-01T04:00:00+00:00", continuation=True),
                   seeds=[2601], capacity_recovery=dict(width=896), minimum_delta=.01, maximum_recall_loss=.01)
        previous = dict(status="COMPLETE", spec=dict(kind="refine",target=3174,strategy="anchored-contrastive",
                        minimum_delta=.01,maximum_recall_loss=.01),
                        result=dict(results=[dict(candidate_vs_ced=dict(ndcg10=.49,delta_ndcg10=.03,delta_recall10=0.,lower95=.01),
                                                  candidate_vs_parent=dict(delta_ndcg10=0.,delta_recall10=0.,lower95=0.))]),
                        sha256={"checkpoint-2601.pt":"intensive-sha"}, ref="owner/intensive/1")
        state = dict(jobs={"intensive":previous})
        data = dict(result=dict(tracks=3174),ref="owner/data/1",sha256={"features.npz":"data"})
        parents = [dict(spec=dict(seed=2601),ref="owner/parent/1",sha256={"checkpoint.pt":"approved-sha"})]
        with patch("scale_policy.verify_refinement",return_value=True):
            spec = dict(intensive_jobs(state,cfg,data,parents))["parallel"]
        self.assertEqual(spec["trials"],[dict(seed=2601,warm_sha="intensive-sha",approved_sha="approved-sha")])
        self.assertEqual((spec["epochs"],spec["learning_rate"]),(24,.00005))
        self.assertIn("owner/intensive/1",spec["sources"])
        self.assertTrue(spec["continuation"])

    def test_intensive_deadline_and_rejected_experiment_are_not_repeated(self):
        from datetime import datetime, timezone
        cfg = dict(intensive_training=dict(after="old",deadline="2099-01-01T04:00:00+00:00"),
                   seeds=[2601],capacity_recovery=dict(width=896),minimum_delta=.01,maximum_recall_loss=.01)
        prior = dict(status="COMPLETE",spec=dict(kind="refine",target=3174,minimum_delta=.01,maximum_recall_loss=.01),
                     result=dict(results=[dict(candidate_vs_ced=dict(ndcg10=.49,delta_ndcg10=.03,delta_recall10=0.,lower95=.01),
                                               candidate_vs_parent=dict(delta_ndcg10=0.,delta_recall10=0.,lower95=0.))]))
        state = dict(jobs={"old":prior})
        data = dict(result=dict(tracks=3174),ref="owner/data/1",sha256={"features.npz":"data"})
        parents = [dict(spec=dict(seed=2601),ref="owner/parent/1",sha256={"checkpoint.pt":"parent"})]
        spec = dict(intensive_jobs(state,cfg,data,parents))["parallel"]
        self.assertEqual(spec["epochs"],48)
        self.assertEqual(spec["device"],"cpu")
        self.assertEqual(spec["strategy"],"anchored-contrastive")
        self.assertFalse(intensive_time_available(cfg,3600,datetime(2099,1,1,3,1,tzinfo=timezone.utc)))
        state["parallel_failure"] = dict(spec=spec)
        self.assertEqual(list(intensive_jobs(state,cfg,data,parents)),[])
        state.pop("parallel_failure")
        state["jobs"]["rejected"] = dict(spec=spec,result=prior["result"])
        self.assertEqual(list(intensive_jobs(state,cfg,data,parents)),[])
