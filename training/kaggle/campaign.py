"""Reconcile one immutable Kaggle job at a time from the durable Git ledger."""
import argparse
import hashlib
import json
import os
import re
import subprocess
import tempfile
from datetime import datetime, timezone
from pathlib import Path

from kaggle import api
from kagglesdk.kernels.types.kernels_api_service import ApiGetKernelRequest
from requests.exceptions import HTTPError

from campaign_policy import next_job, phase_after, reserve, render, validated_progress
from notebook import build

ROOT = Path("training")
STATE = ROOT / "status.json"
REPORT = ROOT / "STATUS.md"
CONFIG = ROOT / "configs/campaign.json"


class Blocked(Exception):
    """A public, credential-free operator diagnostic."""


def run(*args, timeout=180):
    # Suppress remote stderr; the only emitted failures are reduced to safe codes.
    return subprocess.run(args, check=True, capture_output=True, text=True, timeout=timeout).stdout


def utc():
    return datetime.now(timezone.utc).isoformat(timespec="seconds")


def persist(state, message):
    state["actions_run"] = os.environ.get("GITHUB_RUN_ID")
    state["validated_progress_percent"] = validated_progress(state)
    STATE.write_text(json.dumps(state, indent=2, sort_keys=True, allow_nan=False) + "\n")
    REPORT.write_text(render(state))
    run("git", "add", str(STATE), str(REPORT))
    if subprocess.run(["git", "diff", "--cached", "--quiet"]).returncode == 0:
        return
    run("git", "-c", "user.name=github-actions[bot]",
        "-c", "user.email=41898282+github-actions[bot]@users.noreply.github.com",
        "commit", "-m", message)
    # Normal non-forced push provides the compare-and-swap. A moved main aborts
    # before the first external write, or leaves the already-persisted intent.
    run("git", "push", "origin", "HEAD:refs/heads/main")


def metadata(ref):
    owner, slug, *version = ref.split("/")
    request = ApiGetKernelRequest()
    request.user_name = owner
    request.kernel_slug = slug
    if version:
        request.version_label = api._kernel_version_label(version[0])
    try:
        with api.build_kaggle_client() as client:
            return client.kernels.kernels_api_client.get_kernel(request).metadata
    except HTTPError as exc:
        code = exc.response.status_code if exc.response is not None else None
        if code == 404:
            return None
        if code in (401, 403):
            raise Blocked(f"Kaggle permission HTTP {code}") from None
        raise


def listed_by_owner(ref):
    # Kaggle can return 403 for an exact lookup of a notebook that has
    # never been created. An authenticated owner listing distinguishes it
    # from denied access without weakening the private-source checks.
    owner, slug, _ = ref.split("/")
    key = slug.rsplit("-", 1)[1]
    page = None
    for _ in range(3):
        reply = api.kernels_list_with_response(mine=True, search=key, page_size=100, page_token=page)
        if any(row.ref == f"{owner}/{slug}" for row in reply.kernels or []):
            return True
        page = reply.next_page_token
        if not page:
            return False
    raise Blocked("Kaggle inventory exceeded its reconciliation page limit")


def require_private(ref):
    data = metadata(ref)
    if data is None or not data.is_private:
        raise Blocked("Kaggle source missing or privacy could not be confirmed")
    return data


def quota():
    with api.build_kaggle_client() as client:
        result = client.kernels.kernels_api_client.get_accelerator_quota_statistics()
    gpu = result.gpu_quota
    if gpu is None or gpu.total_time_allowed is None or gpu.is_pay_to_scale_enabled:
        raise Blocked("Free Kaggle GPU quota could not be verified")
    return int(gpu.total_time_allowed.total_seconds()
               - sum(value.total_seconds() for value in (gpu.time_used, gpu.time_reserved) if value))


def sha(path):
    with path.open("rb") as handle:
        return hashlib.file_digest(handle, "sha256").hexdigest()


def fetch_outputs(job, dest):
    require_private(job["ref"])
    for name in ("campaign_result.json", "SHA256SUMS"):
        run("kaggle", "kernels", "output", job["ref"], "-p", str(dest),
            "--file-pattern", "^" + re.escape(name) + "$")
    sums = {}
    permitted = {"campaign_result.json", "checkpoint.pt", "data_manifest.json",
                 "features.npz", "candidate.onnx", "partitions.json"}
    for line in (dest / "SHA256SUMS").read_text().splitlines():
        digest, name = line.split()
        if name not in permitted or name in sums or not re.fullmatch(r"[a-f0-9]{64}", digest):
            raise Blocked("Unexpected file or hash in Kaggle manifest")
        sums[name] = digest
    manifest = dest / "campaign_result.json"
    if not manifest.is_file() or sha(manifest) != sums.get(manifest.name):
        raise Blocked("Kaggle result SHA-256 mismatch")
    result = json.loads(manifest.read_text())
    if not isinstance(result, dict) or result.pop("job_id", None) != job["id"]:
        raise Blocked("Kaggle result job ID mismatch")
    required = {
        "recover": {"checkpoint.pt"},
        "prepare": {"data_manifest.json", "features.npz", "partitions.json"},
        "trial": {"checkpoint.pt"},
        "final": {"candidate.onnx"} if result.get("passed") else set(),
    }[job["spec"]["kind"]]
    if not required | {"campaign_result.json"} <= sums.keys():
        raise Blocked("Kaggle output manifest is incomplete")
    for name, digest in sums.items():
        target = dest / name
        if not target.exists():
            run("kaggle", "kernels", "output", job["ref"], "-p", str(dest),
                "--file-pattern", "^" + re.escape(name) + "$")
        if not target.is_file() or sha(target) != digest:
            raise Blocked("Kaggle output SHA-256 mismatch")
    if job["spec"]["kind"] == "prepare":
        counts = result.get("artist_split")
        if (type(result.get("tracks")) is not int or not 0 < result["tracks"] <= job["spec"]["target"]
            or not isinstance(counts, dict) or set(counts) != {"train", "validation", "test"}
            or any(type(n) is not int or n < 10 for n in counts.values())
            or sum(counts.values()) != result["tracks"]
            or result.get("encoder_sha256") != "a5cbed99d4c99f5b30b43c6ce5a2d6b2c70833cc66885139f4f0d48c3a3b2929"):
            raise Blocked("Kaggle preparation report disagrees with the expected corpus or encoder")
    return result, sums


def completed_recovery(state):
    return any(row['spec']['kind'] == 'recover' and row['result'].get('resumed')
               for row in state['jobs'].values())


def observe(state, cfg):
    job = state["active"]
    if job["status"] == "INTENT" and not listed_by_owner(job["ref"]):
        job["misses"] += 1
        if job["misses"] >= 3:
            state.update(armed=False, blocked=True, reason="Sent job not visible after three reconciliations")
        persist(state, "Record Kaggle submission visibility")
        return
    require_private(job["ref"])
    status = api.kernels_status(job["ref"]).status.name
    print(f"Kaggle {job['ref']}: {status}", flush=True)
    if status in {"QUEUED", "RUNNING"}:
        age = (datetime.now(timezone.utc) - datetime.fromisoformat(job["created"])).total_seconds()
        if age > job["timeout_seconds"] + 21600:
            raise Blocked("Kaggle session exceeded its reconciliation window; reserved budget retained")
        if job.get("status") != status:
            job["status"] = status
            persist(state, "Record Kaggle job state")
        return
    if status != "COMPLETE":
        job["status"] = status
        raise Blocked(f"Kaggle job stopped with {status}; inspect the referenced private notebook")
    with tempfile.TemporaryDirectory() as target:
        result, sums = fetch_outputs(job, Path(target))
    print("Verified campaign_result.json and private output SHA-256 checksums.", flush=True)
    state["charged_gpu_seconds"] += job["reserved_seconds"]
    state["jobs"][job["id"]] = {**job, "status": status, "finished": utc(),
                               "result": result, "sha256": sums}
    state["active"] = None
    phase_after(state, cfg, job, result)
    if job["spec"]["kind"] == "prepare" and completed_recovery(state) and "autonomous handoff verified" not in state["progress"]["automation"]:
        state["progress"]["automation"].append("autonomous handoff verified")
    persist(state, "Verify Kaggle outputs and record next experiment")


def launch(state, cfg, spec):
    for ref in spec["sources"]:
        require_private(ref)
        if api.kernels_status(ref).status.name != "COMPLETE":
            raise Blocked("A required private source has not completed")
    with tempfile.TemporaryDirectory() as work:
        folder = Path(work)
        job = build(cfg, spec, folder)
        job["created"] = utc()
        if listed_by_owner(job["ref"]):
            # An existing private version may be reconciled independently of this runner.
            require_private(job["ref"])
            job["status"] = "ACCEPTED"
            state["active"] = job
            persist(state, "Reconcile previously submitted private notebook")
            return
        if job["reserved_seconds"]:
            remaining = quota()
            state["quota_seconds"] = remaining
            if not reserve(cfg, state, remaining, job["reserved_seconds"]):
                raise Blocked("Kaggle free quota or the campaign budget is insufficient")
        state["active"] = job
        persist(state, "Reserve Kaggle session and persist exact submission intent")
        command = ["kaggle", "kernels", "push", "-p", str(folder),
                   "--timeout", str(job["timeout_seconds"])]
        if job["reserved_seconds"]:
            command += ["--accelerator", "NvidiaTeslaT4"]
        try:
            output = run(*command)
        except (subprocess.CalledProcessError, subprocess.TimeoutExpired):
            # A lost response must not cause an additional notebook version.
            print("Kaggle submission outcome unknown; reserved intent will be reconciled.")
            return
        if not re.search(r"Kernel version 1 successfully pushed", output):
            raise Blocked("Kaggle did not confirm a new immutable version 1")
        job["status"] = "ACCEPTED"
        persist(state, "Record accepted private Kaggle notebook")
        print("Private Kaggle notebook: https://www.kaggle.com/code/" + job["ref"].rsplit("/", 1)[0])


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("action", choices=("tick", "preflight", "arm", "pause"))
    args = parser.parse_args()
    cfg = json.loads(CONFIG.read_text())
    state = json.loads(STATE.read_text())
    if args.action == "pause":
        state.update(armed=False, reason="Paused by maintainer")
        persist(state, "Pause new Aurelis Intelligence jobs")
        return
    if args.action == "tick" and (state.get("blocked") or
                                  not state["armed"] and not state["active"] and state["phase"] != "preflight"):
        return
    try:
        token = os.environ.get("KAGGLE_API_TOKEN", "").strip()
        if not re.fullmatch(r"KGAT_[^\s]+", token):
            raise Blocked("Kaggle token missing or unsupported token format")
        owner = api.config_values.get(api.CONFIG_NAME_USER)
        if owner != cfg["owner"]:
            raise Blocked("Kaggle rejected authentication or the authenticated owner differs")
        if args.action in {"preflight", "arm"} or state["phase"] == "preflight":
            state["quota_seconds"] = quota()
            require_private(cfg["legacy"]["checkpoint"])
            require_private(cfg["legacy"]["features"])
            state["owner"] = owner
            state["preflight"] = utc()
            state["blocked"] = False
            if "authenticated, free quota and state persisted" not in state["progress"]["automation"]:
                state["progress"]["automation"].append("authenticated, free quota and state persisted")
            if state["phase"] == "preflight":
                state.update(phase="recover", reason="Kaggle preflight verified")
            if args.action == "arm":
                state.update(armed=True, blocked=False, reason="Armed by maintainer")
            persist(state, "Verify Kaggle authentication, free quota and main state writes")
            return
        if state["active"]:
            observe(state, cfg)
        if not state["active"] and state["armed"] and not state.get("blocked"):
            spec = next_job(state, cfg)
            if spec:
                launch(state, cfg, spec)
    except Blocked as exc:
        state.update(armed=False, reason=str(exc), blocked=True)
        persist(state, "Pause Kaggle campaign with a verified diagnostic")
        raise SystemExit(str(exc)) from None
    except (HTTPError, subprocess.CalledProcessError, subprocess.TimeoutExpired, ValueError, OSError) as exc:
        # Never print SDK errors, headers, response bodies or notebook payloads.
        code = exc.response.status_code if isinstance(exc, HTTPError) and exc.response is not None else None
        state.update(armed=False, blocked=True, reason=f"Campaign request failed ({type(exc).__name__}, HTTP {code})")
        persist(state, "Record recoverable campaign interruption")
        raise SystemExit(state["reason"]) from None


if __name__ == "__main__":
    main()
