"""Vendor exactly the previously trained, unapproved simulation artifact."""
import gzip
import hashlib
import json
from pathlib import Path
import sys

source=Path(sys.argv[1])
model=source/"EXPERIMENTAL_SIMULATION_ONLY.onnx"
manifest=json.loads((source/"manifest.json").read_text())
data=model.read_bytes()
sha="883e92577d21ec6311eb59c8d971040c8fa9e1a022f938d7ca5d6453798e2c06"
assert len(data)==77552 and hashlib.sha256(data).hexdigest()==sha
assert manifest["modelSha256"]==sha and manifest["status"]=="EXPERIMENTAL_SIMULATION_ONLY"
assert manifest["approved"] is False and manifest["productionEligible"] is False
assert manifest["realObservations"]==0 and manifest["parameters"]==19288
target=Path("app/src/main/assets/aurelis_stream_intelligence")
target.mkdir(parents=True,exist_ok=True)
(target/"asi_lab_fp32.onnx.gz").write_bytes(gzip.compress(data,compresslevel=9,mtime=0))
(target/"asi_lab_manifest.json").write_text(json.dumps(manifest,indent=2)+"\n")
print("Pinned ASI experimental model bundled:", len(data), "bytes;",sha)
