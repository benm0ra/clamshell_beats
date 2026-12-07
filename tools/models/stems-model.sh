#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Puts the STEMS model (HT-Demucs, 4 stems, ONNX) into app/src/main/assets/models/. The model is too big
# for git (about 160 MB), so CI fetches it here: pinned by SHA-256, shrunk (duplicate weights merged), and
# checked against the full-precision export before it can ship. Without it the app builds and runs, and
# STEMS says the model isn't in this build.
#
#   tools/models/stems-model.sh            fetch + prepare (cached in $THORBOX_MODEL_CACHE)
#
# Needs curl, python3 and pip (installs onnx / onnxruntime / numpy for the check).
set -euo pipefail
cd "$(dirname "$0")/../.."

HF=https://huggingface.co/StemSplitio/htdemucs-onnx/resolve/main
FP16=htdemucs_fp16weights.onnx; FP16_SHA=d05c269d0178d2a72ad484b10b11dd370193fc923201c3b27a99f848745db70a
FP32=htdemucs.onnx;             FP32_SHA=68d0bf16428ef66e692cdff8a9ccf28f1ef3f69440d57e58605a4cc55fcc5e74
CACHE=${THORBOX_MODEL_CACHE:-$HOME/.cache/thorbox-models}
OUT=app/src/main/assets/models
mkdir -p "$CACHE" "$OUT"

if [ ! -s "$CACHE/htdemucs.onnx" ] || [ ! -s "$CACHE/htdemucs.json" ]; then
  work=$(mktemp -d)
  fetch() {   # name sha
    curl -fL --retry 4 --retry-delay 5 -sS -o "$work/$1" "$HF/$1"
    echo "$2  $work/$1" | sha256sum -c --quiet - || { echo "::error::$1: checksum mismatch"; exit 1; }
  }
  fetch "$FP16" "$FP16_SHA"
  fetch "$FP32" "$FP32_SHA"
  deps=("onnx>=1.16,<2" "onnxruntime>=1.20,<2" "numpy>=1.24,<3")
  py=python3
  if python3 -m venv "$work/venv" 2>/dev/null; then py="$work/venv/bin/python"; "$py" -m pip install --quiet --disable-pip-version-check "${deps[@]}"
  else python3 -m pip install --quiet --disable-pip-version-check --break-system-packages "${deps[@]}"; fi
  "$py" -I tools/models/prepare_stems_model.py --model "$work/$FP16" --reference "$work/$FP32" \
    --out "$CACHE/htdemucs.onnx" --meta "$CACHE/htdemucs.json" --source "$HF/$FP16"
  rm -rf "$work"
fi
cp "$CACHE/htdemucs.onnx" "$CACHE/htdemucs.json" "$OUT/"
ls -l "$OUT"
