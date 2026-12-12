#!/usr/bin/env python3
# SPDX-FileCopyrightText: 2026 Aurelis
# SPDX-License-Identifier: LGPL-3.0-or-later
"""
Zero-cost ($0/mo) Kaggle/Colab LoRA SFT fine-tuning + LiteRT-LM INT8 export pipeline
for FunctionGemma 270M (Aurelis Unified Intelligence 2.0).

Requirements (Kaggle/Colab T4 GPU):
    pip install transformers trl peft datasets accelerate ai-edge-torch

Usage:
    python3 ml/aui2-training/generate_dataset.py --count 4000 --out aui2_dataset.jsonl
    python3 ml/aui2-training/finetune_functiongemma_270m.py \
        --dataset aui2_dataset.jsonl \
        --output-dir out/functiongemma_270m_aurelis \
        --export-litertlm
"""

from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path

ALLOWED_TOOLS = {
    "playback_control",
    "autoplay_select_next",
    "automix_plan_transition",
    "provider_route_action",
    "music_search",
    "recommend_tracks",
    "eq_apply_preset",
    "lyrics_transcribe_offline",
    "preferences_update",
}


def evaluate_equivalence_gate(predictions: list[tuple[str, str]]) -> dict:
    """Evaluates exact tool-calling equivalence (gate >= 92%, hallucination < 1%)."""
    total = max(len(predictions), 1)
    exact = 0
    hallucinations = 0
    for expected_json, predicted_json in predictions:
        exp = json.loads(expected_json)
        try:
            pred = json.loads(predicted_json)
        except json.JSONDecodeError:
            hallucinations += 1
            continue
        if pred.get("tool") not in ALLOWED_TOOLS:
            hallucinations += 1
            continue
        if pred.get("tool") == exp.get("tool") and pred.get("args") == exp.get("args"):
            exact += 1
    accuracy = exact / total
    hallucination_rate = hallucinations / total
    passed = accuracy >= 0.92 and hallucination_rate < 0.01
    return {
        "total": total,
        "exact_accuracy": round(accuracy, 4),
        "hallucination_rate": round(hallucination_rate, 4),
        "gate_passed": passed,
    }


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as fh:
        for chunk in iter(lambda: fh.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def train_and_export(
    base_model: str,
    dataset_path: Path,
    output_dir: Path,
    epochs: int,
    export_litertlm: bool,
) -> None:
    from datasets import load_dataset
    from peft import LoraConfig
    from transformers import AutoModelForCausalLM, AutoTokenizer
    from trl import SFTConfig, SFTTrainer

    output_dir.mkdir(parents=True, exist_ok=True)
    ds = load_dataset("json", data_files=str(dataset_path), split="train")
    split = ds.train_test_split(test_size=0.1, seed=2026)

    tokenizer = AutoTokenizer.from_pretrained(base_model)
    model = AutoModelForCausalLM.from_pretrained(base_model, torch_dtype="auto", device_map="auto")

    lora = LoraConfig(
        r=16,
        lora_alpha=32,
        lora_dropout=0.05,
        target_modules=["q_proj", "k_proj", "v_proj", "o_proj"],
        task_type="CAUSAL_LM",
    )
    trainer = SFTTrainer(
        model=model,
        train_dataset=split["train"],
        eval_dataset=split["test"],
        peft_config=lora,
        args=SFTConfig(
            output_dir=str(output_dir / "checkpoints"),
            num_train_epochs=epochs,
            per_device_train_batch_size=4,
            gradient_accumulation_steps=4,
            learning_rate=2e-4,
            logging_steps=25,
            save_strategy="epoch",
            fp16=True,
        ),
    )
    trainer.train()

    merged = trainer.model.merge_and_unload()
    merged_dir = output_dir / "merged_hf"
    merged.save_pretrained(merged_dir)
    tokenizer.save_pretrained(merged_dir)
    print(f"Saved merged HF checkpoint -> {merged_dir}")

    if export_litertlm:
        try:
            from ai_edge_torch.generative.examples.gemma3 import gemma3
            from ai_edge_torch.generative.utilities import converter

            litert_out = output_dir / "functiongemma_270m_aurelis_int8.litertlm"
            pytorch_model = gemma3.build_270m_model(str(merged_dir))
            converter.convert_to_litert(
                pytorch_model,
                output_path=str(litert_out),
                quantize="dynamic_wi8_afp32",
                prefill_seq_len=512,
                kv_cache_max_len=1024,
            )
            print(f"Exported {litert_out} ({litert_out.stat().st_size} bytes, SHA-256={sha256_file(litert_out)})")
        except ImportError as exc:
            raise SystemExit(
                "ai-edge-torch is required for --export-litertlm. Install with: pip install ai-edge-torch"
            ) from exc


def main() -> None:
    parser = argparse.ArgumentParser(description="Fine-tune FunctionGemma 270M for AUI 2.0")
    parser.add_argument("--base-model", default="google/functiongemma-270m-it")
    parser.add_argument("--dataset", type=Path, default=Path("ml/aui2-training/aui2_dataset.jsonl"))
    parser.add_argument("--output-dir", type=Path, default=Path("out/functiongemma_270m_aurelis"))
    parser.add_argument("--epochs", type=int, default=3)
    parser.add_argument("--export-litertlm", action="store_true")
    args = parser.parse_args()
    train_and_export(args.base_model, args.dataset, args.output_dir, args.epochs, args.export_litertlm)


if __name__ == "__main__":
    main()
