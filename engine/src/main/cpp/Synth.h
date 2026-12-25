// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
// Polyphonic 2-oscillator morphing synth. Header-only and Android-free, so it can be tested
// on a desktop (engine/src/test/cpp/synth_test.cpp).
//
// Signal path per voice:
//   osc1 (shape morph) ─┐
//                       ├─ equal-power mix ─ soft drive ─ TPT state-variable LPF ─ amp env ─ out
//   osc2 (shape morph, detune, octave) ─┘
// Modulation (control rate, every kCtrl samples): filter env, key tracking, global LFO
// → {pitch | cutoff | amp | shape}; and the mod matrix: 4 slots of LFO 1 / LFO 2 / filter env /
// velocity / mod wheel → {pitch | cutoff | shape | vowel | pan | level}, worked out per voice.
//
// Everything here is RT-safe: no allocation, no locks, no syscalls. Parameters arrive already
// validated (finite, clamped) from the JNI layer; setParam clamps again defensively.

#include <algorithm>
#include <array>
#include <bitset>
#include <cmath>
#include <cstdint>
#include "VoiceOsc.h"
#include "WaveTap.h"

namespace synth {

constexpr float kPi = 3.14159265358979f;
constexpr float kTwoPi = 6.28318530717959f;
constexpr int kVoices = 16;
constexpr int kUnison = 4;      // oscillator pairs a voice can stack (UNISON)
constexpr int kCtrl = 16;   // control-rate sub-block (3 kHz at 48 kHz): filter coefs, LFO, pitch

// Must match com.thorbox.engine.SynthParam ids. Units are physical (Kotlin owns the knob curves).
enum Param : int {
    Osc1Shape = 0,   // 0..1  sine → tri → saw → square
    Osc2Shape,       // 0..1
    Osc2Detune,      // cents -100..100
    OscMix,          // 0..1  (0 = osc1 only, 1 = osc2 only, equal-power)
    Osc1Octave,      // -3..3
    Osc2Octave,      // -3..3
    CutoffHz,        // 20..20000
    Resonance,       // 0..1
    FilterEnvAmt,    // -1..1  (±5 octaves)
    KeyTrack,        // 0..1
    AmpA, AmpD, AmpS, AmpR,       // ms, ms, 0..1, ms
    FEnvA, FEnvD, FEnvS, FEnvR,   // ms, ms, 0..1, ms
    LfoRateHz,       // 0.05..20
    LfoDepth,        // 0..1
    LfoShape,        // 0 sine, 1 tri, 2 saw, 3 square, 4 sample&hold
    LfoTarget,       // 0 pitch, 1 cutoff, 2 amp, 3 shape
    GainDb,          // -40..+6
    // --- added in 0.7 (ids appended so saved p-locks keep their meaning) ---
    PitchEnvAmt,     // semitones -48..48: the pitch starts this far off and falls back (808 "boom", zaps)
    PitchEnvDecay,   // ms 1..5000
    GlideMs,         // 0..2000: portamento time between notes
    Mono,            // 0 poly, 1 mono (last-note priority; with glide > 0 it's legato: no retrigger)
    Drive,           // 0..1: pre-filter saturation (0 = the original gentle soft clip)
    Noise,           // 0..1: white noise mixed into the oscillators
    // --- added in 0.9 (the big-sound pass) ---
    Unison,          // 1..4: oscillator pairs per note, detuned and spread across the stereo field
    Spread,          // 0..1: how far the unison detunes (±30 ct) and pans (hard L/R at 1)
    FilterType,      // 0 LP12, 1 LP24, 2 HP, 3 BP, 4 NOTCH
    Sub,             // 0..1: a square one octave under oscillator 1
    Chorus,          // 0..1: a Juno-style stereo chorus on the synth's output (0 = off)
    // --- the FM engine (0.9): Engine 1 swaps the two morphing oscillators for three sine operators ---
    Engine,          // 0 = the subtractive oscillators, 1 = FM, 2 = KEYS
    FmAlgo,          // 0 STACK (B→A→carrier), 1 PAIR (A+B→carrier), 2 KEYS (A→carrier, plus B as a second, bell-like carrier)
    FmRatioA,        // 0..11: modulator A's frequency ratio (kFmRatios)
    FmRatioB,        // 0..11: modulator B's ratio
    FmIndex,         // 0..1: TONE, how hard the modulators push (dull → bright, bell-like, metallic)
    FmFeedback,      // 0..1: BITE, modulator A fed back into itself (grit, growl)
    FmDecay,         // ms: how fast the tone fades after the hit (the modulators' envelope)
    FmSustain,       // 0..1: how much tone stays while a note is held
    // --- the KEYS engine: Engine 2 plays a modelled electric piano or organ (no samples) ---
    KeysModel,       // 0 TINE (a Rhodes: tine + pickup), 1 REED (a Wurlitzer), 2 TONEWHEEL (a drawbar organ)
    KeysTone,        // 0..1: TINE / REED: how hard the hammer (the bell on the attack, upper partials);
                     //       TONEWHEEL: the registration, from the jazz 888000000 to all nine drawbars
    KeysBark,        // 0..1: the pickup / reed pushed into its growl when you play hard (TONEWHEEL: overdrive)
    KeysTrem,        // 0..1: TINE: stereo autopan · REED: tremolo · TONEWHEEL: the rotary speaker's depth
    KeysTremHz,      // 0.5..10: its speed
    KeysDecay,       // 0..1: TINE / REED: how long a held note rings · TONEWHEEL: the percussion (2nd harmonic ping)
    // --- the TAPE page (1.x): pitch drift, on every engine ---
    Wow,             // 0..1: slow pitch drift, half shared (the tape's speed wandering), half per voice (each note
                     //       drifts on its own, so a held chord smears and beats): up to ±36 cents
    Flutter,         // 0..1: fast, small pitch wobble (≈7 Hz, up to ±8 cents): the capstan's shiver
    // --- VOX (1.x): the author's sung vowels (VoiceOsc.h) as a sound source, on every engine ---
    VoxLevel,        // 0..1: 0 = the engine alone, 1 = the voice alone (equal-power crossfade)
    VoxVowel,        // 0..2: OOH → AH → MM
    VoxOctave,       // -2..2: the voice's octave against the note
    VoxVibrato,      // 0..1: each unison singer's own slow vibrato (up to ±25 cents): a choir, not a copy
    // --- MOTION (round 2): tempo sync, a second LFO and the mod matrix. All off by default. ---
    LfoSync,         // 0 = LfoRateHz; 1..kSyncDivs = one cycle per kSyncBeats[n − 1] beats, locked to the bar while playing
    Lfo2RateHz,      // 0.05..20
    Lfo2Depth,       // 0..1: scales everything LFO 2 does (it only reaches the sound through the matrix)
    Lfo2Shape,       // as LfoShape
    Lfo2Sync,        // as LfoSync
    Lfo2FadeMs,      // 0..5000: how long LFO 2 takes to come in after each note (a singer's late vibrato)
    Mod1Src, Mod1Dst, Mod1Amt,    // ModSource, ModDest, -1..1
    Mod2Src, Mod2Dst, Mod2Amt,
    Mod3Src, Mod3Dst, Mod3Amt,
    Mod4Src, Mod4Dst, Mod4Amt,
    ModWheel,        // 0..1: a performance control (MIDI CC 1), not part of a patch: Kotlin's SynthId.COUNT stops before it
    kParamCount
};
enum ModSource : int { SrcOff = 0, SrcLfo1, SrcLfo2, SrcFilterEnv, SrcVelocity, SrcWheel, kModSources };
enum ModDest : int { DstPitch = 0, DstCutoff, DstShape, DstVowel, DstPan, DstLevel, kModDests };
constexpr int kModSlots = 4;
/** One LFO cycle in beats, for LfoSync / Lfo2Sync 1..13: 4 bars, 2 bars, 1 bar, 1/2, 1/4., 1/4, 1/8., 1/4T, 1/8, 1/8T, 1/16, 1/16T, 1/32. */
constexpr int kSyncDivs = 13;
constexpr float kSyncBeats[kSyncDivs] = {16.f, 8.f, 4.f, 2.f, 1.5f, 1.f, 0.75f, 2.f / 3.f, 0.5f, 1.f / 3.f, 0.25f, 1.f / 6.f, 0.125f};
enum FilterKind : int { LP12 = 0, LP24, HP, BP, NOTCH, kFilterKinds };

struct ParamRange { float lo, hi, def; };
inline constexpr std::array<ParamRange, kParamCount> kRanges = {{
    {0, 1, 0.66f}, {0, 1, 1.f}, {-100, 100, 7.f}, {0, 1, 0.35f}, {-3, 3, 0}, {-3, 3, 0},
    {20, 20000, 1800.f}, {0, 1, 0.25f}, {-1, 1, 0.45f}, {0, 1, 0.5f},
    {0.5f, 10000, 5}, {1, 10000, 250}, {0, 1, 0.8f}, {1, 10000, 300},
    {0.5f, 10000, 2}, {1, 10000, 350}, {0, 1, 0.15f}, {1, 10000, 300},
    {0.05f, 20, 1.5f}, {0, 1, 0.2f}, {0, 4, 0}, {0, 3, 1}, {-40, 6, -9},
    {-48, 48, 0}, {1, 5000, 80}, {0, 2000, 0}, {0, 1, 0}, {0, 1, 0}, {0, 1, 0},
    {1, 4, 1}, {0, 1, 0}, {0, 4, 0}, {0, 1, 0}, {0, 1, 0},
    {0, 2, 0}, {0, 2, 0}, {0, 11, 1}, {0, 11, 3}, {0, 1, 0.35f}, {0, 1, 0}, {5, 8000, 600}, {0, 1, 0.2f},
    {0, 2, 0}, {0, 1, 0.5f}, {0, 1, 0.3f}, {0, 1, 0}, {0.5f, 10, 4.5f}, {0, 1, 0.5f},
    {0, 1, 0}, {0, 1, 0},
    {0, 1, 0}, {0, 2, 1.f}, {-2, 2, 0}, {0, 1, 0.3f},
    {0, kSyncDivs, 0}, {0.05f, 20, 5.f}, {0, 1, 1.f}, {0, 4, 0}, {0, kSyncDivs, 0}, {0, 5000, 0},
    {0, kModSources - 1, 0}, {0, kModDests - 1, 1}, {-1, 1, 0}, {0, kModSources - 1, 0}, {0, kModDests - 1, 1}, {-1, 1, 0},
    {0, kModSources - 1, 0}, {0, kModDests - 1, 1}, {-1, 1, 0}, {0, kModSources - 1, 0}, {0, kModDests - 1, 1}, {-1, 1, 0},
    {0, 1, 0},
}};
/** TONEWHEEL: the nine drawbars' pitches (16′ 5⅓′ 8′ 4′ 2⅔′ 2′ 1⅗′ 1⅓′ 1′) as multiples of the note. */
constexpr float kDrawbarRatio[9] = {0.5f, 1.5f, 1.f, 2.f, 3.f, 4.f, 5.f, 6.f, 8.f};
/** TONEWHEEL registrations TONE morphs between (drawbar levels 0..8): jazz, gospel, rock, full. */
constexpr float kRegistrations[4][9] = {
    {8, 8, 8, 0, 0, 0, 0, 0, 0},
    {8, 8, 8, 6, 0, 0, 0, 0, 4},
    {8, 8, 8, 8, 4, 4, 0, 0, 6},
    {8, 8, 8, 8, 8, 8, 8, 8, 8},
};
/** FM ratios on the RATIO knobs: harmonic ones, then the bell and metal ones. */
constexpr float kFmRatios[12] = {0.5f, 1.f, 1.41421f, 2.f, 3.f, 3.5f, 4.f, 5.f, 7.f, 9.f, 11.f, 14.f};
/** sin(2π·cycles) for any phase, via the fast sine. */

static_assert(kParamCount <= 127, "p-lock ids are int8 (seq::Event::lockId)");

// ---------- small fast math ----------
inline float fastSin(float x) {   // x in [-π, π], max err ≈ 0.001
    const float B = 4.f / kPi, C = -4.f / (kPi * kPi);
    float y = B * x + C * x * std::fabs(x);
    return 0.225f * (y * std::fabs(y) - y) + y;
}
/** sin(2π·cycles) for any phase, via the fast sine (the FM operators). */
inline float sinCycles(float cyc) { const float t = cyc - std::floor(cyc); return -fastSin(kTwoPi * t - kPi); }
inline float softClip(float x) {   // Padé tanh approximation, clamped
    x = std::clamp(x, -3.f, 3.f);
    return x * (27.f + x * x) / (27.f + 9.f * x * x);
}
inline float polyBlep(float t, float dt) {
    if (t < dt) { t /= dt; return t + t - t * t - 1.f; }
    if (t > 1.f - dt) { t = (t - 1.f) / dt; return t * t + t + t + 1.f; }
    return 0.f;
}
inline float noteHz(float note) { return 440.f * std::exp2((note - 69.f) / 12.f); }

// Band-limited shape morph. Each segment crossfades two neighbouring waveforms.
inline float oscSample(float t, float dt, float shape) {
    const float s = std::clamp(shape, 0.f, 1.f) * 3.f;
    const int seg = std::min(2, (int)s);
    const float f = s - (float)seg;
    auto sine = [&] { return fastSin(kTwoPi * t - kPi) * -1.f; };     // phase-aligned sine
    auto tri  = [&] { return 1.f - 4.f * std::fabs(t - 0.5f); };
    auto saw  = [&] { return (2.f * t - 1.f) - polyBlep(t, dt); };
    auto sqr  = [&] {
        float v = t < 0.5f ? 1.f : -1.f;
        float t2 = t + 0.5f; if (t2 >= 1.f) t2 -= 1.f;
        return v + polyBlep(t, dt) - polyBlep(t2, dt);
    };
    switch (seg) {
        case 0:  return sine() * (1.f - f) + tri() * f;
        case 1:  return tri() * (1.f - f) + saw() * f;
        default: return saw() * (1.f - f) + sqr() * f;
    }
}

// ---------- envelope ----------
// One-pole segments: attack aims past 1.0 (so it lands in finite time with a natural curve),
// decay and release approach their targets exponentially. Times are "≈ time to 98%".
struct Adsr {
    enum Stage : int { Off = 0, Attack, Decay, Sustain, Release };
    Stage stage = Off;
    float level = 0.f, coef = 0.f, target = 0.f, sustain = 1.f;
    float stageTime = 0.f;   // seconds in current stage (telemetry / animation)

    static float coefFor(float ms, float sr) {
        const float tau = std::max(0.0005f, ms * 0.001f) / 4.f;
        return 1.f - std::exp(-1.f / (tau * sr));
    }
    void gateOn(float a, float d, float s, float sr) {
        sustain = s; stage = Attack; stageTime = 0.f;
        // Aim at 1.25 and stop at 1.0: that's reached after ln(5)·τ, so scale τ to land on `a` ms.
        target = 1.25f; coef = coefFor(a * 2.486f, sr);
        decayCoef = coefFor(d, sr);
    }
    void gateOff(float r, float sr) {
        if (stage == Off) return;
        stage = Release; stageTime = 0.f; target = 0.f; coef = coefFor(r, sr);
    }
    void setSustain(float s) { sustain = s; if (stage == Sustain || stage == Decay) target = s; }
    inline float tick(float dtSec) {
        stageTime += dtSec;
        level += (target - level) * coef;
        if (stage == Attack && level >= 1.f) {
            level = 1.f; stage = Decay; stageTime = 0.f; target = sustain; coef = decayCoef;
        } else if (stage == Decay && std::fabs(level - sustain) < 1e-3f) {
            stage = Sustain; stageTime = 0.f;
        } else if (stage == Release && level < 1e-4f) {
            level = 0.f; stage = Off;
        }
        return level;
    }
private:
    float decayCoef = 0.f;
};

// ---------- TPT state-variable filter (Simper / Zavalishin), multimode ----------
struct Svf {
    float ic1 = 0.f, ic2 = 0.f, a1 = 0.f, a2 = 0.f, a3 = 0.f, k = 2.f;
    void set(float fc, float res, float sr) {
        fc = std::clamp(fc, 20.f, 0.45f * sr);
        setG(std::tan(kPi * fc / sr), 2.f - 1.96f * std::clamp(res, 0.f, 1.f));   // never fully self-oscillates
    }
    void setG(float g, float kk) { k = kk; a1 = 1.f / (1.f + g * (g + k)); a2 = g * a1; a3 = g * a2; }
    inline float process(float v0) { float bp; return run(v0, bp); }   // low-pass
    /** One step: returns the low-pass, [bp] gets the band-pass state (v1). */
    inline float run(float v0, float& bp) {
        const float v3 = v0 - ic2;
        const float v1 = a1 * ic1 + a2 * v3;
        const float v2 = ic2 + a2 * ic1 + a3 * v3;
        ic1 = 2.f * v1 - ic1; ic2 = 2.f * v2 - ic2;
        bp = v1;
        return v2;
    }
    /** The [kind] of filter (LP24 uses [second] as its next stage). */
    inline float process(float v0, int kind, Svf& second) {
        float bp;
        const float lp = run(v0, bp);
        switch (kind) {
            case LP24: { float b2; return second.run(lp, b2); }
            case HP: return v0 - k * bp - lp;
            case BP: return k * bp;
            case NOTCH: return v0 - k * bp;
            default: return lp;
        }
    }
    void reset() { ic1 = ic2 = 0.f; }
};

// ---------- a Juno-style stereo chorus (one modulated delay, opposite sweeps on L and R) ----------
// Reusable by any instrument on its output. [amount] 0 = bypass (the line keeps listening, so turning it
// on mid-note doesn't replay stale audio); 1 = deep and a little faster.
struct StereoChorus {
    static constexpr int kLen = 4096;              // ≥ 40 ms at 96 kHz
    float buf[2][kLen] = {};
    int w = 0;
    float ph = 0.f, lpL = 0.f, lpR = 0.f;
    void reset() { for (auto& b : buf) std::fill(b, b + kLen, 0.f); w = 0; ph = 0.f; lpL = lpR = 0.f; }
    void process(float* lr, int n, float amount, float sr) {
        const float a = std::clamp(amount, 0.f, 1.f);
        const float rate = 0.45f + 0.4f * a;                         // Hz
        const float centre = 0.0035f * sr, depth = (0.0006f + 0.0016f * a) * sr;
        const float dryG = 1.f - 0.3f * a, wetG = 0.75f * a;
        const float lpk = 1.f - std::exp(-kTwoPi * 7500.f / sr);    // the bucket brigade's dark top end
        for (int i = 0; i < n; ++i) {
            const float l = lr[2 * i], r = lr[2 * i + 1];
            buf[0][w] = l; buf[1][w] = r;
            if (a > 0.f) {
                ph += rate / sr; if (ph >= 1.f) ph -= 1.f;
                const float tri = 1.f - 4.f * std::fabs(ph - 0.5f);   // −1..1
                auto tap = [&](int ch, float d) {
                    float pos = (float)w - d; if (pos < 0.f) pos += (float)kLen;
                    // masked: w − d + kLen can round to exactly kLen in float, one past the end
                    const int i0 = (int)pos & (kLen - 1); const float fr = pos - std::floor(pos);
                    const int i1 = (i0 + 1) & (kLen - 1);
                    return buf[ch][i0] + (buf[ch][i1] - buf[ch][i0]) * fr;
                };
                const float wl = tap(0, centre + depth * tri), wr = tap(1, centre - depth * tri);
                lpL += (wl - lpL) * lpk; lpR += (wr - lpR) * lpk;
                // each side hears the other's delay too: the wide Juno sound
                lr[2 * i] = l * dryG + (0.7f * lpL + 0.3f * lpR) * wetG;
                lr[2 * i + 1] = r * dryG + (0.7f * lpR + 0.3f * lpL) * wetG;
            }
            w = (w + 1) & (kLen - 1);
        }
    }
};

struct Voice {
    int note = -1;
    float velocity = 0.f;
    float pitch = 60.f;      // current (gliding) pitch in semitones
    float penv = 0.f;        // pitch envelope, 1 → 0
    float ph1[kUnison] = {}, ph2[kUnison] = {}, ph3[kUnison] = {};   // FM: carrier, modulator A, modulator B
    float fb[kUnison] = {};                                            // FM: modulator A's last output (feedback)
    float sub = 0.f;
    float lastCutoff = 1000.f;
    uint64_t stamp = 0;
    Adsr amp, fenv, menv;                     // menv: the FM modulators' envelope (TONE fading after the hit)
    // KEYS: the struck note ringing down, the attack's bell and second partial, the organ's percussion,
    // the key click's samples left, and a DC blocker per side (the pickup's even harmonics leave an offset)
    float kRing = 0.f, kBell = 0.f, kPart = 0.f, kPerc = 0.f, dcL = 0.f, dcR = 0.f;
    int kClick = 0;
    // MOTION: seconds since the note (LFO 2's fade-in), the smoothed level and pan the matrix gives this voice, and
    // the last modulation per destination (telemetry: the knobs' moving rings)
    float age = 0.f, modLevel = 1.f, modPan = 0.f;
    bool modFresh = true;                     // a new note takes its level and pan at once (nothing to glide from)
    float mod[kModDests] = {0.f, 0.f, 0.f, 0.f, 0.f, 1.f};
    // TAPE: this voice's own drift (two slow sines at a per-voice rate, plus its own flutter), seeded when it starts
    float wowPh[2] = {}, wowRate = 1.f, flutPh = 0.f;
    // VOX: each unison singer's read position in each vowel's loop (0..1), and its vibrato's phase and rate
    float vph[voiceosc::kVowels][kUnison] = {}, vvib[kUnison] = {}, vvibRate[kUnison] = {};
    float voxLpL = 0.f, voxLpR = 0.f;
    Svf filter, filter2, filterR, filterR2;   // L (or mono), its LP24 stage; the same for R
    void resetOsc(uint32_t& rng) {
        menv = Adsr{};
        ph1[0] = 0.f; ph2[0] = 0.25f; sub = 0.f;
        for (int k = 0; k < kUnison; ++k) { ph3[k] = 0.f; fb[k] = 0.f; }
        // unison partners start at scattered phases, so a stack never starts as one loud, phasey wave
        for (int k = 1; k < kUnison; ++k) {
            rng ^= rng << 13; rng ^= rng >> 17; rng ^= rng << 5; ph1[k] = (float)(rng & 0xFFFF) / 65536.f;
            rng ^= rng << 13; rng ^= rng >> 17; rng ^= rng << 5; ph2[k] = (float)(rng & 0xFFFF) / 65536.f;
        }
        filter.reset(); filter2.reset(); filterR.reset(); filterR2.reset();
    }
    /** TAPE: scatter this voice's drift (its own RNG, so the unison phases above stay as they always were). */
    void seedDrift(uint32_t& rng) {
        auto next = [&] { rng ^= rng << 13; rng ^= rng >> 17; rng ^= rng << 5; return (float)(rng & 0xFFFF) / 65536.f; };
        wowPh[0] = next(); wowPh[1] = next(); flutPh = next(); wowRate = 0.7f + 0.6f * next();
    }
    /** VOX: scatter the singers through the loops and give each its own vibrato (its own RNG, so nothing else moves). */
    void seedVox(uint32_t& rng) {
        auto next = [&] { rng ^= rng << 13; rng ^= rng >> 17; rng ^= rng << 5; return (float)(rng & 0xFFFF) / 65536.f; };
        for (int k = 0; k < kUnison; ++k) {
            for (int w = 0; w < voiceosc::kVowels; ++w) vph[w][k] = next();
            vvib[k] = next(); vvibRate[k] = 4.4f + 1.2f * next();
        }
    }
    bool active() const { return amp.stage != Adsr::Off; }
};

struct Telemetry {   // written by the audio thread once per block, read by UI (see AudioEngine)
    float lfoValue = 0, lfoPhase = 0;
    float ampLevel = 0, ampStage = 0, ampStageTime = 0;
    float fenvLevel = 0, fenvStage = 0, fenvStageTime = 0;
    float cutoffHz = 0, activeVoices = 0, newestNote = -1;
    uint64_t notes[2] = {0, 0};   // bitmask of sounding MIDI notes
    float lfo2Value = 0, lfo2Phase = 0;
    /** What LFO 1's own target and the matrix add on the newest voice: pitch (semitones), cutoff (octaves),
     *  shape, vowel, pan (−1..1) and level (a gain, 1 = untouched). */
    float mod[kModDests] = {0, 0, 0, 0, 0, 1};
};

class Synth {
public:
    Synth() { for (int i = 0; i < kParamCount; ++i) base[i] = p[i] = kRanges[i].def; }

    void setSampleRate(float sr) { mSr = std::max(8000.f, sr); }
    /** Pitch bend (a controller's wheel), in semitones, on every voice; glides there over a few ms. */
    void setBend(float semis) { mBendTarget = std::isfinite(semis) ? std::clamp(semis, -24.f, 24.f) : 0.f; }

    /** The song's clock at the next sample (once per block): synced LFOs run at its tempo and, while it plays, sit on
     *  its grid ([beat] counts from the start of the pattern), so a wobble lands on the beat every time round. */
    void setClock(double beat, double beatsPerSample, bool playing) {
        mBeat = beat; mBeatInc = beatsPerSample > 0.0 ? beatsPerSample : 0.0; mClockOn = playing;
    }

    // A parameter lock: overrides one param until the next unlocked step ("p-lock").
    void lockParam(int id, float v) {
        if (id < 0 || id >= kParamCount) return;
        applyParam(id, std::clamp(v, kRanges[id].lo, kRanges[id].hi));
        mLocked.set((size_t)id);
    }
    void unlockAll() {
        if (mLocked.none()) return;
        for (int i = 0; i < kParamCount; ++i) if (mLocked.test((size_t)i)) applyParam(i, base[i]);
        mLocked.reset();
    }

    void setParam(int id, float v) {
        if (id < 0 || id >= kParamCount) return;
        v = std::clamp(v, kRanges[id].lo, kRanges[id].hi);
        base[id] = v;
        if (mLocked.test((size_t)id)) return;   // a running lock wins until the next unlocked step
        applyParam(id, v);
    }

private:
    void applyParam(int id, float v) {
        // A key released in poly mode must never reappear in the mono legato stack.
        if (id == Mono && v < 0.5f) mHeldCount = 0;
        p[id] = v;
        if (id == AmpS) for (auto& vc : voices) vc.amp.setSustain(v);
        if (id == FEnvS) for (auto& vc : voices) vc.fenv.setSustain(v);
        if (id == FmSustain) for (auto& vc : voices) vc.menv.setSustain(v);
    }
public:
    float param(int id) const { return (id >= 0 && id < kParamCount) ? p[id] : 0.f; }

    void noteOn(int note, float vel) {
        if (note < 0 || note > 127) return;
        if (p[Mono] >= 0.5f) { monoOn(note, vel); return; }
        Voice* v = nullptr;
        for (auto& vc : voices) if (vc.active() && vc.note == note) { v = &vc; break; }   // retrigger same note
        if (!v) for (auto& vc : voices) if (!vc.active()) { v = &vc; break; }
        if (!v) {   // steal: oldest releasing voice first, else oldest overall
            for (auto& vc : voices) if (vc.amp.stage == Adsr::Release && (!v || vc.stamp < v->stamp)) v = &vc;
            if (!v) for (auto& vc : voices) if (!v || vc.stamp < v->stamp) v = &vc;
        }
        const bool wasSilent = !anyActive();
        // Stolen/retriggered voices keep their envelope level and phase, so there's no click.
        if (!v->active()) { v->modFresh = true; v->resetOsc(mRng); v->seedDrift(mDriftRng); v->seedVox(mVoxRng); v->amp.level = 0.f; v->fenv.level = 0.f; }
        // Poly glide slides from the last played note.
        v->pitch = (p[GlideMs] > 0.f && mLastNote >= 0) ? (float)mLastNote : (float)note;
        trigger(*v, note, vel, true);
        if (wasSilent) { mLfoPhase = mLfo2Phase = 0.f; }   // LFO retrigger on the first note
    }

    void noteOff(int note) {
        // Before the first mono trigger, held poly voices still need their individual note-offs.
        if (p[Mono] >= 0.5f && mHeldCount > 0) { monoOff(note); return; }
        for (auto& vc : voices)
            if (vc.active() && vc.note == note && vc.amp.stage != Adsr::Release) {
                vc.amp.gateOff(p[AmpR], mSr); vc.fenv.gateOff(p[FEnvR], mSr); vc.menv.gateOff(p[AmpR], mSr);
            }
    }
    void allNotesOff() { mHeldCount = 0; for (auto& vc : voices) { vc.amp.gateOff(p[AmpR], mSr); vc.fenv.gateOff(p[FEnvR], mSr); vc.menv.gateOff(p[AmpR], mSr); } }
    /** ALL SOUND OFF: every voice silent now, no release (the engine fades the output first, so no click). */
    void killAll() {
        mHeldCount = 0;
        mLastNote = -1;
        mChorus.reset();
        for (auto& vc : voices) vc.amp = vc.fenv = vc.menv = Adsr{};
    }
    bool anyActive() const { for (auto& v : voices) if (v.active()) return true; return false; }

    // Adds into interleaved stereo `out`. Writes mono synth output to `mono` (for the scope) if non-null.
    // `tap` (or null): the synth display's rings, fed from the newest note (WaveTap.h).
    void render(float* out, float* mono, int n, wavetap::WaveTap* tap = nullptr) {
        if (mono) std::fill(mono, mono + n, 0.f);
        for (int off = 0; off < n; off += kBlock) {
            const int len = std::min(kBlock, n - off);
            std::fill(mMix, mMix + 2 * len, 0.f);
            const bool solo = tap && tapBegin(*tap, len);
            renderVoices(mMix, len);
            mChorus.process(mMix, len, p[Chorus], mSr);
            if (tap) {   // one note alone: show it with its chorus
                if (solo && p[Chorus] > 0.f) for (int i = 0; i < len; ++i) tap->replacePost(i, 0.5f * (mMix[2 * i] + mMix[2 * i + 1]));
                tap->end(len); mTap = nullptr; mTapVoice = nullptr;
            }
            for (int i = 0; i < len; ++i) {
                out[2 * (off + i)] += mMix[2 * i];
                out[2 * (off + i) + 1] += mMix[2 * i + 1];
                if (mono) mono[off + i] = 0.5f * (mMix[2 * i] + mMix[2 * i + 1]);
            }
        }
        updateTelemetry();
    }

    const Telemetry& telemetry() const { return tel; }

private:
    static constexpr int kBlock = 256;
    float mMix[2 * kBlock] = {};
    StereoChorus mChorus;

    // ---- the synth display's tap (WaveTap.h): the newest note, before and after its drive + filter ----
    wavetap::WaveTap* mTap = nullptr;
    const Voice* mTapVoice = nullptr;
    /** Point the tap at the newest note for this block. True when it's the only one sounding. */
    bool tapBegin(wavetap::WaveTap& tap, int len) {
        int count = 0;
        for (auto& v : voices) if (v.active()) { ++count; if (!mTapVoice || v.stamp > mTapVoice->stamp) mTapVoice = &v; }
        // the window has to hold a whole cycle of the lowest part (oscillator 2 or the voice, octaves under oscillator 1)
        float low = p[Osc1Octave] - 1.f;
        if (p[Engine] < 0.5f && p[OscMix] > 0.01f) low = std::min(low, p[Osc2Octave]);
        if (p[VoxLevel] > 0.01f) low = std::min(low, p[VoxOctave]);
        const int under = std::clamp((int)std::lround(p[Osc1Octave] - 1.f - low), 0, 2);
        tap.begin(len, 1 << under);
        mTap = &tap;
        return count == 1;
    }

    void renderVoices(float* out, int n) {
        const float gain = std::exp2(p[GainDb] / 6.0206f) * 0.5f;   // dB → linear, headroom for chords
        const float mixA = std::cos(p[OscMix] * kPi * 0.5f), mixB = std::sin(p[OscMix] * kPi * 0.5f);
        const float dtSec = 1.f / mSr;
        // Drive: 0 keeps the original ×1.2 soft clip; 1 pushes ×19 into it, with level compensation.
        const float drive = 1.2f * std::exp2(p[Drive] * 4.f), driveComp = 1.f / (1.f + 1.6f * p[Drive]);
        const float noiseAmt = p[Noise], subAmt = p[Sub];
        const int fkind = std::clamp((int)std::lround(p[FilterType]), 0, (int)kFilterKinds - 1);
        // UNISON: U oscillator pairs per note, detuned symmetrically (at least a little, so a stack always
        // thickens) and panned across the field by SPREAD; equal-power, level-matched to a single pair.
        const int U = std::clamp((int)std::lround(p[Unison]), 1, kUnison);
        const float spread = p[Spread];
        float uCents[kUnison], uL[kUnison], uR[kUnison];
        for (int k = 0; k < U; ++k) {
            const float pos = U == 1 ? 0.f : (float)k / (float)(U - 1) * 2.f - 1.f;   // −1..1
            uCents[k] = U == 1 ? 0.f : pos * (6.f + 24.f * spread);
            const float pan = pos * spread;
            const float norm = U == 1 ? 1.f : 1.f / std::sqrt((float)U);
            uL[k] = norm * std::sqrt(2.f) * std::cos((pan + 1.f) * kPi * 0.25f);
            uR[k] = norm * std::sqrt(2.f) * std::sin((pan + 1.f) * kPi * 0.25f);
        }
        const int engine = std::clamp((int)std::lround(p[Engine]), 0, 2);
        const bool fm = engine == 1;
        const bool keys = engine == 2;
        const int kModel = std::clamp((int)std::lround(p[KeysModel]), 0, 2);
        const float kTone = p[KeysTone], kBark = p[KeysBark], kTrem = p[KeysTrem];
        // KEYS: TINE pans its tremolo across the field and the rotary speaker swirls: those need both sides
        const bool stereo = (U > 1 && spread > 0.001f) || (keys && kTrem > 0.001f && kModel != 1);
        float reg[9] = {};                                                     // TONEWHEEL: TONE's registration
        float regNorm = 1.f;
        if (keys && kModel == 2) {
            regNorm = registration(kTone, reg);
        }
        const int algo = std::clamp((int)std::lround(p[FmAlgo]), 0, 2);
        const float ratA = kFmRatios[std::clamp((int)std::lround(p[FmRatioA]), 0, 11)];
        const float ratB = kFmRatios[std::clamp((int)std::lround(p[FmRatioB]), 0, 11)];
        const float fbAmt = p[FmFeedback] * 1.6f;
        // VOX: the voice crossfaded against the engine (equal-power), which vowels sound, how far each singer wobbles
        const float voxLevel = p[VoxLevel];
        const bool vox = voxLevel > 0.001f;
        const float voxDry = std::cos(voxLevel * kPi * 0.5f), voxWet = std::sin(voxLevel * kPi * 0.5f) * 2.2f;   // ×2.2: a sung vowel sits under a saw
        float voxW[voiceosc::kVowels];
        voiceosc::weights(p[VoxVowel], voxW);
        const float voxSemis = 12.f * std::round(p[VoxOctave]), voxVibSemis = p[VoxVibrato] * 0.25f;

        // MOTION: the matrix's live routes (a slot with no source or no depth costs nothing and changes nothing)
        struct Route { int src, dst; float amt; };
        Route routes[kModSlots]; int nRoutes = 0;
        for (int k = 0; k < kModSlots; ++k) {
            const int src = (int)std::lround(p[Mod1Src + 3 * k]); const float amt = p[Mod1Amt + 3 * k];
            if (src > SrcOff && src < kModSources && std::fabs(amt) > 1e-4f)
                routes[nRoutes++] = {src, std::clamp((int)std::lround(p[Mod1Dst + 3 * k]), 0, (int)kModDests - 1), amt};
        }

        for (int off = 0; off < n; off += kCtrl) {
            const int len = std::min(kCtrl, n - off);
            const float lfo = advanceLfo(len) * p[LfoDepth];
            const float lfo2 = advanceLfo2(len) * p[Lfo2Depth];
            mBeat += mBeatInc * len;
            mWheel += (p[ModWheel] - mWheel) * (1.f - std::exp(-(float)len / (0.008f * mSr)));   // CC steps don't zipper
            const float modK = 1.f - std::exp(-(float)len / (0.002f * mSr));                    // level and pan glide over ~2 ms (no click on a square)
            const int target = (int)p[LfoTarget];
            const float lfoPitch = target == 0 ? lfo * 2.f : 0.f;          // ±2 semitones
            const float lfoCut   = target == 1 ? lfo * 4.f : 0.f;          // ±4 octaves
            const float lfoAmp   = target == 2 ? 1.f - 0.5f * (p[LfoDepth] - lfo) : 1.f;   // tremolo in [1-depth, 1]
            const float lfoShape = target == 3 ? lfo * 0.5f : 0.f;
            const float sh1 = std::clamp(p[Osc1Shape] + lfoShape, 0.f, 1.f);
            const float sh2 = std::clamp(p[Osc2Shape] + lfoShape, 0.f, 1.f);

            // Glide and pitch-envelope coefficients for this control block ("time to ≈98 %", like the ADSRs).
            const float glideK = p[GlideMs] > 0.f ? 1.f - std::exp(-(float)len * 4.f / (p[GlideMs] * 0.001f * mSr)) : 1.f;
            const float penvK = std::exp(-(float)len * 4.f / (p[PitchEnvDecay] * 0.001f * mSr));
            mBend += (mBendTarget - mBend) * (1.f - std::exp(-(float)len / (0.004f * mSr)));   // ~4 ms: wheel steps don't zipper
            // TAPE: the shared part of the drift (the whole tape slowing and speeding), in semitones
            const bool tape = p[Wow] > 0.f || p[Flutter] > 0.f;
            const float wowSemis = p[Wow] * (6.f + 30.f * p[Wow]) * 0.01f, flutSemis = p[Flutter] * 0.08f;
            float tapeShared = 0.f;
            if (tape) {
                mWowPh += (float)len * 0.42f / mSr; mWowPh -= std::floor(mWowPh);
                mFlutPh += (float)len * 7.1f / mSr; mFlutPh -= std::floor(mFlutPh);
                tapeShared = 0.5f * wowSemis * sinCycles(mWowPh) + 0.6f * flutSemis * sinCycles(mFlutPh);
            }
            // KEYS: one tremolo / rotor for the whole instrument (every note moves together, like the real thing)
            float tremL = 1.f, tremR = 1.f, tremVib = 0.f;
            if (keys) {
                mKeysPh += (float)len * p[KeysTremHz] / mSr; mKeysPh -= std::floor(mKeysPh);
                const float sw = sinCycles(mKeysPh);
                if (kModel == 0) { tremL = 1.f - kTrem * (0.5f + 0.5f * sw); tremR = 1.f - kTrem * (0.5f - 0.5f * sw); }
                else if (kModel == 1) tremL = tremR = 1.f - 0.6f * kTrem * (0.5f + 0.5f * sw);
                else {                                                             // the horn passing: level, a little pitch, side to side
                    tremL = 1.f - 0.35f * kTrem * (0.5f + 0.5f * sw); tremR = 1.f - 0.35f * kTrem * (0.5f - 0.5f * sw);
                    tremVib = 0.0035f * kTrem * sinCycles(mKeysPh + 0.25f);
                }
            }
            for (auto& v : voices) {
                if (!v.active()) continue;
                v.pitch += ((float)v.note - v.pitch) * glideK;
                float drift = 0.f;
                if (tape) {   // this voice's own wander: two slow sines at its own rate, and its own flutter
                    v.wowPh[0] += (float)len * 0.61f * v.wowRate / mSr; v.wowPh[0] -= std::floor(v.wowPh[0]);
                    v.wowPh[1] += (float)len * 1.37f * v.wowRate / mSr; v.wowPh[1] -= std::floor(v.wowPh[1]);
                    v.flutPh += (float)len * (5.3f + 2.f * v.wowRate) / mSr; v.flutPh -= std::floor(v.flutPh);
                    drift = tapeShared + wowSemis * (0.32f * sinCycles(v.wowPh[0]) + 0.18f * sinCycles(v.wowPh[1]))
                          + 0.4f * flutSemis * sinCycles(v.flutPh);
                }
                // MOTION: this voice's modulation, per destination (see kModDests)
                float mPitch = 0.f, mCut = 0.f, mShape = 0.f, mVowel = 0.f, mPan = 0.f, mLevel = 1.f;
                if (nRoutes) {
                    const float fade = p[Lfo2FadeMs] > 0.f ? std::min(1.f, v.age * 1000.f / p[Lfo2FadeMs]) : 1.f;
                    for (int k = 0; k < nRoutes; ++k) {
                        const Route& rt = routes[k];
                        float s = 0.f; bool bipolar = false;
                        switch (rt.src) {
                            case SrcLfo1: s = mLfoValue; bipolar = true; break;
                            case SrcLfo2: s = lfo2 * fade; bipolar = true; break;
                            case SrcFilterEnv: s = v.fenv.level; break;
                            case SrcVelocity: s = v.velocity; break;
                            default: s = mWheel; break;
                        }
                        const float a = rt.amt;
                        switch (rt.dst) {
                            case DstPitch: mPitch += 12.f * a * std::fabs(a) * s; break;       // squared: fine for vibrato, an octave at full
                            case DstCutoff: mCut += 5.f * a * s; break;                        // octaves
                            case DstShape: mShape += a * s; break;
                            case DstVowel: mVowel += 2.f * a * s; break;
                            case DstPan: mPan += a * s; break;
                            default: {                                                         // LEVEL only ever turns down, so no route can clip
                                // an LFO's own depth (and fade) shrink the dip, not just the wave: at depth 0 the level is untouched
                                const float w = rt.src == SrcLfo2 ? p[Lfo2Depth] * fade : 1.f;
                                const float u = bipolar ? 0.5f * (w - s) : 1.f - s;            // how far down, 0..1
                                mLevel *= a >= 0.f ? 1.f - a * u : 1.f + a * (bipolar ? 0.5f * (w + s) : s);
                                break;
                            }
                        }
                    }
                    mPitch = std::clamp(mPitch, -48.f, 48.f); mPan = std::clamp(mPan, -1.f, 1.f); mLevel = std::clamp(mLevel, 0.f, 1.f);
                }
                v.age += (float)len / mSr;
                if (v.modFresh) { v.modLevel = mLevel; v.modPan = mPan; v.modFresh = false; }
                else { v.modLevel += (mLevel - v.modLevel) * modK; v.modPan += (mPan - v.modPan) * modK; }
                v.mod[DstPitch] = lfoPitch + mPitch; v.mod[DstCutoff] = lfoCut + mCut; v.mod[DstShape] = lfoShape + mShape;
                v.mod[DstVowel] = mVowel; v.mod[DstPan] = v.modPan; v.mod[DstLevel] = v.modLevel * lfoAmp;
                const float vsh1 = mShape == 0.f ? sh1 : std::clamp(p[Osc1Shape] + lfoShape + mShape, 0.f, 1.f);
                const float vsh2 = mShape == 0.f ? sh2 : std::clamp(p[Osc2Shape] + lfoShape + mShape, 0.f, 1.f);
                const float vTone = mShape == 0.f ? kTone : std::clamp(kTone + mShape, 0.f, 1.f);      // KEYS: SHAPE is its TONE …
                const float vIndex = mShape == 0.f ? p[FmIndex] : std::clamp(p[FmIndex] + mShape, 0.f, 1.f);   // … and FM's
                float regV[9]; const float* vreg = reg; float vregNorm = regNorm;
                if (mShape != 0.f && keys && kModel == 2) { vregNorm = registration(vTone, regV); vreg = regV; }
                float voxWV[voiceosc::kVowels]; const float* vvoxW = voxW;
                if (vox && mVowel != 0.f) { voiceosc::weights(std::clamp(p[VoxVowel] + mVowel, 0.f, 2.f), voxWV); vvoxW = voxWV; }
                const bool panned = std::fabs(v.modPan) > 1e-5f;
                const float panL = panned ? std::sqrt(2.f) * std::cos((v.modPan + 1.f) * kPi * 0.25f) : 1.f;
                const float panR = panned ? std::sqrt(2.f) * std::sin((v.modPan + 1.f) * kPi * 0.25f) : 1.f;

                float note = v.pitch + lfoPitch + p[PitchEnvAmt] * v.penv + mBend + drift;
                if (mPitch != 0.f) note += mPitch;
                v.penv *= penvK;
                float dt1[kUnison], dt2[kUnison];
                for (int k = 0; k < U; ++k) {
                    dt1[k] = std::min(0.49f, noteHz(note + 12.f * p[Osc1Octave] + uCents[k] / 100.f) / mSr);
                    dt2[k] = std::min(0.49f, noteHz(note + 12.f * p[Osc2Octave] + (p[Osc2Detune] - uCents[k]) / 100.f) / mSr);
                }
                const float dtSub = std::min(0.49f, noteHz(note + 12.f * p[Osc1Octave] - 12.f) / mSr);
                float voxInc[voiceosc::kVowels][kUnison] = {}, voxBright = 1.f;
                if (vox) for (int k = 0; k < U; ++k) {
                    v.vvib[k] += (float)len * v.vvibRate[k] / mSr; v.vvib[k] -= std::floor(v.vvib[k]);
                    const float hz = noteHz(note + voxSemis + uCents[k] / 100.f + voxVibSemis * sinCycles(v.vvib[k]));
                    for (int w = 0; w < voiceosc::kVowels; ++w) voxInc[w][k] = voiceosc::increment(w, hz, mSr);
                    if (k == 0) voxBright = voiceosc::brightness(hz);
                }
                // FM: modulator increments, faded out as they near Nyquist (no aliasing on high notes / ratios);
                // the modulation index: TONE (squared, so the low half stays mellow) × the velocity
                float dtA[kUnison], dtB[kUnison], gA = 1.f, gB = 1.f;
                if (fm) for (int k = 0; k < U; ++k) {
                    dtA[k] = dt1[k] * ratA; dtB[k] = dt1[k] * ratB;
                    gA = std::min(gA, std::clamp((0.45f - dtA[k]) / 0.1f, 0.f, 1.f));
                    gB = std::min(gB, std::clamp((0.45f - dtB[k]) / 0.1f, 0.f, 1.f));
                    dtA[k] = std::min(dtA[k], 0.49f); dtB[k] = std::min(dtB[k], 0.49f);
                }
                const float idx0 = vIndex * std::sqrt(vIndex) * 8.f * (0.45f + 0.55f * v.velocity);
                // KEYS: how fast this note rings down (low notes ring longer, like real tines and reeds), the
                // attack's bell (gone in 50–300 ms, longer the harder the hammer), the second partial, the percussion
                float kRingK = 1.f, kBellK = 1.f, kPartK = 1.f, kPercK = 1.f, kGBell = 1.f, kDrive = 1.f;
                if (keys) {
                    const float ring = (kModel == 0 ? 0.4f + 6.f * p[KeysDecay] : 0.3f + 3.f * p[KeysDecay]) * std::exp2(-(v.pitch - 60.f) / 24.f);   // seconds to 1/e
                    kRingK = kModel == 2 ? 1.f : std::exp(-1.f / (ring * mSr));
                    kBellK = std::exp(-1.f / ((0.05f + 0.25f * vTone) * mSr));
                    kPartK = std::exp(-1.f / (0.7f * mSr));
                    kPercK = std::exp(-1.f / (0.2f * mSr));
                    kGBell = std::clamp((0.45f - dt1[0] * 7.f) / 0.1f, 0.f, 1.f);       // the bell fades out near Nyquist
                    kDrive = 0.7f + (kModel == 1 ? 1.6f : 1.3f) * kBark * (0.3f + 0.7f * v.velocity);
                }

                const float octs = p[FilterEnvAmt] * 5.f * v.fenv.level * (0.6f + 0.4f * v.velocity)
                                 + p[KeyTrack] * (v.pitch - 60.f) / 12.f + (mCut == 0.f ? lfoCut : lfoCut + mCut);
                v.lastCutoff = std::clamp(p[CutoffHz] * std::exp2(octs), 20.f, 0.45f * mSr);
                v.filter.set(v.lastCutoff, p[Resonance], mSr);
                if (fkind == LP24) v.filter2.setG(std::tan(kPi * v.lastCutoff / mSr), 1.414f);
                if (stereo) { v.filterR.setG(std::tan(kPi * v.lastCutoff / mSr), v.filter.k); if (fkind == LP24) v.filterR2.setG(std::tan(kPi * v.lastCutoff / mSr), 1.414f); }
                const float vgain = gain * (0.3f + 0.7f * v.velocity) * lfoAmp * v.modLevel;
                const bool tapped = &v == mTapVoice;

                for (int i = 0; i < len; ++i) {
                    float l = 0.f, r = 0.f;
                    if (keys) {
                        for (int k = 0; k < U; ++k) {
                            const float dt = dt1[k] * (1.f + tremVib);
                            float s;
                            if (kModel == 0) {
                                // TINE: the fundamental, a fading second partial and the tine's bright, inharmonic bell,
                                // then the pickup: even harmonics that grow with how hard you play (the "bark")
                                const float bell = (0.12f + 0.6f * vTone) * (0.35f + 0.65f * v.velocity) * kGBell;
                                float x = sinCycles(v.ph1[k]) + 0.3f * vTone * v.kPart * sinCycles(2.f * v.ph1[k])
                                        + bell * v.kBell * sinCycles(v.ph3[k]);
                                x *= kDrive;
                                s = 0.55f * (x + 0.45f * kBark * (0.3f + 0.7f * v.velocity) * x * x);   // the bark is a hard-playing thing
                                v.ph3[k] += std::min(0.49f, dt * 7.11f); if (v.ph3[k] >= 1.f) v.ph3[k] -= 1.f;
                            } else if (kModel == 1) {
                                // REED: a reed's wave, rich in the 2nd and 3rd, pushed into a lopsided saturation: the Wurli's buzz
                                float x = sinCycles(v.ph1[k]) + (0.25f + 0.35f * vTone) * sinCycles(2.f * v.ph1[k]) * v.kPart
                                        + 0.2f * vTone * sinCycles(3.f * v.ph1[k]);
                                x *= kDrive;
                                s = 0.6f * softClip(x + 0.4f * x * x);
                            } else {
                                // TONEWHEEL: nine sines at the drawbars' pitches (phase kept over two cycles so the
                                // 16′ and 5⅓′ stay continuous), percussion on the 4′, a little overdrive
                                float x = 0.f;
                                for (int d = 0; d < 9; ++d) if (vreg[d] > 0.f && dt * kDrawbarRatio[d] < 0.45f) x += vreg[d] * sinCycles(v.ph2[k] * kDrawbarRatio[d]);
                                x = x * vregNorm + 0.5f * p[KeysDecay] * v.kPerc * sinCycles(2.f * v.ph2[k]);
                                s = 0.7f * softClip(x * kDrive);
                            }
                            v.ph1[k] += dt; if (v.ph1[k] >= 1.f) v.ph1[k] -= 1.f;
                            v.ph2[k] += dt; if (v.ph2[k] >= 2.f) v.ph2[k] -= 2.f;
                            l += s * uL[k]; r += s * uR[k];
                        }
                        // the hammer / key click: a few ms of noise on the attack
                        if (v.kClick > 0) { const float c = (kModel == 2 ? 0.12f : 0.06f) * v.velocity * nextRandom(); l += c; r += c; --v.kClick; }
                        const float ring = v.kRing;
                        v.kRing *= kRingK; v.kBell *= kBellK; v.kPart *= kPartK; v.kPerc *= kPercK;
                        // DC out (the pickup's even harmonics), then the ring-down and the tremolo / rotor
                        v.dcL += (l - v.dcL) * 0.0015f; v.dcR += (r - v.dcR) * 0.0015f;
                        l = (l - v.dcL) * ring * tremL; r = (r - v.dcR) * ring * tremR;
                    } else
                    if (fm) {
                        const float I = idx0 * v.menv.tick(dtSec) / kTwoPi;          // index in cycles
                        for (int k = 0; k < U; ++k) {
                            const float b = gB * sinCycles(v.ph3[k]);
                            const float a = gA * sinCycles(v.ph2[k] + fbAmt * v.fb[k] / kTwoPi + (algo == 0 ? I * 0.6f * b : 0.f));
                            v.fb[k] = 0.5f * (v.fb[k] + a);                            // averaged: tames the feedback
                            float s;
                            if (algo == 0) s = sinCycles(v.ph1[k] + I * a);
                            else if (algo == 1) s = sinCycles(v.ph1[k] + I * (a + 0.7f * b));
                            else s = 0.68f * sinCycles(v.ph1[k] + I * a) + 0.42f * gB * sinCycles(v.ph3[k] + 0.35f * I * a);
                            v.ph1[k] += dt1[k]; if (v.ph1[k] >= 1.f) v.ph1[k] -= 1.f;
                            v.ph2[k] += dtA[k]; if (v.ph2[k] >= 1.f) v.ph2[k] -= 1.f;
                            v.ph3[k] += dtB[k]; if (v.ph3[k] >= 1.f) v.ph3[k] -= 1.f;
                            l += s * uL[k]; r += s * uR[k];
                        }
                    } else
                    for (int k = 0; k < U; ++k) {
                        const float s = mixA * oscSample(v.ph1[k], dt1[k], vsh1) + mixB * oscSample(v.ph2[k], dt2[k], vsh2);
                        v.ph1[k] += dt1[k]; if (v.ph1[k] >= 1.f) v.ph1[k] -= 1.f;
                        v.ph2[k] += dt2[k]; if (v.ph2[k] >= 1.f) v.ph2[k] -= 1.f;
                        l += s * uL[k]; r += s * uR[k];
                    }
                    if (vox) {
                        float vl = 0.f, vr = 0.f;
                        for (int k = 0; k < U; ++k) {
                            float s = 0.f;
                            for (int w = 0; w < voiceosc::kVowels; ++w) {
                                if (vvoxW[w] > 0.f) s += vvoxW[w] * voiceosc::read(w, v.vph[w][k]);
                                voiceosc::advance(v.vph[w][k], voxInc[w][k]);
                            }
                            vl += s * uL[k]; vr += s * uR[k];
                        }
                        // above twice the sung pitch the loop's top end would fold back: a gentle one-pole tames it
                        if (voxBright < 1.f) { v.voxLpL += (vl - v.voxLpL) * voxBright; v.voxLpR += (vr - v.voxLpR) * voxBright; vl = v.voxLpL; vr = v.voxLpR; }
                        l = l * voxDry + vl * voxWet; r = r * voxDry + vr * voxWet;
                    }
                    if (subAmt > 0.f) {
                        float t2 = v.sub + 0.5f; if (t2 >= 1.f) t2 -= 1.f;
                        const float sq = (v.sub < 0.5f ? 1.f : -1.f) + polyBlep(v.sub, dtSub) - polyBlep(t2, dtSub);
                        l += 0.8f * subAmt * sq; r += 0.8f * subAmt * sq;
                    }
                    v.sub += dtSub; if (v.sub >= 1.f) v.sub -= 1.f;
                    if (noiseAmt > 0.f) { const float nz = noiseAmt * nextRandom(); l += nz; r += nz; }
                    v.fenv.tick(dtSec);
                    const float a = v.amp.tick(dtSec) * vgain;
                    const float tapPre = tapped ? 0.5f * (l + r) * a : 0.f;
                    if (stereo) {
                        l = v.filter.process(softClip(l * drive) * driveComp, fkind, v.filter2);
                        r = v.filterR.process(softClip(r * drive) * driveComp, fkind, v.filterR2);
                    } else {
                        l = r = v.filter.process(softClip(l * drive) * driveComp, fkind, v.filter2);
                    }
                    if (panned) { l *= panL; r *= panR; }
                    out[2 * (off + i)] += l * a;
                    out[2 * (off + i) + 1] += r * a;
                    if (tapped) mTap->write(off + i, tapPre, 0.5f * (l + r) * a, v.sub);
                    if (!v.active()) break;
                }
            }
        }
    }

public:

private:
    /** TONEWHEEL: the drawbars (0..1) at TONE [tone], morphing jazz → gospel → rock → full; returns their level match. */
    static float registration(float tone, float* reg) {
        const float x = tone * 3.f; const int a = std::min(2, (int)x); const float f = x - (float)a;
        float sum = 0.f;
        for (int d = 0; d < 9; ++d) { reg[d] = (kRegistrations[a][d] * (1.f - f) + kRegistrations[a + 1][d] * f) / 8.f; sum += reg[d]; }
        return 1.f / std::max(1.f, 0.55f * sum);
    }
    void trigger(Voice& v, int note, float vel, bool envelopes) {
        v.note = note; v.velocity = std::clamp(vel, 0.f, 1.f); v.stamp = ++mStamp;
        if (envelopes) {
            v.amp.gateOn(p[AmpA], p[AmpD], p[AmpS], mSr);
            v.fenv.gateOn(p[FEnvA], p[FEnvD], p[FEnvS], mSr);
            v.menv.gateOn(1.f, p[FmDecay], p[FmSustain], mSr);
            v.penv = 1.f; v.age = 0.f;
            v.kRing = 1.f; v.kBell = 1.f; v.kPart = 1.f; v.kPerc = 1.f; v.kClick = (int)(0.004f * mSr);
        }
        mLastNote = note;
    }

    // ---- mono: one voice, last-note priority, held-note stack so releasing returns to the previous key ----
    void monoOn(int note, float vel) {
        for (int i = 0; i < mHeldCount; ++i) if (mHeld[i] == note) { std::copy(mHeld + i + 1, mHeld + mHeldCount, mHeld + i); --mHeldCount; break; }
        if (mHeldCount == kHeld) { std::copy(mHeld + 1, mHeld + kHeld, mHeld); --mHeldCount; }
        mHeld[mHeldCount++] = note;
        Voice& v = voices[0];
        for (int i = 1; i < kVoices; ++i) if (voices[i].active()) { voices[i].amp.gateOff(5.f, mSr); voices[i].fenv.gateOff(5.f, mSr); voices[i].menv.gateOff(5.f, mSr); }
        const bool sounding = v.active() && v.amp.stage != Adsr::Release;
        const bool legato = sounding && p[GlideMs] > 0.f;
        if (!v.active()) { v.modFresh = true; v.resetOsc(mRng); v.seedDrift(mDriftRng); v.seedVox(mVoxRng); v.amp.level = 0.f; v.fenv.level = 0.f; v.pitch = (float)note; mLfoPhase = mLfo2Phase = 0.f; }
        else if (p[GlideMs] <= 0.f) v.pitch = (float)note;
        trigger(v, note, vel, !legato);
    }
    void monoOff(int note) {
        int i = 0;
        for (; i < mHeldCount; ++i) if (mHeld[i] == note) break;
        if (i == mHeldCount) return;
        std::copy(mHeld + i + 1, mHeld + mHeldCount, mHeld + i); --mHeldCount;
        Voice& v = voices[0];
        if (v.note != note) return;                       // a key that wasn't sounding
        if (mHeldCount > 0) {                             // fall back to the previous held key (legato, no retrigger)
            if (p[GlideMs] <= 0.f) v.pitch = (float)mHeld[mHeldCount - 1];
            trigger(v, mHeld[mHeldCount - 1], v.velocity, false);
        } else if (v.amp.stage != Adsr::Release) {
            v.amp.gateOff(p[AmpR], mSr); v.fenv.gateOff(p[FEnvR], mSr); v.menv.gateOff(p[AmpR], mSr);
        }
    }

    float advanceLfo(int len) { return mLfoValue = lfoStep(mLfoPhase, mShValue, mLfoCycle, len, p[LfoRateHz], p[LfoSync], (int)p[LfoShape], mRng); }
    float advanceLfo2(int len) { return mLfo2Value = lfoStep(mLfo2Phase, mSh2Value, mLfo2Cycle, len, p[Lfo2RateHz], p[Lfo2Sync], (int)p[Lfo2Shape], mLfo2Rng); }
    /** One LFO, [len] samples on: free (Hz), or synced (its cycle in beats: at the tempo, and on the grid while the song plays). */
    float lfoStep(float& phase, float& sh, int64_t& cycle, int len, float hz, float sync, int shape, uint32_t& rng) {
        const int div = std::clamp((int)std::lround(sync), 0, kSyncDivs);
        if (div > 0 && mClockOn) {
            const double pos = (mBeat + mBeatInc * len) / kSyncBeats[div - 1], whole = std::floor(pos);
            phase = std::min((float)(pos - whole), 0.99999994f);
            if ((int64_t)whole != cycle) { cycle = (int64_t)whole; sh = random(rng); }
        } else {
            phase += div > 0 ? (float)(mBeatInc * len) / kSyncBeats[div - 1] : hz * (float)len / mSr;
            if (phase >= 1.f) { phase -= std::floor(phase); sh = random(rng); }
        }
        const float t = phase;
        switch (shape) {
            case 0:  return fastSin(kTwoPi * t - kPi) * -1.f;
            case 1:  return 1.f - 4.f * std::fabs(t - 0.5f);
            case 2:  return 2.f * t - 1.f;
            case 3:  return t < 0.5f ? 1.f : -1.f;
            default: return sh;
        }
    }
    static float random(uint32_t& x) {   // xorshift32 → [-1, 1]
        x ^= x << 13; x ^= x >> 17; x ^= x << 5;
        return (float)(x & 0xFFFFFF) / 8388607.5f - 1.f;
    }
    float nextRandom() { return random(mRng); }
    void updateTelemetry() {
        const Voice* newest = nullptr;
        int count = 0;
        tel.notes[0] = tel.notes[1] = 0;
        for (auto& v : voices) {
            if (!v.active()) continue;
            ++count;
            tel.notes[v.note >> 6] |= (1ull << (v.note & 63));
            if (!newest || v.stamp > newest->stamp) newest = &v;
        }
        tel.lfoValue = mLfoValue * p[LfoDepth];
        tel.lfoPhase = mLfoPhase;
        tel.lfo2Value = mLfo2Value * p[Lfo2Depth];
        tel.lfo2Phase = mLfo2Phase;
        tel.activeVoices = (float)count;
        if (newest) {
            tel.ampLevel = newest->amp.level; tel.ampStage = (float)newest->amp.stage; tel.ampStageTime = newest->amp.stageTime;
            tel.fenvLevel = newest->fenv.level; tel.fenvStage = (float)newest->fenv.stage; tel.fenvStageTime = newest->fenv.stageTime;
            tel.cutoffHz = newest->lastCutoff; tel.newestNote = (float)newest->note;
            std::copy(newest->mod, newest->mod + kModDests, tel.mod);
        } else {
            tel.ampLevel = tel.fenvLevel = 0.f; tel.ampStage = tel.fenvStage = 0.f;
            tel.cutoffHz = p[CutoffHz]; tel.newestNote = -1.f;
            std::fill(tel.mod, tel.mod + kModDests, 0.f); tel.mod[DstLevel] = 1.f;
        }
    }

    std::array<float, kParamCount> p{};
    std::array<float, kParamCount> base{};   // the patch as set by the UI; p = base + any active locks
    std::bitset<kParamCount> mLocked;
    std::array<Voice, kVoices> voices{};
    Telemetry tel;
    float mSr = 48000.f;
    float mBend = 0.f, mBendTarget = 0.f;   // pitch bend, semitones
    float mKeysPh = 0.f;                    // KEYS: the tremolo / rotor, shared by every note
    float mWowPh = 0.f, mFlutPh = 0.f;      // TAPE: the shared wow and flutter
    uint32_t mDriftRng = 0x2545F491u;       // TAPE: seeds each voice's own drift
    float mLfoPhase = 0.f, mLfoValue = 0.f, mShValue = 0.f;
    float mLfo2Phase = 0.f, mLfo2Value = 0.f, mSh2Value = 0.f;
    int64_t mLfoCycle = 0, mLfo2Cycle = 0;  // synced and playing: which cycle of the song (a new one draws a new S&H value)
    uint32_t mLfo2Rng = 0x1B873593u;        // LFO 2's own S&H, so LFO 1's sequence (and every older patch) never moves
    double mBeat = 0.0, mBeatInc = 0.0;     // the song's clock (setClock)
    bool mClockOn = false;
    float mWheel = 0.f;                     // the mod wheel, smoothed
    uint32_t mRng = 0x9E3779B9u;
    uint32_t mVoxRng = 0x68E31DA4u;         // VOX: seeds each voice's singers
    uint64_t mStamp = 0;
    int mLastNote = -1;
    static constexpr int kHeld = 16;
    int mHeld[kHeld] = {};
    int mHeldCount = 0;
};

} // namespace synth
