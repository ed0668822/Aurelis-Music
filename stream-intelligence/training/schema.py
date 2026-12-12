"""Strict schema and observation reader; never generates training data."""
import json
import math
from pathlib import Path

SCHEMA_PATH = Path(__file__).resolve().parents[1] / "src/main/resources/asi/feature_schema.json"
SCHEMA = json.loads(SCHEMA_PATH.read_text())
FEATURES = SCHEMA["features"]
OUTPUTS = SCHEMA["outputs"]
SPLITS = ("train", "validation", "test")
MIN_ROWS = 10000

def validate_schema():
    assert SCHEMA["schemaVersion"] == 1
    assert len(FEATURES) == len({f["name"] for f in FEATURES}) == 64
    assert len(OUTPUTS) == 8
    assert sum((a+1)*b for a,b in zip(SCHEMA["architecture"], SCHEMA["architecture"][1:])) == 19288
    assert all(f["min"] <= f["default"] <= f["max"] and f["max"] > 0 for f in FEATURES)

def encode(values):
    known = {f["name"] for f in FEATURES}
    if not isinstance(values, dict) or set(values) != known:
        raise ValueError("Expected all 64 named pre-attempt measurements")
    result = []
    for f in FEATURES:
        v = values[f["name"]]
        if isinstance(v, bool) or not isinstance(v, (int, float)) or not math.isfinite(v):
            raise ValueError("Invalid feature")
        if not f["min"] <= v <= f["max"] or (f["type"] == "binary" and v not in (0,1)):
            raise ValueError("Feature outside schema")
        result.append(v / f["max"])
    return result

def load_observations(path):
    validate_schema()
    rows = {s: [] for s in SPLITS}
    seen = {k: {} for k in ("recording_group", "session_group", "day_group")}
    ids = set()
    keys = {"schemaVersion","origin","authorized","observed","observation_id","recording_group","session_group","day_group","split","features","labels"}
    with open(path, encoding="utf-8") as source:
        for line in source:
            r = json.loads(line)
            if set(r) != keys or r["schemaVersion"] != 1 or r["origin"] != "measured" or r["authorized"] is not True or r["observed"] is not True:
                raise ValueError("Only reviewed measured authorized rows are accepted")
            split = r["split"]
            if split not in rows:
                raise ValueError("Invalid split")
            for k in ("observation_id", *seen):
                # Opaque grouping IDs only, not titles, URLs, account IDs or credentials.
                value = r[k]
                if not isinstance(value, str) or not (1 <= len(value) <= 64) or not all(c.isascii() and (c.isalnum() or c in "-_") for c in value):
                    raise ValueError("Invalid opaque grouping ID")
            if r["observation_id"] in ids:
                raise ValueError("Duplicate observation")
            ids.add(r["observation_id"])
            for k, groups in seen.items():
                if groups.setdefault(r[k], split) != split:
                    raise ValueError("Group leakage across splits")
            x = encode(r["features"])
            if not isinstance(r["labels"], dict) or set(r["labels"]) != {o["name"] for o in OUTPUTS}:
                raise ValueError("Invalid label schema")
            y, mask = [], []
            for o in OUTPUTS:
                v = r["labels"][o["name"]]
                if v is None:
                    y.append(0.0); mask.append(0.0); continue
                if isinstance(v,bool) or not isinstance(v,(int,float)) or not math.isfinite(v) or v < 0:
                    raise ValueError("Invalid measurement")
                if o["activation"] == "sigmoid" and v > 1:
                    raise ValueError("Invalid probability target")
                if o["name"] in ("valid_audio","stable_playback","transient_error") and v not in (0,1):
                    raise ValueError("Expected binary outcome")
                y.append(v/o["scale"]); mask.append(1.0)
            if r["labels"]["valid_audio"] is None:
                raise ValueError("Missing actual playback outcome")
            if r["labels"]["valid_audio"] == 0 and (r["labels"]["first_audio_ms"] is not None or r["labels"]["stable_playback"] == 1):
                raise ValueError("Contradictory audio outcome")
            if r["labels"]["valid_audio"] == 1 and r["labels"]["first_audio_ms"] is None:
                raise ValueError("Confirmed audio requires observed first-audio time")
            rows[split].append((x,y,mask))
    total = sum(map(len,rows.values()))
    if total < MIN_ROWS or any(not rows[s] for s in SPLITS):
        raise ValueError("Insufficient real observations: need >= 10,000 and all splits")
    if any(abs(len(rows[s])/total-ratio) > .05 for s,ratio in zip(SPLITS,(.70,.15,.15))):
        raise ValueError("Grouped split ratios outside +/- 5 percentage points")
    return rows
