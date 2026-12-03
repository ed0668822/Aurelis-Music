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

from campaign_policy import independent_batch, next_job, phase_after, reserve, render, validated_progress
from notebook import build
from operating_policy import context_job, finished_campaign_context, resume_exhausted_catalog, review_blocked
from scale_policy import finished_campaign_capacity, initial_plan, jobs_for, stage_status, intensive_time_available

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
    from two_hour_campaign import update_progress
    update_progress(state)
    state["actions_run"] = os.environ.get("GITHUB_RUN_ID")
    if request := state.get("finalization_request"):
        completed = [job for job in state["jobs"].values() if job["spec"].get("finalization")]
        active = state.get("parallel") or {}
        failed = state.get("parallel_failure") or {}
        if completed:
            job = completed[-1]
            request.update(status="optimizer_steps_verified", notebook=job["ref"],
                           optimizer_steps={str(row["seed"]): row["optimizer_steps"] for row in job["result"]["results"]},
                           completed_epochs={str(row["seed"]): row["epoch"] for row in job["result"]["results"]},
                           verified_output_sha256=job["sha256"])
        elif active.get("spec", {}).get("finalization"):
            request.update(status=active["status"].lower(), notebook=active["ref"], optimizer_steps=None)
        elif failed.get("spec", {}).get("finalization"):
            request.update(status=failed["status"].lower(), notebook=failed["ref"], optimizer_steps=None)
        elif not state["armed"] and datetime.now(timezone.utc) >= datetime.fromisoformat(request["deadline"]):
            request.update(status="deadline_reached_without_verified_steps", optimizer_steps=None)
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
    if job["spec"]["kind"] == "context":
        permitted |= {"context_labels.json", *[f"checkpoint-{seed}.pt" for seed in job["spec"]["seeds"]]}
    if job["spec"]["kind"] in {"batch", "refine", "multitask"}:
        permitted |= {f"checkpoint-{run['seed']}.pt" for run in job["spec"]["trials"]}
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
        "batch": set(),
        "probe": set(),
        "multitask": set(),
        "refine": set(),
        "context": ({f"checkpoint-{seed}.pt" for seed in job["spec"].get("seeds",[])}
                    | ({"candidate.onnx","context_labels.json"} if result.get("passed") else set())),
        "final": {"candidate.onnx"} if result.get("passed") else set(),
    }[job["spec"]["kind"]]
    if job["spec"]["kind"] == "multitask":
        required.update(f"checkpoint-{row['seed']}.pt" for row in result["results"] if row["optimizer_steps"]>0)
    if job["spec"]["kind"] == "refine":
        required.update(f"checkpoint-{trial['seed']}.pt" for trial in job["spec"]["trials"])
    if not required | {"campaign_result.json"} <= sums.keys():
        raise Blocked("Kaggle output manifest is incomplete")
    for name, digest in sums.items():
        target = dest / name
        if not target.exists():
            run("kaggle", "kernels", "output", job["ref"], "-p", str(dest),
                "--file-pattern", "^" + re.escape(name) + "$")
        if not target.is_file() or sha(target) != digest:
            raise Blocked("Kaggle output SHA-256 mismatch")
    if job["spec"]["kind"] == "multitask":
        expected = [trial["seed"] for trial in job["spec"]["trials"]]
        if ([row["seed"] for row in result["results"]]!=expected or result["tracks"]!=job["spec"]["target"]
            or any(type(row["optimizer_steps"]) is not int or row["optimizer_steps"]<0
                   for row in result["results"])):
            raise Blocked("Multitask optimizer evidence disagrees with the frozen campaign")
    if job["spec"]["kind"] == "prepare":
        counts = result.get("artist_split")
        if (type(result.get("tracks")) is not int or not 0 < result["tracks"] <= job["spec"]["target"]
            or not isinstance(counts, dict) or set(counts) != {"train", "validation", "test"}
            or any(type(n) is not int or n < 0 for n in counts.values())
            or ("ready" not in result and min(counts.values()) < 10)
            or type(result.get("archived_tracks", 0)) is not int or result.get("archived_tracks", 0) < 0
            or sum(counts.values()) + result.get("archived_tracks", 0) != result["tracks"]
            or result.get("encoder_sha256") != "a5cbed99d4c99f5b30b43c6ce5a2d6b2c70833cc66885139f4f0d48c3a3b2929"):
            raise Blocked("Kaggle preparation report disagrees with the expected corpus or encoder")
        if "ready" in result:
            verify_expansion_manifest(dest, result, job["spec"]["target"])
    if job["spec"]["kind"] == "probe":
        checks = result.get("checks")
        seeds = [trial["seed"] for trial in job["spec"]["trials"]]
        if (not isinstance(checks, list) or len(checks) != len(seeds)
            or any(not isinstance(item, dict) or type(item.get("passed")) is not bool for item in checks)
            or [item.get("seed") for item in checks] != seeds
            or type(result.get("passed")) is not bool
            or result["passed"] != all(item["passed"] for item in checks)
            or result.get("target") != job["spec"]["target"]
            or result.get("device") != "cpu" or result.get("optimizer_steps") != 0
            or any(item["passed"] and item.get("tracks") != job["spec"]["target"] for item in checks)
            or set(sums) != {"campaign_result.json"}):
            raise Blocked("Compact CPU preflight report differs from its immutable plan")
    if job["spec"]["kind"] == "refine":
        from scale_policy import verify_refinement
        if not verify_refinement(job["spec"], result, sums):
            raise Blocked("Low-rate refinement report disagrees with its frozen plan")
    if job["spec"]["kind"] == "context":
        validation = result.get("validation") or []
        if [item.get("seed") for item in validation] != job["spec"]["seeds"] or result.get("tracks") != job["spec"]["target"]:
            raise Blocked("Context results do not cover the expected corpus and three seeds")
    return result, sums


def verify_expansion_manifest(dest, result, target):
    rows = json.loads((dest/"data_manifest.json").read_text())
    partitions = json.loads((dest/"partitions.json").read_text())
    assignments = {}
    counts = {role:0 for role in ("train","validation","test","archive")}
    fingerprints, digests, ids = set(), set(), set()
    for row in rows:
        key = str(row["id"])
        if key not in partitions or key in ids or row["fingerprint"] in fingerprints or row["sha256"] in digests:
            raise Blocked("Duplicate or absent recording in expansion")
        ids.add(key)
        fingerprints.add(row["fingerprint"])
        digests.add(row["sha256"])
        role = partitions[key]
        if role not in counts or assignments.setdefault(row["artist_id"],role) != role:
            raise Blocked("An artist crosses expansion partitions")
        counts[role] += 1
    distinct = {role:list(assignments.values()).count(role) for role in ("train","validation","test")}
    archived = counts.pop("archive")
    ready = len(rows) == target and min(distinct.values()) >= 10
    if (len(rows) != result["tracks"] or set(partitions) != ids or counts != result["artist_split"]
        or archived != result["archived_tracks"] or distinct != result["distinct_artists"]
        or ready is not result["ready"]):
        raise Blocked("Expansion manifest does not match its recording and independent artist counts")


def completed_recovery(state):
    return any(row['spec']['kind'] == 'recover' and row['result'].get('resumed')
               for row in state['jobs'].values())


def observe(state, cfg, slot="active"):
    job = state[slot]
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
        legacy_control_is_queued = (slot == "active" and state.get("acceleration_plan") and status == "QUEUED"
                                    and job["spec"].get("method") == "control")
        if not legacy_control_is_queued and age > job["timeout_seconds"] + 21600:
            raise Blocked("Kaggle session exceeded its reconciliation window; reserved budget retained")
        if job.get("status") != status:
            job["status"] = status
            persist(state, "Record Kaggle job state")
        return
    if status != "COMPLETE":
        job["status"] = status
        raise Blocked(f"Kaggle job stopped with {status}; inspect the referenced private notebook")
    job["status"] = status
    with tempfile.TemporaryDirectory() as target:
        result, sums = fetch_outputs(job, Path(target))
    print("Verified campaign_result.json and private output SHA-256 checksums.", flush=True)
    if job["spec"]["kind"] == "batch":
        record_batch(state, job, result, sums)
    state["charged_gpu_seconds"] += job["reserved_seconds"]
    state["jobs"][job["id"]] = {**job, "status": status, "finished": utc(),
                               "result": result, "sha256": sums}
    state[slot] = None
    if job["spec"]["kind"] == "context":
        if "musical context genre evaluated" not in state["progress"]["training"]:
            state["progress"]["training"].append("musical context genre evaluated")
        if result.get("passed") and "FP32 context ONNX parity in CPU" not in state["progress"]["validation"]:
            state["progress"]["validation"].append("FP32 context ONNX parity in CPU")
    if not job["spec"].get("campaign_id"):
        if state.get("acceleration_plan"):
            stage_status(state, cfg)
        else:
            phase_after(state, cfg, job, result)
    if job["spec"]["kind"] == "prepare" and completed_recovery(state) and "autonomous handoff verified" not in state["progress"]["automation"]:
        state["progress"]["automation"].append("autonomous handoff verified")
    persist(state, "Verify Kaggle outputs and record next experiment")


def record_batch(state, job, result, sums):
    planned = {trial["seed"]:trial for trial in job["spec"]["trials"]}
    entries = result.get("results")
    if not isinstance(entries, list) or not entries or result.get("device") != job["spec"]["device"]:
        raise Blocked("Missing completed runs in Kaggle batch")
    verified = {}
    for entry in entries:
        seed = entry.get("seed")
        child_result = entry.get("result", {})
        name = f"checkpoint-{seed}.pt"
        if (seed not in planned or seed in verified or entry.get("checkpoint") != name
            or name not in sums or child_result.get("seed") != seed
            or child_result.get("device") != result["device"]
            or child_result.get("tracks") != job["spec"]["target"]
            or not isinstance(child_result.get("epoch"), int)
            or not 0 < child_result["epoch"] <= planned[seed]["epochs"]):
            raise Blocked("Kaggle batch result differs from the planned seeds")
        previous = [row["result"]["epoch"] for row in state["jobs"].values()
                    if row["spec"].get("kind") == "trial"
                    and row["spec"].get("target") == planned[seed]["target"]
                    and row["spec"].get("method") == planned[seed]["method"]
                    and row["spec"].get("seed") == seed
                    and row["spec"].get("width") == planned[seed].get("width")]
        if previous and child_result["epoch"] <= max(previous):
            raise Blocked("Kaggle batch checkpoint did not advance its seed")
        child_id = f"{job['id']}-{seed}"
        verified[seed] = dict(id=child_id, ref=job["ref"], status="COMPLETE",
                              spec=planned[seed], result=child_result, finished=utc(),
                              sha256={"checkpoint.pt":sums[name]})
    state["jobs"].update({row["id"]:row for row in verified.values()})


def launch(state, cfg, spec, slot="active"):
    for ref in spec["sources"]:
        require_private(ref)
        if api.kernels_status(ref).status.name != "COMPLETE":
            raise Blocked("A required private source has not completed")
    with tempfile.TemporaryDirectory() as work:
        folder = Path(work)
        job = build(cfg, spec, folder)
        if not spec.get("campaign_id") and cfg.get("intensive_training") and not intensive_time_available(cfg, job["timeout_seconds"] + 300):
            state.update(armed=False, reason="Intensive deadline prevents new work; approved ranking retained")
            persist(state, "Enforce intensive training deadline")
            return
        if review_blocked(cfg,spec["kind"],datetime.now(timezone.utc),job["timeout_seconds"]):
            if not state.get("review_wait"):
                state["review_wait"] = cfg["review_window"]["ends"]
                persist(state,"Reserve the final review window before new training")
            return
        state.pop("review_wait",None)
        job["created"] = utc()
        if listed_by_owner(job["ref"]):
            # An existing private version may be reconciled independently of this runner.
            require_private(job["ref"])
            job["status"] = "ACCEPTED"
            state[slot] = job
            persist(state, "Reconcile previously submitted private notebook")
            return
        if job["reserved_seconds"]:
            remaining = quota()
            state["quota_seconds"] = remaining
            if not reserve(cfg, state, remaining, job["reserved_seconds"]):
                raise Blocked("Kaggle free quota or the campaign budget is insufficient")
        state[slot] = job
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


def recovery_requested(state, cfg):
    spec = cfg.get("expansion_recovery") or {}
    failed = state.get("expansion") or {}
    control = state.get("active") or {}
    return bool(state.get("blocked") and spec.get("failed_id")
                and failed.get("id") == spec["failed_id"] and failed.get("status") == "ERROR"
                and spec["control_id"] in {control.get("id"), *state["jobs"].keys()}
                and spec["failed_id"] not in state.get("failed_expansions",{}))


def recover_expansion(state, cfg):
    failed = state["expansion"]
    require_private(failed["ref"])
    if api.kernels_status(failed["ref"]).status.name != "ERROR":
        raise Blocked("Expansion recovery requires the recorded terminal notebook")
    if state["active"]:
        control = state["active"]
        require_private(control["ref"])
        if api.kernels_status(control["ref"]).status.name != "COMPLETE":
            raise Blocked("Waiting for the exact existing control checkpoint")
        observe(state,cfg)
        if state["active"] or cfg["expansion_recovery"]["control_id"] not in state["jobs"]:
            raise Blocked("Control checkpoint recovery did not complete")
    state.setdefault("failed_expansions",{})[failed["id"]] = failed
    state.update(expansion=None,blocked=False,armed=True,quota_seconds=quota(),
                 reason="Verified GPU control checkpoint; preparing licensed corpus with explicit artist reservations")
    persist(state,"Recover existing GPU control and rearm CPU corpus preparation")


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
    from two_hour_campaign import repairable, requested, tick
    new_campaign = requested(state,cfg) or repairable(state,cfg) or state["phase"]=="campaign" and state["armed"]
    repair = args.action == "tick" and recovery_requested(state,cfg)
    resume_catalog = args.action == "tick" and resume_exhausted_catalog(state,cfg)
    resume_context = args.action == "tick" and finished_campaign_context(state,cfg)
    resume_capacity = args.action == "tick" and finished_campaign_capacity(state,cfg)
    if args.action == "tick" and not any((new_campaign, repair, resume_catalog, resume_context, resume_capacity)) and (state.get("blocked") or
                                  not state["armed"] and not state["active"] and not any(state.get(slot) for slot in ("parallel", "evaluation", "expansion", "context")) and state["phase"] != "preflight"):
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
        if new_campaign:
            tick(state,cfg,launch,observe,persist,quota)
            return
        if repair:
            recover_expansion(state,cfg)
        if resume_catalog:
            state.update(catalog_recovered=True, phase="trial", armed=True, quota_seconds=quota(),
                         reason="Verified independent artist coverage on the exhausted licensed corpus")
            persist(state,"Resume with verified partial corpus and fresh artist-separated evaluation")
        if resume_context and not state["armed"]:
            state.update(phase="trial", armed=True, reason="Independent musical genre experiment on the verified expanded corpus")
            persist(state,"Resume independent genre evaluation after the ranking campaign")
        if resume_capacity and not state["armed"]:
            compact = any(slot == "parallel" and spec.get("refines_rejected_width")
                          for slot, spec in jobs_for(state, cfg))
            state.update(phase="trial", armed=True,
                         reason=("Refine the approved compact architecture on the expanded training fold"
                                 if compact else "Retry the failed capacity stage with verified parent weight transfer"))
            persist(state,"Resume bounded compact refinement" if compact else "Resume the corrected capacity stage")
        if state["armed"] and not state.get("acceleration_plan"):
            plan = initial_plan(state, cfg)
            if plan:
                state["acceleration_plan"] = plan
                state["quota_seconds"] = quota()
                state["reason"] = "Balanced frozen by validation; independent test and corpus preparation can overlap"
                persist(state, "Freeze the validation-selected balanced checkpoints before opening test")
        if state["active"]:
            original = state["active"]
            try:
                observe(state, cfg)
            except Blocked:
                if (not state.get("acceleration_plan") or original["spec"].get("method") != "control"
                    or original.get("status") not in {"ERROR","FAILED","CANCELLED"}):
                    raise
                state["legacy_control_failure"] = original
                state["charged_gpu_seconds"] += original["reserved_seconds"]
                state["active"] = None
                persist(state, "Record a terminal legacy control job independently of the qualified campaign")
        for slot in ("evaluation","expansion"):
            if state.get(slot):
                observe(state, cfg, slot)
        if state.get("context"):
            try:
                observe(state,cfg,"context")
            except Blocked:
                if state["context"].get("status") not in {"ERROR","FAILED","CANCELLED","COMPLETE"}:
                    raise
                if state["context"].get("status") == "COMPLETE":
                    state["context"]["status"] = "INVALID_OUTPUT"
                state["context_failure"] = state["context"]
                state["context"] = None
                if state.get("acceleration_plan"):
                    stage_status(state, cfg)
                persist(state,"Record terminal musical context job independently")
        if state.get("parallel"):
            try:
                observe(state, cfg, "parallel")
            except Blocked:
                if state["parallel"].get("status") not in {"ERROR", "FAILED", "CANCELLED"}:
                    raise
                previous_failure = state.get("parallel_failure")
                if previous_failure and previous_failure["id"] != state["parallel"]["id"]:
                    state.setdefault("failed_parallel_jobs", {})[previous_failure["id"]] = previous_failure
                state["parallel_failure"] = state["parallel"]
                state["parallel"] = None
                if state.get("acceleration_plan"):
                    stage_status(state, cfg)
                persist(state, "Record terminal CPU job and preserve independent work")
        if state["armed"] and not state.get("blocked"):
            independent = context_job(state,cfg)
            if independent:
                launch(state,cfg,independent,"context")
            if state.get("acceleration_plan"):
                planned = list(jobs_for(state, cfg))
                for slot, spec in planned:
                    launch(state, cfg, spec, slot)
                if not planned and cfg.get("intensive_training") and not any(state.get(slot) for slot in ("active","parallel","evaluation","expansion","context")):
                    stage_status(state, cfg)
                    persist(state, "Finish bounded intensive campaign")
            elif not state["active"] and not state.get("parallel"):
                spec = next_job(state, cfg)
                if spec:
                    launch(state, cfg, spec)
            elif state["active"]:
                spec = independent_batch(state, cfg)
                if spec:
                    launch(state, cfg, spec, "parallel")
    except Blocked as exc:
        state.update(armed=False, reason=str(exc), blocked=True)
        persist(state, "Pause Kaggle campaign with a verified diagnostic")
        raise SystemExit(str(exc)) from None
    except (HTTPError, subprocess.CalledProcessError, subprocess.TimeoutExpired, ValueError, OSError, KeyError, TypeError) as exc:
        # Never print SDK errors, headers, response bodies or notebook payloads.
        if isinstance(exc, KeyError) and exc.args and exc.args[0] in {
                "trials","results","artist_split","archive","fingerprint","sha256","id","data_sha"}:
            print(f"Required campaign field absent: {exc.args[0]}", flush=True)
        code = exc.response.status_code if isinstance(exc, HTTPError) and exc.response is not None else None
        state.update(armed=False, blocked=True, reason=f"Campaign request failed ({type(exc).__name__}, HTTP {code})")
        persist(state, "Record recoverable campaign interruption")
        raise SystemExit(state["reason"]) from None


if __name__ == "__main__":
    main()
