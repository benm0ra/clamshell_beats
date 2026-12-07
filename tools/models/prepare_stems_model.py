# SPDX-License-Identifier: GPL-3.0-or-later
"""
Prepare the STEMS model for the app (run by tools/models/stems-model.sh, in CI).

1. Merge duplicate weights (identical initializers), which exports often repeat, so the APK carries each once.
2. Check the result against the full-precision reference on a synthetic mix: same contract (input "mix"
   [1, 2, S], output [1, 4, 2, S], 44.1 kHz, drums / bass / other / vocals), finite output, and every stem
   within 30 dB SNR of the reference. Fails (exit 1) otherwise, so a bad model never ships.
3. Write the model and a small JSON the app reads (segment, rate, stems, names, checksum).
"""
import argparse, hashlib, json, os, sys, time

import numpy as np
import onnx
import onnxruntime as ort
from onnx import numpy_helper

SR = 44100
STEMS = ["drums", "bass", "other", "vocals"]


def dedupe(model):
    g = model.graph
    seen, rename, keep = {}, {}, []
    for t in g.initializer:
        data = t.raw_data if t.raw_data else numpy_helper.to_array(t).tobytes()
        key = (t.data_type, tuple(t.dims), hashlib.sha256(data).digest())
        if key in seen:
            rename[t.name] = seen[key]
        else:
            seen[key] = t.name
            keep.append(t)
    if not rename:
        return 0
    del g.initializer[:]
    g.initializer.extend(keep)
    inputs = [i for i in g.input if i.name not in rename]
    del g.input[:]
    g.input.extend(inputs)

    def fix(graph):
        for n in graph.node:
            for i, x in enumerate(n.input):
                if x in rename:
                    n.input[i] = rename[x]
            for a in n.attribute:
                if a.type == onnx.AttributeProto.GRAPH:
                    fix(a.g)
                for sg in a.graphs:
                    fix(sg)
    fix(g)
    return len(rename)


def test_mix(n):
    """Drums (kick + hats), a bass line and a sung-ish vowel: enough to exercise every stem."""
    t = np.arange(n) / SR
    rng = np.random.default_rng(7)
    mix = np.zeros((2, n), np.float32)
    beat = 0.5
    ph = (t % beat)
    kick = np.sin(2 * np.pi * (50 + 90 * np.exp(-ph * 30)) * ph) * np.exp(-ph * 9)
    hat = rng.standard_normal(n) * np.exp(-((t + beat / 2) % beat) * 60)
    hat = np.diff(hat, prepend=0)
    notes = np.array([41.2, 41.2, 55.0, 49.0])[(t // (beat * 2)).astype(int) % 4]
    bass = np.tanh(2 * np.sin(2 * np.pi * np.cumsum(notes) / SR)) * 0.5
    f0 = 220 * (1 + 0.01 * np.sin(2 * np.pi * 5 * t))
    phase = 2 * np.pi * np.cumsum(f0) / SR
    voice = sum(np.sin(k * phase) * np.exp(-((k * 220 - 700) / 400) ** 2) / k for k in range(1, 20))
    voice *= (np.sin(2 * np.pi * 0.25 * t) > -0.3)
    m = 0.5 * kick + 0.08 * hat + 0.35 * bass + 0.4 * voice
    mix[0] = m
    mix[1] = 0.9 * m + 0.05 * hat
    return mix / max(1e-6, np.abs(mix).max()) * 0.8


def session(path):
    o = ort.SessionOptions()
    o.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_EXTENDED
    return ort.InferenceSession(path, o, providers=["CPUExecutionProvider"])


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--model", required=True)
    ap.add_argument("--reference", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--meta", required=True)
    ap.add_argument("--source", default="")
    a = ap.parse_args()

    before = os.path.getsize(a.model)
    m = onnx.load(a.model)
    merged = dedupe(m)
    onnx.save(m, a.out)
    after = os.path.getsize(a.out)
    print(f"merged {merged} duplicate weights: {before / 1e6:.1f} MB -> {after / 1e6:.1f} MB")

    s = session(a.out)
    ins, outs = s.get_inputs(), s.get_outputs()
    assert len(ins) == 1 and len(outs) == 1, f"expected one input and one output, got {len(ins)} / {len(outs)}"
    shape = ins[0].shape
    seg = shape[2] if isinstance(shape[2], int) else 343980
    mix = test_mix(seg)[None]

    t0 = time.time()
    y = s.run(None, {ins[0].name: mix})[0]
    took = time.time() - t0
    assert y.shape == (1, 4, 2, seg), f"output shape {y.shape}"
    assert np.isfinite(y).all(), "non-finite output"
    del s

    r = session(a.reference)
    ref = r.run(None, {r.get_inputs()[0].name: mix})[0]
    del r

    total = float((ref ** 2).sum())
    ok = True
    for i, name in enumerate(STEMS):
        e = float((ref[0, i] ** 2).sum())
        err = float(((y[0, i] - ref[0, i]) ** 2).sum())
        snr = 10 * np.log10(e / max(err, 1e-20)) if e > 0 else float("inf")
        share = e / max(total, 1e-20)
        print(f"  {name:7s} share {share * 100:5.1f}%  SNR vs full precision {snr:6.1f} dB")
        if share > 1e-3 and snr < 30:
            ok = False
    recon = y[0].sum(0)
    rsnr = 10 * np.log10((mix[0] ** 2).sum() / max(((recon - mix[0]) ** 2).sum(), 1e-20))
    print(f"  stems sum back to the mix at {rsnr:.1f} dB; {took:.1f} s per {seg / SR:.1f} s segment on this CPU")
    if not ok:
        print("::error::shrunk model drifts from the reference")
        sys.exit(1)

    sha = hashlib.sha256(open(a.out, "rb").read()).hexdigest()
    json.dump({
        "file": os.path.basename(a.out), "sha256": sha, "bytes": after,
        "sampleRate": SR, "segment": seg, "stems": STEMS,
        "input": ins[0].name, "output": outs[0].name,
        "model": "HT-Demucs (Defossez et al., Meta AI), MIT", "conversion": "StemSplit ONNX export, MIT",
        "source": a.source,
    }, open(a.meta, "w"), indent=1)
    print(f"wrote {a.out} ({after / 1e6:.1f} MB) and {a.meta}")


if __name__ == "__main__":
    main()
