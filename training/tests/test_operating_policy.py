import sys
from datetime import datetime,timezone
from pathlib import Path
import tempfile
import unittest

sys.path.insert(0,str(Path(__file__).resolve().parents[1]/"kaggle"))
from notebook import build
from operating_policy import context_job, resume_exhausted_catalog, review_blocked, usable_expansion


class OperatingPolicyTests(unittest.TestCase):
    def test_review_allows_observation_and_export_without_new_training(self):
        cfg={"review_window":{"starts":"2026-12-04T01:24:18Z","ends":"2026-12-04T03:24:18Z"}}
        before=datetime(2026,12,4,1,20,tzinfo=timezone.utc)
        during=datetime(2026,12,4,2,0,tzinfo=timezone.utc)
        after=datetime(2026,12,4,3,25,tzinfo=timezone.utc)
        self.assertTrue(review_blocked(cfg,"batch",before,900))
        self.assertTrue(review_blocked(cfg,"context",during,900))
        self.assertFalse(review_blocked(cfg,"final",during,900))
        self.assertFalse(review_blocked(cfg,"batch",after,900))

    def test_context_reuses_approved_private_fold_and_keeps_cpu_without_duplicate(self):
        cfg={"context":True,"owner":"owner","name":"campaign","seeds":[2601,2602,2603]}
        state={"acceleration_plan":{"base":"data","selected":["ref"]},"expansion":{"ref":"owner/running/1"},
               "jobs":{"data":{"ref":"owner/data/1","sha256":{"features.npz":"verified"},"result":{"tracks":1000},
                               "spec":{"kind":"prepare"}},
                       "ref":{"ref":"owner/balanced/1","sha256":{"checkpoint.pt":"checkpoint"},
                              "result":{"ndcg10":0.497},"spec":{"kind":"trial"}},
                       "heldout":{"spec":{"kind":"final","purpose":"balanced-base"},"result":{"passed":True}}}}
        spec=context_job(state,cfg)
        self.assertEqual(spec["sources"],["owner/data/1","owner/balanced/1"])
        self.assertEqual(spec["reference_sha"],"checkpoint")
        with tempfile.TemporaryDirectory() as directory:
            self.assertEqual(build(cfg,spec,Path(directory))["reserved_seconds"],0)
        state["context"]={"ref":"owner/context/1"}
        self.assertIsNone(context_job(state,cfg))


    def test_catalog_exhaustion_keeps_independent_artist_and_sample_floors(self):
        rules={"next":5000,"minimum_verified_tracks":2000,"minimum_holdout_artists":30}
        observed=dict(tracks=3174,archived_tracks=304,time_limited=False,
                      distinct_artists={"train":439,"validation":51,"test":51})
        self.assertTrue(usable_expansion(observed,rules))
        cfg=dict(acceleration=rules,catalog_recovery="retained")
        state=dict(armed=False,blocked=False,phase="complete",acceleration_plan={"base":"data"},
                   jobs={"retained":{"result":observed}})
        self.assertTrue(resume_exhausted_catalog(state,cfg))
        state["catalog_recovered"]=True
        self.assertFalse(resume_exhausted_catalog(state,cfg))
        self.assertFalse(usable_expansion(dict(observed,time_limited=True),rules))
        self.assertFalse(usable_expansion(dict(observed,distinct_artists={"train":439,"validation":51,"test":29}),rules))
