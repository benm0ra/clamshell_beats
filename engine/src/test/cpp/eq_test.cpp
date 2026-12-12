// SPDX-License-Identifier: GPL-3.0-or-later
// Desktop test for the channel EQ: every shape's response at known frequencies, cut slopes from 6 to
// 48 dB/oct, dynamic bands moving only when their part gets loud, SOLO, output gain, click-free
// on/off and shape changes, a flat EQ touching nothing, and the range checks on incoming values.
#include "ChannelEq.h"
#include <cmath>
#include <cstdio>
#include <vector>
using namespace eq;
static int fails = 0;
#define CHECK(c, ...) do { bool ok_ = (c); char b_[160]; std::snprintf(b_, 160, __VA_ARGS__); \
    std::printf("%-72s %s\n", b_, ok_ ? "PASS" : "FAIL"); if (!ok_) ++fails; } while (0)
constexpr float SR = 48000.f;

// gain in dB of [e] at [hz] (amplitude [amp]): settle 0.5 s, then compare RMS over 0.25 s (L and R must agree)
static float gainDb(ChannelEq& e, float hz, float amp = 0.5f) {
    const int settle = 24000, meas = 12000, n = settle + meas;
    std::vector<float> lr(2 * n);
    for (int i = 0; i < n; ++i) lr[2 * i] = lr[2 * i + 1] = amp * std::sin(2.f * (float)M_PI * hz * i / SR);
    for (int off = 0; off < n; off += 256) e.process(lr.data() + 2 * off, std::min(256, n - off), SR);
    double in = 0, outL = 0, outR = 0;
    for (int i = settle; i < n; ++i) {
        const double x = amp * std::sin(2.0 * M_PI * hz * i / SR);
        in += x * x; outL += lr[2 * i] * lr[2 * i]; outR += lr[2 * i + 1] * lr[2 * i + 1];
    }
    if (std::fabs(outL - outR) > 1e-6 * (outL + 1e-12)) return 999.f;
    return (float)(10.0 * std::log10(outL / in + 1e-30));
}
static Band band(int shape, float hz, float db = 0.f, float q = 0.70710678f, int slope = 12) {
    Band b; b.on = true; b.shape = shape; b.hz = hz; b.db = db; b.q = q; b.slope = slope; return b;
}
static bool near(float a, float b, float tol) { return std::fabs(a - b) <= tol; }
// largest sample-to-sample jump in [lr] (left), for click checks on a slow sine
static float maxStep(const std::vector<float>& lr) {
    float m = 0; for (size_t i = 2; i < lr.size(); i += 2) m = std::max(m, std::fabs(lr[i] - lr[i - 2])); return m;
}

int main() {
    // ---- a flat EQ is a wire ----
    {
        ChannelEq e;
        std::vector<float> lr(512), ref(512);
        for (int i = 0; i < 512; ++i) lr[i] = ref[i] = std::sin(i * 0.37f);
        e.process(lr.data(), 256, SR);
        bool same = true; for (int i = 0; i < 512; ++i) same &= lr[i] == ref[i];
        CHECK(same && !e.active(), "default (every band off): bit-identical, nothing running");
        e.s.b[3] = band(Bell, 1000.f, 0.f);           // on but 0 dB: transparent
        CHECK(near(gainDb(e, 1000.f), 0.f, 0.01f), "a 0 dB bell is transparent");
    }

    // ---- bell, shelves, tilt ----
    {
        ChannelEq e; e.s.b[0] = band(Bell, 1000.f, 6.f, 1.f);
        const float at = gainDb(e, 1000.f), far = gainDb(e, 100.f);
        CHECK(near(at, 6.f, 0.15f), "bell +6 @1k: +6 dB at the centre (%.2f)", at);
        CHECK(near(far, 0.f, 0.3f), "bell +6 @1k: ~flat at 100 Hz (%.2f)", far);
        ChannelEq n; n.s.b[0] = band(Bell, 1000.f, -6.f, 8.f);
        const float nat = gainDb(n, 1000.f), nside = gainDb(n, 1500.f);
        CHECK(near(nat, -6.f, 0.2f) && nside > -1.f, "narrow bell −6 Q8: −6 at 1k (%.2f), barely there at 1.5k (%.2f)", nat, nside);
    }
    {
        ChannelEq lo; lo.s.b[1] = band(LowShelf, 200.f, 6.f);
        ChannelEq hi; hi.s.b[1] = band(HighShelf, 4000.f, -6.f);
        const float l = gainDb(lo, 30.f), lt = gainDb(lo, 5000.f), h = gainDb(hi, 18000.f), ht = gainDb(hi, 200.f);
        CHECK(near(l, 6.f, 0.3f) && near(lt, 0.f, 0.2f), "low shelf +6 @200: +6 at 30 Hz (%.2f), flat at 5k (%.2f)", l, lt);
        CHECK(near(h, -6.f, 0.5f) && near(ht, 0.f, 0.2f), "high shelf −6 @4k: −6 at 18k (%.2f), flat at 200 (%.2f)", h, ht);
        ChannelEq t; t.s.b[0] = band(Tilt, 1000.f, 6.f);
        const float tl = gainDb(t, 30.f), th = gainDb(t, 18000.f), tc = gainDb(t, 1000.f);
        CHECK(near(tl, -3.f, 0.4f) && near(th, 3.f, 0.5f) && near(tc, 0.f, 0.3f), "tilt +6 @1k: −3 low (%.2f), +3 high (%.2f), 0 at the pivot (%.2f)", tl, th, tc);
    }

    // ---- cuts: every slope ----
    for (int slope : kSlopes) {
        ChannelEq e; e.s.b[0] = band(LowCut, 1000.f, 0.f, 0.70710678f, slope);
        const float at = gainDb(e, 1000.f), oct = gainDb(e, 250.f), pass = gainDb(e, 10000.f);
        // two octaves below the corner: about slope × 2 dB down (first-order stages roll in a little slower)
        const float want = -2.f * slope;
        CHECK(near(at, -3.01f, 0.4f) && near(oct, want, 0.12f * -want + 1.f) && near(pass, 0.f, 0.3f),
              "low cut %2d dB/oct: −3 at corner (%.2f), %.1f two octaves down (want ~%.0f), flat above (%.2f)", slope, at, oct, want, pass);
    }
    {
        ChannelEq e; e.s.b[7] = band(HighCut, 1000.f, 0.f, 0.70710678f, 24);
        const float at = gainDb(e, 1000.f), up = gainDb(e, 4000.f), pass = gainDb(e, 100.f);
        CHECK(near(at, -3.01f, 0.4f) && near(up, -48.f, 2.f) && near(pass, 0.f, 0.2f), "high cut 24: −3 at corner (%.2f), ~−48 two octaves up (%.1f), flat below (%.2f)", at, up, pass);
        ChannelEq r; r.s.b[0] = band(LowCut, 1000.f, 0.f, 4.f, 12);
        const float rat = gainDb(r, 1000.f);
        CHECK(rat > 9.f, "low cut with Q 4: a resonant bump at the corner (%.1f dB)", rat);
    }

    // ---- notch, band pass ----
    {
        ChannelEq n; n.s.b[0] = band(Notch, 1000.f, 0.f, 4.f);
        const float at = gainDb(n, 1000.f), off = gainDb(n, 3000.f);
        CHECK(at < -30.f && near(off, 0.f, 0.5f), "notch @1k Q4: gone at 1k (%.1f), flat at 3k (%.2f)", at, off);
        ChannelEq b; b.s.b[0] = band(BandPass, 1000.f, 0.f, 2.f);
        const float bat = gainDb(b, 1000.f), boff = gainDb(b, 100.f);
        CHECK(near(bat, 0.f, 0.2f) && boff < -18.f, "band pass @1k: 0 at 1k (%.2f), way down at 100 Hz (%.1f)", bat, boff);
    }

    // ---- several bands add up ----
    {
        ChannelEq e; e.s.b[0] = band(Bell, 1000.f, 4.f, 2.f); e.s.b[5] = band(Bell, 1000.f, 3.f, 2.f);
        const float at = gainDb(e, 1000.f);
        CHECK(near(at, 7.f, 0.2f), "two bells at the same spot stack (+4 +3 = %.2f)", at);
    }

    // ---- dynamic bands ----
    {
        ChannelEq e; Band b = band(Bell, 1000.f, 0.f, 1.f); b.dynDb = -9.f; b.threshDb = -30.f; e.s.b[0] = b;
        const float quiet = gainDb(e, 1000.f, 0.003f);                      // ~−50 dBFS: under threshold
        e.reset();
        const float loud = gainDb(e, 1000.f, 0.5f);                         // ~−6 dBFS: 24 over → hits −9
        const float dyn = e.dynNow(0);
        CHECK(near(quiet, 0.f, 0.3f), "dynamic bell (−9 dB range, −30 thr): untouched when quiet (%.2f)", quiet);
        CHECK(near(loud, -9.f, 0.6f) && near(dyn, -9.f, 0.3f), "  …and cuts by the range when loud (%.2f dB, dynNow %.2f)", loud, dyn);
        ChannelEq o; Band ob = band(Bell, 100.f, 0.f, 1.f); ob.dynDb = -9.f; ob.threshDb = -30.f; o.s.b[0] = ob;
        const float other = gainDb(o, 3000.f, 0.5f);
        CHECK(near(other, 0.f, 0.3f), "  a loud signal elsewhere in the spectrum doesn't trigger it (%.2f)", other);
        ChannelEq up; Band ub = band(HighShelf, 4000.f, 0.f); ub.dynDb = 6.f; ub.threshDb = -40.f; up.s.b[0] = ub;
        const float boost = gainDb(up, 8000.f, 0.5f);
        CHECK(boost > 4.f, "positive range: a dynamic shelf lifts once its part plays (%.2f)", boost);
        ChannelEq cut; Band cb = band(LowCut, 1000.f); cb.dynDb = -9.f; cut.s.b[0] = cb;
        CHECK(near(gainDb(cut, 4000.f), 0.f, 0.3f), "dynamic is ignored on a cut");
    }

    // ---- SOLO ----
    {
        ChannelEq e; e.s.b[2] = band(Bell, 1000.f, 6.f, 4.f); e.s.solo = 2;
        const float at = gainDb(e, 1000.f), off = gainDb(e, 200.f);
        CHECK(near(at, 0.f, 0.3f) && off < -15.f, "SOLO a bell: its band at 0 dB (%.2f), the rest gone (%.1f)", at, off);
        ChannelEq c; c.s.b[0] = band(LowCut, 500.f, 0.f, 0.70710678f, 24); c.s.solo = 0;
        const float rem = gainDb(c, 60.f), kept = gainDb(c, 5000.f);
        CHECK(rem > -1.f && kept < -25.f, "SOLO a low cut: you hear what it removes (60 Hz %.1f, 5k %.1f)", rem, kept);
        ChannelEq x; x.s.b[0] = band(Bell, 1000.f, 6.f, 4.f); x.s.solo = 0; x.s.b[0].on = false;
        CHECK(near(gainDb(x, 200.f), 0.f, 0.01f), "SOLO on a band that's off does nothing");
    }

    // ---- output gain, OFF ----
    {
        ChannelEq e; e.s.outDb = -6.f;
        CHECK(near(gainDb(e, 1000.f), -6.f, 0.05f), "output −6 dB");
        ChannelEq o; o.s.b[0] = band(Bell, 1000.f, 9.f); o.s.outDb = 3.f; o.s.on = false;
        float g = gainDb(o, 1000.f);
        CHECK(near(g, 0.f, 0.01f) && !o.active(), "OFF: bypass, output gain included (%.3f)", g);
    }

    // ---- click-free: on/off, shape change, big jumps ----
    {
        // a 50 Hz sine at 0.5: its largest natural step is ~0.0033 per sample
        const int n = 48000;
        std::vector<float> lr(2 * n);
        for (int i = 0; i < n; ++i) lr[2 * i] = lr[2 * i + 1] = 0.5f * std::sin(2.f * (float)M_PI * 50.f * i / SR);
        ChannelEq e;
        for (int off = 0, blk = 0; off < n; off += 256, ++blk) {
            if (blk == 20) e.s.b[0] = band(Bell, 60.f, 18.f, 1.f);           // a big band appears
            if (blk == 60) e.s.b[0].shape = LowCut;                          // becomes a cut
            if (blk == 100) e.s.b[0].hz = 2000.f;                            // jumps
            if (blk == 140) e.s.b[0].on = false;                             // goes away
            e.process(lr.data() + 2 * off, std::min(256, n - off), SR);
        }
        const float step = maxStep(lr);
        CHECK(step < 0.05f, "band on, shape change, freq jump, off: no clicks (max step %.4f)", step);
        CHECK(!e.active(), "  and fully out of the chain afterwards");
    }

    // ---- range checks ----
    {
        Settings s;
        CHECK(!setBand(s, 0 * kFields + BHz, 5.f) && !setBand(s, 0 * kFields + BHz, 30000.f), "rejects frequencies outside 10 Hz–22 kHz");
        CHECK(!setBand(s, BDb, 31.f) && !setBand(s, BQ, 0.05f) && !setBand(s, BShape, 8.f), "rejects gain > 30, Q < 0.1, unknown shapes");
        CHECK(!setBand(s, kBands * kFields, 1.f) && !setBand(s, -1, 1.f), "rejects band ids outside the 8 bands");
        CHECK(setBand(s, 3 * kFields + BSlope, 30.f) && s.b[3].slope == 24, "slopes snap to the nearest (30 → 24)");
        CHECK(!setBand(s, BHz, NAN) && !set(s, OutDb, INFINITY) && !set(s, Solo, 8.f), "rejects NaN, inf, solo past the last band");
        CHECK(set(s, Solo, -1.f) && setBand(s, 7 * kFields + BThresh, -60.f), "accepts the edges");
    }

    std::printf(fails ? "\n%d FAILED\n" : "\nall passed\n", fails);
    return fails ? 1 : 0;
}
