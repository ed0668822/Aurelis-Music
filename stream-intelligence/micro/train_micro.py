"""Aurelis Stream Intelligence: expanded micro-model, simulation ONLY."""
import sys
import json
import hashlib
from pathlib import Path
import numpy as np

root = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(root / "lab"))
from pretrain import scenarios
from train import train, export, prediction_metrics, forward, experimental_predictions

SIZES = (64, 160, 88, 8)
PARAMETERS = sum((a + 1) * b for a, b in zip(SIZES, SIZES[1:]))
assert PARAMETERS == 25280

def initial(seed):
    rng = np.random.default_rng(seed)
    return [v for a,b in zip(SIZES,SIZES[1:]) for v in
            (rng.normal(0, np.sqrt(2/a), (a,b)).astype(np.float32), np.zeros(b,np.float32))]

def main():
    out = Path("asi-micro-result")
    out.mkdir(exist_ok=False)
    tr, va, te = [scenarios(n,s) for n,s in [(12000,271),(3000,272),(3000,273)]]
    runs = [train(seed,tr,va,max_epochs=30,patience=6,initial=initial(seed)) for seed in (17,41,97)]
    p, selected = min(runs,key=lambda item:item[1]["validation_loss"])
    assert sum(a.size for a in p) == PARAMETERS
    assert sum(a.nbytes for a in p) == PARAMETERS * 4
    path = out / "asi_micro_fp32.onnx"
    parity = export(p,path,te[0][:128])
    previous,digest = experimental_predictions(te[0])
    report = {"name":"Aurelis Stream Intelligence","architecture":SIZES,"parameters":PARAMETERS,
              "weightBytes":PARAMETERS*4,"precision":"FP32","status":"EXPERIMENTAL_SIMULATION_ONLY",
              "approved":False,"productionEligible":False,"realObservations":0,"syntheticScenarios":18000,
              "runs":[r for _,r in runs],"selected":selected,"parityMaxAbsError":parity,
              "simulationMetrics":prediction_metrics(forward(p,te[0])[-1],te[1],te[2]),
              "previousSimulationMetrics":prediction_metrics(previous,te[1],te[2]),
              "previousAssetSha256":digest,"modelSha256":hashlib.sha256(path.read_bytes()).hexdigest()}
    (out/"manifest.json").write_text(json.dumps(report,indent=2)+"\n")
    print(json.dumps(report,indent=2),flush=True)

if __name__ == "__main__":
    main()
