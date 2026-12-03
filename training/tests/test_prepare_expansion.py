import sys
from io import BytesIO
from pathlib import Path
import unittest
import zipfile

root = Path(__file__).resolve().parents[1]
sys.path[:0] = [str(root/name) for name in ("kaggle","datasets","preprocessing")]
from prepare import choose_reader, planned_folds, verify_partitions


class ExpansionTests(unittest.TestCase):
    def test_reserves_new_groups_and_preserves_the_same_groups_on_resume(self):
        catalog = [{"artist_id": artist} for artist in range(80)]
        plan = planned_folds(catalog, {0:"archive",1:"train"}, {})
        for role in ("validation","test"):
            self.assertGreaterEqual(list(plan.values()).count(role),10)
        self.assertEqual(plan["0"],"archive")
        self.assertEqual(plan["1"],"train")
        revised_catalog = [*catalog, {"artist_id":80}]
        self.assertEqual(planned_folds(revised_catalog,{},plan),dict(plan,**{"80":"train"}))

    def test_rejects_artist_leakage_and_reports_archive_separately(self):
        rows = [dict(id=1,artist_id=1,sha256="a",fingerprint="x",license="https://creativecommons.org/licenses/by/4.0/"),
                dict(id=2,artist_id=2,sha256="b",fingerprint="y",license="https://creativecommons.org/publicdomain/zero/1.0/")]
        counts, artists, archived = verify_partitions(rows,{"1":"archive","2":"validation"})
        self.assertEqual((counts["validation"],artists["validation"],archived),(1,1,1))
        rows[1]["artist_id"] = 1
        with self.assertRaisesRegex(ValueError,"crosses"):
            verify_partitions(rows,{"1":"archive","2":"validation"})

    def test_falls_back_when_accelerated_bytes_differ(self):
        temp = BytesIO()
        with zipfile.ZipFile(temp,"w") as archive:
            archive.writestr("fma_large/000/000123.mp3",b"fixture")
        with zipfile.ZipFile(temp) as archive:
            rows = [{"id":123}]
            self.assertEqual(choose_reader(archive,rows,lambda row:b"fixture"),(1,False))
            self.assertEqual(choose_reader(archive,rows,lambda row:b"different"),(1,True))
