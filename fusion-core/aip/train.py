"""Train the own FP32 heads. No external parameter participates in optimization."""
from collections import Counter
import json
from pathlib import Path
import subprocess
import sys

import numpy as np
import onnx
import onnxruntime as ort
from scipy.signal import lfilter
import torch
from torch import nn
from torch.nn import functional as F

from prepare import HERE, SOURCES, sha, stage_ranker, write_json

SEED = 24012
SAMPLE_SHA = "60ff7e5d555b52d3f9520a718b4fa5f08a49519eb4bb3160f53ace26d2166f11"
SLOTS, WIDTH = 9, 32
ROUTES = [0, 1, 2, 3, 4, 7, 6]
MARGIN_RECALL = -0.01
ROOT = HERE.parents[1]


class AttentionBlock(nn.Module):
    def __init__(self):
        super().__init__()
        self.norm = nn.LayerNorm(192)
        self.qkv = nn.Linear(192, 576)
        self.output = nn.Linear(192, 192)
        self.ff = nn.Sequential(nn.LayerNorm(192), nn.Linear(192, 768), nn.GELU(), nn.Linear(768, 192))

    def forward(self, value, present):
        batch = value.shape[0]
        q, k, v = self.qkv(self.norm(value)).reshape(batch, 9, 3, 4, 48).permute(2, 0, 3, 1, 4)
        board = torch.matmul(q, k.transpose(-2, -1)) / (48.0 ** 0.5)
        board = board - (1.0 - present[:, None, None, :]) * 10000
        update = torch.matmul(board.softmax(-1), v).transpose(1, 2).reshape(batch, 9, 192)
        value = value + self.output(update)
        return value + self.ff(value)


class Fusion(nn.Module):
    def __init__(self):
        super().__init__()
        self.adapter = nn.Linear(WIDTH, 192)
        self.intent = nn.Linear(7, 192)
        self.slot = nn.Parameter(torch.zeros(1, SLOTS, 192))
        self.blocks = nn.ModuleList(AttentionBlock() for _ in range(4))
        self.route = nn.Linear(192, 8)
        self.attention = nn.Linear(192, 1)
        self.decision = nn.Linear(192, 3)
        self.memory = nn.Linear(192, 8)
        self.confidence = nn.Linear(192, 1)
        self.fusion = nn.Linear(192, 256)

    def forward(self, features, present, task):
        value = self.adapter(features) + self.intent(task)[:, None, :] + self.slot
        for block in self.blocks:
            value = block(value, present)
        keys = self.attention(value).squeeze(-1) - (1 - present) * 10000
        attention = keys.softmax(-1) * present
        pool = (value * attention[:, :, None]).sum(1)
        route = self.route(self.intent(task) + pool)
        return (route, attention, self.decision(pool), self.memory(value[:, -1, :]),
                self.confidence(pool), F.normalize(self.fusion(pool), dim=1))


def squash(vector):
    flat = np.asarray(vector, dtype=np.float32)[:256] if len(vector) >= 256 else np.pad(vector, (0, 256 - len(vector)))
    return flat.reshape(32, 8).sum(1) / np.float32(np.sqrt(8))


def session(path):
    options = ort.SessionOptions()
    options.intra_op_num_threads = options.inter_op_num_threads = 1
    options.enable_cpu_mem_arena = False
    return ort.InferenceSession(str(path), sess_options=options, providers=["CPUExecutionProvider"])


def normalized(array):
    return array / np.maximum(np.linalg.norm(array, axis=-1, keepdims=True), 1e-10)


def spectra(pcm):
    lower = np.asarray([125, 250, 500, 1000, 2000, 4000], dtype=np.float64)
    alpha = 1 - np.exp(-2 * np.pi * lower / 16000)
    parts = np.asarray([lfilter([c], [1, c - 1], pcm) for c in alpha])
    bands = np.diff(np.vstack([np.zeros(len(pcm)), parts, pcm]), axis=0)
    return (10 * np.log10(np.maximum(np.mean(bands ** 2, axis=1), 1e-10))).astype(np.float32)


def eq_inputs(bands):
    return np.concatenate([(bands - np.median(bands, axis=-1, keepdims=True)) / 24, (bands + 45) / 40], axis=-1)


def load_real(corpus, models, ranker):
    sys.path.insert(0, str(ROOT / "training/datasets"))
    from jamendo_verify_sample import index_audio_members, read_checksums
    from sealed_audio import recover
    sample = corpus / "verified_sample.json"
    if sha(sample) != SAMPLE_SHA:
        raise ValueError("Independent sample seal changed")
    rows = json.loads(sample.read_text())
    if len(rows) != 128 or any(len({row[key] for row in rows}) != 128 for key in ("artist", "sha256", "fingerprint")):
        raise ValueError("Expected 128 independent audio recordings and artists")
    if any(sum(row["role"] == split for row in rows) != 64 for split in ("validation", "test")):
        raise ValueError("Unexpected independent fold sizes")
    # Choose by sealed artist coverage before downloading audio or observing scores.
    # The source consists of uncompressed shards of roughly 1.7 GB each.
    shards = Counter(row["path"][:2] for row in rows)
    selected = set()
    for prefix in sorted(shards, key=lambda key: (-shards[key], key)):
        selected.add(prefix)
        usable = [row for row in rows if row["path"][:2] in selected]
        counts = Counter(row["role"] for row in usable)
        if min(counts["validation"], counts["test"]) >= 32:
            rows = usable
            break
    print(json.dumps({"sealed_artist_coverage": dict(counts), "archive_shards": sorted(selected)}), flush=True)
    recover(corpus, rows, index_audio_members, read_checksums)
    enc = session(models / "ced/ced.onnx")
    parent = session(ranker)
    vectors, references, eq = [], [], []
    for row in rows:
        path = corpus / "verified_audio" / f"{row['track']}.mp3"
        pcm = np.frombuffer(subprocess.check_output(
            ["ffmpeg", "-nostdin", "-v", "error", "-t", "30", "-i", str(path), "-ac", "1", "-ar", "16000",
             "-f", "f32le", "-"]), dtype="<f4").clip(-1, 1)
        windows = [pcm[int(offset)*16000:(int(offset)+10)*16000] for offset in row["offsets_seconds"]]
        assert all(len(win) == 160000 for win in windows)
        vector = np.mean([enc.run(["embedding"], {"waveform": win[None, :]})[0][0] for win in windows], axis=0)
        vectors.append(vector)
        references.append(parent.run(["vector"], {"ced_embedding": vector[None, :]})[0][0])
        eq.append(spectra(pcm))
    return rows, np.array(vectors), np.array(references), np.array(eq)


def routing_examples(seed, count):
    rng = np.random.default_rng(seed)
    task = rng.integers(0, len(ROUTES), count)
    route = np.asarray(ROUTES)[task]
    present = (rng.random((count, SLOTS)) > .2).astype(np.float32)
    present[:, -1] = 1
    quality = rng.random((count, SLOTS), dtype=np.float32)
    values = rng.normal(0, .15, (count, SLOTS, WIDTH)).astype(np.float32)
    values[:, :, 0] = quality
    values[:, :, 1] = present
    trust = ((quality[np.arange(count), route] > .4) & (present[np.arange(count), route] == 1))
    policy = np.where(trust, 0, np.where(present[np.arange(count), route] == 0, 1, 2))
    memory = rng.normal(0, .4, (count, 8)).astype(np.float32)
    values[:, -1, 2:10] = memory
    target = np.where(trust, route, SLOTS - 1)
    return tuple(torch.from_numpy(x) for x in
                 (values, present, np.eye(7, dtype=np.float32)[task], route, target, policy, memory, trust[:, None]))


def routing_loss(net, batch):
    features, present, task, route, authority, policy, memory, confidence = batch
    selected, attention, decision, recalled, score, _ = net(features, present, task)
    return (F.cross_entropy(selected, route) + F.nll_loss(attention.clamp_min(1e-7).log(), authority)
            + F.cross_entropy(decision, policy) + F.mse_loss(recalled, memory)
            + F.binary_cross_entropy_with_logits(score, confidence.float()))


def rank_inputs(vectors, references):
    features = np.zeros((len(vectors), SLOTS, WIDTH), dtype=np.float32)
    present = np.zeros((len(vectors), SLOTS), dtype=np.float32)
    features[:, 5] = np.asarray([squash(x) for x in vectors])
    features[:, 6] = np.asarray([squash(x) for x in references])
    present[:, 5:7] = 1
    task = np.eye(7, dtype=np.float32)[[6] * len(vectors)]
    return tuple(torch.from_numpy(x) for x in (features, present, task))


def train_fusion(real):
    net = Fusion()
    rng = np.random.default_rng(SEED)
    optimizer = torch.optim.AdamW(net.parameters(), lr=.0007, weight_decay=.02)
    losses = []
    real_batch = None
    real_training_artists = 0
    if real is not None:
        rows, vectors, references, _ = real
        dev = [i for i, row in enumerate(rows) if row["role"] == "validation"]
        train = sorted(dev, key=lambda i: str(rows[i]["artist"]))[:48]
        real_training_artists = len(train)
        labels = [set(rows[i]["genres"]) for i in train]
        relevance = torch.tensor([[a != b and bool(x & y) for b, y in enumerate(labels)] for a, x in enumerate(labels)])
        real_batch = rank_inputs(vectors[train], references[train]), relevance, torch.from_numpy(references[train])
    for epoch in range(8):
        inputs = routing_examples(SEED + epoch, 1536)
        epoch_losses = []
        for start in range(0, 1536, 64):
            batch = tuple(item[start:start+64] for item in inputs)
            optimizer.zero_grad(set_to_none=True)
            loss = routing_loss(net, batch)
            if real_batch is not None and start % 192 == 0:
                coordinates, wanted, reference = real_batch
                vector = net(*coordinates)[-1]
                output = F.normalize(F.normalize(reference, dim=-1) + .25 * vector, dim=-1)
                likeness = output @ output.T
                keep = ~torch.eye(len(likeness), dtype=torch.bool)
                loss = loss + .35 * F.binary_cross_entropy_with_logits((likeness[keep] - .4) * 7, wanted[keep].float())
            loss.backward()
            nn.utils.clip_grad_norm_(net.parameters(), 1.0)
            optimizer.step()
            epoch_losses.append(float(loss.detach()))
        losses.append(float(np.mean(epoch_losses)))
    net.eval()
    with torch.inference_mode():
        features, present, task, route, authority, policy, memory, truth = routing_examples(SEED + 1000, 768)
        predicted, weights, actions, recalled, confidence, _ = net(features, present, task)
        report = {"epochs": len(losses), "loss": losses, "held_out_controlled_examples": len(route),
                  "router_accuracy": float((predicted.argmax(1) == route).float().mean()),
                  "attention_top1": float((weights.argmax(1) == authority).float().mean()),
                  "decision_accuracy": float((actions.argmax(1) == policy).float().mean()),
                  "confidence_brier": float((confidence.sigmoid() - truth.float()).square().mean()),
                  "memory_rmse": float((recalled - memory).square().mean().sqrt()),
                  "real_training_artists": real_training_artists}
    return net, report


def train_eq(real):
    net = nn.Sequential(nn.Linear(14, 512), nn.GELU(), nn.Linear(512, 512), nn.GELU(),
                        nn.Linear(512, 448), nn.GELU(), nn.Linear(448, 7))
    rng = np.random.default_rng(SEED + 200)
    optimizer = torch.optim.AdamW(net.parameters(), lr=.001)
    development = np.empty((0, 7), dtype=np.float32)
    if real is not None:
        rows, _, _, profiles = real
        dev = [i for i, row in enumerate(rows) if row["role"] == "validation"]
        development = profiles[sorted(dev, key=lambda i: str(rows[i]["artist"]))[:48]]
    def samples(seed, size, basis):
        gen = np.random.default_rng(seed)
        if len(basis):
            clean = basis[gen.integers(0, len(basis), size)]
        else:
            clean = -31.0 - np.arange(7) * 3.0 + gen.normal(0, 2, (size, 7))
        distortion = gen.uniform(-5, 5, (size, 7))
        return (torch.from_numpy(eq_inputs(clean + distortion).astype(np.float32)),
                torch.from_numpy((-distortion).astype(np.float32)))

    losses = []
    for epoch in range(12):
        inp, expected = samples(SEED + epoch + 500, 4096, development)
        epoch_loss = []
        for batch in rng.permutation(len(inp)).reshape(-1, 128):
            pred = net(inp[batch]).clamp(-6, 6)
            loss = F.smooth_l1_loss(pred, expected[batch])
            optimizer.zero_grad(set_to_none=True)
            loss.backward()
            optimizer.step()
            epoch_loss.append(float(loss.detach()))
        losses.append(float(np.mean(epoch_loss)))
    net.eval()
    x, y = samples(SEED + 1500, 1024, development)
    with torch.inference_mode():
        fixture_mae = float((net(x).clamp(-6, 6) - y).abs().mean())
        result = {"epochs": len(losses), "loss": losses, "controlled_mae_db": fixture_mae,
                  "controlled_baseline_mae_db": float(y.abs().mean()), "real_gate": False}
        if real is not None:
            test = real[3][[i for i, row in enumerate(real[0]) if row["role"] == "test"]]
            x, y = samples(SEED + 2000, 1024, test)
            mae, reference = float((net(x).clamp(-6, 6) - y).abs().mean()), float(y.abs().mean())
            result |= {"real_recordings": len(test), "real_controlled_mae_db": mae,
                       "real_controlled_baseline_db": reference, "real_gate": mae <= .90 * reference,
                       "scope": "Known applied offsets to band summaries of independent recordings"}
    return net, result


def per_query(vectors, relevance):
    similarity = normalized(vectors) @ normalized(vectors).T
    np.fill_diagonal(similarity, -np.inf)
    order = np.argsort(-similarity, axis=1, kind="stable")[:, :10]
    labels = np.take_along_axis(relevance, order, axis=1)
    ideal = np.sort(relevance, axis=1)[:, ::-1][:, :10]
    discount = 1 / np.log2(np.arange(2, 12))
    eligible = relevance.sum(1) > 0
    return (labels[eligible] @ discount) / (ideal[eligible] @ discount), labels[eligible].sum(1) / relevance[eligible].sum(1)


def compare(net, real):
    if real is None:
        return {"status": "pending", "reason": "Independent recordings unavailable", "activation": False}
    rows, vectors, references, _ = real
    test = [i for i, row in enumerate(rows) if row["role"] == "test"]
    genres = [set(rows[i]["genres"]) for i in test]
    relevance = np.array([[i != j and bool(a & b) for j, b in enumerate(genres)] for i, a in enumerate(genres)])
    with torch.inference_mode():
        features = net(*rank_inputs(vectors[test], references[test]))[-1].numpy()
    cand = normalized(references[test]) + np.float32(.25) * features
    parent = per_query(references[test], relevance)
    trial = per_query(cand, relevance)
    count = len(parent[0])
    if count < 32:
        return {"status": "pending", "reason": "Fewer than 32 independent queries", "activation": False}
    boot = np.random.default_rng(SEED).integers(0, count, size=(5000, count))
    comparison = {}
    for metric, baseline, candidate in zip(("ndcg_at_10", "recall_at_10"), parent, trial, strict=True):
        delta = candidate - baseline
        low, high = np.quantile(delta[boot].mean(1), [.025, .975])
        comparison[metric] = {"approved": float(baseline.mean()), "candidate": float(candidate.mean()),
                              "absolute_delta": float(delta.mean()), "paired_ci95": [float(low), float(high)]}
    rank = comparison["ndcg_at_10"]
    recall = comparison["recall_at_10"]
    gate = rank["absolute_delta"] >= .01 and rank["paired_ci95"][0] > 0 and recall["paired_ci95"][0] >= MARGIN_RECALL
    return {"status": "measured", "sample_sha256": SAMPLE_SHA, "artists": count,
            "sealed_test_recordings": len(test), "source_shards": sorted({rows[i]["path"][:2] for i in test}),
            "metrics": comparison,
            "ranking_gate": gate, "activation": False,
            "pending": ["Task-wise non-inferiority against comparable ground truth", "Physical Android ARM64"]}


def export(model, directory, name, inputs, in_names, out_names, graph=None):
    directory.mkdir(parents=True, exist_ok=True)
    path = directory / f"{name}.onnx"
    if graph is None:
        description = model
        torch.onnx.export(description, inputs, path, opset_version=17, input_names=in_names, output_names=out_names,
                          dynamic_axes={key: {0: "batch"} for key in (*in_names, *out_names)}, dynamo=False)
        with torch.inference_mode():
            values = description(*inputs)
        if isinstance(values, torch.Tensor):
            values = (values,)
        expected = [v.numpy() for v in values]
        runner = session(path)
        actual = runner.run(None, {k: v.numpy() for k, v in zip(in_names, inputs, strict=True)})
        for a, b in zip(actual, expected, strict=True):
            np.testing.assert_allclose(a, b, atol=7e-5, rtol=1e-4)
        json_fixture = directory.parent.parent / "evidence" / f"{name}-fixture.json"
        write_json(json_fixture, {"inputs": {k: v.numpy().tolist() for k, v in zip(in_names, inputs, strict=True)},
                                  "outputs": {k: v.tolist() for k, v in zip(out_names, expected, strict=True)}})
    else:
        path.write_bytes(graph.read_bytes())
        runner = session(path)
    onnx.checker.check_model(path)
    def specs(nodes):
        return [{"name": node.name, "shape": node.shape, "type": node.type} for node in nodes]
    parameters = SOURCES["ranker"]["parameters"] if graph else sum(p.numel() for p in model.parameters())
    license_file = directory / "LICENSE.txt"
    if graph:
        license_file.write_text(
            "Aurelis approved FP32 ranker. The rights holder authorized public redistribution of this exact "
            "artifact inside AurelisIntelligence.aip. Other rights remain reserved. SHA-256: "
            + SOURCES["ranker"]["sha256"] + "\n"
        )
    else:
        license_file.write_bytes((ROOT / "LICENSE").read_bytes())
    write_json(directory / "manifest.json", {"id": name, "version": "approved-fp32-v1" if graph else "aip-candidate-v1",
        "redistribute": True, "weights_license": "Aurelis distribution permission" if graph else "GPL-3.0-only",
        "parameters": parameters, "additional_files": {"LICENSE.txt": sha(license_file)},
        "graphs": [{"file": path.name, "sha256": sha(path), "bytes": path.stat().st_size,
                    "inputs": specs(runner.get_inputs()), "outputs": specs(runner.get_outputs())}]})


def main(folder, corpus):
    torch.manual_seed(SEED)
    torch.set_num_threads(4)
    torch.set_num_interop_threads(1)
    torch.use_deterministic_algorithms(True)
    work = folder / "payload"
    evidence = folder / "evidence"
    evidence.mkdir(exist_ok=True)
    ranker = stage_ranker(folder / "private")
    real, unavailable = None, None
    try:
        real = load_real(corpus, work, ranker)
    except (ValueError, OSError, RuntimeError, AssertionError, subprocess.CalledProcessError) as error:
        unavailable = f"{type(error).__name__}: {error}"
        print(f"Independent run pending: {unavailable}", file=sys.stderr)
    checkpoints = folder / "checkpoints"
    checkpoints.mkdir(exist_ok=True)
    fusion, fusion_report = train_fusion(real)
    torch.save({"model_state_dict": fusion.state_dict(), "seed": SEED,
                "epochs": fusion_report["epochs"], "report": fusion_report}, checkpoints / "fusion.pt")
    eq, eq_report = train_eq(real)
    torch.save({"model_state_dict": eq.state_dict(), "seed": SEED,
                "epochs": eq_report["epochs"], "report": eq_report}, checkpoints / "eq.pt")
    export(fusion, work / "fusion", "fusion", routing_examples(2, 2)[:3], ["features", "present", "task"],
           ["route", "attention", "decision", "memory", "confidence", "representation"])
    export(eq, work / "eq", "eq", (torch.zeros(2, 14),), ["spectrum"], ["gains_db"])
    if SOURCES["ranker"]["redistribute"]:
        export(None, work / "ranker", "ranker", (), [], [], graph=ranker)
    ranking = compare(fusion, real)
    write_json(evidence / "training-and-evaluation.json",
               {"seed": SEED, "fusion": fusion_report, "eq": eq_report, "ranking": ranking,
                "dataset_issue": unavailable, "external_weights_updated": 0, "android_physical": "pending"})
    write_json(work / "configuration.json", {"schema": 1, "neural_router_min_accuracy": .95,
        "neural_router_enabled": fusion_report["router_accuracy"] >= .95, "neural_ranking_enabled": False,
        "neural_rank_weight": .25, "neural_eq_enabled": eq_report["real_gate"], "worker_modes": [2, 4, 6]})
    print(json.dumps({"fusion": fusion_report, "eq": eq_report, "ranking": ranking}, allow_nan=False))


if __name__ == "__main__":
    main(Path(sys.argv[1]).resolve(), Path(sys.argv[2]).resolve())
