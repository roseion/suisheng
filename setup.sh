#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/desktop"
mkdir -p state
chmod 700 state
python3 -m venv --system-site-packages ../.venv
py=../.venv/bin/python
"$py" -m pip install numpy sherpa-onnx==2.0.4 diskcache jinja2 typing-extensions
"$py" -m pip install --no-deps --only-binary=:all: --index-url https://abetlen.github.io/llama-cpp-python/whl/cpu llama-cpp-python==0.3.38
fetch() {
  if echo "$3  $1" | sha256sum -c --status 2>/dev/null; then return; fi
  curl --fail --location --retry 3 "$2" -o "state/$1.part"
  echo "$3  state/$1.part" | sha256sum -c -
  mv "state/$1.part" "$1"
}
repo=https://huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/resolve/main
fetch model.int8.onnx "$repo/model.int8.onnx" c71f0ce00bec95b07744e116345e33d8cbbe08cef896382cf907bf4b51a2cd51
fetch tokens.txt "$repo/tokens.txt" f449eb28dc567533d7fa59be34e2abca8784f771850c78a47fb731a31429a1dc
fetch qwen.gguf https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf 6a1a2eb6d15622bf3c96857206351ba97e1af16c30d7a74ee38970e434e9407e
