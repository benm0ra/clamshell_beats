// SPDX-License-Identifier: GPL-3.0-or-later
// MOTION: LFO 2, tempo-synced LFOs and the mod matrix. Every destination does what it says at the depth it says,
// everything stays finite at the extremes, nothing allocates, and with the matrix idle every factory sound is
// bit-for-bit what it was. Needs factory_presets.inc (run-host-tests.sh generates it).
#include "Synth.h"
#include "factory_presets.inc"
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <new>
#include <random>
#include <vector>
using namespace synth;
static long gAllocs = 0;
void* operator new(std::size_t n) { ++gAllocs; if (void* p = std::malloc(n ? n : 1)) return p; std::abort(); }
void* operator new[](std::size_t n) { ++gAllocs; if (void* p = std::malloc(n ? n : 1)) return p; std::abort(); }
void operator delete(void* p) noexcept { std::free(p); }
void operator delete[](void* p) noexcept { std::free(p); }
void operator delete(void* p, std::size_t) noexcept { std::free(p); }
void operator delete[](void* p, std::size_t) noexcept { std::free(p); }
static int fails = 0;
#define CHECK(c, ...) do { bool ok_ = (c); char b_[200]; std::snprintf(b_, 200, __VA_ARGS__); \
    std::printf("%-84s %s\n", b_, ok_ ? "PASS" : "FAIL"); if (!ok_) ++fails; } while (0)
constexpr int SR = 48000;

/** A plain held tone: open filter, no built-in LFO, full sustain. */
static Synth tone(float shape = 0.f) {
    Synth s; s.setSampleRate(SR);
    s.setParam(Osc1Shape, shape); s.setParam(OscMix, 0); s.setParam(CutoffHz, 20000); s.setParam(Resonance, 0); s.setParam(FilterEnvAmt, 0);
    s.setParam(KeyTrack, 0); s.setParam(LfoDepth, 0); s.setParam(AmpA, 1); s.setParam(AmpS, 1);
    return s;
}
static void route(Synth& s, int slot, int src, int dst, float amt) {
    s.setParam(Mod1Src + 3 * slot, (float)src); s.setParam(Mod1Dst + 3 * slot, (float)dst); s.setParam(Mod1Amt + 3 * slot, amt);
}
static std::vector<float> run(Synth& s, int frames, int block = 192) {
    std::vector<float> out((size_t)frames * 2, 0.f);
    for (int off = 0; off < frames; off += block) s.render(out.data() + 2 * off, nullptr, std::min(block, frames - off));
    return out;
}
static double rmsCh(const std::vector<float>& x, int ch, size_t from = 0, size_t to = SIZE_MAX) {
    double e = 0; size_t n = 0; to = std::min(to, x.size() / 2);
    for (size_t i = from; i < to; ++i, ++n) e += x[2 * i + ch] * x[2 * i + ch];
    return std::sqrt(e / (double)std::max<size_t>(1, n));
}
/** Frequency of the left channel over [from, to), from its zero crossings (interpolated). */
static double hz(const std::vector<float>& x, size_t from, size_t to) {
    double first = -1, last = -1; int n = 0;
    for (size_t i = from + 1; i < to; ++i) if (x[2 * (i - 1)] < 0 && x[2 * i] >= 0) {
        const double at = (double)i - x[2 * i] / (x[2 * i] - x[2 * (i - 1)]);
        if (first < 0) first = at; else ++n;
        last = at;
    }
    return n > 0 ? n * SR / (last - first) : 0;
}
static bool finite(const std::vector<float>& x) { for (float v : x) if (!std::isfinite(v)) return false; return true; }
/** A little performance: notes, releases, locks, at odd block sizes. */
static std::vector<float> perform(Synth& s, int seed) {
    std::mt19937 r((unsigned)seed); std::vector<float> o(2 * SR, 0.f); bool on[128] = {};
    for (int pos = 0; pos < SR;) {
        const int n = std::min<int>(1 + (int)(r() % 700), SR - pos); s.render(o.data() + 2 * pos, nullptr, n); pos += n;
        const int w = (int)(r() % 10), note = 36 + (int)(r() % 36);
        if (w < 5) { s.noteOn(note, 0.2f + (float)(r() % 80) / 100.f); on[note] = true; }
        else if (w < 8) { for (int k = 0; k < 128; ++k) if (on[k] && r() % 2) { s.noteOff(k); on[k] = false; } }
        else if (w == 8) s.lockParam(CutoffHz, 200.f + (float)(r() % 5000)); else s.unlockAll();
    }
    return o;
}

int main() {
    {   // the matrix idle (sources and destinations chosen, no depth; LFO 2 spinning; the wheel up; a clock running) is not there at all
        int diff = 0;
        for (int i = 0; i < kFactoryCount; ++i) {
            Synth a, b; a.setSampleRate(SR); b.setSampleRate(SR);
            for (int k = 0; k < kParamCount; ++k) { a.setParam(k, kFactory[i].p[k]); b.setParam(k, kFactory[i].p[k]); }
            if (kFactory[i].p[Mod1Amt] != 0.f) continue;       // a sound made with the matrix
            b.setParam(Lfo2RateHz, 11.f); b.setParam(Lfo2Shape, 4); b.setParam(Lfo2Sync, 6); b.setParam(ModWheel, 1); b.setClock(3.0, 1.0 / 24000, true);
            if (kFactory[i].p[LfoSync] != 0.f) a.setClock(3.0, 1.0 / 24000, true);
            for (int k = 0; k < kModSlots; ++k) route(b, k, 1 + k, k + 1, 0.f);
            const auto x = perform(a, i), y = perform(b, i);
            if (std::memcmp(x.data(), y.data(), x.size() * sizeof(float))) { ++diff; std::printf("  %s changed\n", kFactory[i].name); }
        }
        CHECK(diff == 0, "an idle matrix leaves all %d factory sounds bit-identical (%d differ)", kFactoryCount, diff);
    }
    {   // PITCH: velocity at full depth is an octave up; a tenth is a tenth squared
        for (float d : {1.f, 0.5f, -1.f}) {
            Synth s = tone(); route(s, 0, SrcVelocity, DstPitch, d); s.noteOn(57, 1.f);
            const double f = hz(run(s, SR / 2), SR / 8, SR / 2), want = 220.0 * std::exp2(d * std::fabs(d));
            CHECK(std::fabs(1200 * std::log2(f / want)) < 6, "VEL -> PITCH at %+.1f: %.1f Hz (want %.1f)", d, f, want);
        }
        Synth s = tone(); route(s, 0, SrcVelocity, DstPitch, 1.f); s.noteOn(57, 0.5f);
        const double f = hz(run(s, SR / 2), SR / 8, SR / 2);
        CHECK(std::fabs(1200 * std::log2(f / (220.0 * std::exp2(0.5)))) < 6, "VEL -> PITCH follows how hard you play (%.1f Hz at half)", f);
    }
    {   // CUTOFF: the wheel opens the filter by five octaves at full
        Synth s = tone(0.666f); s.setParam(CutoffHz, 200); route(s, 0, SrcWheel, DstCutoff, 1.f); s.noteOn(48, 1.f);
        run(s, SR / 4); const float shut = s.telemetry().cutoffHz;
        s.setParam(ModWheel, 1.f); run(s, SR / 4); const float open = s.telemetry().cutoffHz;
        CHECK(std::fabs(shut - 200) < 1 && std::fabs(open - 6400) < 30, "WHEEL -> CUTOFF: %.0f Hz down, %.0f Hz up", shut, open);
        CHECK(std::fabs(s.telemetry().mod[DstCutoff] - 5.f) < 0.02f, "... and the telemetry says so (%.2f octaves)", s.telemetry().mod[DstCutoff]);
    }
    {   // SHAPE: each engine's own tone control, from the filter envelope
        struct E { const char* name; float engine, model; } es[] = {{"ANALOG", 0, 0}, {"FM", 1, 0}, {"TINE", 2, 0}, {"REED", 2, 1}, {"TONEWHEEL", 2, 2}};
        for (auto& e : es) {
            auto bright = [&](float amt) {
                Synth s = tone(); s.setParam(Engine, e.engine); s.setParam(KeysModel, e.model); s.setParam(KeysTone, 0); s.setParam(FmIndex, 0.05f); s.setParam(FmSustain, 1);
                s.setParam(FEnvS, 1); s.setParam(FEnvA, 1); route(s, 0, SrcFilterEnv, DstShape, amt); s.noteOn(57, 1.f);
                auto o = run(s, SR / 4); double d = 0, m = 0;
                for (size_t i = 1000; i + 1 < o.size() / 2; ++i) { const double x = o[2 * i + 2] - o[2 * i]; d += x * x; m += o[2 * i] * o[2 * i]; }
                return std::sqrt(d / m);
            };
            const double dull = bright(0.f), lit = bright(1.f);
            CHECK(lit > dull * 1.15, "F.ENV -> SHAPE on %s: brighter (%.4f -> %.4f)", e.name, dull, lit);
        }
    }
    {   // VOWEL: moves the mouth (and nothing at all with the voice off)
        auto sing = [&](float amt, float vox) { Synth s = tone(); s.setParam(VoxLevel, vox); s.setParam(VoxVowel, 0); route(s, 0, SrcVelocity, DstVowel, amt); s.noteOn(57, 1.f); return run(s, SR / 4); };
        Synth ah = tone(); ah.setParam(VoxLevel, 1); ah.setParam(VoxVowel, 1); ah.noteOn(57, 1.f); const auto want = run(ah, SR / 4);
        const auto got = sing(0.5f, 1.f), ooh = sing(0.f, 1.f);
        double d1 = 0, d0 = 0; for (size_t i = 0; i < want.size(); ++i) { d1 += std::fabs(want[i] - got[i]); d0 += std::fabs(want[i] - ooh[i]); }
        CHECK(d1 < d0 * 1e-3, "VEL -> VOWEL 0.5 from OOH sings AH exactly (diff %.4f vs %.1f)", d1, d0);
        CHECK(sing(1.f, 0.f) == sing(0.f, 0.f), "VOWEL does nothing with VOX off");
    }
    {   // PAN: hard right, equal power, and back in the middle at no depth
        Synth s = tone(); route(s, 0, SrcVelocity, DstPan, 1.f); s.noteOn(57, 1.f); const auto o = run(s, SR / 4);
        Synth c = tone(); c.noteOn(57, 1.f); const auto m = run(c, SR / 4);
        const double l = rmsCh(o, 0), r = rmsCh(o, 1), mid = rmsCh(m, 0);
        CHECK(l < 1e-3 * r && std::fabs(r / mid - std::sqrt(2.0)) < 0.02, "VEL -> PAN 1: hard right (L %.5f R %.4f, centre %.4f)", l, r, mid);
        Synth n = tone(); route(n, 0, SrcVelocity, DstPan, -0.5f); n.noteOn(57, 1.f); const auto q = run(n, SR / 4);
        CHECK(rmsCh(q, 0) > rmsCh(q, 1) * 1.5, "VEL -> PAN -0.5 leans left");
    }
    {   // LEVEL: only ever turns down; a soft note is quieter by the depth
        auto lev = [&](float amt, float vel) { Synth s = tone(); route(s, 0, SrcVelocity, DstLevel, amt); s.noteOn(57, vel); return rmsCh(run(s, SR / 4), 0, SR / 8); };
        CHECK(std::fabs(lev(1.f, 1.f) / lev(0.f, 1.f) - 1) < 1e-3, "VEL -> LEVEL 1 at full velocity: untouched");
        CHECK(std::fabs(lev(1.f, 0.5f) / lev(0.f, 0.5f) - 0.5) < 0.01, "... at half velocity: half again as quiet (%.3f)", lev(1.f, 0.5f) / lev(0.f, 0.5f));
        CHECK(std::fabs(lev(-1.f, 0.5f) / lev(0.f, 0.5f) - 0.5) < 0.01, "VEL -> LEVEL -1: harder is quieter");
        Synth t = tone(); route(t, 0, SrcLfo2, DstLevel, 1.f); t.setParam(Lfo2RateHz, 4.f); t.noteOn(81, 1.f); const auto o = run(t, SR);
        double lo = 9, hi = 0; for (int w = 0; w < 400; ++w) { const double x = rmsCh(o, 0, 4800 + (size_t)w * 100, 4900 + (size_t)w * 100); lo = std::min(lo, x); hi = std::max(hi, x); }
        Synth plain = tone(); plain.noteOn(81, 1.f); const double full = rmsCh(run(plain, SR / 2), 0, SR / 4);
        CHECK(lo < 0.05 * full && hi < 1.05 * full && hi > 0.95 * full, "LFO 2 -> LEVEL 1: tremolo down to nothing, never louder (%.3f..%.3f of %.3f)", lo, hi, full);
        Synth z = tone(); route(z, 0, SrcLfo2, DstLevel, 1.f); z.setParam(Lfo2Depth, 0.f); z.noteOn(81, 1.f);
        CHECK(std::fabs(rmsCh(run(z, SR / 2), 0, SR / 4) / full - 1) < 1e-3, "LFO 2 DEPTH 0: its tremolo is gone, at full level");
    }
    {   // LFO 2: its rate, its depth, its own S&H, and FADE (late vibrato)
        auto wander = [&](float depth, float fade, size_t from) {
            Synth s = tone(); route(s, 0, SrcLfo2, DstPitch, 0.5f); s.setParam(Lfo2RateHz, 5.f); s.setParam(Lfo2Depth, depth); s.setParam(Lfo2FadeMs, fade);
            s.noteOn(69, 1.f); const auto o = run(s, 2 * SR); double lo = 1e9, hi = 0;
            for (size_t w = from; w + 1200 < from + SR / 4; w += 600) { const double f = hz(o, w, w + 1200); lo = std::min(lo, f); hi = std::max(hi, f); }
            return 1200 * std::log2(hi / lo);
        };
        const double full = wander(1, 0, SR / 4), half = wander(0.5f, 0, SR / 4), none = wander(0, 0, SR / 4), early = wander(1, 1500, SR / 50), late = wander(1, 1500, SR * 7 / 4 - 1300);
        CHECK(full > 480 && full < 640, "LFO 2 -> PITCH 0.5: +-3 semitones (%.0f ct wide)", full);
        CHECK(std::fabs(half / full - 0.5) < 0.1 && none < 2, "LFO 2 DEPTH scales it (%.0f ct at half, %.1f at none)", half, none);
        CHECK(early < 0.35 * full && late > 0.9 * full, "LFO 2 FADE: hardly there at first (%.0f ct), all of it later (%.0f ct)", early, late);
    }
    {   // SYNC: 1/4 at 120 BPM is 2 Hz with the transport stopped, and sits on the song's grid while it plays
        auto cycles = [&](int div, bool playing, double startBeat) {
            Synth s = tone(); s.setParam(Lfo2Sync, (float)div); s.setParam(Lfo2Shape, 2); route(s, 0, SrcLfo2, DstCutoff, 0.1f); s.noteOn(57, 1.f);
            const double inc = 120.0 / 60 / SR; int wraps = 0; float last = 0; std::vector<float> b(2 * 480);
            for (int k = 0; k < 400; ++k) { s.setClock(startBeat + k * 480 * inc, inc, playing); std::fill(b.begin(), b.end(), 0.f); s.render(b.data(), nullptr, 480);
                const float ph = s.telemetry().lfo2Phase; wraps += ph < last ? 1 : 0; last = ph; }
            return wraps;       // over 4 s
        };
        CHECK(cycles(6, false, 0) >= 7 && cycles(6, false, 0) <= 8, "1/4 at 120 BPM, stopped: 2 Hz (%d in 4 s)", cycles(6, false, 0));
        CHECK(cycles(9, true, 0) >= 15 && cycles(9, true, 0) <= 16, "1/8 at 120 BPM, playing: 4 Hz (%d in 4 s)", cycles(9, true, 0));
        bool onGrid = true; std::vector<float> b(2 * 480);
        for (int div = 1; div <= kSyncDivs; ++div) {
            Synth s = tone(); s.setParam(LfoSync, (float)div); s.setParam(Lfo2Sync, (float)div); const double inc = 1.0 / 24000;
            for (int k = 0; k < 137; ++k) {
                if (k % 11 == 0) s.noteOn(50 + k % 7, 1.f);               // notes never knock a synced LFO off the grid
                s.setClock(7.3 + k * 480 * inc, inc, true); s.render(b.data(), nullptr, 480);
                const double pos = (7.3 + (k + 1) * 480 * inc) / kSyncBeats[div - 1], want = pos - std::floor(pos);
                for (float got : {s.telemetry().lfoPhase, s.telemetry().lfo2Phase}) { const double d = std::fabs(got - want); if (std::min(d, 1 - d) > 1e-3) onGrid = false; }
            }
        }
        CHECK(onGrid, "every division stays on the song's grid while it plays, whatever the notes do");
        Synth s = tone(); s.setParam(LfoSync, 6); s.setClock(-3.0, 1.0 / 24000, true); s.noteOn(57, 1); run(s, 4800);
        CHECK(s.telemetry().lfoPhase >= 0 && s.telemetry().lfoPhase < 1, "a negative beat (a scene about to start) keeps the phase in range");
    }
    {   // p-locks reach the new params (ids past 64) and let go of them
        Synth s = tone(0.666f); s.setParam(CutoffHz, 200); route(s, 3, SrcVelocity, DstCutoff, 0.f); s.noteOn(48, 1.f);
        s.lockParam(Mod4Amt, 1.f); run(s, 4800); const float on = s.telemetry().cutoffHz;
        s.unlockAll(); run(s, 4800); const float off = s.telemetry().cutoffHz;
        CHECK(on > 6000 && std::fabs(off - 200) < 1, "a step can lock a matrix depth (%.0f Hz, then %.0f)", on, off);
    }
    {   // the extremes: every source into every destination, every engine, 16 notes, all at once; no allocation
        std::vector<float> out(2 * 192 * 60, 0.f); float pk = 0; bool ok = true; long allocs = 0;
        for (int eng = 0; eng < 3; ++eng) for (int src = 1; src < kModSources; ++src) for (int dst = 0; dst < kModDests; ++dst) for (float amt : {-1.f, 1.f}) {
            Synth s = tone(0.666f); s.setParam(Engine, (float)eng); s.setParam(KeysModel, (float)(dst % 3)); s.setParam(VoxLevel, 0.5f); s.setParam(Resonance, 1);
            s.setParam(Unison, 4); s.setParam(Spread, 1); s.setParam(ModWheel, 1); s.setParam(Lfo2RateHz, 20); s.setParam(Lfo2Shape, 3); s.setParam(LfoRateHz, 20); s.setParam(LfoShape, 4);
            s.setParam(LfoDepth, 1); s.setParam(LfoTarget, (float)(dst % 4)); s.setParam(PitchEnvAmt, 48);
            for (int k = 0; k < kModSlots; ++k) route(s, k, src, dst, amt);       // four slots piled on one destination
            std::fill(out.begin(), out.end(), 0.f);
            const long before = gAllocs;
            for (int k = 0; k < 16; ++k) s.noteOn(k * 8, 1.f);
            for (int b = 0; b < 60; ++b) { s.setClock(b, 0.001, b % 2); s.render(out.data() + 2 * 192 * b, nullptr, 192); }
            allocs += gAllocs - before;
            ok = ok && finite(out); for (float x : out) pk = std::max(pk, std::fabs(x));
        }
        CHECK(ok && pk < 12.f && allocs == 0, "all sources x all destinations at both extremes: finite, peak %.2f, %ld allocs", pk, allocs);
    }
    return fails != 0;
}
