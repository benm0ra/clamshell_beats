#!/usr/bin/env python3
"""Cut each group take (mp3) into one clip per line.

usage: slice.py <in.mp3> <out_dir> <name1> <name2> ...

Decodes to 44.1 kHz mono, finds the gaps between lines (the longest quiet stretches), cuts there, trims each
clip to its sound (with a little air), fades 4 ms in / 20 ms out, normalizes to -1 dBFS peak and writes 16-bit WAV.
"""
import subprocess, sys, wave
import numpy as np

SR = 44100

def decode(path):
    raw = subprocess.run(["ffmpeg", "-v", "error", "-i", path, "-ac", "1", "-ar", str(SR), "-f", "s16le", "-"],
                         capture_output=True, check=True).stdout
    return np.frombuffer(raw, np.int16).astype(np.float32) / 32768.0

def envelope(x, win=441):                       # 10 ms RMS
    n = len(x) // win
    return np.sqrt(np.mean(x[:n * win].reshape(n, win) ** 2, axis=1)), win

def cut(x, count):
    env, win = envelope(x)
    floor = max(np.percentile(env, 20), 1e-4)
    loud = env > max(floor * 4, env.max() * 0.03)
    # quiet runs between the first and last loud frame
    idx = np.flatnonzero(loud)
    a, b = idx[0], idx[-1]
    runs, i = [], a
    while i <= b:
        if not loud[i]:
            j = i
            while j <= b and not loud[j]: j += 1
            runs.append((j - i, i, j)); i = j
        else: i += 1
    gaps = sorted(sorted(runs, reverse=True)[:count - 1], key=lambda r: r[1])
    if len(gaps) < count - 1:
        raise SystemExit(f"found {len(gaps) + 1} lines, expected {count}")
    bounds = [a] + [g[1] + g[0] // 2 for g in gaps] + [b + 1]
    clips = []
    for k in range(count):
        s, e = bounds[k], bounds[k + 1]
        seg = np.flatnonzero(loud[s:e])
        s2, e2 = s + seg[0], s + seg[-1] + 1
        lo = max(0, s2 * win - int(0.015 * SR)); hi = min(len(x), e2 * win + int(0.08 * SR))
        clips.append(x[lo:hi].copy())
    return clips

def finish(c):
    fi, fo = int(0.004 * SR), int(0.02 * SR)
    c[:fi] *= np.linspace(0, 1, fi); c[-fo:] *= np.linspace(1, 0, fo)
    c *= 0.891 / max(np.abs(c).max(), 1e-6)      # -1 dBFS
    return c

def write(path, c):
    with wave.open(path, "wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(SR)
        w.writeframes((np.clip(c, -1, 1) * 32767).astype(np.int16).tobytes())

if __name__ == "__main__":
    src, out, names = sys.argv[1], sys.argv[2], sys.argv[3:]
    for name, c in zip(names, cut(decode(src), len(names))):
        c = finish(c)
        write(f"{out}/{name}.wav", c)
        print(f"{name:24s} {len(c) / SR:5.2f} s")
