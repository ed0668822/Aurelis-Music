"""Deterministic experiment and budget policy, independent of the network."""
from statistics import mean


EXPERIMENTS = ("control", "residual", "contrastive", "balanced", "wider")


def reserve(cfg, state, remaining, request):
    return 0 < request <= min(cfg["budget_seconds"] - state["charged_gpu_seconds"],
                              remaining - cfg["reserve_seconds"])


def completed(state, kind, **attributes):
    return [job for job in state["jobs"].values() if job["spec"]["kind"] == kind
            and all(job["spec"].get(k) == v for k, v in attributes.items())]


def next_job(state, cfg):
    phase = state["phase"]
    if phase == "recover":
        base = cfg["legacy"]
        return dict(kind="recover", sources=[base["features"], base["checkpoint"]],
                    input_hash=base["sha256"])
    level = state["dataset_level"]
    if phase == "prepare":
        parents = completed(state, "prepare")
        previous = max(parents, key=lambda job: job["spec"]["target"]) if parents else None
        target = cfg["targets"][level]
        if previous:
            target = min(target, previous["result"]["tracks"] + 1000)
        return dict(kind="prepare", target=target,
                    sources=[cfg["legacy"]["features"]] + ([previous["ref"]] if previous else []),
                    parent_hash=previous["sha256"]["features.npz"] if previous else None)
    if phase not in {"trial", "final"}:
        return None
    data = completed(state, "prepare", target=cfg["targets"][level])[0]
    if phase == "final":
        finalists = [state["jobs"][job_id] for job_id in state["finalists"]]
        return dict(kind="final", sources=list(dict.fromkeys([data["ref"], *[job["ref"] for job in finalists]])),
                    data_sha=data["sha256"]["features.npz"],
                    checkpoint_hashes=[job["sha256"]["checkpoint.pt"] for job in finalists])
    return batch_for(state, cfg, EXPERIMENTS[state["experiment"]], data)


def batch_for(state, cfg, method, data):
    target = data["spec"]["target"]
    trials = []
    sources = [data["ref"]]
    for seed in cfg["seeds"]:
        hits = completed(state, "trial", target=target, method=method, seed=seed)
        previous = max(hits, key=lambda job: job["result"]["epoch"]) if hits else None
        if previous and (previous["result"]["converged"] or previous["result"]["epoch"] >= 150):
            continue
        if previous:
            sources.append(previous["ref"])
        trials.append(dict(kind="trial", target=target, method=method, seed=seed,
                           data_sha=data["sha256"]["features.npz"], epochs=150,
                           checkpoint_sha=previous["sha256"]["checkpoint.pt"] if previous else None))
    if not trials:
        return None
    device = "cpu" if target <= 5000 else "cuda"
    return dict(kind="batch", target=target, method=method, trials=trials,
                sources=list(dict.fromkeys(sources)), device=device,
                work_seconds=650 if device == "cpu" else 420)


def independent_batch(state, cfg):
    active = state.get("active")
    if (not active or state.get("parallel") or state["phase"] != "trial"
        or active["spec"].get("method") != "control"
        or not active["reserved_seconds"] or active["spec"]["target"] > 1000
        or state.get("parallel_failure")):
        return None
    data = completed(state, "prepare", target=active["spec"]["target"])[0]
    # The methods are already fixed and share a frozen corpus. Compute them
    # ahead of time while the control runs, but advance the gate in order.
    for method in EXPERIMENTS[1:]:
        spec = batch_for(state, cfg, method, data)
        if spec:
            return spec
    return None


def policy_result(jobs, cfg):
    rows = [job["result"] for job in jobs]
    qualify = (min(row["lower95"] for row in rows) > 0
               and mean(row["delta_ndcg10"] for row in rows) >= cfg["minimum_delta"]
               and mean(row["delta_recall10"] for row in rows) >= -cfg["maximum_recall_loss"])
    return qualify, mean(row["ndcg10"] for row in rows)


def phase_after(state, cfg, job, result):
    kind = job["spec"]["kind"]
    if kind == "recover":
        state["progress"]["automation"].append("checkpoint recovered in another GPU session")
        if not result.get("resumed"):
            state.update(phase="blocked", armed=False, reason="Legacy checkpoint did not pass continuation")
        else:
            state.update(phase="prepare", reason="Preparing the first licensed expansion in CPU")
    elif kind == "prepare":
        if result["tracks"] < job["spec"]["target"]:
            if state.get("finalists"):
                # The previously qualified tier is still eligible for independent evaluation.
                state.update(dataset_level=state["dataset_level"] - 1, phase="final",
                             reason="Licensed corpus exhausted; evaluating prior qualified tier")
            else:
                state.update(phase="blocked", armed=False, reason="Insufficient licensed independent recordings")
        elif job["spec"]["target"] < cfg["targets"][state["dataset_level"]]:
            state["reason"] = "Persisted one incremental feature shard"
        else:
            if "licensed data and features verified" not in state["progress"]["automation"]:
                state["progress"]["automation"].append("licensed data and features verified")
            state.update(phase="trial", experiment=0, reason="Training on the frozen licensed corpus")
    elif kind in {"trial", "batch"}:
        while state["phase"] == "trial" and next_job(state, cfg) is None:
            target = cfg["targets"][state["dataset_level"]]
            all_runs = completed(state, "trial", target=target)
            grouped = [[max((row for row in all_runs
                             if row["spec"]["method"] == method and row["spec"]["seed"] == seed),
                            key=lambda row: row["result"]["epoch"])
                        for seed in cfg["seeds"]]
                       for method in EXPERIMENTS[:state["experiment"] + 1]]
            qualified = [(policy_result(rows, cfg)[1], rows) for rows in grouped
                         if policy_result(rows, cfg)[0]]
            if qualified:
                state["finalists"] = [row["id"] for row in max(qualified, key=lambda pair: pair[0])[1]]
            if state["experiment"] + 1 < len(EXPERIMENTS):
                state["experiment"] += 1
            elif qualified and state["dataset_level"] + 1 < len(cfg["targets"]):
                state.update(dataset_level=state["dataset_level"] + 1, experiment=0, phase="prepare",
                             reason="Validation gate passed; expanding licensed data")
            elif qualified:
                state.update(phase="final", reason="Frozen candidates ready for independent final evaluation")
            elif state.get("finalists") and state["dataset_level"] > 0:
                state.update(dataset_level=state["dataset_level"] - 1, phase="final",
                             reason="Larger tier regressed; evaluating prior qualified tier")
            else:
                state.update(phase="complete", armed=False, reason="Authorized ranking experiments below promotion gate")
    elif kind == "final":
        state["progress"]["training"].append("independent ranking evaluated")
        if result.get("passed"):
            state["progress"]["validation"].append("FP32 ranking ONNX parity in CPU")
        state.update(phase="complete", armed=False,
                     reason="Final ranking passed; Android review pending" if result.get("passed")
                     else "Independent ranking evaluation did not pass")


def validated_progress(state):
    # Four equal automation checks, five module gates, three export gates
    # and three Android/identity gates. Only observed milestones count.
    weights = {"automation": (20, 4), "training": (50, 5),
               "validation": (15, 3), "integration": (15, 3)}
    return sum(weight * min(total, len(set(state["progress"].get(group, [])))) / total
               for group, (weight, total) in weights.items())


def render(state):
    active = state["active"] or {}
    progress = state["progress"]
    lines = ["# Aurelis Intelligence Beta", "",
             f"- Gestor {'armado' if state['armed'] else 'en pausa'}",
             f"- Etapa actual: {state['phase']}",
             f"- Motivo: {state.get('reason', '—')}",
             f"- GPU imputada al presupuesto: {state['charged_gpu_seconds'] / 3600:.2f} h",
             f"- GPU reservada: {active.get('reserved_seconds', 0) / 3600:.2f} h",
             f"- Cuota libre observada antes de la última solicitud: {state.get('quota_seconds', 0) / 3600:.2f} h",
             f"- Progreso general validado: {validated_progress(state):g} %",
             "- Progreso de convergencia: no estimable", "",
             "## Trabajo comprobado", ""]
    lines += [f"- {group}: {', '.join(hits) or 'pendiente'}" for group, hits in progress.items()]
    for title, job in (("Notebook activo", active), ("Entrenamiento CPU", state.get("parallel")),
                       ("Prueba reservada",state.get("evaluation")), ("Preparación ampliada",state.get("expansion")), ("Contexto musical",state.get("context"))):
        if job:
            lines += ["", f"{title}: {link(job['ref'])} · {job['status']}"]
    for title, key in (("Entrenamiento CPU", "parallel_failure"), ("Contexto musical", "context_failure")):
        if failure := state.get(key):
            lines += ["", f"{title} · {link(failure['ref'])} · {failure['status']}"]
    if state.get("review_wait"):
        lines += ["", f"Ventana de revisión hasta {state['review_wait']}"]
    if request := state.get("finalization_request"):
        lines += ["", "## Finalización acotada", "", f"- Límite UTC: {request['deadline']}", f"- Estado: {request.get('status', 'solicitado')}",
                  "- Checkpoints intensivos identificados; la carga vuelve a comprobar sus SHA-256.",
                  "- CPU FP32, 4 hilos, batch 128, máximo 12 épocas por semilla; paciencia 4.",
                  "- ONNX aprobado intacto; no se declara entrenamiento por estado ACCEPTED/RUNNING.",
                  "- Evaluación externa y Android: consultar las ejecuciones de Actions; no son aprobaciones nuevas."]
        for job in state["jobs"].values():
            if job["spec"].get("finalization"):
                for row in job["result"]["results"]:
                    checksum = job["sha256"]["checkpoint-%s.pt" % row["seed"]]
                    lines.append(f"- Semilla {row['seed']}: {row['optimizer_steps']} pasos verificados, {row['epoch']} épocas; checkpoint {checksum}")
    if campaign := state.get("two_hour_campaign"):
        lines.extend(["", "## Campaña de dos horas", "",
                      f"- ID: {campaign['id']}",
                      f"- Etapa: {campaign.get('stage')}",
                      f"- Kaggle: {campaign.get('kaggle_status')}",
                      f"- Pasos verificados: {campaign.get('optimizer_steps')}",
                      f"- Grabaciones verificadas: {campaign.get('verified_recordings', 'pendiente')}",
                      f"- Decisión: {campaign.get('decision', 'pendiente')}"])
        if refs := campaign.get("references"):
            lines.append(f"- Referencias: {refs['approved_parameters']} parámetros aprobados, "
                         f"{refs['comparison_parameters']} en comparación, "
                         f"nDCG@10 de validación {refs['comparison_mean_validation_ndcg10']:.5f}")
        if campaign.get("notebook"):
            lines.append(f"- Notebook: {link(campaign['notebook'])}")
        for kind, run in campaign.get("evidence",{}).items():
            fields = ", ".join(f"{key}={value}" for key,value in run.items() if key!="run")
            lines.append(f"- [{kind}](https://github.com/ed0668822/Aurelis-Music/actions/runs/{run['run']}) · {fields}")
    if integration := state.get("approved_android_integration"):
        model = integration["model"]
        lines += ["", "## Integración Android del modelo aprobado", "",
                  f"- Respaldo `{integration['backup_tag']}` en `{integration['backup_sha']}`.",
                  f"- Código `{integration['implementation_commit']}`. ONNX {model['precision']} con "
                  f"{model['parameters']} parámetros. SHA‑256 `{model['sha256']}`. "
                  f"Pasos del optimizador en esta integración: {model['optimizer_steps']}."]
        actions = "https://github.com/ed0668822/Aurelis-Music/actions/runs"
        if emulator := integration.get("verified_integration_emulator"):
            lines += [f"- Compilación, pruebas unitarias y paridad ONNX del APK ARM64 en emulador "
                      f"{emulator['abi']}. [Ejecución y APK]({actions}/{emulator['run']}).",
                      f"- Cabeza ONNX a {emulator['ranker_threads']} hilo, {emulator['samples']} muestras. "
                      f"p50 {emulator['p50_ms']:.3f} ms, p95 {emulator['p95_ms']:.3f} ms y "
                      f"p99 {emulator['p99_ms']:.3f} ms. PSS del proceso antes y después "
                      f"{emulator['process_pss_before_kib']} y {emulator['process_pss_after_kib']} KiB."]
        validation = integration["integration_validation"]
        for title, key in (("Validación ONNX", "approved_onnx_run"), ("Compilación, lint y pruebas Android", "android_run")):
            if run := validation.get(key):
                lines.append(f"- [{title}]({actions}/{run}) · {validation.get(key + '_status', 'consultar ejecución')}.")
        if integration.get("physical_arm64") == "not_measured":
            lines.append("- Prueba en ARM64 físico pendiente.")
    if beta := state.get("beta_stabilization"):
        links = "https://github.com/ed0668822/Aurelis-Music/actions/runs"
        lines += ["", "## Estabilización de Aurelis Intelligence Beta", ""]
        if sample := beta.get("external_sample"):
            lines.append(f"- Muestra externa con {sample['validation']} artistas de validación "
                         f"y {sample['test']} de prueba. [Inventario sellado]({links}/{sample['run']}).")
        if corpus := beta.get("corpus_capacity"):
            lines.append(f"- FMA Large tiene {corpus['candidate_recordings']} grabaciones candidatas de "
                         f"{corpus['candidate_artists']} artistas. Son registros de catálogo. "
                         f"La validación acústica queda pendiente. [Inventario]({links}/{corpus['run']}).")
        if runtime := beta.get("emulator"):
            lines.append(f"- Prueba local en {runtime['abi']}, APK ARM64. "
                         f"{runtime['audio_underruns']} underruns y {runtime['rebuffer_events']} "
                         f"rebufferings durante {runtime['playback_overlap_ms']} ms de progreso. "
                         f"[Resultados]({links}/{runtime['run']}).")
        for label, field in (("Android y ONNX", "android_runtime_run"),
                             ("Evaluación externa", "external_evaluation_run")):
            if verified_run := beta.get("verification", {}).get(field):
                lines.append(f"- [{label}]({links}/{verified_run}) · {beta.get(field + '_status', 'consultar ejecución')}.")
        if beta.get("physical_arm64") == "not_measured":
            lines.append("- Diagnóstico en Android ARM64 físico pendiente.")
        lines.append(f"- Entrenamiento iniciado: {'sí' if beta['training_started'] else 'no'}. "
                     f"GPU utilizada en esta estabilización: {beta['gpu_seconds']} s.")
    lines += ["", "## Salidas comprobadas", ""]
    for job in sorted(state["jobs"].values(), key=lambda row: row["finished"]):
        result = job["result"]
        checkpoint = job["sha256"].get("checkpoint.pt", "—")
        if job["spec"]["kind"] == "context":
            validation = next((item for item in result.get("validation", [])
                               if item.get("seed") == result.get("selected_seed")), {})
            lines.append(f"- contexto · {link(job['ref'])} · grabaciones {result['tracks']} · "
                         f"parámetros {result['parameters']} · mAP de validación {validation.get('map', '—')} · "
                         f"{'aprobado' if result['passed'] else 'sin aprobación'} · {result.get('seconds', '—')} s")
            continue
        lines.append(f"- {job['spec']['kind']} · {link(job['ref'])} · "
                     f"grabaciones {result.get('tracks', '—')} · época {result.get('epoch', '—')} · "
                     f"parámetros {result.get('parameters', '—')} · "
                     f"nDCG@10 {result.get('ndcg10', '—')} · referencia {result.get('baseline_ndcg10', '—')} · "
                     f"checkpoint {checkpoint}")
    handoff = state.get("handoff", {})
    for caption, key in (("Recuperación automática verificada", "recovery"),
                         ("Envío automático de la siguiente etapa", "next_submission")):
        if key in handoff:
            lines += ["", f"[{caption}](https://github.com/ed0668822/Aurelis-Music/actions/runs/{handoff[key]})"]
    run = state.get("actions_run")
    if run:
        lines += ["", f"[Última ejecución de control](https://github.com/ed0668822/Aurelis-Music/actions/runs/{run})"]
    return "\n".join(lines) + "\n"


def link(ref):
    name, version = ref.rsplit("/", 1)
    return f"[v{version} de {name}](https://www.kaggle.com/code/{name}/output)"
