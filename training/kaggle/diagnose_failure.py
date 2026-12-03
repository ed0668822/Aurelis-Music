"""Read a failed private Kaggle notebook's logs without exposing its raw output."""
import json
import re
from pathlib import Path

# Only fixed, reviewed labels leave the runner. Never emit raw logs, paths,
# request bodies, exception messages or Kaggle credentials to a public repo.
SIGNATURES = {
    "parent_checkpoint_missing_or_ambiguous": r"Expected one verified checkpoint\.pt input",
    "feature_input_missing_or_ambiguous": r"Expected one verified features\.npz input",
    "manifest_mismatch": r"Manifest differs from features",
    "warm_start_provenance": r"Warm start must use a qualifying same-seed model",
    "warm_start_width": r"Warm start target is narrower than its parent",
    "state_dict_mismatch": r"size mismatch for|Error\(s\) in loading state_dict",
    "checkpoint_deserialization": r"Weights only load failed|UnpicklingError",
    "checkpoint_provenance": r"Checkpoint data or experiment differs",
    "missing_parent_comparison": r"Capacity trial lacks its fixed validation comparison",
    "insufficient_queries": r"Insufficient independent retrieval queries|No viable held-out data",
    "nonfinite_loss": r"Non-finite training loss",
    "no_optimizer_steps": r"No optimizer steps taken",
    "dependency_install": r"No matching distribution found|Could not find a version that satisfies|ResolutionImpossible",
    "dependency_import": r"ModuleNotFoundError|ImportError|numpy\.dtype size changed",
    "out_of_memory": r"OutOfMemoryError|out of memory|OOMKilled|Cannot allocate memory",
    "process_killed": r"died with .*SIGKILL|exit status 137|signal 9",
    "disk_space": r"No space left on device",
    "deadline": r"TimeoutExpired|exceeded.*time limit|deadline exceeded",
    "worker_exit": r"CalledProcessError|returned non-zero exit status",
    "platform_failure": r"Kernel session failed|Internal server error|Service unavailable|RESOURCE_EXHAUSTED",
}
EXCEPTIONS = ("ValueError", "RuntimeError", "TypeError", "KeyError", "IndexError",
              "FileNotFoundError", "PermissionError", "MemoryError", "OSError",
              "AttributeError", "AssertionError", "HTTPError", "CalledProcessError",
              "ModuleNotFoundError", "ImportError", "UnpicklingError", "TimeoutExpired", "NameError", "UnboundLocalError")


def classify(log):
    return {
        "log_available": bool(log.strip()),
        "signatures": [name for name, pattern in SIGNATURES.items()
                       if re.search(pattern, log, re.IGNORECASE)],
        "exception_types": [name for name in EXCEPTIONS
                            if re.search(r"\b" + name + r":", log)],
        "traceback_present": "Traceback" in log,
        "undefined_symbols": [symbol for symbol in (
            "np", "numpy", "torch", "F", "nn", "compare", "quality", "labels", "artists",
            "vectors", "groups", "validation", "candidate", "baseline", "delta", "ranking",
            "embeddings", "x", "y", "who", "model", "inputs", "spec", "trial", "parent",
            "rows", "fold", "val_idx", "train_idx", "scores", "matrix", "discount",
            "relevant", "hits", "sampled", "cluster_values", "cluster_sizes", "boot",
            "predictions", "source", "i", "g", "len", "int", "float", "dict", "set", "range",
            "super", "zip", "Path", "json", "sys", "os", "hashlib", "time")
            if re.search(r"NameError: name ['\"]" + re.escape(symbol) + r"['\"] is not defined", log)],
        "traceback_functions": [name for name in ("probe", "trial", "compare", "quality",
            "forward", "normalize", "warm_start", "data") if re.search(
            r"\bline \d+, in " + name + r"\b", log)],
        "exit_statuses": sorted({int(value) for value in re.findall(
            r"(?:returned non-zero exit status|exit status|exit code)\s+(-?\d{1,3})\b", log)}),
        "signals": sorted(set(re.findall(
            r"\b(SIGKILL|SIGTERM|SIGSEGV|SIGABRT|SIGBUS|SIGILL)\b", log))),
        "process_stages": [label for label, pattern in (
            ("package_install", r"\bpip\b.{0,200}\binstall\b"),
            ("batch_driver", r"\branking_batch\.py\b"),
            ("ranking_worker", r"\branking\.py\b"),
        ) if re.search(pattern, log, re.IGNORECASE)],
    }


def safe_probe(result):
    stages = {"data", "warm_start", "validation_forward", "train_fold_backward", "complete"}
    return {"passed": result["passed"], "optimizer_steps": result["optimizer_steps"],
            "checks": [{"seed": item["seed"], "passed": item["passed"],
                        "stage": item["stage"] if item.get("stage") in stages else "unknown",
                        "error_type": item["error_type"] if item.get("error_type") in EXCEPTIONS else
                                      ("unknown" if not item["passed"] else None)}
                       for item in result["checks"]]}


def main():
    from campaign import require_private, api, fetch_outputs
    from tempfile import TemporaryDirectory

    state = json.loads(Path("training/status.json").read_text())
    # Prefer the latest real-input preflight, including a completed result
    # not yet reconciled by the autonomous manager. Never submit a notebook.
    probes = [row for row in state["jobs"].values()
              if row["spec"]["kind"] == "probe"]
    pending = state.get("parallel") or {}
    if pending.get("spec", {}).get("kind") == "probe":
        probes.append(pending)
    if probes:
        probe = max(probes, key=lambda row: row.get("created", ""))
        try:
            require_private(probe["ref"])
            status = api.kernels_status(probe["ref"]).status.name
            if status == "COMPLETE":
                with TemporaryDirectory() as directory:
                    result, _ = fetch_outputs(probe, Path(directory))
                print(json.dumps({"probe_id": probe["id"], **safe_probe(result)}, sort_keys=True))
                report = classify(api.kernels_logs(probe["ref"]))
                print(json.dumps({"probe_id": probe["id"], **report}, sort_keys=True))
                return
            print(json.dumps({"probe_id": probe["id"], "status": status}))
            return
        except Exception as exc:
            print(json.dumps({"probe_retrieval_error": type(exc).__name__}))
            raise SystemExit(1) from None
    job = state.get("parallel_failure") or {}
    ref = job.get("ref", "")
    owner = state.get("owner", "")
    if (job.get("status") != "ERROR" or not owner
            or not re.fullmatch(re.escape(owner) + r"/aurelis-intelligence-batch-[a-f0-9]{20}/1", ref)):
        print("No matching failed capacity notebook in ledger")
        return
    try:
        require_private(ref)
        status = api.kernels_status(ref).status.name
        if status != "ERROR":
            print("Notebook no longer reports ERROR; no diagnostic retrieved")
            return
        report = classify(api.kernels_logs(ref))
    except Exception as exc:
        # Do not print exception text; it can contain sensitive request data.
        print(json.dumps({"log_available": False, "retrieval_error": type(exc).__name__}))
        raise SystemExit(1) from None
    print(json.dumps({"job_id": job["id"], **report}, sort_keys=True))
    if not report["log_available"]:
        raise SystemExit(1)


if __name__ == "__main__":
    main()
