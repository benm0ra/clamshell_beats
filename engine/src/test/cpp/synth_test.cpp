// SPDX-License-Identifier: GPL-3.0-or-later
// Desktop test for the synth DSP.  g++ -std=c++20 -O2 -I../../main/cpp synth_test.cpp -o st && ./st
#include "Synth.h"
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <new>
#include <vector>
using namespace synth;
// Counts heap allocations, so a test can prove the render path never allocates.
static long gAllocs = 0;
void* operator new(std::size_t n) { ++gAllocs; if (void* p = std::malloc(n ? n : 1)) return p; std::abort(); }
void* operator new[](std::size_t n) { ++gAllocs; if (void* p = std::malloc(n ? n : 1)) return p; std::abort(); }
void operator delete(void* p) noexcept { std::free(p); }
void operator delete[](void* p) noexcept { std::free(p); }
void operator delete(void* p, std::size_t) noexcept { std::free(p); }
void operator delete[](void* p, std::size_t) noexcept { std::free(p); }
static int fails = 0;
#define CHECK(c, ...) do { bool ok_ = (c); char b_[160]; std::snprintf(b_, 160, __VA_ARGS__); \
    std::printf("%-60s %s\n", b_, ok_ ? "PASS" : "FAIL"); if (!ok_) ++fails; } while (0)
constexpr int SR = 48000;

static std::vector<float> run(Synth& s, int frames, std::vector<float>* mono = nullptr) {
    std::vector<float> out(frames * 2, 0.f), m(frames, 0.f);
    for (int off = 0; off < frames; off += 192) {
        int n = std::min(192, frames - off);
        s.render(out.data() + 2 * off, m.data() + off, n);
    }
    if (mono) *mono = m;
    return out;
}
static double rms(const std::vector<float>& x, size_t a = 0) { double s = 0; for (size_t i = a; i < x.size(); ++i) s += x[i] * x[i]; return std::sqrt(s / (x.size() - a)); }
// High-frequency content: RMS of the first difference (≈ a +6 dB/oct tilt).
static double hfRms(const std::vector<float>& x, size_t a) { double s = 0; for (size_t i = a + 2; i < x.size(); i += 2) { double d = x[i] - x[i - 2]; s += d * d; } return std::sqrt(s / ((x.size() - a) / 2)); }
static bool allFinite(const std::vector<float>& x) { for (float v : x) if (!std::isfinite(v)) return false; return true; }
static double zcFreq(const std::vector<float>& m, size_t a) { int z = 0; for (size_t i = a + 1; i < m.size(); ++i) if (m[i - 1] < 0 && m[i] >= 0) ++z; return z / ((m.size() - a) / (double)SR); }

static Synth openSaw() {
    Synth s; s.setSampleRate(SR);
    s.setParam(Osc1Shape, 0.666f); s.setParam(OscMix, 0.f); s.setParam(CutoffHz, 20000); s.setParam(FilterEnvAmt, 0);
    s.setParam(KeyTrack, 0); s.setParam(LfoDepth, 0); s.setParam(AmpA, 1); s.setParam(AmpS, 1);
    return s;
}

int main() {
    { Synth s = openSaw(); s.setParam(Chorus, 1.f); s.noteOn(60, 1.f); run(s, 4800);
        s.killAll();
        CHECK(rms(run(s, 512)) == 0, "all sound off clears the chorus delay"); }
    { Synth s = openSaw(); s.setParam(AmpR, 10.f);
        s.noteOn(60, 1.f); s.noteOn(64, 1.f); run(s, 4800);
        s.setParam(Mono, 1.f); s.noteOff(60); s.noteOff(64); run(s, SR);
        CHECK(!s.anyActive(), "poly to mono releases held chord"); }
    { Synth s = openSaw(); s.setParam(AmpR, 10.f);
        s.setParam(Mono, 1.f); s.noteOn(60, 1.f); run(s, 4800);
        s.setParam(Mono, 0.f); s.noteOff(60); run(s, SR);
        s.setParam(Mono, 1.f); s.noteOn(67, 1.f); run(s, 4800); s.noteOff(67); run(s, SR);
        CHECK(!s.anyActive(), "returning to mono cannot resurrect a released key"); }
    { Synth s = openSaw(); s.noteOn(60, 1.f); run(s, SR);
        s.lockParam(AmpS, 0.2f); run(s, SR);
        s.setParam(AmpS, 0.8f); s.unlockAll(); run(s, SR);
        CHECK(std::fabs(s.telemetry().ampLevel - 0.8f) < 0.01f, "unlock restores edited sustain on held note"); }
    { Synth s = openSaw(); s.noteOn(69, 1.f); std::vector<float> m; auto o = run(s, SR, &m);
      double f = zcFreq(m, SR / 10);
      CHECK(std::fabs(f - 440.0) < 4.0, "A4 saw pitch: %.1f Hz", f);
      CHECK(allFinite(o) && rms(o) > 0.05, "output finite and audible (rms %.3f)", rms(o)); }

    for (float sh : {0.f, 0.333f, 0.666f, 1.f}) {
        Synth s = openSaw(); s.setParam(Osc1Shape, sh); s.noteOn(57, 1.f); std::vector<float> m; run(s, SR / 2, &m);
        double f = zcFreq(m, SR / 20);
        CHECK(std::fabs(f - 220.0) < 4.0, "shape %.2f keeps pitch (%.1f Hz)", sh, f);
    }

    { Synth a = openSaw(), b = openSaw(); b.setParam(CutoffHz, 300); a.noteOn(48, 1); b.noteOn(48, 1);
      double ra = hfRms(run(a, SR / 2), SR / 4), rb = hfRms(run(b, SR / 2), SR / 4);
      CHECK(rb < ra * 0.25, "LPF at 300 Hz removes a C3 saw's upper harmonics (%.4f → %.4f)", ra, rb); }

    { Synth s = openSaw(); s.setParam(Resonance, 1.f); s.setParam(CutoffHz, 20); s.noteOn(36, 1);
      auto o = run(s, SR);
      s.setParam(CutoffHz, 20000); auto o2 = run(s, SR);
      CHECK(allFinite(o) && allFinite(o2), "max resonance + extreme cutoff sweep stays finite"); }

    { Synth s = openSaw(); s.setParam(AmpR, 50); s.noteOn(60, 1); run(s, SR / 4); s.noteOff(60);
      run(s, SR / 2);
      CHECK(!s.anyActive(), "voice frees itself after a 50 ms release"); }

    { Synth s = openSaw(); s.setParam(AmpA, 200); s.noteOn(60, 1);
      run(s, SR * 150 / 1000);
      float l150 = s.telemetry().ampLevel; int st150 = (int)s.telemetry().ampStage;
      run(s, SR * 100 / 1000);
      CHECK(l150 > 0.5f && l150 < 1.f && st150 == Adsr::Attack, "200 ms attack still rising at 150 ms (%.2f)", l150);
      CHECK((int)s.telemetry().ampStage != Adsr::Attack, "…and finished by 250 ms (stage %d)", (int)s.telemetry().ampStage); }

    { Synth s = openSaw(); for (int n = 40; n < 40 + kVoices + 4; ++n) s.noteOn(n, 0.8f); run(s, SR / 10);
      CHECK((int)s.telemetry().activeVoices == kVoices, "more notes than voices → all voices busy (stealing)");
      auto o = run(s, SR / 10); CHECK(allFinite(o), "steal is finite"); }

    { Synth s = openSaw(); s.noteOn(64, 1); run(s, 512);
      const auto& t = s.telemetry();
      CHECK((t.notes[1] >> 0 & 1ull) == 1 && t.newestNote == 64, "telemetry note mask has E4 (64)"); }

    { // LFO: tremolo modulates amplitude
      Synth s = openSaw(); s.setParam(LfoTarget, 2); s.setParam(LfoDepth, 1); s.setParam(LfoRateHz, 4); s.noteOn(60, 1);
      std::vector<float> m; run(s, SR, &m);
      double lo = 1e9, hi = 0; for (int w = 0; w < 16; ++w) { double r = 0; for (int i = w * 1500; i < w * 1500 + 600; ++i) r += m[i] * m[i]; lo = std::min(lo, r); hi = std::max(hi, r); }
      CHECK(hi > lo * 4, "LFO→AMP produces tremolo (energy ratio %.1f)", hi / std::max(lo, 1e-12)); }

    { Synth s; s.setParam(-1, 1); s.setParam(kParamCount, 1); s.setParam(CutoffHz, 1e9f);
      CHECK(s.param(CutoffHz) == 20000.f, "out-of-range params are clamped / ignored"); }

    { Synth s; s.setParam(CutoffHz, 2000); s.lockParam(CutoffHz, 300);
      bool locked = s.param(CutoffHz) == 300.f;
      s.setParam(CutoffHz, 5000);                       // UI moves the knob during a locked step
      bool held = s.param(CutoffHz) == 300.f;
      s.unlockAll();
      CHECK(locked && held && s.param(CutoffHz) == 5000.f, "p-lock overrides, holds through knob moves, unlock restores the newest base"); }

    { // CPU: 8 voices, worst-case settings, 10 s of audio
      Synth s = openSaw(); s.setParam(Osc2Shape, 1.f); s.setParam(OscMix, 0.5f); s.setParam(LfoDepth, 1); s.setParam(LfoTarget, 1);
      for (int n = 48; n < 56; ++n) s.noteOn(n, 1);
      auto t0 = std::chrono::steady_clock::now(); run(s, SR * 10);
      double ms = std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t0).count();
      CHECK(ms < 1000.0, "8 voices × 10 s rendered in %.0f ms (%.1f%% of real time, desktop)", ms, ms / 100.0); }

    // ---- 0.7 additions: pitch envelope, glide, mono legato, drive, noise ----
    {   Synth s = openSaw(); s.setParam(Osc1Shape, 0.f); s.setParam(PitchEnvAmt, 24.f); s.setParam(PitchEnvDecay, 60.f);
        s.noteOn(45, 1.f); std::vector<float> m; run(s, SR / 2, &m);
        std::vector<float> a(m.begin(), m.begin() + 1200), b(m.begin() + 12000, m.begin() + 24000);
        double f0 = zcFreq(a, 0), f1 = zcFreq(b, 0);
        CHECK(f0 > 1.6 * f1 && std::fabs(f1 - 110.0) < 4.0, "pitch env: starts high, settles on A2 (%.0f → %.1f Hz)", f0, f1); }
    {   Synth s = openSaw(); s.setParam(Mono, 1.f); s.setParam(GlideMs, 200.f);
        s.noteOn(57, 1.f); run(s, SR / 4); s.noteOn(69, 1.f);
        std::vector<float> m; run(s, SR / 2, &m);
        std::vector<float> early(m.begin(), m.begin() + 1440), late(m.begin() + 14400, m.end());
        double fe = zcFreq(early, 0), fl = zcFreq(late, 0);
        CHECK(fe < 330.0 && std::fabs(fl - 440.0) < 5.0, "glide: slides from A3 up to A4 (%.0f → %.1f Hz)", fe, fl);
        CHECK(s.telemetry().activeVoices == 1, "mono: one voice for two held notes");
        s.noteOff(69); std::vector<float> m2; run(s, SR / 2, &m2);
        std::vector<float> back(m2.begin() + 14400, m2.end());
        CHECK(std::fabs(zcFreq(back, 0) - 220.0) < 4.0, "mono: releasing the top key returns to the held one (%.1f Hz)", zcFreq(back, 0));
        s.noteOff(57); run(s, SR);
        CHECK(!s.anyActive(), "mono: all keys up → silent"); }
    {   Synth a = openSaw(), b = openSaw(); a.setParam(Osc1Shape, 0.f); b.setParam(Osc1Shape, 0.f); b.setParam(Drive, 1.f);
        a.noteOn(57, 1.f); b.noteOn(57, 1.f);
        auto oa = run(a, SR / 2), ob = run(b, SR / 2);
        CHECK(hfRms(ob, SR / 4) > 1.5 * hfRms(oa, SR / 4) && allFinite(ob), "drive adds harmonics to a sine (%.3f vs %.3f)", hfRms(ob, SR / 4), hfRms(oa, SR / 4)); }
    {   Synth s = openSaw(); s.setParam(OscMix, 0.f); s.setParam(Osc1Shape, 0.f); s.setParam(Noise, 1.f);
        s.noteOn(30, 1.f); auto o = run(s, SR / 2);
        Synth q = openSaw(); q.setParam(Osc1Shape, 0.f); q.noteOn(30, 1.f); auto oq = run(q, SR / 2);
        CHECK(hfRms(o, SR / 4) > 5.0 * hfRms(oq, SR / 4), "noise knob adds broadband noise"); }

    // ---- the big-sound pass ----
    auto lrDiff = [](const std::vector<float>& o, size_t a) { double d = 0; for (size_t i = a; i + 1 < o.size(); i += 2) d += std::fabs(o[i] - o[i + 1]); return d / ((o.size() - a) / 2); };
    auto chRms = [](const std::vector<float>& o, int ch, size_t a) { double s = 0; size_t n = 0; for (size_t i = a + ch; i < o.size(); i += 2) { s += o[i] * o[i]; ++n; } return std::sqrt(s / n); };
    {   // defaults: mono, L == R, exactly as before the pass
        Synth s = openSaw(); s.noteOn(48, 1); auto o = run(s, SR / 4);
        CHECK(lrDiff(o, 0) == 0.0, "default patch: L and R identical (mono)");
    }
    {   // UNISON 4 + SPREAD: wide, and about as loud as one pair
        Synth a = openSaw(); a.noteOn(48, 1); auto oa = run(a, SR / 2);
        Synth b = openSaw(); b.setParam(Unison, 4); b.setParam(Spread, 0.8f); b.noteOn(48, 1); auto ob = run(b, SR / 2);
        const double ra = rms(oa, SR / 2), rb = rms(ob, SR / 2);
        CHECK(lrDiff(ob, SR / 2) > 0.02 && allFinite(ob), "UNISON 4 + SPREAD: a stereo stack (L−R %.3f)", lrDiff(ob, SR / 2));
        CHECK(std::fabs(20 * std::log10(rb / ra)) < 3.0, "  level within 3 dB of one pair (%.1f dB)", 20 * std::log10(rb / ra));
        Synth c = openSaw(); c.setParam(Unison, 3); c.setParam(Spread, 0.f); c.noteOn(48, 1); auto oc = run(c, SR / 4);
        CHECK(lrDiff(oc, 0) == 0.0, "  SPREAD 0: still centred (a thicker mono stack)");
    }
    {   // filter types on a 2 kHz sine with the cutoff at 500 Hz / 8 kHz
        auto tone = [&](int kind, float cut, int note) {
            Synth s; s.setSampleRate(SR); s.setParam(Osc1Shape, 0.f); s.setParam(OscMix, 0.f); s.setParam(FilterEnvAmt, 0.f);
            s.setParam(KeyTrack, 0.f); s.setParam(CutoffHz, cut); s.setParam(Resonance, kind >= BP ? 0.6f : 0.f); s.setParam(FilterType, (float)kind);
            s.setParam(LfoDepth, 0.f);
            s.setParam(AmpA, 1); s.setParam(AmpS, 1); s.noteOn(note, 1); auto o = run(s, SR / 2); return rms(o, SR / 4);
        };
        const int n2k = 95;                                   // ~1975 Hz
        const double lp12 = tone(LP12, 500, n2k), lp24 = tone(LP24, 500, n2k), hp = tone(HP, 500, n2k), hpLow = tone(HP, 8000, n2k);
        CHECK(lp24 < lp12 * 0.35, "LP24 is steeper than LP12 two octaves up (%.4f vs %.4f)", lp24, lp12);
        CHECK(hp > lp12 * 4 && hpLow < hp * 0.2, "HP passes above its cutoff, cuts below (%.4f / %.4f)", hp, hpLow);
        const double bpOn = tone(BP, 1975, n2k), bpOff = tone(BP, 300, n2k), notch = tone(NOTCH, 1975, n2k), open = tone(LP12, 20000, n2k);
        CHECK(bpOn > bpOff * 4, "BP passes its band (%.4f vs %.4f)", bpOn, bpOff);
        CHECK(notch < open * 0.2, "NOTCH removes its band (%.4f vs %.4f)", notch, open);
    }
    {   // SUB: energy an octave under oscillator 1 that wasn't there before
        auto at = [](const std::vector<float>& m, double hz, size_t a) {          // Goertzel magnitude
            const double w = 2 * M_PI * hz / SR, c = 2 * std::cos(w); double s1 = 0, s2 = 0;
            for (size_t i = a; i < m.size(); ++i) { const double s0 = m[i] + c * s1 - s2; s2 = s1; s1 = s0; }
            return std::sqrt(s1 * s1 + s2 * s2 - c * s1 * s2) / (m.size() - a);
        };
        auto play = [&](float sub) {
            Synth s = openSaw(); s.setParam(Osc1Shape, 0.f); s.setParam(OscMix, 0.f); s.setParam(LfoDepth, 0.f); s.setParam(Sub, sub);
            std::vector<float> m; s.noteOn(57, 1); run(s, SR / 2, &m); return m;
        };
        const auto off = play(0.f), on = play(1.f);
        const double f0 = 220.0 / 2;
        CHECK(at(on, f0, SR / 4) > 20 * at(off, f0, SR / 4) && allFinite(on), "SUB: a 110 Hz fundamental under A3 (%.4f vs %.5f)", at(on, f0, SR / 4), at(off, f0, SR / 4));
    }
    {   // PITCH BEND: +12 semitones puts A3 an octave up; back to 0 puts it back
        auto at = [](const std::vector<float>& m, double hz, size_t a) {
            const double w = 2 * M_PI * hz / SR, c = 2 * std::cos(w); double s1 = 0, s2 = 0;
            for (size_t i = a; i < m.size(); ++i) { const double s0 = m[i] + c * s1 - s2; s2 = s1; s1 = s0; }
            return std::sqrt(s1 * s1 + s2 * s2 - c * s1 * s2) / (m.size() - a);
        };
        Synth s = openSaw(); s.setParam(Osc1Shape, 0.f); s.setParam(OscMix, 0.f); s.setParam(LfoDepth, 0.f);
        s.noteOn(57, 1); std::vector<float> m0; run(s, SR / 4, &m0);
        s.setBend(12.f); std::vector<float> m1; run(s, SR / 4, &m1);
        s.setBend(0.f); std::vector<float> m2; run(s, SR / 4, &m2);
        CHECK(at(m1, 440, SR / 16) > 5 * at(m1, 220, SR / 16), "PITCH BEND +12: A3 sounds an octave up (%.4f vs %.4f)", at(m1, 440, SR / 16), at(m1, 220, SR / 16));
        CHECK(at(m2, 220, SR / 16) > 5 * at(m2, 440, SR / 16) && at(m0, 220, SR / 16) > 5 * at(m0, 440, SR / 16), "  … and back to A3 at 0");
        s.setBend(NAN); std::vector<float> m3; run(s, SR / 16, &m3);
        CHECK(allFinite(m3), "  a NaN bend is ignored");
    }
    {   // CHORUS: widens a mono patch; 0 leaves it alone
        Synth s = openSaw(); s.setParam(Chorus, 0.8f); s.noteOn(48, 1); auto o = run(s, SR / 2);
        CHECK(lrDiff(o, SR / 4) > 0.01 && allFinite(o), "CHORUS: a mono patch goes wide (L−R %.3f)", lrDiff(o, SR / 4));
        CHECK(std::fabs(chRms(o, 0, SR / 4) / chRms(o, 1, SR / 4) - 1.0) < 0.1, "  both sides about as loud");
    }
    {   // a big chord on a big patch: 16 voices × 4 unison stays finite and in range
        Synth s = openSaw(); s.setParam(Unison, 4); s.setParam(Spread, 1.f); s.setParam(Chorus, 1.f); s.setParam(Sub, 0.5f); s.setParam(FilterType, LP24);
        for (int i = 0; i < kVoices; ++i) s.noteOn(36 + i * 3, 0.9f);
        auto o = run(s, SR / 2); float pk = 0; for (float v : o) pk = std::max(pk, std::fabs(v));
        CHECK(allFinite(o) && pk < 8.f && (int)s.telemetry().activeVoices == kVoices, "16-note chord, unison 4, chorus: finite (peak %.2f)", pk);
    }

    // ---- the FM engine ----
    {
        auto fmSynth = [&](float index, int algo = 0, float decay = 600, float sus = 0.2f) {
            Synth s; s.setSampleRate(SR); s.setParam(Engine, 1); s.setParam(FmAlgo, (float)algo); s.setParam(FmIndex, index);
            s.setParam(FmDecay, decay); s.setParam(FmSustain, sus); s.setParam(CutoffHz, 20000); s.setParam(FilterEnvAmt, 0);
            s.setParam(LfoDepth, 0); s.setParam(AmpA, 1); s.setParam(AmpS, 1); return s;
        };
        // brightness: how much of the signal is in its sample-to-sample change (high partials)
        auto bright = [](const std::vector<float>& m, size_t a, size_t b) {
            double d = 0, e = 0; for (size_t i = a + 1; i < b; ++i) { d += (m[i] - m[i - 1]) * (m[i] - m[i - 1]); e += m[i] * m[i]; }
            return std::sqrt(d / (e + 1e-12));
        };
        { Synth live = fmSynth(0.9f, 0, 50, 0.f); live.noteOn(57, 1);
            std::vector<float> before, after;
            run(live, SR / 2, &before);
            live.setParam(FmSustain, 1.f); run(live, SR / 2, &after);
            CHECK(bright(after, SR / 4, SR / 2) > 2 * bright(before, SR / 4, SR / 2),
                  "FM sustain edit brightens a held note"); }
        Synth z = fmSynth(0.f); std::vector<float> mz; z.noteOn(57, 1); run(z, SR / 2, &mz);
        const double f0 = zcFreq(mz, SR / 4);
        CHECK(std::fabs(f0 - 220) < 3 && allFinite(mz), "FM, TONE 0: a plain sine at the note (%.1f Hz)", f0);
        Synth a = fmSynth(0.3f, 0, 8000, 1.f), b = fmSynth(0.9f, 0, 8000, 1.f);
        std::vector<float> ma, mb; a.noteOn(57, 1); b.noteOn(57, 1); run(a, SR / 2, &ma); run(b, SR / 2, &mb);
        const double ba = bright(ma, SR / 4, SR / 2), bb = bright(mb, SR / 4, SR / 2), bz = bright(mz, SR / 4, SR / 2);
        CHECK(bz < ba && ba < bb, "  TONE turns it brighter (%.3f < %.3f < %.3f)", bz, ba, bb);
        Synth d = fmSynth(0.9f, 0, 150, 0.f); std::vector<float> md; d.noteOn(57, 1); run(d, SR, &md);
        const double early = bright(md, 480, 2400), late = bright(md, SR / 2, SR);
        CHECK(early > late * 2, "  the tone fades after the hit with T.DECAY (%.3f → %.3f)", early, late);
        Synth v1 = fmSynth(0.8f), v2 = fmSynth(0.8f);
        std::vector<float> m1, m2; v1.noteOn(57, 0.2f); v2.noteOn(57, 1.f); run(v1, SR / 4, &m1); run(v2, SR / 4, &m2);
        CHECK(bright(m2, 480, 4800) > bright(m1, 480, 4800), "  harder hits are brighter (velocity → tone)");
        bool ok = true; float pk = 0;
        for (int al = 0; al < 3; ++al) {
            Synth s = fmSynth(1.f, al); s.setParam(FmFeedback, 1.f); s.setParam(FmRatioA, 11); s.setParam(FmRatioB, 5);
            s.setParam(Unison, 4); s.setParam(Spread, 0.6f); s.setParam(Chorus, 0.5f);
            for (int i = 0; i < kVoices; ++i) s.noteOn(40 + i * 3, 1);
            auto o = run(s, SR / 4); ok &= allFinite(o); for (float x : o) pk = std::max(pk, std::fabs(x));
        }
        CHECK(ok && pk < 8.f, "  every algorithm, full feedback, top ratio, 16 notes × unison 4: finite (peak %.2f)", pk);
        Synth hi = fmSynth(1.f); hi.setParam(FmRatioA, 11); std::vector<float> mh; hi.noteOn(108, 1); run(hi, SR / 4, &mh);
        CHECK(allFinite(mh), "  a top note with ratio 14 stays clean (modulator fades before Nyquist)");
    }
    std::printf(fails ? "\n%d FAILED\n" : "\nall passed\n", fails);
    // ---- the KEYS engine: modelled electric pianos and an organ ----
    {
        auto left = [](const std::vector<float>& o, size_t a, size_t b) { std::vector<float> l; for (size_t i = a; i < b && 2 * i < o.size(); ++i) l.push_back(o[2 * i]); return l; };
        auto at = [](const std::vector<float>& m, double hz) {                    // Goertzel magnitude
            const double w = 2 * M_PI * hz / SR, c = 2 * std::cos(w); double s1 = 0, s2 = 0;
            for (float v : m) { const double s0 = v + c * s1 - s2; s2 = s1; s1 = s0; }
            return std::sqrt(s1 * s1 + s2 * s2 - c * s1 * s2) / m.size();
        };
        auto keysSynth = [](int model, float tone, float bark, float decay) {
            Synth s; s.setSampleRate(SR);
            s.setParam(Engine, 2); s.setParam(KeysModel, (float)model); s.setParam(KeysTone, tone); s.setParam(KeysBark, bark);
            s.setParam(KeysDecay, decay); s.setParam(KeysTrem, 0.f);
            s.setParam(CutoffHz, 20000.f); s.setParam(FilterEnvAmt, 0.f); s.setParam(LfoDepth, 0.f);
            s.setParam(AmpA, 1.f); s.setParam(AmpD, 10000.f); s.setParam(AmpS, 1.f); s.setParam(AmpR, 120.f);
            return s;
        };
        const char* names[3] = {"TINE", "REED", "TONEWHEEL"};
        for (int m = 0; m < 3; ++m) {
            Synth s = keysSynth(m, 0.5f, 0.3f, 0.5f);
            s.noteOn(57, 0.8f); auto o = run(s, SR);                           // A3, a second
            auto l = left(o, SR / 2, SR);
            const double f0 = at(l, 220.0), off = at(l, 233.1);
            CHECK(allFinite(o) && rms(o) > 0.02 && f0 > 6 * off, "KEYS %s: audible, at the note (220 Hz %.4f vs a semitone up %.5f)", names[m], f0, off);
        }
        {   // TINE rings down; the organ holds
            Synth t = keysSynth(0, 0.5f, 0.3f, 0.2f); t.noteOn(57, 0.8f); auto o = run(t, SR * 2);
            const double early = rms(left(o, SR / 10, SR / 2)), late = rms(left(o, SR * 3 / 2, SR * 2));
            CHECK(late < early * 0.6, "KEYS TINE: a held note rings down like a struck tine (%.3f → %.3f)", early, late);
            Synth g = keysSynth(2, 0.0f, 0.f, 0.f); g.noteOn(57, 0.8f); auto og = run(g, SR * 2);
            const double ge = rms(left(og, SR / 4, SR / 2)), gl = rms(left(og, SR * 3 / 2, SR * 2));
            CHECK(std::fabs(gl / ge - 1.0) < 0.1, "KEYS TONEWHEEL: an organ holds its level (%.3f vs %.3f)", ge, gl);
            auto lg = left(og, SR / 2, SR);
            CHECK(at(lg, 110.0) > 0.2 * at(lg, 220.0) && at(lg, 330.0) > 0.2 * at(lg, 220.0),
                  "KEYS TONEWHEEL jazz registration: 16′ and 5⅓′ drawbars sound (110 %.4f, 330 %.4f, 220 %.4f)", at(lg, 110.0), at(lg, 330.0), at(lg, 220.0));
        }
        {   // the bark: playing harder adds the pickup's 2nd harmonic, more than it adds level
            auto h2 = [&](float vel) {
                Synth t = keysSynth(0, 0.2f, 1.f, 0.6f); t.noteOn(57, vel); auto o = run(t, SR / 2);
                auto l = left(o, SR / 5, SR / 2); return at(l, 440.0) / at(l, 220.0);
            };
            const double soft = h2(0.25f), hard = h2(1.f);
            CHECK(hard > soft * 1.5, "KEYS TINE bark: a hard note has more 2nd harmonic than a soft one (%.3f vs %.3f)", hard, soft);
        }
        {   // tremolo: TINE pans (L and R move against each other); the release stops the note; no DC
            Synth t = keysSynth(0, 0.5f, 0.3f, 1.f); t.setParam(KeysTrem, 1.f); t.setParam(KeysTremHz, 4.f);
            t.noteOn(60, 0.8f); auto o = run(t, SR);
            double d = 0; for (size_t i = SR / 4; i < (size_t)SR; ++i) d += std::fabs(o[2 * i] - o[2 * i + 1]);
            CHECK(d / (SR * 3 / 4) > 0.01, "KEYS TINE tremolo pans across L/R (mean |L−R| %.3f)", d / (SR * 3 / 4));
            double dc = 0; for (size_t i = SR / 2; i < (size_t)SR; ++i) dc += o[2 * i]; dc /= SR / 2;
            CHECK(std::fabs(dc) < 0.01, "KEYS: no DC offset from the pickup (%.4f)", dc);
            t.noteOff(60); run(t, SR / 2);
            CHECK(!t.anyActive(), "KEYS: the damper (amp release) frees the voice");
        }
        {   // all models, every knob at its extremes, 16 notes, unison 4: finite and bounded
            for (int m = 0; m < 3; ++m) for (float v : {0.f, 1.f}) {
                Synth t = keysSynth(m, v, v, v); t.setParam(KeysTrem, v); t.setParam(KeysTremHz, v > 0 ? 10.f : 0.5f); t.setParam(Unison, 4); t.setParam(Spread, 1);
                for (int k = 0; k < 16; ++k) t.noteOn(24 + k * 6, 1.f);
                auto o = run(t, SR / 2); float pk = 0; for (float x : o) pk = std::max(pk, std::fabs(x));
                CHECK(allFinite(o) && pk < 8.f, "KEYS %s, knobs at %.0f, 16 notes + unison: finite (peak %.2f)", names[m], v, pk);
            }
        }
    }
    {   // TAPE: WOW and FLUTTER drift the pitch around the note (and stay centred on it); 0 = rock steady
        // the pitch in cents from A4, period by period (interpolated upward zero crossings of a sine)
        auto cents = [&](float wow, float flut, double& lo, double& hi, double& mean) {
            Synth s = openSaw(); s.setParam(Osc1Shape, 0.f); s.setParam(Wow, wow); s.setParam(Flutter, flut);
            s.noteOn(69, 1.f); std::vector<float> m; run(s, 4 * SR, &m);
            lo = 1e9; hi = -1e9; mean = 0; int n = 0; double last = -1;
            std::vector<double> per;
            for (size_t i = SR / 4; i < m.size(); ++i) if (m[i - 1] < 0 && m[i] >= 0) {
                const double t = (double)(i - 1) + m[i - 1] / (m[i - 1] - m[i]);
                if (last >= 0) per.push_back(t - last);
                last = t;
            }
            for (size_t k = 0; k + 8 <= per.size(); k += 8) {      // 8 periods ≈ 18 ms per reading
                double sum = 0; for (size_t j = k; j < k + 8; ++j) sum += per[j];
                const double c = 1200.0 * std::log2(SR / (sum / 8) / 440.0);
                lo = std::min(lo, c); hi = std::max(hi, c); mean += c; ++n;
            }
            mean /= std::max(1, n);
        };
        double lo, hi, mean;
        cents(0.f, 0.f, lo, hi, mean);
        CHECK(hi - lo < 2.0, "TAPE off: the pitch holds still (%.2f ct of wander)", hi - lo);
        cents(1.f, 0.f, lo, hi, mean);
        CHECK(hi - lo > 25.0 && hi < 40.0 && lo > -40.0, "TAPE WOW 1: the pitch wanders %.1f..%.1f ct", lo, hi);
        CHECK(std::fabs(mean) < 10.0, "TAPE WOW 1: still centred on the note (mean %+.1f ct)", mean);
        cents(0.f, 1.f, lo, hi, mean);
        CHECK(hi - lo > 4.0 && hi - lo < 20.0, "TAPE FLUTTER 1: a small, fast shiver (%.1f ct)", hi - lo);
        cents(0.3f, 0.f, lo, hi, mean);
        CHECK(hi - lo > 2.0 && hi - lo < 12.0, "TAPE WOW 0.3: a gentle drift (%.1f ct)", hi - lo);
    }
    {   // TAPE: each voice drifts on its own: the same note played twice (two fresh voices) wanders differently
        Synth s = openSaw(); s.setParam(Osc1Shape, 0.f); s.setParam(Wow, 1.f); s.setParam(AmpR, 1);
        s.noteOn(69, 1.f); std::vector<float> a; run(s, SR, &a); s.noteOff(69); run(s, SR / 10);
        Synth s2 = openSaw(); s2.setParam(Osc1Shape, 0.f); s2.setParam(Wow, 1.f);
        s2.noteOn(69, 1.f); std::vector<float> b; run(s2, SR, &b);
        s.noteOn(69, 1.f); std::vector<float> c; run(s, SR, &c);           // s's second voice vs s2's first
        double d = 0; for (size_t i = SR / 2; i < (size_t)SR; ++i) d += std::fabs(b[i] - c[i]);
        CHECK(d / (SR / 2) > 0.01, "TAPE: a fresh voice gets its own drift (mean |diff| %.3f)", d / (SR / 2));
    }
    {   // TAPE on every engine, 16 voices + unison, all bounded, and the render path never allocates
        for (int eng = 0; eng < 3; ++eng) {
            Synth s = openSaw(); s.setParam(Engine, (float)eng); s.setParam(Wow, 1.f); s.setParam(Flutter, 1.f);
            s.setParam(Unison, 4); s.setParam(Spread, 1.f); s.setParam(Chorus, 1.f);
            std::vector<float> out(2 * 192 * 500, 0.f);                   // allocated up front
            const long before = gAllocs;
            for (int k = 0; k < 16; ++k) s.noteOn(30 + k * 5, 1.f);
            for (int b = 0; b < 500; ++b) s.render(out.data() + 2 * 192 * b, nullptr, 192);
            const long allocs = gAllocs - before;
            float pk = 0; for (float x : out) pk = std::max(pk, std::fabs(x));
            CHECK(allFinite(out) && pk < 8.f && allocs == 0, "TAPE engine %d, 16 notes, wow+flutter: finite, peak %.2f, %ld allocs", eng, pk, allocs);
        }
    }
    // ---- VOX: the sung vowels as a source ----
    { auto gz = [](const std::vector<float>& m, size_t a, double hz) {
          const double w = 2 * M_PI * hz / SR, c = 2 * std::cos(w); double s1 = 0, s2 = 0;
          for (size_t i = a; i < m.size(); ++i) { double s0 = m[i] + c * s1 - s2; s2 = s1; s1 = s0; }
          return std::sqrt(s1 * s1 + s2 * s2 - c * s1 * s2) / (double)(m.size() - a); };
      for (float vowel : {0.f, 1.f, 2.f}) {
          Synth s = openSaw(); s.setParam(VoxLevel, 1.f); s.setParam(VoxVowel, vowel); s.setParam(VoxVibrato, 0.f);
          s.noteOn(57, 1.f); std::vector<float> m; auto o = run(s, SR, &m);
          const double at = gz(m, SR / 4, 220.0), off = std::max(gz(m, SR / 4, 220.0 * 1.06), gz(m, SR / 4, 220.0 / 1.06));
          CHECK(allFinite(o) && at > 2.0 * off, "VOX vowel %.0f sings A3 (220 Hz %.4f vs %.4f)", vowel, at, off);
      }
      Synth a = openSaw(), b = openSaw(); b.setParam(VoxLevel, 1.f);
      a.noteOn(57, 1.f); b.noteOn(57, 1.f);
      const double ra = rms(run(a, SR / 2), SR / 8), rb = rms(run(b, SR / 2), SR / 8);
      CHECK(rb > ra * 0.35 && rb < ra * 2.0, "VOX at full sits near the saw's level (%.3f vs %.3f)", rb, ra);
      Synth c = openSaw(); c.setParam(VoxLevel, 1.f); c.setParam(VoxOctave, 1.f); c.setParam(VoxVibrato, 0.f); c.noteOn(57, 1.f);
      std::vector<float> m; run(c, SR, &m);
      CHECK(gz(m, SR / 4, 440.0) > 2.0 * gz(m, SR / 4, 440.0 * 1.06), "VOX OCT +1 sings an octave up");
      Synth d = openSaw(); d.setParam(VoxLevel, 1.f); d.setParam(Unison, 4); d.setParam(Spread, 1.f); d.setParam(VoxVibrato, 1.f);
      for (int n : {48, 55, 60, 63, 67, 70, 74, 96, 108}) d.noteOn(n, 1.f);
      auto o = run(d, SR);
      CHECK(allFinite(o), "VOX choir (x4 unison, full vibrato, notes up to C8) stays finite");
      Synth e = openSaw(); e.noteOn(57, 1.f); std::vector<float> m0; run(e, SR / 4, &m0);
      Synth f = openSaw(); f.setParam(VoxLevel, 0.f); f.setParam(VoxVowel, 2.f); f.noteOn(57, 1.f); std::vector<float> m1; run(f, SR / 4, &m1);
      CHECK(m0 == m1, "VOX off leaves the engine exactly as it was"); }
    return fails != 0;
}
