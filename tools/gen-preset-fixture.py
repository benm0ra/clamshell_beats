#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Turns the factory synth presets and drum kits (core-model/.../FactoryPresets.kt) into C++ tables for the
engine's host tests (preset_test.cpp, preset_level_test.cpp, ...), so every factory sound is rendered through the real DSP.

The Kotlin preset list is evaluated as Python: its calls use named arguments, which read the same in both.
The helpers below mirror FactoryPresets' patch()/ep()/preset()/v()/kit(), SynthParams.toEngine and
DefaultKit.extend (Models.kt: pads 9-16 grown from a kit's first 8); a preset that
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


DRUM_MODELS = {"KICK": 0, "SNARE": 1, "CLAP": 2, "HAT": 3, "TOM": 4, "RIM": 5, "COWBELL": 6, "CYMBAL": 7, "ZAP": 8, "SHAKER": 9}
DRUM_SHORT = dict(K="KICK", S="SNARE", C="CLAP", H="HAT", T="TOM", R="RIM", B="COWBELL", Y="CYMBAL", Z="ZAP", SH="SHAKER")
K, S, C, H, T, R, B, Y, Z, SH = (DRUM_MODELS[m] for m in DRUM_SHORT.values())


def v(name, m, tune=0.0, decay=400.0, tone=0.5, snap=0.5, drive=0.0, level=0.0, pan=0.0, choke=0): return Rec(locals())
def DrumBus(crunch=0.0, muffle=0.0, tape=0.0, dust=0.0): return [crunch, muffle, tape, dust]


class Kit(tuple):
    def bell(self, levelDb):                       # KitPreset.bell: pad 14's level
        name, bus, pads = self
        return Kit((name, bus, [p.copy(level=levelDb) if i == 13 else p for i, p in enumerate(pads)]))


def kit(name, *xs):
    bus = DrumBus()
    if isinstance(xs[0], list): bus, xs = xs[0], xs[1:]
    if len(xs) != 8: sys.exit("%s: a factory kit is voiced as 8 pads" % name)
    kick, snare, hat, tom, cym = xs[0], xs[1], xs[3], xs[5], xs[7]
    # DefaultKit.extend
    extra = [
        kick.copy(name="KICK 2", tune=clamp(kick.tune - 5, -24, 24), decay=clamp(kick.decay * 0.6, 5, 4000), snap=min(kick.snap + 0.2, 1.0), level=kick.level - 1),
        snare.copy(name="SNARE 2", tune=clamp(snare.tune + 3, -24, 24), decay=clamp(snare.decay * 0.7, 5, 4000), level=snare.level - 6),
        v("SHAKER", SH, decay=120.0, tone=hat.tone, snap=0.4, drive=hat.drive, level=-6.0, pan=-0.2),
        hat.copy(name="PEDAL", decay=30.0, tone=max(hat.tone - 0.1, 0.0), level=hat.level - 3, choke=hat.choke if hat.choke > 0 else 1),
        tom.copy(name="TOM HI", tune=clamp(tom.tune + 7, -24, 24), decay=clamp(tom.decay * 0.8, 5, 4000)),
        v("BELL", B, decay=280.0, snap=0.4, drive=kick.drive * 0.5, level=-5.0, pan=0.2),
        cym.copy(name="RIDE", decay=clamp(cym.decay * 0.7, 5, 4000), tone=cym.tone * 0.7, level=cym.level - 2, pan=-cym.pan),
        v("ZAP", Z, decay=200.0, snap=0.6, level=-6.0),
    ]
    return Kit((name, bus, list(xs) + extra))


def listOf(*xs): return list(xs)


def kotlin_list(text, head, end):
    """The listOf(...) after [head], evaluated as Python."""
    body = text[text.index(head) + len(head):end].strip()
    body = re.sub(r"//[^\n]*", "", body)
    body = re.sub(r"(?<![\w.])(\d+(?:\.\d+)?)f\b", r"\1", body)
    body = re.sub(r"\btrue\b", "True", body)
    body = re.sub(r"\bfalse\b", "False", body)
    return eval(body)  # our own source file, mirrored helpers only


def main():
    src, out = sys.argv[1], sys.argv[2]
    text = open(src, encoding="utf-8").read()
    presets = kotlin_list(text, "val synth: List<SynthPreset> = ", text.index("// ---------------- Drum kits"))
    kits = kotlin_list(text, "val kits: List<KitPreset> = ", text.rindex("}"))
    for short, model in DRUM_SHORT.items():        # the one-letter names must still mean what they mean here
        if not re.search(r"private val %s = DrumModel\.%s\b" % (short, model), text): sys.exit("FactoryPresets.kt: %s is not DrumModel.%s" % (short, model))
    if not presets or not kits:
        sys.exit("no presets parsed")
    with open(out, "w", encoding="utf-8") as f:
        f.write("// Generated by tools/gen-preset-fixture.py from FactoryPresets.kt. Do not edit.\n")
        f.write("#pragma once\nstruct FactoryPatch { const char* name; const char* category; float p[%d]; };\n" % len(presets[0][1].params))
        f.write("static const FactoryPatch kFactory[] = {\n")
        for cat, p in presets:
            f.write('    {"%s", "%s", {%s}},\n' % (p.name, cat, ", ".join(repr(x) + "f" for x in p.params)))
        f.write("};\nstatic constexpr int kFactoryCount = %d;\n" % len(presets))
        # pads in drums::Param order (model, tune, decay, tone, snap, drive, level, pan, choke), the bus in drums::BusParam order
        f.write("struct FactoryKit { const char* name; float bus[4]; const char* pad[16]; float p[16][9]; };\n")
        f.write("[[maybe_unused]] static const FactoryKit kFactoryKits[] = {\n")
        for name, bus, pads in kits:
            rows = ",\n        ".join("{%s}" % ", ".join(repr(float(x)) + "f" for x in (d.m, d.tune, d.decay, d.tone, d.snap, d.drive, d.level, d.pan, d.choke)) for d in pads)
            f.write('    {"%s", {%s}, {%s},\n       {%s}},\n' % (name, ", ".join(repr(float(x)) + "f" for x in bus), ", ".join('"%s"' % d.name for d in pads), rows))
        f.write("};\n[[maybe_unused]] static constexpr int kFactoryKitCount = %d;\n" % len(kits))
    print("%d factory presets, %d kits -> %s" % (len(presets), len(kits), out))


if __name__ == "__main__":
    main()
