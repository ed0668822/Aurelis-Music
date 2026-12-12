# AUI 2.0 — FunctionGemma 270M Fine-Tuning & Export (`$0/mo` Kaggle / Colab)

This directory contains the reproducible offline training pipeline for **FunctionGemma 270M** (`functiongemma_270m_aurelis_int8.litertlm`, `dynamic_wi8_afp32`, ~288 MB) serving the 9 closed typed Kotlin tools of **Aurelis Unified Intelligence 2.0**.

## 1. Generate the ES/EN Dataset (4,000 examples)

```bash
python3 ml/aui2-training/generate_dataset.py --count 4000 --out ml/aui2-training/aui2_dataset.jsonl
```

## 2. Fine-Tune with LoRA/SFT & Export to `.litertlm` INT8 (Free Kaggle/Colab T4)

```bash
pip install transformers trl peft datasets accelerate ai-edge-torch
python3 ml/aui2-training/finetune_functiongemma_270m.py \
  --base-model google/functiongemma-270m-it \
  --dataset ml/aui2-training/aui2_dataset.jsonl \
  --output-dir out/functiongemma_270m_aurelis \
  --epochs 3 \
  --export-litertlm
```

## 3. Promotion Gates
- Exact tool-calling equivalence: **≥ 92%**
- Hallucination rate: **< 1%**
- Zero runtime downloads: stage the verified `.litertlm` and specialist `.onnx` files into `app/aui2-models/` (or pass `-Paurelis.aui2.modelsDir=...`) so Gradle's `:app:prepareAui2Models` task verifies SHA-256 at build time.
