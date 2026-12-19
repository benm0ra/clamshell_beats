// SPDX-License-Identifier: GPL-3.0-or-later
// Desktop test for SCRATCH's turntable (Scratch.h): the platter's physics, the hand's tracking under jittery
// touch input, and the sound staying click-free through direction changes and fader cuts.
#include "Scratch.h"
#include <cmath>
#include <cstdio>
#include <random>
#include <vector>
static int fails = 0;
#define CHECK(c, ...) do { bool ok_ = (c); char b_[200]; std::snprintf(b_, 200, __VA_ARGS__); \
    std::printf("%-86s %s\n", b_, ok_ ? "PASS" : "FAIL"); if (!ok_) ++fails; } while (0)

constexpr float SR = 48000.f;
constexpr int BLK = 192;
constexpr double kBase = 5000.0;                       // the "CLOCK_MONOTONIC" of the test, in seconds
static double gNow = kBase;
static double testClock() { return gNow; }
constexpr double kPi = 3.14159265358979;

struct Rig {
    scratch::Scratch sc;
    int64_t f = 0;                                     // frames rendered
    std::vector<float> bus = std::vector<float>(2 * BLK);
    std::vector<float> out;                            // left channel of everything rendered
    double jitter = 0.0;                               // callback jitter of the audio clock, seconds
    std::mt19937 rng{7};
    Rig() { sc.setClock(&testClock); sc.setTrack(0); sc.cue(scratch::Scratch::CUE_NOW); }
    double now() const { return kBase + (double)f / SR; }
    /** One block: the track is a 220 Hz sine; [before] runs first with the block's start time (deliver events). */
    template <class F> void block(F&& before) {
        std::uniform_real_distribution<double> u(0.0, 1.0);
        gNow = now() + jitter * u(rng);
        before(now());
        for (int i = 0; i < BLK; ++i) { const float x = 0.5f * (float)std::sin(2.0 * kPi * 220.0 * (double)(f + i) / SR); bus[2 * i] = bus[2 * i + 1] = x; }
        sc.process(0, bus.data(), BLK, SR);
        for (int i = 0; i < BLK; ++i) out.push_back(bus[2 * i]);
        f += BLK;
    }
    void run(double seconds) { for (int k = 0; k < (int)(seconds * SR / BLK); ++k) block([](double) {}); }
};
static float maxJump(const std::vector<float>& x, size_t a, size_t b) {
    float m = 0.f;
    for (size_t i = std::max<size_t>(a, 1); i < b && i < x.size(); ++i) m = std::max(m, std::fabs(x[i] - x[i - 1]));
    return m;
}

/** Touch samples of a hand moving along [pos] (seconds of audio vs seconds), at [hz], timestamps rounded down to
 *  the millisecond, delivered in batches once per [frame] seconds plus a random 2–7 ms (Compose's way). */
struct Hand {
    double t0 = 0, hz = 240, frame = 1.0 / 120;
    double (*pos)(double) = nullptr;
    std::mt19937 rng{11};
    int k = 0;
    struct S { double tTrue, stamp, v, arrive; };
    std::vector<S> pending;
    void generate(double until) {
        std::uniform_real_distribution<double> j(-0.0003, 0.0003), late(0.002, 0.007);
        for (;;) {
            const double tt = t0 + k / hz + j(rng);
            if (tt > until) break;
            const double stamp = std::floor(tt * 1000.0) / 1000.0;
            const double vsync = std::ceil((tt - t0) / frame) * frame + t0;   // the next UI frame after the sample
            pending.push_back({tt, stamp, pos(tt - t0), vsync + late(rng)});
            ++k;
        }
    }
    void deliver(scratch::Scratch& sc, double now) {
        size_t n = 0;
        for (auto& s : pending) { if (s.arrive <= now) { sc.positionAt(s.v, s.stamp); ++n; } else break; }
        pending.erase(pending.begin(), pending.begin() + (long)n);
    }
};

int main() {
    { Rig r; r.run(0.5);
        auto silentRecord = [&] {
            float peaks[100];
            r.sc.peaks(peaks, 100, 1.f, SR);
            return *std::max_element(peaks, peaks + 100) == 0.f;
        };
        r.sc.setTrack(1);
        std::fill(r.bus.begin(), r.bus.end(), 0.f);
        r.sc.process(1, r.bus.data(), BLK, SR);
        CHECK(silentRecord(), "switching to a silent track drops previous audio");
        r.sc.source(1); r.sc.process(1, r.bus.data(), BLK, SR);
        CHECK(!silentRecord(), "built-in sound is on the record");
        r.sc.source(0); r.sc.process(1, r.bus.data(), BLK, SR);
        CHECK(silentRecord(), "returning to live audio drops built-in sound");
    }
    {   // the motor's START time: from standstill to 33⅓ in about that long, for a fast and a slow motor
        for (float st : {0.25f, 1.0f}) {
            Rig r; r.sc.torque(st, 0.8f); r.run(2.0);
            r.sc.touch(true); r.sc.position(0.0); r.run(0.3);              // held still
            r.sc.touch(false);
            double t = 0; bool mono = true; float last = -1.f;
            while (t < 4.0 && r.sc.rate() < 0.96f) { r.run((double)BLK / SR); t += (double)BLK / SR; mono &= r.sc.rate() >= last - 1e-4f; last = r.sc.rate(); }
            CHECK(t > 0.8 * st && t < 1.25 * st + 0.01, "motor: START %.2f s reaches 33 1/3 in %.3f s", st, t);
            CHECK(mono, "motor: the spin-up never wobbles back (START %.2f)", st);
            r.run(1.0);
            CHECK(r.sc.mix() < 1e-3f, "motor: at speed the record slips back to the live track (mix %.3g)", r.sc.mix());
        }
    }
    {   // momentum: a backspin at -3x keeps its speed when let go, and the motor's torque fights it back linearly
        Rig r; r.sc.torque(0.5f, 0.8f); r.run(2.0);
        r.sc.touch(true); r.sc.position(0.0); r.run(0.05);
        double p = 0;
        for (int k = 0; k < 40; ++k) r.block([&](double) { p -= 3.0 * BLK / SR; r.sc.position(p); });
        CHECK(r.sc.rate() < -2.7f && r.sc.rate() > -3.3f, "momentum: pulled back at 3x, the record runs at %.2fx", r.sc.rate());
        r.sc.touch(false); r.run(2.0 * BLK / SR);
        const float atRelease = r.sc.rate();
        CHECK(atRelease < -2.6f, "momentum: let go, it keeps the hand's speed (%.2fx)", atRelease);
        double t = 0, zero = -1; bool mono = true; float last = atRelease;
        while (t < 4.0 && r.sc.rate() < 0.98f) {
            r.run((double)BLK / SR); t += (double)BLK / SR;
            mono &= r.sc.rate() >= last - 1e-4f; last = r.sc.rate();
            if (zero < 0 && r.sc.rate() >= 0.f) zero = t;
        }
        // constant torque: -2.9x → 0 takes 2.9 × START
        CHECK(zero > 0.8 * 1.45 && zero < 1.2 * 1.45, "momentum: the backspin stops after %.2f s (constant torque, ~1.45 s)", zero);
        CHECK(mono && t < 2.2, "momentum: then spins up to speed, never wobbling (%.2f s in all)", t);
    }
    {   // STOP: the platter winds down in the stop time and goes silent; START spins it back and it slips home
        Rig r; r.sc.torque(0.3f, 0.6f); r.run(2.0);
        r.sc.motor(false); r.run(2.0 * BLK / SR);
        CHECK(r.sc.mix() > 0.9f && r.sc.rate() > 0.95f, "brake: STOP takes over at speed (mix %.2f, %.2fx)", r.sc.mix(), r.sc.rate());
        const size_t a = r.out.size();
        double t = 0;
        while (t < 3.0 && r.sc.rate() > 0.f) { r.run((double)BLK / SR); t += (double)BLK / SR; }
        CHECK(t > 0.5 && t < 0.7, "brake: from 33 1/3 to a standstill in %.2f s (STOP 0.6 s)", t);
        CHECK(maxJump(r.out, a, r.out.size()) < 0.06f, "brake: winding down never clicks (max step %.3f)", maxJump(r.out, a, r.out.size()));
        r.run(0.2);
        double e = 0; const size_t b = r.out.size(); r.run(0.2);
        for (size_t i = b; i < r.out.size(); ++i) e += r.out[i] * r.out[i];
        CHECK(std::sqrt(e / (double)(r.out.size() - b)) < 0.005, "brake: a stopped record is silent (%.4f)", std::sqrt(e / (double)(r.out.size() - b)));
        r.sc.motor(true); r.run(1.5);
        CHECK(r.sc.mix() < 1e-3f, "brake: START spins it up and it slips back to the track (mix %.3g)", r.sc.mix());
    }
    // A scratch from a real screen: 240 Hz touch samples, millisecond timestamps, batched per 120 Hz frame and
    // arriving 2-7 ms late, and an audio callback that runs up to 2 ms late. The record must follow the hand.
    auto track = [](double (*pos)(double), double (*vel)(double), double& rmsPos, double& rmsVel, double& delay, float& jump, double& lat) {
        Rig r; r.jitter = 0.002; r.run(2.0);
        {   // a first touch: the deck learns how late this screen's events arrive
            const double w0 = r.now();
            Hand w; w.t0 = w0; w.pos = [](double t) { return -0.05 * t; };
            r.block([&](double) { r.sc.touchAt(true, w0); r.sc.positionAt(0.0, w0); });
            for (int k = 0; k < (int)(0.5 * SR / BLK); ++k) r.block([&](double now) { w.generate(now + 0.02); w.deliver(r.sc, now); });
            r.block([&](double now) { r.sc.touchAt(false, now - 0.005); });
            r.run(1.5);
        }
        const double t0 = r.now();
        Hand h; h.t0 = t0; h.hz = 240.0; h.frame = 1.0 / 120.0; h.pos = pos;
        r.block([&](double now) { r.sc.touchAt(true, t0); r.sc.positionAt(0.0, t0); (void)now; });
        std::vector<double> ts, hs, vs;
        const size_t a = r.out.size();
        for (int k = 0; k < (int)(1.5 * SR / BLK); ++k) {
            r.block([&](double now) { h.generate(now + 0.02); h.deliver(r.sc, now); });
            ts.push_back(r.now() - t0); hs.push_back(r.sc.hand()); vs.push_back(r.sc.rate());
        }
        jump = maxJump(r.out, a + (size_t)(0.1 * SR), r.out.size());
        lat = r.sc.latency();
        // the best delay, then the error left: what the ear hears as wrong
        double best = 1e9;
        for (double d = 0.0; d < 0.06; d += 0.00025) {
            double e = 0; int c = 0;
            for (size_t i = 0; i < ts.size(); ++i) { const double tt = ts[i] - d; if (tt < 0.1) continue; e += std::pow(hs[i] - pos(tt), 2); ++c; }
            if (c && e / c < best) { best = e / c; delay = d; }
        }
        rmsPos = std::sqrt(best);
        // the speed (smoothed over 10 ms for the readout, so it trails a little more): its own best delay
        rmsVel = 1e9;
        for (double d = 0.0; d < 0.06; d += 0.00025) {
            double ev = 0; int c = 0;
            for (size_t i = 0; i < ts.size(); ++i) { const double tt = ts[i] - d; if (tt < 0.1) continue; ev += std::pow(vs[i] - vel(tt), 2); ++c; }
            if (c) rmsVel = std::min(rmsVel, std::sqrt(ev / c));
        }
    };
    {
        double rp, rv, d, lat; float jump;
        // a baby scratch: back and forth 2.5 times a second, 0.26 s of audio deep (up to 2x speed)
        track([](double t) { return -0.13 * (1.0 - std::cos(2 * kPi * 2.5 * t)); }, [](double t) { return -0.13 * 2 * kPi * 2.5 * std::sin(2 * kPi * 2.5 * t); }, rp, rv, d, jump, lat);
        CHECK(rp < 0.0006, "hand: tracks a jittery 240 Hz touch to %.2f ms of audio (0.26 s strokes)", rp * 1000);
        CHECK(d < 0.03, "hand: %.1f ms behind the finger (jitter buffer %.1f ms)", d * 1000, lat * 1000);
        CHECK(rv < 0.08, "hand: the record's speed follows the hand smoothly (rms error %.3fx of up to 2x)", rv);
        CHECK(jump < 0.1f, "sound: no clicks through the direction changes (max step %.3f)", jump);
        // faster: 6 strokes a second, up to 3.8x, through zero speed twelve times a second
        track([](double t) { return -0.1 * (1.0 - std::cos(2 * kPi * 6.0 * t)); }, [](double t) { return -0.1 * 2 * kPi * 6.0 * std::sin(2 * kPi * 6.0 * t); }, rp, rv, d, jump, lat);
        CHECK(rp < 0.0012, "hand: fast strokes tracked to %.2f ms of audio", rp * 1000);
        CHECK(jump < 0.14f, "sound: fast direction changes stay click-free (max step %.3f)", jump);
    }
    {   // the fader: a crab (cuts every 12 ms) on a moving record never clicks, and a timed cut lands on time
        Rig r; r.run(2.0);
        r.sc.touch(true); r.sc.position(0.0); r.run(0.05);
        double p = 0; int k = 0;
        const size_t a = r.out.size();
        for (int b = 0; b < 100; ++b) r.block([&](double now) {
            p -= 1.0 * BLK / SR; r.sc.position(p);
            if ((b % 3) == 0) r.sc.faderAt((k++ & 1) ? 1.f : 0.f, now - 0.004);
        });
        CHECK(maxJump(r.out, a, r.out.size()) < 0.06f, "fader: a crab (a cut every 12 ms) never clicks (max step %.3f)", maxJump(r.out, a, r.out.size()));
        r.sc.faderAt(1.f, r.now()); r.run(0.05);
        // close the fader at a known moment (the event arrives 6 ms late): the record goes quiet right there
        const double tc = r.now() + 0.0031;
        bool sent = false;
        const size_t b0 = r.out.size(); const int64_t f0 = r.f;
        for (int b = 0; b < 30; ++b) r.block([&](double now) { p -= 1.0 * BLK / SR; r.sc.position(p); if (!sent && now >= tc + 0.006) { r.sc.faderAt(0.f, tc); sent = true; } });
        size_t quiet = r.out.size();
        for (size_t i = r.out.size(); i-- > b0;) { if (std::fabs(r.out[i]) > 0.01f) break; quiet = i; }
        const double heard = (double)(f0 + (int64_t)(quiet - b0)) / SR + kBase;
        const double want = tc + r.sc.latency() + 0.0008;              // + the 0.8 ms ramp
        CHECK(std::fabs(heard - want) < 0.0015, "fader: a late cut still lands on its timestamp (off by %.2f ms)", (heard - want) * 1000);
        r.sc.touch(false); r.run(2.0);
    }
    {   // the read head: a slow drag through zero speed is smooth (no zipper), and a held record holds still
        Rig r; r.run(2.0);
        r.sc.touch(true); r.sc.position(0.0); r.run(0.05);
        double p = 0, t = 0;
        const size_t a = r.out.size();
        for (int b = 0; b < 250; ++b) r.block([&](double) { t += (double)BLK / SR; p = -0.03 * (1.0 - std::cos(2 * kPi * 1.0 * t)); r.sc.position(p); });
        CHECK(maxJump(r.out, a, r.out.size()) < 0.03f, "sound: a slow drag (under 0.2x) has no zipper or steps (max step %.4f)", maxJump(r.out, a, r.out.size()));
        bool finite = true; for (float v : r.out) finite &= std::isfinite(v);
        CHECK(finite, "sound: always finite");
    }
    std::printf(fails ? "\n%d FAILED\n" : "\nall passed\n", fails);
    return fails != 0;
}
