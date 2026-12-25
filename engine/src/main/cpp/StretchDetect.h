// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
// What the pitch and time engine needs to know about a sound before it moves it: where the hits are (to the
// sample, near enough) and what kind of material it is. Offline (worker thread), header-only, Android-free.
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <vector>

#include "StretchFft.h"

namespace stretch {

/** Read-only view of interleaved audio. Frames outside it read as silence. */
struct Source {
    const float* data = nullptr;
    int64_t frames = 0;
    int channels = 1, sampleRate = 48000;

    /** Copy [from, from + n) into l / r (mono copies to both). */
    void read(int64_t from, int n, float* l, float* r) const {
        int i = 0;
        for (; i < n && from + i < 0; ++i) l[i] = r[i] = 0.f;
        const int end = (int)std::clamp<int64_t>(frames - from, i, n);
        if (channels == 1) for (; i < end; ++i) l[i] = r[i] = data[from + i];
        else for (; i < end; ++i) { l[i] = data[(from + i) * 2]; r[i] = data[(from + i) * 2 + 1]; }
        for (; i < n; ++i) l[i] = r[i] = 0.f;
    }
    /** One channel for analysis. Weighted unevenly, so a wide out-of-phase sound doesn't cancel to nothing. */
    void readMono(int64_t from, int n, float* m) const {
        int i = 0;
        for (; i < n && from + i < 0; ++i) m[i] = 0.f;
        const int end = (int)std::clamp<int64_t>(frames - from, i, n);
        if (channels == 1) for (; i < end; ++i) m[i] = data[from + i];
        else for (; i < end; ++i) m[i] = 0.6f * data[(from + i) * 2] + 0.4f * data[(from + i) * 2 + 1];
        for (; i < n; ++i) m[i] = 0.f;
    }
};

struct Onset { int64_t frame; float strength; };   // strength: mean rise over the bands, in octaves of level

inline int pow2Near(double x) { int n = 64; while (n * 1.4142 < x) n *= 2; return n; }

/**
 * Hits, in order. The level of 20 log-spaced bands is compared with a moment earlier (a rise counts, a fall
 * doesn't; the band's neighbours count too, so vibrato isn't a hit), the peaks of that are picked,
 * and each one is then placed in the waveform itself, at the foot of its attack.
 */
class OnsetDetector {
public:
    static constexpr int kBands = 20;

    std::vector<Onset> run(const Source& s) {
        std::vector<Onset> out;
        const double sr = s.sampleRate;
        const int n = pow2Near(0.021 * sr), hop = n / 4, half = n / 2;
        mHopSec = hop / sr;
        const int64_t nf = s.frames / hop + 2;
        mFlux.assign((size_t)nf, 0.f);
        if (s.frames < n / 2) return out;
        Fft fft(n);
        std::vector<float> win((size_t)n), re((size_t)n), im((size_t)n);
        for (int i = 0; i < n; ++i) win[(size_t)i] = (float)(0.5 - 0.5 * std::cos(2 * kPi * i / n));
        int edge[kBands + 1];
        const double top = std::min(16000.0, sr * 0.45);
        for (int b = 0; b <= kBands; ++b) edge[b] = b == 0 ? 0 : (int)std::lround(100.0 * std::pow(top / 100.0, (double)(b - 1) / (kBands - 1)) * n / sr);
        for (int b = 1; b <= kBands; ++b) edge[b] = std::min(half, std::max(edge[b], edge[b - 1] + (b == 1 ? 2 : 1)));

        std::vector<float> e((size_t)nf * kBands, 0.f);
        float loud = 0.f;
        for (int64_t f = 0; f < nf; f += 2) {                       // two real frames per transform
            s.readMono(f * hop - half, n, re.data()); s.readMono((f + 1) * hop - half, n, im.data());
            for (int i = 0; i < n; ++i) { re[(size_t)i] *= win[(size_t)i]; im[(size_t)i] *= win[(size_t)i]; }
            fft.forward(re.data(), im.data());
            for (int b = 0; b < kBands; ++b) {
                float ea = 0.f, eb = 0.f;
                for (int k = edge[b]; k < edge[b + 1]; ++k) {
                    const int m = (n - k) & (n - 1);
                    const float ar = re[(size_t)k] + re[(size_t)m], ai = im[(size_t)k] - im[(size_t)m], br = im[(size_t)k] + im[(size_t)m], bi = re[(size_t)m] - re[(size_t)k];
                    ea += ar * ar + ai * ai; eb += br * br + bi * bi;
                }
                e[(size_t)(f * kBands + b)] = ea;
                if (f + 1 < nf) e[(size_t)((f + 1) * kBands + b)] = eb;
                loud = std::max(loud, std::max(ea, eb));
            }
        }
        if (!(loud > 1e-9f)) return out;
        const float floor = loud * 3e-5f;
        for (auto& v : e) v = 0.5f * std::log2(v + floor);
        for (int64_t f = 1; f < nf; ++f) {
            // against the loudest of the last 25 ms, so the separate pulses of a bass note aren't hits
            const float* cur = &e[(size_t)(f * kBands)];
            float old[kBands];
            std::fill(old, old + kBands, f < 2 ? std::log2(floor) * 0.5f : -1e9f);
            for (int64_t j = f - 2; j >= std::max<int64_t>(0, f - 5); --j)
                for (int b = 0; b < kBands; ++b) old[b] = std::max(old[b], e[(size_t)(j * kBands + b)]);
            float sum = 0.f;
            for (int b = 0; b < kBands; ++b) {
                float p = old[b];
                if (b > 0) p = std::max(p, old[b - 1] - 0.5f);
                if (b < kBands - 1) p = std::max(p, old[b + 1] - 0.5f);
                sum += std::max(0.f, cur[b] - p);
            }
            mFlux[(size_t)f] = sum / kBands;
        }
        const int near = std::max(1, (int)(0.025 / mHopSec)), wide = std::max(4, (int)(0.12 / mHopSec));
        for (int64_t f = 0; f < nf; ++f) {
            const float v = mFlux[(size_t)f];
            if (v < 0.25f) continue;
            bool peak = true;
            for (int64_t j = std::max<int64_t>(0, f - near); j <= std::min(nf - 1, f + near) && peak; ++j)
                peak = mFlux[(size_t)j] < v || (mFlux[(size_t)j] == v && j >= f);
            if (!peak) continue;
            float mean = 0.f; int cnt = 0;
            for (int64_t j = std::max<int64_t>(0, f - wide); j <= std::min(nf - 1, f + wide); ++j) { mean += mFlux[(size_t)j]; ++cnt; }
            mean /= (float)cnt;
            if (v < 1.6f * mean + 0.08f) continue;
            const int64_t at = place(s, f * hop, n);
            if (!out.empty() && at - out.back().frame < (int64_t)(0.028 * sr)) {
                if (v > out.back().strength) out.back() = {at, v};
                continue;
            }
            out.push_back({at, v});
        }
        return out;
    }

private:
    /** The attack's foot near [around]: the sharpest rise in short-time energy, then back to where it leaves the level before it. */
    int64_t place(const Source& s, int64_t around, int n) {
        const int pre = n, post = n / 2, len = pre + post;
        const int fwd = std::max(8, (int)(0.003 * s.sampleRate)), back = std::max(16, (int)(0.008 * s.sampleRate));
        const int64_t base = around - pre;
        mBuf.resize((size_t)(len + 1)); mCum.assign((size_t)(len + 1), 0.0);
        s.readMono(base - 1, len + 1, mBuf.data());
        for (int i = 0; i < len; ++i) {
            const float x = mBuf[(size_t)(i + 1)], d = x - 0.95f * mBuf[(size_t)i];
            mCum[(size_t)(i + 1)] = mCum[(size_t)i] + (double)(d * d + 0.02f * x * x);
        }
        const double all = mCum[(size_t)len] / len + 1e-14;
        double best = -1; int bi = pre;
        for (int i = back; i + fwd <= len; ++i) {
            const double f = (mCum[(size_t)(i + fwd)] - mCum[(size_t)i]) / fwd, b = (mCum[(size_t)i] - mCum[(size_t)(i - back)]) / back;
            const double score = f / (b + 0.02 * all) * std::sqrt(f);
            if (score > best) { best = score; bi = i; }
        }
        // back up over the first soft samples of the attack
        const double before = (mCum[(size_t)bi] - mCum[(size_t)(bi - back)]) / back, after = (mCum[(size_t)(bi + fwd)] - mCum[(size_t)bi]) / fwd;
        const int q = std::max(4, fwd / 6), lo = std::max(q, bi - back);
        while (bi > lo && (mCum[(size_t)bi] - mCum[(size_t)(bi - q)]) / q > before + 0.03 * after) --bi;
        return std::clamp<int64_t>(base + bi, 0, s.frames - 1);
    }

    double mHopSec = 0.005;
    std::vector<float> mFlux, mBuf;
    std::vector<double> mCum;
};

/** What AUTO goes by. */
struct Content {
    float hitRate = 0.f;      // strong hits a second
    float sustain = 1.f;      // 0..1: how much of a hit's level is still there before the next one
    float punch = 0.f;        // 0..1: how many of them are loudest right at the start (a drum), rather than swelling (a syllable)
    float tonal = 0.f;        // 0..1: how much of the energy sits in narrow, steady peaks
    float periodic = 0.f;     // 0..1: how much of it is one repeating pitch (a voice, a bass, a lead)
    float glide = 0.f;        // semitones a second that pitch moves, typically (voices slide, instruments step)
};

inline Content describe(const Source& s, const std::vector<Onset>& on) {
    Content c;
    const double sr = s.sampleRate, secs = s.frames / sr;
    int strong = 0;
    for (const auto& o : on) strong += o.strength > 0.9f && o.frame > (int64_t)(0.03 * sr);   // every slice starts with one: not counted
    c.hitRate = (float)(strong / std::max(1.0, secs));

    // Between hits: the quietest 15 ms against the loudest, weighted by the loudest. Drums fall away, a chord holds.
    {
        const int block = std::max(16, (int)(0.015 * sr));
        std::vector<float> m((size_t)block);
        double sum = 0, weight = 0, front = 0;
        for (size_t i = 0; i <= on.size(); ++i) {
            const int64_t from = i == 0 ? 0 : on[i - 1].frame, to = i < on.size() ? on[i].frame : s.frames;
            if (to - from < 4 * block) continue;
            double hi = 0, lo = 1e30; int64_t top = from;
            for (int64_t f = from; f + block <= to; f += block) {
                s.readMono(f, block, m.data());
                double e = 0; for (float v : m) e += (double)v * v;
                if (e > hi) { hi = e; top = f; }
                lo = std::min(lo, e);
            }
            sum += std::sqrt(lo); weight += std::sqrt(hi);
            if (top - from <= block) front += std::sqrt(hi);
        }
        if (weight > 1e-6) { c.sustain = (float)(sum / weight); c.punch = (float)(front / weight); }
    }

    // Up to 48 windows spread over the sound: long enough to tell a held note from noise.
    const int n = pow2Near(0.085 * sr), half = n / 2;
    if (s.frames < n / 2) return c;
    Fft fft(n);
    std::vector<float> re((size_t)n), im((size_t)n), pw((size_t)half + 1);
    const int count = (int)std::clamp<int64_t>(2 * s.frames / n, 1, 48);
    double wSum = 0, tSum = 0, pSum = 0;
    std::vector<float> glides;
    const int step = (int)(0.02 * sr);
    for (int w = 0; w < count; ++w) {
        const int64_t at = count == 1 ? (s.frames - n) / 2 : (int64_t)((double)(s.frames - n) * w / (count - 1));
        float lagAt[2] = {0.f, 0.f}, conf = 0.f;
        for (int part = 0; part < 2; ++part) {                       // the same place twice, 20 ms apart: does the pitch move?
            s.readMono(at + part * step, n, re.data());
            double en = 0;
            for (int i = 0; i < n; ++i) { re[(size_t)i] *= (float)(0.5 - 0.5 * std::cos(2 * kPi * i / n)); im[(size_t)i] = 0.f; en += re[(size_t)i] * re[(size_t)i]; }
            if (en < 1e-7 * n) break;
            fft.forward(re.data(), im.data());
            double tot = 1e-12, narrow = 0;
            const int hi = (int)std::min<double>(half - 3, 8000.0 * n / sr), lo = std::max(3, (int)(50.0 * n / sr));
            for (int k = 0; k <= half; ++k) pw[(size_t)k] = re[(size_t)k] * re[(size_t)k] + im[(size_t)k] * im[(size_t)k];
            if (part == 0) {
                for (int k = lo; k < hi; ++k) tot += pw[(size_t)k];
                for (int k = lo; k < hi; ++k) {
                    const float v = pw[(size_t)k];
                    if (v <= pw[(size_t)k - 1] || v < pw[(size_t)k + 1]) continue;
                    // a held partial is a Hann main lobe: next to nothing 3 bins away
                    if (v > 30.f * std::max(pw[(size_t)k - 3], pw[(size_t)k + 3])) narrow += v + pw[(size_t)k - 1] + pw[(size_t)k + 1];
                }
                const double weight = std::sqrt(en);
                wSum += weight; tSum += weight * std::min(1.0, narrow / tot);
            }
            // autocorrelation from the power spectrum, corrected for the window
            for (int k = 0; k <= half; ++k) {
                const double hz = k * sr / n, roll = hz < 60 ? 0.0 : hz > 2500 ? 0.0 : 1.0;
                re[(size_t)k] = (float)(pw[(size_t)k] * roll); im[(size_t)k] = 0.f;
                if (k > 0 && k < half) { re[(size_t)(n - k)] = re[(size_t)k]; im[(size_t)(n - k)] = 0.f; }
            }
            fft.forward(re.data(), im.data());
            const int l0 = (int)(sr / 900), l1 = std::min(half - 2, (int)(sr / 70));
            const double r0 = re[0] + 1e-20;
            auto norm = [&](int l) { const double x = (double)l / n; const double wa = (1 - x) * (2.0 / 3 + std::cos(2 * kPi * x) / 3) + std::sin(2 * kPi * x) / (2 * kPi); return re[(size_t)l] / (r0 * std::max(0.2, wa)); };
            double bv = 0; int bl = 0;
            for (int l = l0; l < l1; ++l) { const double v = norm(l); if (v > bv && v >= norm(l - 1) && v >= norm(l + 1)) { bv = v; bl = l; } }
            for (int l = l0; l < bl; ++l) { const double v = norm(l); if (v > 0.93 * bv && v >= norm(l - 1) && v >= norm(l + 1)) { bl = l; break; } }
            if (part == 0) { conf = (float)std::min(1.0, bv); pSum += std::sqrt(en) * conf; }
            if (bl > 0) {
                const double a = norm(bl - 1), b = norm(bl), d = norm(bl + 1), den = a - 2 * b + d;
                lagAt[part] = (float)(bl + (std::fabs(den) > 1e-12 ? 0.5 * (a - d) / den : 0.0));
            }
        }
        if (conf > 0.8f && lagAt[0] > 0 && lagAt[1] > 0) {
            const float g = std::fabs(12.f * std::log2(lagAt[0] / lagAt[1])) / 0.02f;
            if (g < 100.f) glides.push_back(g);
        }
    }
    if (wSum > 0) { c.tonal = (float)(tSum / wSum); c.periodic = (float)(pSum / wSum); }
    if (glides.size() >= 2) { std::nth_element(glides.begin(), glides.begin() + (ptrdiff_t)(glides.size() / 2), glides.end()); c.glide = glides[glides.size() / 2]; }
    return c;
}

/**
 * Does a window twice as long see this sound more sharply? The number of bins the energy is spread over stays put
 * for held notes when the window doubles, and doubles with it for vibrato, slides and noise. Returns about 1 for a
 * held chord, towards 2 for anything on the move.
 */
inline float smear(const Source& s) {
    const int n = pow2Near(0.17 * s.sampleRate);
    if (s.frames < 2 * (int64_t)n) return 2.f;
    Fft lng(n), sht(n / 2);
    std::vector<float> re((size_t)n), im((size_t)n), x((size_t)n);
    const int count = (int)std::clamp<int64_t>(s.frames / n, 1, 16);
    const int top[2] = {(int)(5000.0 * n / s.sampleRate), (int)(2500.0 * n / s.sampleRate)};
    double num = 0, den = 0;
    for (int w = 0; w < count; ++w) {
        s.readMono((int64_t)((double)(s.frames - n) * w / std::max(1, count - 1)), n, x.data());
        double spread[2] = {0, 0}, level = 0;
        for (int j = 0; j < 2; ++j) {
            const int m = j == 0 ? n : n / 2, off = (n - m) / 2;
            for (int i = 0; i < m; ++i) { re[(size_t)i] = x[(size_t)(off + i)] * (float)(0.5 - 0.5 * std::cos(2 * kPi * i / m)); im[(size_t)i] = 0.f; }
            (j == 0 ? lng : sht).forward(re.data(), im.data());
            double a = 0, b = 1e-20;
            for (int k = 2; k < top[j]; ++k) { const double p = (double)re[(size_t)k] * re[(size_t)k] + (double)im[(size_t)k] * im[(size_t)k]; a += std::sqrt(p); b += p; }
            spread[j] = a * a / b;
            if (j == 1) level = std::sqrt(b);
        }
        num += level * spread[0]; den += level * spread[1];
    }
    return den > 0 ? (float)(num / den) : 2.f;
}

} // namespace stretch
