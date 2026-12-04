#!/usr/bin/env bash
set -euo pipefail

python -m pip install 'numpy==1.26.4' 'onnx==1.17.0' 'onnxruntime==1.20.1'

case "$1" in
  beat)
    python -m pip install --index-url https://download.pytorch.org/whl/cpu 'torch==2.6.0' 'torchaudio==2.6.0'
    python -m pip install 'tqdm==4.67.1' 'soxr==0.5.0.post1' 'einops==0.8.1' 'rotary-embedding-torch==0.8.9' 'scipy==1.13.1'
    ;;
  whisper)
    python -m pip install --index-url https://download.pytorch.org/whl/cpu 'torch==2.6.0'
    python -m pip install 'tqdm==4.67.1' 'numba==0.61.2' 'tiktoken==0.9.0'
    ;;
  yamnet|musicnn|pitch)
    python -m pip install 'tensorflow-cpu==2.15.1' 'tf2onnx==1.16.1'
    if [[ "$1" == yamnet ]]; then
      python -m pip install --no-deps 'tf-keras==2.15.1'
    fi
    if [[ "$1" == musicnn ]]; then
      python -m pip install 'librosa==0.10.2.post1'
    fi
    ;;
  ced) ;;
  *) exit 2 ;;
esac
