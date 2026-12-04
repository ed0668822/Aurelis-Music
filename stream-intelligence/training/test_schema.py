import unittest
from schema import FEATURES, OUTPUTS, encode, validate_schema, load_observations
import tempfile
from pathlib import Path

class SchemaTests(unittest.TestCase):
    def test_schema(self):
        validate_schema()
        self.assertEqual(64,len(FEATURES))
        self.assertEqual(8,len(OUTPUTS))
        self.assertEqual([16,10,10,8,8,8,4],list(__import__("collections").Counter(f["group"] for f in FEATURES).values()))
    def test_defaults(self):
        values={f["name"]:f["default"] for f in FEATURES}
        self.assertTrue(all(0<=x<=1 for x in encode(values)))
        values["cpu_utilization"]=2
        with self.assertRaises(ValueError):encode(values)
    def test_missing(self):
        with self.assertRaises(ValueError):encode({})
    def test_empty_dataset_rejected(self):
        with tempfile.TemporaryDirectory() as directory:
            path=Path(directory)/"empty.jsonl";path.touch()
            with self.assertRaises(ValueError):load_observations(path)
if __name__=="__main__":unittest.main()
