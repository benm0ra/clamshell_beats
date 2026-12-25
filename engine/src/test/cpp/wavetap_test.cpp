// SPDX-License-Identifier: GPL-3.0-or-later
// The synth display's picture against the sound itself: it must stand still, show whole cycles, match what comes
// out of the synth, and never change (or allocate in) the audio path.
#include "WavePreview.h"
#include "factory_presets.inc"
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <new>
#include <thread>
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
    std::printf("%-78s %s\n", b_, ok_ ? "PASS" : "FAIL"); if (!ok_) ++fails; } while (0)
constexpr int SR = 48000;
using wavetap::kPoints;

struct Rig {   // a synth played in 192-frame callbacks, its mono output kept beside the tap
    std::unique_ptr<Synth> s = std::make_unique<Synth>();
    std::unique_ptr<wavetap::WaveTap> tap = std::make_unique<wavetap::WaveTap>();
    std::vector<float> mono;
    wavetap::Picture pic{};
    bool follow = false;
    Rig() { s->setSampleRate(SR); }
    void run(int frames) {
        float out[512], m[256];
        for (int off = 0; off < frames; off += 192) {
            const int n = std::min(192, frames - off);
            std::fill(out, out + 512, 0.f);
            s->render(out, m, n, tap.get());
            mono.insert(mono.end(), m, m + n);
        }
    }
    bool read() { return tap->read(pic, SR, follow); }
};
static void openSaw(Synth& s, float shape = 0.6666667f) {
    s.setParam(Osc1Shape, shape); s.setParam(OscMix, 0); s.setParam(CutoffHz, 20000); s.setParam(Resonance, 0); s.setParam(FilterEnvAmt, 0);
    s.setParam(KeyTrack, 0); s.setParam(LfoDepth, 0); s.setParam(AmpA, 1); s.setParam(AmpS, 1);
}
/** How alike two pictures are, level aside (1 = the same shape). */
static double corr(const float* a, const float* b, int n) {
    double ab = 0, aa = 1e-20, bb = 1e-20;
    for (int i = 0; i < n; ++i) { ab += (double)a[i] * b[i]; aa += (double)a[i] * a[i]; bb += (double)b[i] * b[i]; }
    return ab / std::sqrt(aa * bb);
}
/** The best match of the picture anywhere near the end of the sound that really came out, with its level ratio. */
static double matchMono(const Rig& r, double* ratio) {
    const double len = r.pic.cycles * SR / r.pic.hz;
    const int n = (int)r.mono.size();
    double best = -1; *ratio = 0;
    std::vector<float> cut(256), want(256);
    const double step = len / 256;
    for (int i = 0; i < 256; ++i) want[(size_t)i] = r.pic.post[i * 4];
    for (double st = n - 2 * len - 1; st <= n - len - 1; st += 0.25 * std::max(1.0, step)) {
        if (st < 0) continue;
        double pk = 0;
        for (int i = 0; i < 256; ++i) {
            const double t = st + step * i; const int k = (int)t; const float f = (float)(t - k);
            cut[(size_t)i] = r.mono[(size_t)k] * (1 - f) + r.mono[(size_t)std::min(n - 1, k + 1)] * f; pk = std::max(pk, (double)std::fabs(cut[(size_t)i]));
        }
        const double c = corr(cut.data(), want.data(), 256);
        if (c > best) { best = c; *ratio = r.pic.peakPost / std::max(1e-9, pk); }
    }
    return best;
}

int main() {
    // 1. The picture into the filter is the oscillator, phase for phase, at any pitch
    for (int note : {24, 36, 48, 60, 72, 84}) {
        Rig r; openSaw(*r.s); r.s->noteOn(note, 1.f); r.run(SR / 2);
        const bool ok = r.read();
        double worst = 0; int bad = 0;
        const float dt = noteHz((float)note) / SR;
        for (int i = 0; i < kPoints && ok; ++i) {
            const float t = std::fmod(2.f * i / kPoints, 1.f), want = oscSample(t, dt, 0.6666667f) * r.pic.peakPre / 1.f;
            if (t < 0.06f || t > 0.94f) continue;                     // the edge itself is a sample wide
            const double e = std::fabs(r.pic.pre[i] - want) / r.pic.peakPre; worst = std::max(worst, e); bad += e > 0.06;
        }
        CHECK(ok && bad == 0 && std::fabs(r.pic.hz / noteHz((float)note) - 1.f) < 0.003f, "note %d: two saw cycles from phase 0 (worst %.3f, %.2f Hz)", note, worst, r.pic.hz);
    }
    // 2. It stands still from frame to frame
    auto still = [&](Rig& r, const char* what, double least, int frames = 40) {
        std::vector<float> last(kPoints); double low = 1, sum = 0; int got = 0;
        for (int f = 0; f < frames; ++f) {
            r.run(800);                                               // one 60 Hz frame
            if (!r.read()) continue;
            if (got++) { const double c = corr(last.data(), r.pic.post, kPoints); low = std::min(low, c); sum += c; }
            std::copy(r.pic.post, r.pic.post + kPoints, last.begin());
        }
        CHECK(got >= frames - 2 && (r.follow ? sum / std::max(1, got - 1) : low) >= least, "%s: frame-to-frame likeness %.4f, mean %.4f (%d frames)", what, low, sum / std::max(1, got - 1), got);
    };
    { Rig r; openSaw(*r.s); r.s->noteOn(41, 0.8f); r.run(4800); still(r, "saw F2", 0.9995); }
    { Rig r; openSaw(*r.s); r.s->setParam(LfoTarget, 0); r.s->setParam(LfoDepth, 1); r.s->setParam(LfoRateHz, 5); r.s->noteOn(48, 0.8f); r.run(4800); still(r, "vibrato, 4 semitones wide", 0.99); }
    { Rig r; openSaw(*r.s); r.s->setParam(GlideMs, 800); r.s->noteOn(36, 0.8f); r.run(4800); r.s->noteOn(60, 0.8f); r.run(4800); still(r, "gliding two octaves", 0.99, 30); }
    { Rig r; openSaw(*r.s); r.s->noteOn(48, 0.8f); r.s->noteOn(52, 0.8f); r.s->noteOn(55, 0.8f); r.run(4800); still(r, "a held chord: its newest note", 0.9995);
      CHECK(std::fabs(r.pic.hz - noteHz(55)) < 1.f, "a chord shows the note played last (%.1f Hz)", r.pic.hz); }
    { Rig r; openSaw(*r.s); r.s->setParam(OscMix, 0.5f); r.s->setParam(Osc1Octave, 1); r.s->setParam(Osc2Octave, -1); r.s->setParam(Osc2Detune, 0); r.s->noteOn(48, 0.8f); r.run(9600);
      still(r, "osc 2 two octaves under osc 1: a whole cycle of it", 0.999); CHECK(r.pic.cycles == 4.f, "the window grew to %.0f cycles", r.pic.cycles); }
    { Rig r; openSaw(*r.s); r.s->setParam(VoxLevel, 1); r.follow = true; r.s->noteOn(48, 0.8f); r.run(9600); still(r, "the sung vowel, lined up with itself (mean)", 0.95); }
    // 3. Silence, a new note, the end of a note
    { Rig r; openSaw(*r.s); r.run(4800); CHECK(!r.read(), "silence: nothing to show");
      r.s->noteOn(60, 1.f); r.run(960); CHECK(r.read(), "20 ms into a C4 there is a picture");
      r.s->noteOff(60); r.run(SR); CHECK(!r.read(), "a second after the release: nothing again"); }
    // 4. Every factory sound: the live picture is what came out of the synth, and the preview is that same note.
    {
        double worstLive = 1, worstPrev = 1, msMax = 0, msSum = 0; const char *wl = "", *wp = ""; int n = 0, noPrev = 0; double rLo = 9, rHi = 0;
        std::vector<float> pre(kPoints), post(kPoints), rows(wavetap::Preview::kRows * wavetap::Preview::kRowPoints);
        auto pv = std::make_unique<wavetap::Preview>();
        for (const auto& fp : kFactory) {
            ++n;
            Rig r; for (int i = 0; i < kParamCount; ++i) r.s->setParam(i, fp.p[i]);
            r.follow = fp.p[VoxLevel] > 0.5f || fp.p[Chorus] > 0.f;
            r.s->noteOn(48, 0.85f); r.run(SR / 5);
            double ratio = 0;
            if (r.read()) { const double c = matchMono(r, &ratio); rLo = std::min(rLo, ratio); rHi = std::max(rHi, ratio); if (c < worstLive) { worstLive = c; wl = fp.name; } }
            else { worstLive = -1; wl = fp.name; }
            wavetap::Preview::Info info;
            const auto t0 = std::chrono::steady_clock::now();
            const bool ok = pv->render(fp.p, kParamCount, 48, 0.85f, pre.data(), post.data(), rows.data(), info);
            const double ms = std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t0).count(); msMax = std::max(msMax, ms); msSum += ms;
            if (!ok) { ++noPrev; continue; }
            // the same note played live, looked at when each of the preview's rows was: the previewed moment must be there
            Rig q; for (int i = 0; i < kParamCount; ++i) q.s->setParam(i, fp.p[i]);
            q.follow = r.follow; q.s->noteOn(48, 0.85f);
            double c = -1;
            const int frames = (int)std::lround(info.seconds * SR);
            for (int f = 0; f < wavetap::Preview::kRows && c < 0.999; ++f) { q.run((int)((int64_t)frames * (f + 1) / wavetap::Preview::kRows) - (int)q.mono.size()); if (!q.read()) continue;
                c = std::max(c, corr(q.pic.post, post.data(), kPoints)); }
            if (std::getenv("WT_VERBOSE") && c < 0.97) std::printf("   %s %.3f follow %d hz %.1f\n", fp.name, c, r.follow, info.hz);
            if (c < worstPrev) { worstPrev = c; wp = fp.name; }
        }
        CHECK(worstLive > 0.97 && rLo > 0.8 && rHi < 1.25, "%d factory sounds: picture vs output, worst %.4f (%s), level x%.2f..%.2f", n, worstLive, wl, rLo, rHi);
        CHECK(noPrev == 0 && worstPrev > 0.99, "their previews vs the same note played live, worst %.4f (%s)", worstPrev, wp);
        std::printf("   preview: %.1f ms average, %.1f ms worst (this build)\n", msSum / n, msMax);
    }
    // 5. Watching never changes the sound, and never allocates
    {
        auto play = [&](bool watch, std::vector<float>& out) {
            auto s = std::make_unique<Synth>(); auto tap = std::make_unique<wavetap::WaveTap>(); s->setSampleRate(SR);
            s->setParam(Unison, 4); s->setParam(Spread, 0.7f); s->setParam(Chorus, 0.5f); s->setParam(Noise, 0.1f); s->setParam(Drive, 0.4f);
            for (int b = 0; b < 200; ++b) { if (b == 5) s->noteOn(48, 1.f); if (b == 60) s->noteOn(55, 0.7f); if (b == 120) { s->noteOff(48); s->noteOff(55); }
                const long before = gAllocs; s->render(out.data() + 2 * 192 * b, nullptr, 192, watch ? tap.get() : nullptr); if (gAllocs != before) return false; }
            return true;
        };
        std::vector<float> a(2 * 192 * 200, 0.f), b(2 * 192 * 200, 0.f);
        const bool q = play(false, a), w = play(true, b);
        CHECK(a == b, "the output is bit-identical with the display on");
        CHECK(q && w, "no allocation while rendering");
    }
    // 6. Reading while the audio thread writes
    {
        Rig r; openSaw(*r.s); r.s->noteOn(45, 0.9f); r.run(9600);
        std::atomic<bool> stop{false};
        std::thread audio([&] { float out[512]; while (!stop.load()) { std::fill(out, out + 512, 0.f); r.s->render(out, nullptr, 192, r.tap.get()); std::this_thread::sleep_for(std::chrono::microseconds(200)); } });
        int good = 0, seen = 0; std::vector<float> first(r.pic.post, r.pic.post + kPoints); r.read(); std::copy(r.pic.post, r.pic.post + kPoints, first.begin());
        for (int i = 0; i < 300; ++i) { if (r.read()) { ++seen; good += corr(first.data(), r.pic.post, kPoints) > 0.999; } std::this_thread::sleep_for(std::chrono::microseconds(150)); }
        stop = true; audio.join();
        CHECK(seen == 300 && good == 300, "read against a running audio thread: %d of %d clean", good, seen);
    }
    std::printf(fails ? "%d FAILED\n" : "wavetap: all passed\n", fails);
    return fails ? 1 : 0;
}
