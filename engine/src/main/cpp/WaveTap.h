// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
// The synth display's tap: what the newest note sounds like just before its drive + filter ("pre") and what
// leaves the voice ("post"), with the oscillator's own phase beside every sample. The audio thread writes
// three lock-free rings; the UI thread cuts out exactly one stretch of whole cycles, so the picture stands
// still at any pitch, through glides and vibrato, without guessing at zero crossings.
//
// Audio thread: begin / write / end (relaxed stores, no allocation, no locks). Any other single thread: read().
// Header-only and Android-free: tested in engine/src/test/cpp/wavetap_test.cpp.
#include <algorithm>
#include <array>
#include <atomic>
#include <cmath>
#include <cstdint>

namespace wavetap {

constexpr int kPoints = 1024;        // one picture: this many points over the window (256 harmonics fit)

/** One picture of the wave. `cycles` periods of oscillator 1 (2 normally; more when a part sits octaves lower). */
struct Picture {
    float pre[kPoints] = {}, post[kPoints] = {};
    float hz = 0.f;                  // the newest note's pitch as it sounds now (oscillator 1)
    float cycles = 2.f;
    float peakPre = 0.f, peakPost = 0.f;
};

class WaveTap {
public:
    static constexpr uint32_t kRing = 16384;      // power of two: two 24 Hz cycles and the one before, at 48 kHz
    static constexpr int kGuard = 2048;           // the reader keeps this far from the end the writer is reusing

    // ---- audio thread ----
    /** Start a block of n samples (silent until written). `spans`: how many half-speed cycles make one window (1, 2 or 4). */
    void begin(int n, int spans) {
        mBase = mWrite.load(std::memory_order_relaxed);
        if (spans != mSpans) { mSpans = spans; mCount = 0; }
        mSpansOut.store(spans, std::memory_order_relaxed);
        for (int i = 0; i < n; ++i) put(i, 0.f, 0.f, -1.f);
    }
    /** Sample i of the block. `halfPhase`: the phase of a wave an octave under oscillator 1 (0..1 = two cycles). */
    void write(int i, float pre, float post, float halfPhase) {
        if (halfPhase < mLast - 0.5f) mCount = (mCount + 1) % mSpans;
        mLast = halfPhase;
        put(i, pre, post, ((float)mCount + halfPhase) / (float)mSpans);
    }
    /** Swap in the finished output for sample i (the chorus runs after the voices). */
    void replacePost(int i, float post) { mPost[idx(mBase + (uint32_t)i)].store(post, std::memory_order_relaxed); }
    void end(int n) { mWrite.store(mBase + (uint32_t)n, std::memory_order_release); }
    /** Nothing to show for n samples (no synth in focus). */
    void silence(int n) { begin(n, mSpans); end(n); }

    // ---- the reading thread ----
    /**
     * The newest whole window, resampled to kPoints. False when there isn't one (silent, or the note only just
     * started). `follow`: line it up with the picture already in `p` instead of the oscillator's phase, for
     * sounds that wander against it (the sung vowels, a chorus).
     */
    bool read(Picture& p, float sr, bool follow) const {
        const uint32_t w = mWrite.load(std::memory_order_acquire);
        const int n = (int)std::min(w, kRing - (uint32_t)kGuard);
        const uint32_t o = w - (uint32_t)n;
        auto ph = [&](int i) { return mPhase[idx(o + (uint32_t)i)].load(std::memory_order_relaxed); };
        // Walk back to the newest wrap, then to the one before it. The phase must climb evenly in between:
        // a jump means another note took over there, and nothing across a jump is one wave.
        double end = -1.0, start = -1.0;
        for (int i = n - 1; i >= 1 && start < 0.0; --i) {
            const float a = ph(i - 1), b = ph(i);
            if (a < 0.f || b < 0.f) {
                if (end >= 0.0 && b >= 0.f && b < 0.02f) start = i;         // the note's own first sample
                else end = -1.0;
                continue;
            }
            if (b >= a) { if (b - a > kMaxStep) end = -1.0; continue; }
            const float step = b + 1.f - a;
            if (step > kMaxStep) { if (end >= 0.0 && b < 0.02f) start = i; else end = -1.0; continue; }
            const double at = i - (double)(b / std::max(step, 1e-9f)) + 1.0;   // where the phase passed 0 (it's stored after its sample)
            if (end < 0.0) end = at; else start = at;
        }
        if (end < 0.0 || start < 0.0) return false;
        const double len = end - start;
        if (len < 8.0 || (double)n - end > len + kGuard) return false;          // too short to mean anything / long gone
        if (follow) {
            const double shift = bestShift(p, o, start, len);
            if (start - shift >= 1.0) start -= shift;
        }
        cut(p, o, n, start, len, !follow);
        const int spans = mSpansOut.load(std::memory_order_relaxed);
        p.cycles = 2.f * (float)spans;
        p.hz = (float)(p.cycles * sr / len);
        return true;
    }

private:
    static constexpr float kMaxStep = 0.26f;      // the phase never moves further than this in a sample (0.49 / 2)
    static uint32_t idx(uint32_t i) { return i & (kRing - 1); }
    void put(int i, float pre, float post, float phase) {
        const uint32_t k = idx(mBase + (uint32_t)i);
        mPre[k].store(pre, std::memory_order_relaxed);
        mPost[k].store(post, std::memory_order_relaxed);
        mPhase[k].store(phase, std::memory_order_relaxed);
    }
    using Ring = std::array<std::atomic<float>, kRing>;
    /** Ring r at a fractional position (4-point Hermite), clamped to the n samples that can be read. */
    static float at(const Ring& r, uint32_t o, int n, double t) {
        const int i = (int)std::floor(t); const float f = (float)(t - i);
        auto s = [&](int k) { return r[idx(o + (uint32_t)std::clamp(k, 0, n - 1))].load(std::memory_order_relaxed); };
        const float xm = s(i - 1), x0 = s(i), x1 = s(i + 1), x2 = s(i + 2);
        const float c = (x1 - xm) * 0.5f, v = x0 - x1, w = c + v, a = w + v + (x2 - x0) * 0.5f, b = w + a;
        return ((a * f - b) * f + c) * f + x0;
    }
    /**
     * Resample [start, start + len) to kPoints. Each point is placed by the oscillator's phase, not by time, so a note that
     * bends inside the window (vibrato, a glide) still lands every corner in the same place.
     */
    void cut(Picture& p, uint32_t o, int n, double start, double len, bool byPhase) const {
        const double step = len / kPoints;
        p.peakPre = p.peakPost = 0.f;
        // a low note has more samples than points: average them, so nothing above the picture's top harmonic folds back
        const int box = std::max(1, (int)std::ceil(step));
        auto ph = [&](int i) { return mPhase[idx(o + (uint32_t)i)].load(std::memory_order_relaxed); };
        const int last = std::min(n - 1, (int)std::ceil(start + len) + 1);
        int j = std::max(1, (int)std::floor(start));     // the stored phase at j - 1 belongs to sample j
        double t = start;
        for (int i = 0; i < kPoints; ++i) {
            if (byPhase) {
                const float q = (float)i / kPoints;
                while (j < last && ((double)j < start || (ph(j) < q && ph(j) >= ph(j - 1)))) ++j;
                const float a = ph(j - 1), c = ph(j), b = c < a ? c + 1.f : c;   // the last step runs over the wrap
                if (i > 0 && b > a && b - a < kMaxStep) t = j + (double)((q - a) / (b - a));
                else t = start + step * i;
                t = std::clamp(t, start + step * i - 0.1 * len, start + step * i + 0.1 * len);
            } else t = start + step * i;
            float a = 0.f, b = 0.f;
            for (int k = 0; k < box; ++k) {
                const double u = t + step * ((k + 0.5) / box - 0.5);
                a += at(mPre, o, n, u); b += at(mPost, o, n, u);
            }
            p.pre[i] = a / (float)box; p.post[i] = b / (float)box;
            p.peakPre = std::max(p.peakPre, std::fabs(p.pre[i])); p.peakPost = std::max(p.peakPost, std::fabs(p.post[i]));
        }
    }
    /** How far back (in samples, up to half a window) the wave looks most like the picture in p: coarse, then fine. */
    double bestShift(const Picture& p, uint32_t o, double start, double len) const {
        if (p.peakPost < 1e-5f) return 0.0;
        constexpr int kPts = 128, kShifts = 64;
        auto score = [&](double back) {
            float dot = 0.f, e = 1e-9f;
            for (int i = 0; i < kPts; ++i) {
                const double t = start - back + len * i / kPts;
                if (t < 0.0) return -1e9f;
                const float x = mPost[idx(o + (uint32_t)t)].load(std::memory_order_relaxed);
                dot += x * p.post[i * (kPoints / kPts)]; e += x * x;
            }
            return dot / std::sqrt(e);
        };
        const double stepB = 0.5 * len / kShifts;
        double best = 0.0; float top = -1e30f;
        for (int s = 0; s < kShifts; ++s) { const float c = score(stepB * s); if (c > top) { top = c; best = stepB * s; } }
        const double around = best;
        for (int s = -4; s <= 4; ++s) { const double back = std::max(0.0, around + stepB * s / 4); const float c = score(back); if (c > top) { top = c; best = back; } }
        return best;
    }

    Ring mPre{}, mPost{}, mPhase{};
    std::atomic<uint32_t> mWrite{0};
    std::atomic<int> mSpansOut{1};
    // audio thread only
    uint32_t mBase = 0;
    int mSpans = 1, mCount = 0;
    float mLast = 0.f;
};

}  // namespace wavetap
