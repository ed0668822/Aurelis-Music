"""Unit tests for Phase 5 proportional window selection and artist-disjoint FMA Large expansion."""
from pathlib import Path
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "datasets"))
from fma import proportional_offsets
from future_fma_capacity import assign_expanded_partitions


class FmaExpansionTests(unittest.TestCase):
    def test_proportional_offsets_match_android_approved_acoustic_model_v3(self):
        self.assertEqual(proportional_offsets(None), [0.0, 15.0])
        self.assertEqual(proportional_offsets(35.0), [0.0, 15.0])
        self.assertEqual(proportional_offsets(200.0), [45.0, 111.0])

    def test_expanded_partitions_preserve_frozen_folds_and_keep_artists_disjoint(self):
        frozen_rows = [
            {"id": 1, "artist_id": 100},
            {"id": 2, "artist_id": 100},
            {"id": 3, "artist_id": 200},
            {"id": 4, "artist_id": 300},
        ]
        frozen_partitions = {"1": "train", "2": "train", "3": "validation", "4": "test"}
        candidates = [
            {"id": 10, "artist_id": 100},  # existing train artist -> stays in train
            {"id": 11, "artist_id": 501},  # new artist (multiple tracks share same fold)
            {"id": 12, "artist_id": 501},
            {"id": 13, "artist_id": 502},
            {"id": 14, "artist_id": 503},
        ]
        merged = assign_expanded_partitions(frozen_rows, frozen_partitions, candidates)
        self.assertEqual(merged["1"], "train")
        self.assertEqual(merged["3"], "validation")
        self.assertEqual(merged["4"], "test")
        self.assertEqual(merged["10"], "train")
        self.assertEqual(merged["11"], merged["12"])

        # Attempting to inject a track belonging to a frozen validation artist must raise
        with self.assertRaises(ValueError):
            assign_expanded_partitions(frozen_rows, frozen_partitions, [{"id": 99, "artist_id": 200}])


if __name__ == "__main__":
    unittest.main()
