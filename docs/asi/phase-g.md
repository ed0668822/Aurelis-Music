# Phase G — independent ASI neural preparation

Baseline 2db6cf67e2acc51e9373d3d7f8a90d46a84cb524. Work directly on main. No central intelligence, model weights, ONNX runtime or existing training pipeline modified. The five named ASI backups are redundant ancestors; the divergent fusion-core/candidate is not a cleanup target.

ASI25: exact 64-feature schema, fixed normalization, 8 outputs, 19,288 trainable FP32 weights/biases (77,152 bytes). Inputs must be known before a request; no outcome leakage. Record all 64 values, using documented defaults for unavailable measurements only where appropriate. Output latencies/resource values are scaled; consumers multiply by output scale.

ASI26: blocked. No verified real authorized ASI dataset found in main. Existing acoustic/music training datasets are not operational observations. Required: at least 10,000 measured, reviewed observations, opaque grouping IDs, disjoint recording/session/day groups across 70/15/15 splits (+/-5 pp), masked incomplete labels, no credentials/URLs/personal data. The reader validates declared metadata and consistency, not the real-world authenticity of observations; independent review is mandatory. No synthetic training dataset will be substituted.

ASI27: training program prepared, not executed on real data. Three fixed seeds, 100 max epochs, 128 batch, AdamW 0.001, decay 0.0001, early stop 10. Masked BCE and Huber, FP32; report validation/test losses and select by validation only. Run from training directory with pinned requirements, python train.py --dataset <reviewed.jsonl> --reviewed-dataset-sha256 <reviewed digest> --output <new directory>. No automatic training on push, no paid service.

ASI28: export code prepared (ONNX opset 17, single-thread CPU parity; SHA-256 manifest). Not executed on real data, no ONNX included in APK. Candidate approval remains false until comparison with deterministic and contextual methods and physical Android tests. Model assets and first-launch unpacking are future integration tasks, not done.

CI: schema tests and Python syntax checks only. No claims of trained model, real metrics or validated ONNX. Branch cleanup workflow uses a fixed list, SHA leases and ancestry checks; only runs when its own path changes on main. It must be confirmed in Actions; does not touch the candidate branch.
