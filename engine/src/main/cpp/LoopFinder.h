// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
// Finds the loop inside a slice that you can't hear (SAMPLE → LOOP → FIND). Offline: it allocates and may
// take a few tens of ms, so it must never run on the audio thread.
//
//   1. The steady part: the longest stretch whose level stays put (past the attack, before the decay).
//      A slice without one (drums, a chopped break) keeps its rhythm: the whole slice is the loop.
//   2. For a set of loop ends in its last part, compare the wave around each with the wave around every
//      possible loop start (normalised cross-correlation at ~8 kHz). A good match is also a whole number
//      of pitch periods long. Long loops at an even level win between equal matches.
//   3. The winner is lined up to the exact frame at the full rate, then slid along to where the two
//      sides differ least.
// The score is that match at the full rate, 0 … 1: about 0.95 and up joins without a crossfade.

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <vector>

namespace loopfinder {

struct Loop { int64_t start = 0, end = 0; float score = -1.f; };

namespace detail {
// Normalised correlation of n points of x and y, times how equal their levels are.
inline float match(const float* x, const float* y, int n) {
    double xy = 0, xx = 1e-9, yy = 1e-9;
    for (int i = 0; i < n; ++i) { xy += (double)x[i] * y[i]; xx += (double)x[i] * x[i]; yy += (double)y[i] * y[i]; }
    return (float)(xy / std::sqrt(xx * yy) * std::sqrt(std::min(xx, yy) / std::max(xx, yy)));
}
}  // namespace detail

/** The most seamless loop in [from, to) of interleaved audio (to <= from: to the end). score < 0: too short. */
inline Loop find(const float* data, int64_t frames, int channels, int rate, int64_t from, int64_t to) {
    Loop out;
    if (!data || channels < 1 || rate < 1000) return out;
    from = std::clamp<int64_t>(from, 0, frames);
    if (to <= from || to > frames) to = frames;
    const int64_t n = to - from;
    if (n < rate / 50) return out;                                             // under 20 ms
    out.start = from; out.end = to;

    std::vector<float> m((size_t)n);                                           // mono
    for (int64_t i = 0; i < n; ++i) { float s = 0.f; for (int c = 0; c < channels; ++c) s += data[(from + i) * channels + c]; m[(size_t)i] = s / (float)channels; }

    // ---- 1. the steady part, in 20 ms windows every 10 ms ----
    const int64_t hop = std::max<int64_t>(1, rate / 100);
    std::vector<float> db;
    for (int64_t i = 0; i + 2 * hop <= n; i += hop) {
        double s = 0; for (int64_t k = i; k < i + 2 * hop; ++k) s += (double)m[(size_t)k] * m[(size_t)k];
        db.push_back((float)(10.0 * std::log10(s / (double)(2 * hop) + 1e-12)));
    }
    const int nf = (int)db.size();
    if (nf < 4) { out.score = 0.f; return out; }
    const float loudest = *std::max_element(db.begin(), db.end());
    if (loudest < -70.f) { out.score = 0.f; return out; }
    int si = 0, sj = 0;
    const int enough = std::max(8, nf / 5);
    for (float spread : {3.f, 6.f}) {
        for (int i = 0; i < nf; ++i) {                                         // the longest run within `spread` dB from i
            if (db[(size_t)i] < loudest - 24.f) continue;
            float lo = db[(size_t)i], hi = lo;
            int j = i;
            while (j < nf && db[(size_t)j] >= loudest - 24.f) {
                const float l2 = std::min(lo, db[(size_t)j]), h2 = std::max(hi, db[(size_t)j]);
                if (h2 - l2 > spread) break;
                lo = l2; hi = h2; ++j;
            }
            if (j - i > sj - si) { si = i; sj = j; }
        }
        if (sj - si >= std::max(enough, nf / 2)) break;                        // most of the slice: no need to be looser
    }

    const int64_t minWin = std::max<int64_t>(32, rate / 50);
    const auto wholeSlice = [&] {                                              // judged by its own seam, and never called seamless
        const int k = (int)std::min<int64_t>(minWin, n / 2);
        out.start = from; out.end = to;
        const int64_t lead = std::min<int64_t>(from, k);                       // what comes before the start against what comes before the end
        float s = 0.f;
        if (lead >= 32) {
            std::vector<float> x((size_t)lead), y((size_t)lead);
            for (int64_t i = 0; i < lead; ++i) { float v = 0.f; for (int c = 0; c < channels; ++c) v += data[(from - lead + i) * channels + c]; x[(size_t)i] = v; y[(size_t)i] = m[(size_t)(n - lead + i)]; }
            s = std::max(0.f, detail::match(x.data(), y.data(), (int)lead));
        }
        out.score = 0.3f * s;
        return out;
    };
    if (sj - si < enough) return wholeSlice();

    // ---- 2. starts against ends, thinned to ~8 kHz ----
    const int D = std::max(1, (int)std::lround(rate / 8000.0));
    int64_t r0 = si * hop, r1 = std::min<int64_t>(n, (sj - 1) * hop + 2 * hop);
    r1 = std::min<int64_t>(r1, r0 + (int64_t)rate * 20);                       // 20 s is loop enough
    const int nd = (int)((r1 - r0) / D);
    std::vector<float> d((size_t)nd);
    for (int i = 0; i < nd; ++i) { float s = 0.f; for (int k = 0; k < D; ++k) s += m[(size_t)(r0 + (int64_t)i * D + k)]; d[(size_t)i] = s; }
    const int fs = rate / D;
    const int half = std::clamp(fs / 80, 8, std::max(8, nd / 8));              // compares ±12.5 ms round the join
    const int W = 2 * half;
    const int least = std::clamp(nd / 4, fs / 33, std::max(fs / 33, fs / 4));  // no shorter than 30 … 250 ms
    if (nd < least + 2 * W) return wholeSlice();
    std::vector<double> e2((size_t)nd + 1, 0.0);
    for (int i = 0; i < nd; ++i) e2[(size_t)i + 1] = e2[(size_t)i] + (double)d[(size_t)i] * d[(size_t)i];
    float best = -1.f; int ba = 0, bb = 0;
    const int bLo = std::max(least + half, half + (nd - W) * 11 / 20), bHi = nd - half, tries = 24;
    for (int t = 0; t < tries; ++t) {
        const int b = bHi - (int)((int64_t)(bHi - bLo) * t / (tries - 1));
        const float* y = d.data() + b - half;
        const double yy = e2[(size_t)(b + half)] - e2[(size_t)(b - half)] + 1e-9;
        for (int a = half; a + least <= b; ++a) {
            const float* x = d.data() + a - half;
            const double xx = e2[(size_t)(a + half)] - e2[(size_t)(a - half)] + 1e-9;
            const double lv = std::min(xx, yy) / std::max(xx, yy);
            if (lv < 0.5) continue;                                            // more than 3 dB apart: that would pump
            float xy = 0.f;
            for (int i = 0; i < W; ++i) xy += x[i] * y[i];
            const float len = (float)(b - a) / (float)nd;
            const float s = (float)((double)xy / std::sqrt(xx * yy) * std::sqrt(lv)) + 0.08f * len + 0.04f * std::min(1.f, (float)(b - a) / (float)fs);
            if (s > best) { best = s; ba = a; bb = b; }
        }
    }
    if (best <= 0.f) return wholeSlice();

    // ---- 3. to the frame ----
    const int64_t a0 = r0 + (int64_t)ba * D, b0 = r0 + (int64_t)bb * D;
    const int64_t h = std::min<int64_t>({(int64_t)half * D, a0 - 2 * D, n - b0 - 2 * D});
    if (h < 16) return wholeSlice();
    float top = -2.f; int64_t b1 = b0;
    for (int64_t k = -2 * D; k <= 2 * D; ++k) {
        const float s = detail::match(m.data() + a0 - h, m.data() + b0 + k - h, (int)(2 * h));
        if (s > top) { top = s; b1 = b0 + k; }
    }
    if (top < 0.5f) return wholeSlice();                                       // nothing in it repeats: keep the phrase
    // the same loop starting a little earlier or later (up to half the window): where do the sides touch closest?
    double least2 = 1e30; int64_t shift = 0;
    for (int64_t k = -h / 2; k <= h / 2; ++k) {
        double s = 0;
        for (int64_t i = -6; i < 6; ++i) { const double q = m[(size_t)(a0 + k + i)] - m[(size_t)(b1 + k + i)]; s += q * q; }
        if (s < least2) { least2 = s; shift = k; }
    }
    out.start = from + a0 + shift; out.end = from + b1 + shift;
    out.score = std::clamp(top, 0.f, 1.f);
    return out;
}

}  // namespace loopfinder
