#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Turns the factory synth presets (core-model/.../FactoryPresets.kt) into a C++ table for the engine's
host test (engine/src/test/cpp/preset_test.cpp), so every factory sound is rendered through the real DSP.

The Kotlin preset list is evaluated as Python: its calls use named arguments, which read the same in both.
The helpers below mirror FactoryPresets' patch()/ep()/preset() and SynthParams.toEngine; a preset that
uses anything else fails here loudly (NameError) instead of being skipped.
Usage: gen-preset-fixture.py <FactoryPresets.kt> <out.inc>
"""
import re
import sys

SIN, TRI, SAW, SQR = 0.0, 0.333, 0.666, 1.0
LFO_SHAPES = ["SINE", "TRIANGLE", "SAW", "SQUARE", "SAMPLE_HOLD"]
LFO_TARGETS = ["PITCH", "CUTOFF", "AMP", "SHAPE"]
MOD_SOURCES = ["OFF", "LFO1", "LFO2", "FILTER_ENV", "VELOCITY", "WHEEL"]
MOD_DESTS = ["PITCH", "CUTOFF", "SHAPE", "VOWEL", "PAN", "LEVEL"]
MOD_SLOTS = 4


class Enum:
    def __init__(self, names): self.__dict__.update({n: (i, n) for i, n in enumerate(names)})


LfoShape = Enum(LFO_SHAPES)
LfoTarget = Enum(LFO_TARGETS)
ModSource = Enum(MOD_SOURCES)
ModDest = Enum(MOD_DESTS)
SynthCategory = Enum(["BASS", "SUB808", "LEAD", "KEYS", "PAD", "PLUCK", "WEIRD", "FM", "ELECTRIC"])


class Rec(dict):
    def copy(self, **kw): r = Rec(self); r.update(kw); return r
    __getattr__ = dict.__getitem__


def Adsr(attackMs=1.0, decayMs=100.0, sustain=1.0, releaseMs=30.0): return Rec(a=attackMs, d=decayMs, s=sustain, r=releaseMs)
def Lfo(shape=LfoShape.SINE, rateHz=1.5, target=LfoTarget.CUTOFF, depth=0.2, sync=0): return Rec(shape=shape[0], rate=rateHz, target=target[0], depth=depth, sync=sync)
def Lfo2(shape=LfoShape.SINE, rateHz=5.0, depth=1.0, sync=0, fadeMs=0.0): return Rec(shape=shape[0], rate=rateHz, depth=depth, sync=sync, fade=fadeMs)
def ModSlot(source=ModSource.OFF, dest=ModDest.CUTOFF, depth=0.0): return Rec(src=source[0], dst=dest[0], amt=depth)
def VoiceMod(pitchEnvSemis=0.0, pitchEnvDecayMs=80.0, glideMs=0.0, mono=False, drive=0.0, noise=0.0, unison=1, spread=0.0,
             filterType=0, sub=0.0, chorus=0.0, wow=0.0, flutter=0.0): return Rec(locals())
def FmMod(on=False, algo=0, ratioA=1, ratioB=3, tone=0.35, bite=0.0, decayMs=600.0, sustain=0.2): return Rec(locals())
def KeysMod(on=False, model=0, tone=0.5, bark=0.3, trem=0.0, tremHz=4.5, decay=0.5): return Rec(locals())
def VoxMod(level=0.0, vowel=1.0, octave=0, vibrato=0.3): return Rec(locals())


def clamp(x, lo, hi): return max(lo, min(hi, x))


def patch(name, s1, s2, o1=0, o2=0, detune=0.0, mix=0.0, cutoff=4000.0, reso=0.1, fenv=0.0, keyTrack=0.5,
          amp=None, fe=None, lfo=None, gain=-9.0, voice=None, fm=None, keys=None, vox=None, lfo2=None, mods=None):
    amp = amp or Adsr(2.0, 300.0, 0.8, 250.0); fe = fe or Adsr(2.0, 300.0, 0.2, 300.0)
    lfo = lfo or Lfo(depth=0.0); voice = voice or VoiceMod(); fm = fm or FmMod(); keys = keys or KeysMod(); vox = vox or VoxMod()
    lfo2 = lfo2 or Lfo2(); mods = (mods or []) + [ModSlot()] * MOD_SLOTS
    v = voice
    # SynthParams.toEngine, in SynthId order
    p = [clamp(s1, 0, 1), clamp(s2, 0, 1), clamp(detune, -100, 100), clamp(mix, 0, 1), clamp(o1, -3, 3), clamp(o2, -3, 3),
         clamp(cutoff, 20, 20000), clamp(reso, 0, 1), clamp(fenv, -1, 1), clamp(keyTrack, 0, 1),
         clamp(amp.a, 0.5, 10000), clamp(amp.d, 1, 10000), clamp(amp.s, 0, 1), clamp(amp.r, 1, 10000),
         clamp(fe.a, 0.5, 10000), clamp(fe.d, 1, 10000), clamp(fe.s, 0, 1), clamp(fe.r, 1, 10000),
         clamp(lfo.rate, 0.05, 20), clamp(lfo.depth, 0, 1), lfo.shape, lfo.target, clamp(gain, -40, 6),
         clamp(v.pitchEnvSemis, -48, 48), clamp(v.pitchEnvDecayMs, 1, 5000), clamp(v.glideMs, 0, 2000), 1.0 if v.mono else 0.0,
         clamp(v.drive, 0, 1), clamp(v.noise, 0, 1),
         clamp(v.unison, 1, 4), clamp(v.spread, 0, 1), clamp(v.filterType, 0, 4), clamp(v.sub, 0, 1), clamp(v.chorus, 0, 1),
         2.0 if keys.on else (1.0 if fm.on else 0.0), clamp(fm.algo, 0, 2), clamp(fm.ratioA, 0, 11), clamp(fm.ratioB, 0, 11),
         clamp(fm.tone, 0, 1), clamp(fm.bite, 0, 1), clamp(fm.decayMs, 5, 8000), clamp(fm.sustain, 0, 1),
         clamp(keys.model, 0, 2), clamp(keys.tone, 0, 1), clamp(keys.bark, 0, 1), clamp(keys.trem, 0, 1), clamp(keys.tremHz, 0.5, 10),
         clamp(keys.decay, 0, 1),
         clamp(v.wow, 0, 1), clamp(v.flutter, 0, 1),
         clamp(vox.level, 0, 1), clamp(vox.vowel, 0, 2), clamp(vox.octave, -2, 2), clamp(vox.vibrato, 0, 1),
         clamp(lfo.sync, 0, 13), clamp(lfo2.rate, 0.05, 20), clamp(lfo2.depth, 0, 1), lfo2.shape, clamp(lfo2.sync, 0, 13), clamp(lfo2.fade, 0, 5000)]
    for m in mods[:MOD_SLOTS]: p += [m.src, m.dst, clamp(m.amt, -1, 1)]
    p.append(0.0)                                     # ModWheel: a performance control, at rest
    return Rec(name=name, params=[float(x) for x in p])


def ep(name, keys, cutoff=16000.0, release=180.0, gain=-8.0, voice=None):
    return patch(name, SIN, SIN, cutoff=cutoff, reso=0.0, keyTrack=0.0, amp=Adsr(1.0, 10000.0, 1.0, release), gain=gain,
                 voice=voice or VoiceMod(), keys=keys.copy(on=True))


def preset(cat, p): return (cat[1], p)


def listOf(*xs): return list(xs)


def main():
    src, out = sys.argv[1], sys.argv[2]
    text = open(src, encoding="utf-8").read()
    start = text.index("val synth: List<SynthPreset> = listOf(")
    end = text.index("// ---------------- Drum kits")
    body = text[start + len("val synth: List<SynthPreset> = "):end].strip()
    body = re.sub(r"//[^\n]*", "", body)
    body = re.sub(r"(?<![\w.])(\d+(?:\.\d+)?)f\b", r"\1", body)
    body = re.sub(r"\btrue\b", "True", body)
    body = re.sub(r"\bfalse\b", "False", body)
    presets = eval(body)  # our own source file, mirrored helpers only
    if not presets:
        sys.exit("no presets parsed")
    with open(out, "w", encoding="utf-8") as f:
        f.write("// Generated by tools/gen-preset-fixture.py from FactoryPresets.kt. Do not edit.\n")
        f.write("#pragma once\nstruct FactoryPatch { const char* name; const char* category; float p[%d]; };\n" % len(presets[0][1].params))
        f.write("static const FactoryPatch kFactory[] = {\n")
        for cat, p in presets:
            f.write('    {"%s", "%s", {%s}},\n' % (p.name, cat, ", ".join(repr(x) + "f" for x in p.params)))
        f.write("};\nstatic constexpr int kFactoryCount = %d;\n" % len(presets))
    print("%d factory presets -> %s" % (len(presets), out))


if __name__ == "__main__":
    main()
