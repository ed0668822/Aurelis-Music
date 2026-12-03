"""Freeze the first holdout submission and prepare expansion without reading it."""
from statistics import mean
from math import isfinite
from datetime import datetime, timezone, timedelta

from campaign_policy import completed, policy_result
from operating_policy import context_job, usable_expansion


def cohort(state, cfg, target, method, width=None):
    rows = completed(state, "trial", target=target, method=method)
    latest = []
    for seed in cfg["seeds"]:
        choices = [row for row in rows if row["spec"].get("width") == width and row["spec"]["seed"] == seed]
        if not choices:
            return []
        row = max(choices, key=lambda item: item["result"]["epoch"])
        result = row["result"]
        if not (result["converged"] or result["epoch"] >= 150):
            return []
        latest.append(row)
    return latest


def initial_plan(state, cfg):
    settings = cfg.get("acceleration")
    if not settings:
        return None
    if state.get("acceleration_plan"):
        return state["acceleration_plan"]
    corpus = completed(state, "prepare", target=settings["base"])
    if len(corpus) != 1:
        return None
    base = corpus[0]
    chosen = cohort(state, cfg, settings["base"], settings["selection"])
    compare = cohort(state, cfg, settings["base"], settings["comparison"])
    if not chosen or not compare:
        return None
    approved, score = policy_result(chosen, cfg)
    _, alternative = policy_result(compare, cfg)
    if not approved or score < alternative:
        return None
    return dict(base=base["id"], selected=[r["id"] for r in chosen], comparison=[r["id"] for r in compare],
                validation_ndcg10=score, comparison_ndcg10=alternative,
                baseline_ndcg10=mean(r["result"]["baseline_ndcg10"] for r in chosen))


def holdout(state, data, rows, purpose, parents=()):
    spec = dict(kind="final", purpose=purpose, target=data["result"]["tracks"],
                sources=list(dict.fromkeys([data["ref"], *[row["ref"] for row in (*rows,*parents)]])),
                data_sha=data["sha256"]["features.npz"],
                checkpoint_hashes=[row["sha256"]["checkpoint.pt"] for row in rows])
    if parents:
        spec["parent_checkpoints"] = [row["sha256"]["checkpoint.pt"] for row in parents]
    return spec


def compact_refinement(state, cfg, target):
    """One bounded, same-width alternative after the authorized scale retry regresses."""
    recovery = cfg.get("capacity_recovery") or {}
    if target != recovery.get("tracks"):
        return None
    rejected_width = recovery.get("width")
    if rejected_width not in cfg["acceleration"]["widths"]:
        return None
    rows = cohort(state, cfg, target, cfg["acceleration"]["selection"], rejected_width)
    if not rows or approves_capacity(rows, cfg):
        return None
    parents = [state["jobs"][key] for key in state["acceleration_plan"]["selected"]]
    widths = {row["spec"].get("width") or 256 for row in parents}
    if len(widths) != 1:
        return None
    width = widths.pop()
    if width >= rejected_width or width in cfg["acceleration"]["widths"]:
        return None
    return width, rejected_width


def compact_recovery_spec(state, cfg, spec, failed):
    """One private CPU preflight and one serial retry, never a blind loop."""
    recovery = cfg.get("compact_recovery") or {}
    original = recovery.get("failed_id")
    if not original or spec["target"] != recovery.get("tracks"):
        return spec if failed.get("spec") != spec else None
    previous_spec = failed.get("spec") or {}
    if previous_spec.get("diagnoses") == original or previous_spec.get("retry_of") == original:
        return None
    if failed.get("id") != original:
        return spec if failed.get("spec") != spec else None
    probes = completed(state, "probe", diagnoses=original)
    probe_spec = dict(kind="probe", purpose="compact-preflight", device="cpu",
                      target=spec["target"], sources=spec["sources"], trials=spec["trials"],
                      diagnoses=original, refines_rejected_width=spec["refines_rejected_width"])
    repair_id = recovery.get("repair_probe_id")
    verified_probe = probes[0] if len(probes) == 1 else None
    if repair_id:
        originals = [row for row in probes if row["id"] == repair_id]
        repairs = [row for row in probes if row["spec"].get("repairs_probe") == repair_id]
        if len(originals) != 1 or len(repairs) > 1 or len(probes) != 1 + len(repairs):
            return None
        result = originals[0]["result"]
        checks = result.get("checks") or []
        if (result.get("passed") is not False or result.get("optimizer_steps") != 0
            or result.get("device") != "cpu" or result.get("target") != spec["target"]
            or [item.get("seed") for item in checks] != cfg["seeds"]
            or any(item.get("passed") is not False or item.get("stage") != "validation_forward"
                   or item.get("error_type") != "NameError" for item in checks)):
            return None
        if not repairs:
            return (dict(probe_spec, repairs_probe=repair_id, repair="explicit_validation_arguments")
                    if previous_spec == spec else None)
        verified_probe = repairs[0]
    # A changed spec is allowed only as continuation of a successful retry
    # with real new checkpoints; it must never resubmit the original experiment.
    passed = verified_probe and verified_probe["result"].get("passed") is True
    if previous_spec != spec:
        if passed and completed(state, "batch", retry_of=original):
            return dict(spec, workers=1, retry_of=original, preflight=verified_probe["id"])
        return None
    if not probes:
        return probe_spec
    if passed:
        return dict(spec, workers=1, retry_of=original, preflight=verified_probe["id"])
    return None


def low_rate_job(state, cfg, data, parents):
    """One distinct experiment after a completed rejected compact cohort."""
    request = cfg.get("low_rate_refinement") or {}
    previous = state["jobs"].get(request.get("after"), {})
    if (not request or previous.get("status") != "COMPLETE"
        or previous.get("spec", {}).get("kind") != "batch"
        or previous.get("spec", {}).get("target") != data["result"]["tracks"]
        or previous.get("spec", {}).get("retry_of") is None
        or state.get("reason") == "Paused by maintainer"
        or completed(state, "refine", after=request["after"])
        or (state.get("parallel_failure") or {}).get("spec", {}).get("kind") == "refine"):
        return None
    rejected = cohort(state, cfg, data["result"]["tracks"], "balanced", 256)
    if (len(rejected) != len(cfg["seeds"]) or approves_capacity(rejected, cfg)
        or [row["id"] for row in rejected] != [f"{request['after']}-{seed}" for seed in cfg["seeds"]]):
        return None
    if [row["spec"]["seed"] for row in parents] != cfg["seeds"]:
        return None
    return dict(kind="refine", purpose="low-rate-validation", after=request["after"],
                target=data["result"]["tracks"], data_sha=data["sha256"]["features.npz"],
                sources=list(dict.fromkeys([data["ref"], *[row["ref"] for row in parents]])),
                trials=[dict(seed=row["spec"]["seed"], warm_sha=row["sha256"]["checkpoint.pt"])
                        for row in parents], device="cpu", epochs=12, learning_rate=0.00003,
                refines_rejected_width=cfg["capacity_recovery"]["width"],
                minimum_delta=cfg["minimum_delta"], maximum_recall_loss=cfg["maximum_recall_loss"])


def intensive_time_available(cfg, seconds, now=None):
    request = cfg.get("intensive_training") or {}
    if not request.get("deadline"):
        return False
    now = now or datetime.now(timezone.utc)
    return now + timedelta(seconds=seconds) <= datetime.fromisoformat(request["deadline"])


def intensive_jobs(state, cfg, data, parents):
    request = cfg.get("intensive_training") or {}
    previous = state["jobs"].get(request.get("after"), {})
    if (not request or state.get("reason") == "Paused by maintainer"
        or previous.get("status") != "COMPLETE"
        or previous.get("spec", {}).get("kind") != "refine"
        or previous.get("spec", {}).get("target") != data["result"]["tracks"]
        or refinement_passes(previous["result"], previous["spec"])
        or [row["spec"]["seed"] for row in parents] != cfg["seeds"]):
        return
    after = request["after"]
    failed = state.get("parallel_failure") or {}
    runs = completed(state, "refine", after=after, purpose="intensive-validation")
    finalization = request.get("finalization") is True
    if not runs:
        if (failed.get("spec", {}).get("after") == after or
                not intensive_time_available(cfg, 1200 if finalization else 3600)):
            return
        continuation = request.get("continuation") is True
        trials = [dict(seed=row["spec"]["seed"], warm_sha=row["sha256"]["checkpoint.pt"]) for row in parents]
        sources = [data["ref"], *[row["ref"] for row in parents]]
        if finalization:
            warm = state["jobs"].get(request.get("warm_from"), {})
            if (warm.get("status") != "COMPLETE" or warm.get("spec", {}).get("strategy") != "anchored-contrastive"
                or warm["spec"].get("target") != data["result"]["tracks"]
                or not verify_refinement(warm["spec"], warm["result"], warm["sha256"])
                or any(row.get("parameters") != 161139 for row in warm["result"]["results"])):
                return
            sources.append(warm["ref"])
            for trial in trials:
                trial["approved_sha"] = trial["warm_sha"]
                trial["warm_sha"] = warm["sha256"][f"checkpoint-{trial['seed']}.pt"]
        elif continuation:
            if (previous["spec"].get("strategy") != "anchored-contrastive"
                    or previous["spec"].get("continuation")
                    or not verify_refinement(previous["spec"], previous["result"], previous["sha256"])):
                return
            sources.append(previous["ref"])
            for trial in trials:
                trial["approved_sha"] = trial["warm_sha"]
                trial["warm_sha"] = previous["sha256"][f"checkpoint-{trial['seed']}.pt"]
        spec = dict(kind="refine", purpose="intensive-validation", after=after,
            strategy="anchored-contrastive", deadline=request["deadline"],
            target=data["result"]["tracks"], data_sha=data["sha256"]["features.npz"],
            sources=list(dict.fromkeys(sources)), trials=trials, device="cpu",
            epochs=24 if continuation else 48, learning_rate=.00005 if continuation else .0001,
            refines_rejected_width=cfg["capacity_recovery"]["width"],
            minimum_delta=cfg["minimum_delta"], maximum_recall_loss=cfg["maximum_recall_loss"])
        if finalization:
            spec.update(finalization=True, epochs=12, learning_rate=.00003)
        if continuation:
            spec["continuation"] = True
        yield "parallel", spec
        return
    if (len(runs) != 1 or not refinement_passes(runs[0]["result"], runs[0]["spec"])
        or state.get("evaluation") or completed(state, "final", purpose="intensive-ranking")
        or not intensive_time_available(cfg, 2100)):
        return
    job = runs[0]
    yield "evaluation", dict(kind="final", purpose="intensive-ranking", target=data["result"]["tracks"],
        deadline=request["deadline"], data_sha=data["sha256"]["features.npz"],
        sources=list(dict.fromkeys([data["ref"], job["ref"], *[row["ref"] for row in parents]])),
        checkpoint_hashes=[job["sha256"][f"checkpoint-{seed}.pt"] for seed in cfg["seeds"]],
        parent_checkpoints=[row["sha256"]["checkpoint.pt"] for row in parents])


def verify_refinement(spec, result, sums):
    rows = result.get("results")
    if (result.get("device") != "cpu" or result.get("tracks") != spec["target"]
        or result.get("strategy") != spec.get("strategy")
        or result.get("learning_rate") != spec["learning_rate"]
        or result.get("epochs") != spec["epochs"] or not isinstance(rows, list)
        or len(rows) != len(spec["trials"])
        or set(sums) != {"campaign_result.json", *[f"checkpoint-{t['seed']}.pt" for t in spec["trials"]]}):
        return False
    metrics = ("ndcg10", "recall10", "delta_ndcg10", "delta_recall10",
               "lower95", "upper95", "recall_lower95", "recall_upper95")
    for row, trial in zip(rows, spec["trials"], strict=True):
        if (row.get("seed") != trial["seed"] or row.get("parent_sha") != trial["warm_sha"]
            or (spec.get("continuation") and row.get("approved_sha") != trial.get("approved_sha"))
            or (not (type(row.get("epoch")) is int and 1 <= row["epoch"] <= spec["epochs"]) if spec.get("finalization") else row.get("epoch") != spec["epochs"])
            or type(row.get("best_epoch")) is not int
            or not 0 <= row["best_epoch"] <= row["epoch"]
            or type(row.get("optimizer_steps")) is not int or row["optimizer_steps"] <= 0):
            return False
        for name in ("epoch_zero_vs_ced", "candidate_vs_ced", "candidate_vs_parent"):
            values = row.get(name, {})
            if any(type(values.get(k)) not in (int, float) or not isfinite(values[k]) for k in metrics):
                return False
            if values.get("fold_tracks") != result.get("validation_tracks"):
                return False
    return True


def refinement_passes(result, spec):
    rows = []
    for row in result["results"]:
        parent = row["candidate_vs_parent"]
        rows.append({"result": dict(row["candidate_vs_ced"],
                         parent_delta_ndcg10=parent["delta_ndcg10"],
                         parent_delta_recall10=parent["delta_recall10"], parent_lower95=parent["lower95"])})
    return approves_capacity(rows, spec)


def jobs_for(state, cfg):
    plan = state["acceleration_plan"]
    settings = cfg["acceleration"]
    base = state["jobs"][plan["base"]]
    selected = [state["jobs"][key] for key in plan["selected"]]
    initial = completed(state, "final", purpose="balanced-base")
    if not initial and not state.get("evaluation"):
        alternatives = [state["jobs"][key] for key in plan["comparison"]]
        spec = holdout(state, base, selected, "balanced-base")
        spec["comparison_checkpoints"] = [row["sha256"]["checkpoint.pt"] for row in alternatives]
        spec["sources"] = list(dict.fromkeys([*spec["sources"], *[row["ref"] for row in alternatives]]))
        yield "evaluation", spec
    shards = completed(state, "prepare", purpose="fresh-expansion")
    previous = max(shards, key=lambda job:job["result"]["tracks"]) if shards else base
    if not state.get("expansion") and previous["result"]["tracks"] < settings["next"]:
        if not shards or (previous["result"].get("time_limited") and
                          previous["result"]["tracks"] > previous["result"].get("cached_tracks", 0)):
            yield "expansion", dict(
                kind="prepare", purpose="fresh-expansion", target=settings["next"],
                fresh_split=not shards, parent_hash=previous["sha256"]["features.npz"],
                sources=[cfg["legacy"]["features"],previous["ref"]])
    if (not initial or not initial[0]["result"].get("passed") or not usable_expansion(previous["result"],settings)):
        return
    if state.get("parallel"):
        return
    parent = []
    refinement = compact_refinement(state, cfg, previous["result"]["tracks"])
    # Do not compare an already completed wider cohort against a different parent.
    # Only one compact alternative is authorized; the original promotion gate stays intact.
    if refinement and cfg.get("intensive_training"):
        yield from intensive_jobs(state, cfg, previous, selected)
        return
    if refinement:
        alternative = low_rate_job(state, cfg, previous, selected)
        if alternative:
            yield "parallel", alternative
            return
    widths = [refinement[0]] if refinement else settings["widths"]
    for width in widths:
        latest = cohort(state,cfg,previous["result"]["tracks"],settings["selection"],width)
        if latest:
            if not approves_capacity(latest,cfg):
                break
            parent,selected = selected,latest
            continue
        spec = scale_batch(state,cfg,previous,selected,width)
        if spec:
            if refinement:
                spec["refines_rejected_width"] = refinement[1]
            failed = state.get("parallel_failure") or {}
            if refinement:
                spec = compact_recovery_spec(state, cfg, spec, failed)
            elif failed.get("spec") == spec:
                spec = None
            if spec is None:
                break
            yield "parallel", spec
        return
    if (selected[0]["spec"].get("width") and not state.get("evaluation")
        and not completed(state,"final",purpose="expanded-ranking")):
        yield "evaluation", holdout(state,previous,selected,"expanded-ranking",parent)


def approves_capacity(rows, cfg):
    if not policy_result(rows,cfg)[0]:
        return False
    scores = [row["result"] for row in rows]
    return (all(row.get("parent_lower95", float("-inf")) > 0 for row in scores)
            and mean(row.get("parent_delta_ndcg10", float("-inf")) for row in scores) >= .005
            and mean(row.get("parent_delta_recall10", float("-inf")) for row in scores) >= -.01)


def scale_batch(state,cfg,data,parents,width):
    trials = []
    sources = [data["ref"]]
    for parent in parents:
        seed = parent["spec"]["seed"]
        earlier = [row for row in completed(state,"trial",target=data["result"]["tracks"],method="balanced",seed=seed)
                   if row["spec"].get("width")==width]
        last = max(earlier,key=lambda row:row["result"]["epoch"]) if earlier else None
        if last and (last["result"]["converged"] or last["result"]["epoch"]>=150):
            continue
        sources.append((last or parent)["ref"])
        trials.append(dict(kind="trial",target=data["result"]["tracks"],method="balanced", seed=seed, width=width,
                           data_sha=data["sha256"]["features.npz"],epochs=150,
                           checkpoint_sha=last["sha256"]["checkpoint.pt"] if last else None,
                           warm_sha=parent["sha256"]["checkpoint.pt"] if last is None else None))
    if trials:
        # Small heads are already faster end-to-end in CPU. Keep sampling
        # throughput and elapsed time in reports before considering GPUs.
        spec = dict(kind="batch", purpose="capacity", target=data["result"]["tracks"], method="balanced",
                    device="cpu", work_seconds=1800, trials=trials, sources=list(dict.fromkeys(sources)))
        recovery = cfg.get("capacity_recovery",{})
        if (spec["target"],width) == (recovery.get("tracks"),recovery.get("width")):
            spec["replaces_terminal_job"] = recovery["failed_id"]
        return spec


def finished_campaign_capacity(state,cfg):
    previous = state.get("parallel_failure") or {}
    recovery = cfg.get("capacity_recovery")
    if not (recovery and state.get("acceleration_plan") and state.get("phase") == "complete"
            and not state.get("blocked") and not state.get("armed")
            and state.get("reason") != "Paused by maintainer"):
        return False
    return any((slot == "evaluation" and spec.get("purpose") == "intensive-ranking") or slot == "parallel" and (
        (previous.get("id") == recovery["failed_id"] and spec.get("replaces_terminal_job") == previous["id"])
        or (spec.get("refines_rejected_width") == recovery["width"]
            and spec.get("target") == recovery["tracks"]))
        for slot, spec in jobs_for(state,cfg))


def stage_status(state, cfg):
    initial = completed(state,"final",purpose="balanced-base")
    shards = completed(state,"prepare",purpose="fresh-expansion")
    completed_5000 = any(usable_expansion(j["result"],cfg["acceleration"]) for j in shards)
    if initial:
        observations = state["progress"]
        if "independent ranking evaluated" not in observations["training"]:
            observations["training"].append("independent ranking evaluated")
        final = completed(state,"final",purpose="expanded-ranking")
        if any(job["result"].get("passed") for job in [*initial,*final]):
            if "FP32 ranking ONNX parity in CPU" not in observations["validation"]:
                observations["validation"].append("FP32 ranking ONNX parity in CPU")
        if not initial[0]["result"].get("passed"):
            state["reason"] = "Balanced evaluated below the independent promotion threshold; expansion remains data-only"
        elif completed_5000:
            state["reason"] = "Balanced qualified; use the verified corpus and compare each width on its fresh validation fold"
    last = max(shards,key=lambda job:job["result"]["tracks"])["result"] if shards else None
    exhausted = last is not None and not completed_5000 and (
        not last.get("time_limited") or last["tracks"] <= last.get("cached_tracks",0))
    if exhausted:
        state["reason"] = "Licensed expansion stopped without the required independent artist coverage; verified partial corpus retained"
    if initial and (completed_5000 or exhausted) and not any(jobs_for(state,cfg)) and not context_job(state,cfg):
        if not any(state.get(slot) for slot in ("evaluation","expansion","parallel","active","context")):
            state.update(armed=False, phase="complete")
            refinement = compact_refinement(state, cfg, last["tracks"]) if last else None
            if refinement:
                intensive = cfg.get("intensive_training") or {}
                if intensive:
                    final = completed(state, "final", purpose="intensive-ranking")
                    runs = completed(state, "refine", purpose="intensive-validation", after=intensive["after"])
                    if final:
                        state["reason"] = ("Intensive independent candidate qualified; Android verification still required"
                                           if final[0]["result"].get("passed") else
                                           "Intensive independent evaluation rejected; approved ranking retained")
                    elif runs and not refinement_passes(runs[0]["result"], runs[0]["spec"]):
                        state["reason"] = "Intensive refinement rejected; approved ranking retained"
                    elif runs:
                        state["reason"] = "Intensive validation qualified; independent evaluation not completed"
                    else:
                        state["reason"] = "Intensive campaign stopped or deadline reached; approved ranking retained"
                    return
                low_rate = completed(state, "refine", after=(cfg.get("low_rate_refinement") or {}).get("after"))
                if low_rate:
                    job = low_rate[0]
                    state["reason"] = ("Low-rate validation gate passed; independent evaluation required before promotion"
                                       if refinement_passes(job["result"], job["spec"]) else
                                       "Low-rate refinement rejected on validation; approved ranking retained")
                    return
                failure = state.get("parallel_failure") or {}
                if failure.get("spec", {}).get("kind") == "refine":
                    state["reason"] = "Low-rate notebook stopped; approved ranking retained without retry"
                    return
                rows = cohort(state, cfg, last["tracks"], cfg["acceleration"]["selection"], refinement[0])
                if rows and not approves_capacity(rows, cfg):
                    # Retain the old failure in history; it does not describe a
                    # subsequently completed cohort rejected on actual metrics.
                    state["reason"] = "Compact refinement completed below the promotion gate; independently approved ranking retained"
                    return
                state["reason"] = "Compact refinement evaluated or stopped; retain the independently approved ranking unless a new holdout passes"
            failed = state.get("parallel_failure")
            recovery = cfg.get("compact_recovery") or {}
            probes = completed(state, "probe", diagnoses=recovery.get("failed_id")) if recovery else []
            repaired = [row for row in probes if row["spec"].get("repairs_probe")]
            latest = repaired[0] if repaired else (probes[0] if probes else None)
            if latest and not latest["result"].get("passed"):
                state["reason"] = "Compact CPU preflight failed; no training retry authorized"
                return
            if failed and failed.get("id") != cfg.get("capacity_recovery",{}).get("failed_id",""):
                state["reason"] = f"Capacity notebook ended with {failed['status']}; verified results retained"
