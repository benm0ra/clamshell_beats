// SPDX-License-Identifier: GPL-3.0-or-later
// Every factory synth preset through the real synth DSP: no NaN, no runaway peaks, and a loudness
// in the same window as the rest of the bank (so flipping presets never jumps 10 dB).
// The table comes from FactoryPresets.kt via tools/gen-preset-fixture.py (run-host-tests.sh does it).
#include "Synth.h"
#include "factory_presets.inc"
#include <cmath>
#include <cstdio>
#include <algorithm>
#include <cstring>
#include <vector>
using namespace synth;
static int fails = 0;
#define CHECK(c, ...) do { bool ok_ = (c); char b_[200]; std::snprintf(b_, 200, __VA_ARGS__); \
    std::printf("%-78s %s\n", b_, ok_ ? "PASS" : "FAIL"); if (!ok_) ++fails; } while (0)
constexpr int SR = 48000;
static_assert(sizeof(FactoryPatch::p) / sizeof(float) == kParamCount, "fixture and engine disagree on the param count");

struct Result { double loudDb, peak; bool finite; };

// Plays the preset the way it's meant to be played: a C3 triad (a single C3 on mono patches), velocity 0.8,
// held 2 s then released for 1 s. Loudness = the loudest 50 ms RMS (fair to plucks and slow pads alike).
static Result play(const FactoryPatch& fp) {
    Synth s; s.setSampleRate(SR);
    for (int i = 0; i < kParamCount; ++i) s.setParam(i, fp.p[i]);
    const bool mono = fp.p[Mono] >= 0.5f;
    const int notes[3] = {48, 52, 55};
    for (int k = 0; k < (mono ? 1 : 3); ++k) s.noteOn(notes[k], 0.8f);
    const int hold = 2 * SR, total = 3 * SR;
    std::vector<float> out(2 * total, 0.f);
    for (int off = 0; off < total; off += 192) {
        if (off >= hold && off < hold + 192) for (int k = 0; k < 3; ++k) s.noteOff(notes[k]);
        s.render(out.data() + 2 * off, nullptr, std::min(192, total - off));
    }
    Result r{-200.0, 0.0, true};
    const int win = SR / 20;
    for (int a = 0; a + win <= total; a += win / 2) {
        double sum = 0;
        for (int i = a; i < a + win; ++i) sum += 0.5 * (out[2 * i] * out[2 * i] + out[2 * i + 1] * out[2 * i + 1]);
        r.loudDb = std::max(r.loudDb, 10.0 * std::log10(sum / win + 1e-20));
    }
    for (float x : out) { if (!std::isfinite(x)) r.finite = false; r.peak = std::max(r.peak, (double)std::fabs(x)); }
    return r;
}

int main() {
    std::vector<double> loud(kFactoryCount);
    double lo = 1e9, hi = -1e9;
    for (int i = 0; i < kFactoryCount; ++i) {
        const Result r = play(kFactory[i]);
        loud[i] = r.loudDb;
        lo = std::min(lo, r.loudDb); hi = std::max(hi, r.loudDb);
        CHECK(r.finite && r.peak < 1.6 && r.loudDb > -32.0 && r.loudDb < -8.0, "%-8s %-16s loud %6.1f dB  peak %.2f",
              kFactory[i].category, kFactory[i].name, r.loudDb, r.peak);
    }
    std::vector<double> sorted = loud; std::sort(sorted.begin(), sorted.end());
    const double median = sorted[sorted.size() / 2];
    int off = 0;
    for (int i = 0; i < kFactoryCount; ++i)
        if (std::fabs(loud[i] - median) > 8.0) { ++off; CHECK(false, "%s is %.1f dB off the bank's median (%.1f dB)", kFactory[i].name, loud[i] - median, median); }
    CHECK(off == 0, "every preset within 8 dB of the bank's median loudness (%.1f dB)", median);
    CHECK(hi - lo < 20.0, "the whole bank sits in a %.1f dB window (%.1f .. %.1f dB)", hi - lo, lo, hi);
    std::printf("%d factory presets rendered\n", kFactoryCount);
    return fails != 0;
}
