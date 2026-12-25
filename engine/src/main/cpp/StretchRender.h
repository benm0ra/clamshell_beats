// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
// The modern pitch and time renderers: BEATS, TONES, VOCAL, TEXTURE. Offline, header-only, Android-free.
//
// Every one of them works the same way round. The sound is stretched by alpha = pitch / tempo with its pitch
// untouched (the "mid" signal), then read back `pitch` times faster through a band-limited windowed sinc. Mid
// is streamed block by block into the resampler, never held whole, so a ten-minute song needs no extra memory
// beyond its result.
//
// Time is mapped piecewise between onsets. An onset at input frame b always lands at b * alpha in mid (so at
// b / tempo in the result), the sound just around it runs at its own speed, and only what lies between is
// stretched. Each stretch between two onsets is rendered on its own and joined 2 ms before the next attack, so
// nothing of an attack leaks out early and none is heard twice.
#include <algorithm>
#include <bit>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <vector>

#include "StretchDetect.h"
#include "StretchFft.h"

namespace stretch {

/** Asked now and then during a render; true stops it (the result is then empty). */
struct Cancel {
    bool (*ask)(void*) = nullptr;
    void* ctx = nullptr;
    bool operator()() const { return ask && ask(ctx); }
};

/** True for NaN and infinity. By bits: the engine is built with -ffast-math, where std::isfinite is always true. */
inline bool notFinite(float v) { return (std::bit_cast<uint32_t>(v) & 0x7f800000u) == 0x7f800000u; }

// ------------------------------------------------------------------ band-limited resampling

/** Kaiser-windowed sinc, 20 zero crossings a side, tabulated at 256 phases and interpolated between them. */
class Sinc {
public:
    static constexpr int kPhases = 256;
    explicit Sinc(double ratio) {
        const double down = std::max(1.0, ratio);           // reading faster: lower the cutoff so nothing folds back
        mHalf = (int)std::ceil(20.0 * down);
        const double fc = 0.96 / down, beta = 9.0, i0b = bessel(beta);
        mTab.resize((size_t)((kPhases + 1) * 2 * mHalf));
        for (int p = 0; p <= kPhases; ++p) {
            float* t = &mTab[(size_t)(p * 2 * mHalf)];
            double sum = 0;
            for (int i = 0; i < 2 * mHalf; ++i) {
                const double x = i - (mHalf - 1) - (double)p / kPhases, u = x / mHalf;
                const double w = std::fabs(u) < 1 ? bessel(beta * std::sqrt(1 - u * u)) / i0b : 0.0;
                const double a = kPi * fc * x;
                const double v = (std::fabs(a) < 1e-9 ? 1.0 : std::sin(a) / a) * w;
                t[i] = (float)v; sum += v;
            }
            for (int i = 0; i < 2 * mHalf; ++i) t[i] = (float)(t[i] / sum);
        }
    }
    int half() const { return mHalf; }

    /** l / r point at the sample at floor(position); [-half+1, +half] around it must be readable. */
    void at(const float* __restrict l, const float* __restrict r, double frac, float& outL, float& outR) {
        const double p = frac * kPhases;
        const int i = std::min(kPhases - 1, (int)p);
        const float t = (float)(p - i);
        const int n = 2 * mHalf;
        const float *__restrict a = &mTab[(size_t)(i * n)], *__restrict b = a + n;
        l -= mHalf - 1; r -= mHalf - 1;
        // eight running sums, so it vectorises with or without -ffast-math
        float sl[8] = {}, sr[8] = {};
        int k = 0;
        for (; k + 8 <= n; k += 8)
            for (int j = 0; j < 8; ++j) { const float c = a[k + j] + t * (b[k + j] - a[k + j]); sl[j] += c * l[k + j]; sr[j] += c * r[k + j]; }
        for (; k < n; ++k) { const float c = a[k] + t * (b[k] - a[k]); sl[0] += c * l[k]; sr[0] += c * r[k]; }
        outL = outR = 0.f;
        for (int j = 0; j < 8; ++j) { outL += sl[j]; outR += sr[j]; }
    }

private:
    static double bessel(double x) { double s = 1, t = 1; x *= x * 0.25; for (int k = 1; k < 40 && t > 1e-9 * s; ++k) { t *= x / (k * k); s += t; } return s; }
    int mHalf = 0;
    std::vector<float> mTab;
};

/** Takes mid as it is made and writes the finished sound: exactly [frames] long, whatever arrives. */
class Sink {
public:
    Sink(int64_t frames, int channels, double pitch)
        : mPitch(pitch), mFrames(frames), mCh(channels), mPlain(std::fabs(pitch - 1.0) < 1e-9), mSinc(mPlain ? 1.0 : pitch) {
        mOut.assign((size_t)(frames * channels), 0.f);
        mL.assign((size_t)mSinc.half(), 0.f); mR = mL;      // silence before the start
        mBase = -mSinc.half();
    }
    void push(const float* l, const float* r, int n) {
        if (n <= 0 || mDone >= mFrames) return;
        if (mPlain) {
            const int m = (int)std::min<int64_t>(n, mFrames - mDone);
            for (int i = 0; i < m; ++i) put(l[i], r[i]);
            return;
        }
        mL.insert(mL.end(), l, l + n); mR.insert(mR.end(), r, r + n);
        drain();
    }
    Sinc& sinc() { return mSinc; }
    std::vector<float> finish() {
        const std::vector<float> zeros(1024, 0.f);
        while (mDone < mFrames) push(zeros.data(), zeros.data(), 1024);
        return std::move(mOut);
    }

private:
    void put(float a, float b) {
        if (mCh == 1) mOut[(size_t)mDone] = 0.5f * (a + b); else { mOut[(size_t)(2 * mDone)] = a; mOut[(size_t)(2 * mDone + 1)] = b; }
        ++mDone;
    }
    void drain() {
        const int64_t have = mBase + (int64_t)mL.size();
        const int h = mSinc.half();
        while (mDone < mFrames) {
            const double pos = (double)mDone * mPitch;
            const auto i = (int64_t)pos;
            if (i + h >= have) break;
            float a, b;
            mSinc.at(&mL[(size_t)(i - mBase)], &mR[(size_t)(i - mBase)], pos - (double)i, a, b);
            put(a, b);
        }
        const int64_t keep = (int64_t)((double)mDone * mPitch) - h, drop = std::min<int64_t>(keep - mBase, (int64_t)mL.size());
        if (drop > 16384) {
            mL.erase(mL.begin(), mL.begin() + (ptrdiff_t)drop); mR.erase(mR.begin(), mR.begin() + (ptrdiff_t)drop);
            mBase += drop;
        }
    }
    double mPitch; int64_t mFrames, mDone = 0, mBase = 0; int mCh; bool mPlain;
    Sinc mSinc;
    std::vector<float> mL, mR, mOut;
};

/** Joins the renders between onsets: each one starts [fade] frames early and fades in over the end of the one before. */
class Joiner {
public:
    Joiner(Sink& sink, int fade) : mSink(sink), mFade(std::max(1, fade)), mHoldL((size_t)mFade, 0.f), mHoldR((size_t)mFade, 0.f) {}
    int fade() const { return mFade; }
    /** The next piece: mid frames [from - fade, to). Pieces arrive in order and touch. */
    void begin(int64_t from, int64_t to) {
        mPrevL.swap(mHoldL); mPrevR.swap(mHoldR);
        mHoldL.assign((size_t)mFade, 0.f); mHoldR.assign((size_t)mFade, 0.f);
        mFrom = from; mTo = to; mPos = from - mFade;
    }
    int64_t pos() const { return mPos; }
    bool full() const { return mPos >= mTo; }
    void put(float* l, float* r, int n) {
        n = (int)std::min<int64_t>(n, mTo - mPos);
        int i = 0;
        for (; i < n && mPos + i < mFrom; ++i) {            // fade in over the held tail
            const double t = (double)(mPos + i - (mFrom - mFade) + 1) / (mFade + 1);
            const float g = (float)(0.5 - 0.5 * std::cos(kPi * t));
            const auto h = (size_t)(mPos + i - (mFrom - mFade));
            l[i] = l[i] * g + mPrevL[h] * (1.f - g); r[i] = r[i] * g + mPrevR[h] * (1.f - g);
        }
        // the first fade frames of the very first piece are before the sound: dropped
        const int skip = (int)std::clamp<int64_t>(-mPos, 0, n);
        const int64_t hold = mTo - mFade;
        const int direct = (int)std::clamp<int64_t>(hold - mPos, skip, n);
        mSink.push(l + skip, r + skip, direct - skip);
        for (int k = direct; k < n; ++k) { const auto h = (size_t)(mPos + k - hold); mHoldL[h] = l[k]; mHoldR[h] = r[k]; }
        mPos += n;
    }
    void end() { mSink.push(mHoldL.data(), mHoldR.data(), mFade); }

private:
    Sink& mSink;
    int mFade;
    int64_t mFrom = 0, mTo = 0, mPos = 0;
    std::vector<float> mHoldL, mHoldR, mPrevL, mPrevR;
};

/** One stretch between two onsets: input [a, b) becomes mid [A, B). */
struct Piece { int64_t a, b, A, B; bool last; };

inline std::vector<Piece> pieces(const std::vector<Onset>& on, int64_t frames, double alpha, int64_t midEnd, int64_t minGap, int minMid) {
    std::vector<Piece> out;
    std::vector<Onset> cuts{{0, 1e9f}};
    for (const auto& o : on) {
        if (o.frame < minGap / 2 || frames - o.frame < minGap / 2) continue;
        if (o.frame - cuts.back().frame < minGap) { if (o.strength > cuts.back().strength) cuts.back() = o; continue; }
        cuts.push_back(o);
    }
    for (size_t i = 0; i < cuts.size(); ++i) {
        const bool last = i + 1 == cuts.size();
        const int64_t a = cuts[i].frame, A = out.empty() ? 0 : out.back().B;   // (the first cut can be folded into the next)
        int64_t b = last ? frames : cuts[i + 1].frame, B = last ? midEnd : std::llround((double)b * alpha);
        if (B - A < minMid && !last) { cuts[i + 1].frame = a; continue; }   // too squashed to render on its own: one piece
        out.push_back({a, b, A, B, last});
    }
    return out;
}

/**
 * The edges. The last few ms cross over to the sound's own ending (repitched, not stretched), so a loop closes on
 * itself exactly as smoothly as the original did, and a slice ends where it was cut. With [head] the start does the
 * same, for a renderer that doesn't keep its first attack itself.
 */
inline void seam(const Source& s, Sinc& sinc, std::vector<float>& out, int64_t nOut, double pitch, double seconds, bool head) {
    const auto n = (int)std::min<int64_t>((int64_t)(seconds * s.sampleRate), std::min<int64_t>(nOut / 8, (int64_t)((double)s.frames / pitch / 8)));
    if (n < 4) return;
    const int h = sinc.half(), ch = s.channels, len = (int)std::ceil(n * pitch) + 2 * h + 2;
    std::vector<float> l((size_t)len), r((size_t)len), wl((size_t)n), wr((size_t)n);
    for (int end = 0; end < 2; ++end) {
        if (end == 0 && !head) continue;
        const double from = end ? (double)s.frames - n * pitch : 0.0;
        const auto base = (int64_t)std::floor(from) - h;
        s.read(base, len, l.data(), r.data());
        const int before = (int)std::clamp<int64_t>(-base, 0, len), after = (int)std::clamp<int64_t>(s.frames - base, 1, len);
        for (int i = 0; i < before; ++i) { l[(size_t)i] = l[(size_t)before]; r[(size_t)i] = r[(size_t)before]; }
        for (int i = after; i < len; ++i) { l[(size_t)i] = l[(size_t)after - 1]; r[(size_t)i] = r[(size_t)after - 1]; }
        const int64_t at = end ? nOut - n : 0;
        double xx = 1e-12, yy = 1e-12, xy = 0;
        for (int i = 0; i < n; ++i) {
            const double p = from + i * pitch - (double)base;
            sinc.at(&l[(size_t)p], &r[(size_t)p], p - std::floor(p), wl[(size_t)i], wr[(size_t)i]);
            if (ch == 1) wl[(size_t)i] = 0.5f * (wl[(size_t)i] + wr[(size_t)i]);
            for (int c = 0; c < ch; ++c) { const double a = out[(size_t)((at + i) * ch + c)], b = c ? wr[(size_t)i] : wl[(size_t)i]; xx += a * a; yy += b * b; xy += a * b; }
        }
        const double rho = std::clamp(xy / std::sqrt(xx * yy), -0.5, 1.0);     // how alike they are: keeps the level steady through the cross
        for (int i = 0; i < n; ++i) {
            const double t = 0.5 - 0.5 * std::cos(kPi * (end ? i + 1.0 : n - i) / n), a = 1 - t;
            const double g = 1.0 / std::sqrt(a * a + t * t + 2 * a * t * rho);
            for (int c = 0; c < ch; ++c) { float& v = out[(size_t)((at + i) * ch + c)]; v = (float)((v * a + (c ? wr[(size_t)i] : wl[(size_t)i]) * t) * g); }
        }
    }
}

// ------------------------------------------------------------------ BEATS

/**
 * Attacks are copied sample for sample. Between them the sound is copied too, and when the copy has drifted too
 * far from where it should be, it jumps to the nearby place where the waveform matches best, crossfading. The
 * jumps can't reach the attack behind or the one ahead, so no hit is ever doubled or cut into.
 */
class Beats {
public:
    explicit Beats(const Source& s) : mSrc(s), mGrain(std::max(32, (int)(0.020 * s.sampleRate))), mSearch(std::max(16, (int)(0.012 * s.sampleRate))) {}

    bool render(const std::vector<Piece>& ps, Joiner& out, const Cancel& cancel) {
        for (const auto& p : ps) {
            if (cancel()) return false;
            piece(p, out);
        }
        out.end();
        return true;
    }

private:
    void copy(Joiner& out, int64_t from, int64_t n) {
        while (n > 0 && !out.full()) {
            const int m = (int)std::min<int64_t>(n, 4096);
            size(m);
            mSrc.read(from, m, mL.data(), mR.data());
            out.put(mL.data(), mR.data(), m);
            from += m; n -= m;
        }
    }
    void size(int n) { if ((int)mL.size() < n) { mL.resize((size_t)n); mR.resize((size_t)n); mL2.resize((size_t)n); mR2.resize((size_t)n); } }

    void piece(const Piece& p, Joiner& out) {
        const double L = (double)(p.b - p.a), M = (double)(p.B - p.A);
        out.begin(p.A, p.B);
        const auto keep = (int64_t)std::min(0.050 * mSrc.sampleRate, std::min(0.4 * L, 0.6 * M));   // the attack, untouched
        const int64_t guard = p.last ? 0 : out.fade();                      // the next attack's foot is out of bounds
        const int64_t limit = p.b - guard;
        copy(out, p.a - out.fade(), out.fade() + keep);
        int64_t r = p.a + keep;                                             // what plays next if nothing jumps
        const int64_t lowest = p.a + std::min<int64_t>(keep, (int64_t)(0.012 * mSrc.sampleRate));
        const double rate = (L - (double)keep) / std::max(1.0, M - (double)keep);
        int grain = mGrain;
        grain = (int)std::clamp<int64_t>(std::min<int64_t>(grain, (limit - lowest) / 3), 8, grain);
        const int search = std::min(mSearch, grain);
        while (!out.full()) {
            const int64_t m = out.pos(), left = p.B - m;
            const int hop = (int)std::min<int64_t>(grain, left);
            const double want = (double)(p.a + keep) + (double)(m - p.A - keep) * rate;
            const bool ends = r + hop > limit;
            const double drift = (double)r - want;
            if (!ends && std::fabs(drift) < search * 0.75) { copy(out, r, hop); r += hop; continue; }
            int64_t lo = (int64_t)want - search, hi = (int64_t)want + search;
            const int64_t top = limit - hop;
            hi = std::min(hi, top); lo = std::clamp(lo, lowest, std::max(lowest, hi));
            hi = std::max(hi, lo);
            const int64_t c = std::min(match(r, lo, hi, hop), std::max(top, p.a));
            size(hop);
            // past the end of the piece the old copy has nothing to give but the next attack: hold it off
            mSrc.read(r, hop, mL.data(), mR.data());
            mSrc.read(c, hop, mL2.data(), mR2.data());
            const int fade = (int)std::clamp<int64_t>(std::min<int64_t>(hop, ends ? std::max<int64_t>(limit - r, 0) : hop), 1, hop);
            for (int i = 0; i < hop; ++i) {
                const double t = i < fade ? (i + 0.5) / fade : 1.0;
                const float g = (float)(0.5 - 0.5 * std::cos(kPi * t));
                mL[(size_t)i] += (mL2[(size_t)i] - mL[(size_t)i]) * g; mR[(size_t)i] += (mR2[(size_t)i] - mR[(size_t)i]) * g;
            }
            out.put(mL.data(), mR.data(), hop);
            r = c + hop;
        }
    }

    /** The place in [lo, hi] that carries on best from [r]: normalised correlation, coarse then to the sample. */
    int64_t match(int64_t r, int64_t lo, int64_t hi, int n) {
        if (hi <= lo) return lo;
        const int D = mSrc.sampleRate >= 32000 ? 4 : 2, span = (int)(hi - lo), len = n + span;
        mA.resize((size_t)n); mB.resize((size_t)(len + 8));
        mSrc.readMono(r, n, mA.data()); mSrc.readMono(lo, len + 1, mB.data());
        const int nd = n / D, ld = len / D;
        auto best = [](const float* __restrict a, const float* __restrict b, int cnt, int from, int to) {
            float yy = 1e-9f, bs = -1e30f; int bi = from;
            for (int i = 0; i < cnt; ++i) yy += b[from + i] * b[from + i];
            for (int d = from; d <= to; ++d) {
                float s[8] = {}; int i = 0;
                for (; i + 8 <= cnt; i += 8) for (int j = 0; j < 8; ++j) s[j] += a[i + j] * b[d + i + j];
                float xy = 0; for (float v : s) xy += v;
                for (; i < cnt; ++i) xy += a[i] * b[d + i];
                const float sc = xy / std::sqrt(std::max(yy, 1e-9f));
                if (sc > bs) { bs = sc; bi = d; }
                yy += b[d + cnt] * b[d + cnt] - b[d] * b[d];
            }
            return bi;
        };
        int c = 0;
        if (nd >= 16) {
            mAd.resize((size_t)nd); mBd.resize((size_t)ld + 2);
            for (int i = 0; i < nd; ++i) { float v = 0; for (int j = 0; j < D; ++j) v += mA[(size_t)(i * D + j)]; mAd[(size_t)i] = v; }
            for (int i = 0; i < ld; ++i) { float v = 0; for (int j = 0; j < D; ++j) v += mB[(size_t)(i * D + j)]; mBd[(size_t)i] = v; }
            mBd[(size_t)ld] = mBd[(size_t)ld + 1] = 0.f;
            c = best(mAd.data(), mBd.data(), nd, 0, std::max(0, ld - nd)) * D;
            return lo + best(mA.data(), mB.data(), n, std::max(0, c - D), std::min(span, c + D));
        }
        return lo + best(mA.data(), mB.data(), n, 0, span);
    }

    const Source& mSrc;
    int mGrain, mSearch;
    std::vector<float> mL, mR, mL2, mR2, mA, mB, mAd, mBd;
};

// ------------------------------------------------------------------ TONES and VOCAL

/**
 * Phase vocoder. For each output frame the spectrum is measured twice, one output hop apart, so how far each
 * partial's phase turns is measured directly rather than guessed. Peaks carry the phase; every bin around a peak
 * turns with it (identity phase locking), which keeps partials narrow and attacks together. Left and right ride in
 * one complex transform and are turned by the same angle, so the stereo image can't drift.
 */
class Vocoder {
public:
    struct Setup {
        bool voice = false;
        double window = 0.085;                              // seconds, to the nearest power of two
        double pitch = 1.0, formant = 1.0;                  // formant: ratio the envelope moves by
    };

    Vocoder(const Source& s, const Setup& u)
        : mSrc(s), mU(u), mN(pow2Near(u.window * s.sampleRate)), mHop(mN / 4), mFft(mN), mEnvFft(std::max(64, mN / 2)) {
        const auto n = (size_t)mN;
        mWin.resize(n); mAcL.assign(2 * n, 0.f); mAcR = mAcL; mNorm = mAcL;
        for (int i = 0; i < mN; ++i) mWin[(size_t)i] = (float)(0.5 - 0.5 * std::cos(2 * kPi * (i + 0.5) / mN));
        for (auto* v : {&mZr, &mZi, &mXr, &mXi, &mYr, &mYi, &mRotR, &mRotI, &mPow}) v->assign(n, 0.f);
        mGain.assign(n / 2 + 1, 1.f);
        mShape = u.voice && (std::fabs(u.pitch / u.formant - 1.0) > 1e-4);
    }

    bool render(const std::vector<Piece>& ps, Joiner& out, const Cancel& cancel) {
        for (const auto& p : ps) if (!piece(p, out, cancel)) return false;
        out.end();
        return true;
    }

private:
    bool piece(const Piece& p, Joiner& out, const Cancel& cancel) {
        const double L = (double)(p.b - p.a), M = (double)(p.B - p.A);
        out.begin(p.A, p.B);
        // The sound runs at its own speed while the window still touches an attack, behind or ahead.
        const double edge = std::min((double)(mN / 2), 0.3 * std::min(L, M));
        const double lead = p.last ? 0.0 : edge, rate = (L - edge - lead) / std::max(1.0, M - edge - lead);
        auto map = [&](double x) {                          // mid offset from A → input offset from a
            if (x <= edge) return x;
            if (x >= M - lead) return p.last ? L + (x - M) * rate : L - (M - x);
            return edge + (x - edge) * rate;
        };
        std::fill(mAcL.begin(), mAcL.end(), 0.f); std::fill(mAcR.begin(), mAcR.end(), 0.f); std::fill(mNorm.begin(), mNorm.end(), 0.f);
        const int half = mN / 2;
        int64_t tPrev = 0;
        for (int64_t u = 0;; ++u) {
            if ((u & 15) == 0 && cancel()) return false;
            const int64_t mc = u * mHop;                    // this frame's centre in mid, from A
            int64_t t = p.a + std::llround(map((double)mc));
            if (u == 0) {
                spectrum(t, mZr, mZi);
                mYr = mZr; mYi = mZi;
            } else {
                // not beside an attack: there the place is exact, or it would show early
                mMatch = 0.f;
                if (mU.voice && t - tPrev != mHop && (double)mc > edge && (double)mc < M - lead) t = align(t, p);
                if (t - tPrev == mHop) { mXr.swap(mZr); mXi.swap(mZi); }   // last frame is the one a hop earlier
                else spectrum(t - mHop, mXr, mXi);
                spectrum(t, mZr, mZi);
                advance();
            }
            tPrev = t;
            synth();
            // everything before the next frame's window is finished: samples [mc - half, mc - half + hop)
            const int64_t from = p.A + mc - half;
            for (int i = 0; i < mHop; ++i) {
                const float g = mNorm[(size_t)i] > 1e-3f ? 1.f / mNorm[(size_t)i] : 0.f;
                mAcL[(size_t)i] *= g; mAcR[(size_t)i] *= g;
            }
            const int64_t skip = std::clamp<int64_t>(out.pos() - from, 0, mHop);
            out.put(mAcL.data() + skip, mAcR.data() + skip, (int)(mHop - skip));
            if (out.full()) return true;
            for (auto* v : {&mAcL, &mAcR, &mNorm}) {
                std::memmove(v->data(), v->data() + mHop, sizeof(float) * (size_t)(mN - mHop));
                std::fill(v->begin() + (mN - mHop), v->begin() + mN, 0.f);
            }
        }
    }

    void spectrum(int64_t centre, std::vector<float>& re, std::vector<float>& im) {
        mSrc.read(centre - mN / 2, mN, re.data(), im.data());
        if (mSrc.channels == 1) std::fill(im.begin(), im.end(), 0.f);
        const float* __restrict w = mWin.data(); float *__restrict a = re.data(), *__restrict b = im.data();
        for (int i = 0; i < mN; ++i) { a[i] *= w[i]; b[i] *= w[i]; }
        mFft.forward(a, b);
    }

    /** Turn this frame's spectrum so every peak carries on from where the last output frame left it. */
    void advance() {
        const int half = mN / 2;
        const float *__restrict zr = mZr.data(), *__restrict zi = mZi.data();
        float* __restrict pw = mPow.data();
        for (int k = 1; k < half; ++k) { const int m = mN - k; pw[k] = zr[k] * zr[k] + zi[k] * zi[k] + zr[m] * zr[m] + zi[m] * zi[m]; }
        pw[0] = zr[0] * zr[0] + zi[0] * zi[0]; pw[half] = 0.f;
        mPeaks.clear();
        for (int k = 1; k < half - 1; ++k) {
            const float v = pw[k];
            if (v > pw[k - 1] && v >= pw[k + 1] && (k < 2 || v > pw[k - 2]) && (k > half - 3 || v >= pw[k + 2])) mPeaks.push_back(k);
        }
        float *__restrict cr = mRotR.data(), *__restrict ci = mRotI.data();
        if (mPeaks.empty()) { std::fill(cr, cr + half + 1, 1.f); std::fill(ci, ci + half + 1, 0.f); }
        int from = 1;
        if (pw[0] > pw[1]) while (from < half && pw[from] < pw[from - 1]) { cr[from] = 1.f; ci[from] = 0.f; ++from; }   // DC is a peak that never turns
        for (size_t i = 0; i < mPeaks.size(); ++i) {
            const int k = mPeaks[i];
            int to = half;                                  // region ends at the lowest bin before the next peak
            if (i + 1 < mPeaks.size()) { to = k; float lo = pw[k]; for (int j = k + 1; j < mPeaks[i + 1]; ++j) if (pw[j] < lo) { lo = pw[j]; to = j; } ++to; }
            float a = 0.f, b = 0.f;
            for (int j = std::max(1, k - 1); j <= k + 1; ++j) {   // last output × conj(last input), both channels
                const int m = mN - j;
                a += mYr[(size_t)j] * mXr[(size_t)j] + mYi[(size_t)j] * mXi[(size_t)j] + mYr[(size_t)m] * mXr[(size_t)m] + mYi[(size_t)m] * mXi[(size_t)m];
                b += mYi[(size_t)j] * mXr[(size_t)j] - mYr[(size_t)j] * mXi[(size_t)j] - (mYi[(size_t)m] * mXr[(size_t)m] - mYr[(size_t)m] * mXi[(size_t)m]);
            }
            const float mag = std::sqrt(a * a + b * b);
            // a voice whose pulses line up needs no turning at all: leaving it alone keeps every pulse whole
            if (mMatch > (mShape ? 0.5f : 0.7f)) { a = 1.f; b = 0.f; }
            else if (mag > 1e-20f) { a /= mag; b /= mag; } else { a = 1.f; b = 0.f; }
            for (int j = from; j < to; ++j) { cr[j] = a; ci[j] = b; }
            from = to;
        }
        cr[0] = 1.f; ci[0] = 0.f; cr[half] = 1.f; ci[half] = 0.f;
        float *__restrict yr = mYr.data(), *__restrict yi = mYi.data();
        for (int k = 0; k <= half; ++k) { yr[k] = zr[k] * cr[k] - zi[k] * ci[k]; yi[k] = zr[k] * ci[k] + zi[k] * cr[k]; }
        for (int k = 1; k < half; ++k) { const int m = mN - k; yr[m] = zr[m] * cr[k] + zi[m] * ci[k]; yi[m] = zi[m] * cr[k] - zr[m] * ci[k]; }
    }

    /** Output frame → overlap-add. VOCAL moves the envelope here, on a copy, so phases never see it. */
    void synth() {
        const int half = mN / 2;
        mSr = mYr; mSi = mYi;
        if (mShape) {
            envelope();
            for (int k = 0; k <= half; ++k) { mSr[(size_t)k] *= mGain[(size_t)k]; mSi[(size_t)k] *= mGain[(size_t)k]; }
            for (int k = 1; k < half; ++k) { const auto m = (size_t)(mN - k); mSr[m] *= mGain[(size_t)k]; mSi[m] *= mGain[(size_t)k]; }
        }
        mFft.inverse(mSr.data(), mSi.data());
        const float s = 1.f / (float)mN;
        const float *__restrict w = mWin.data(), *__restrict a = mSr.data(), *__restrict b = mSi.data();
        float *__restrict l = mAcL.data(), *__restrict r = mAcR.data(), *__restrict nn = mNorm.data();
        const bool mono = mSrc.channels == 1;
        for (int i = 0; i < mN; ++i) { const float g = w[i] * s; l[i] += a[i] * g; r[i] += (mono ? a[i] : b[i]) * g; nn[i] += w[i] * w[i]; }
    }

    // ---- voice

    /**
     * Read a few ms earlier or later than asked, where the voice's pulses line up with the ones just written. All
     * harmonics then need nearly the same small turn, so the pulses stay sharp and the voice stays close. Leaves how
     * well they matched in mMatch (1 = the same wave).
     */
    int64_t align(int64_t t, const Piece& p) {
        const int span = std::min((int)(0.0065 * mSrc.sampleRate), (int)std::max<int64_t>(0, (p.b - p.a) / 4)) & ~3, len = mHop * 2, total = len + 2 * span;
        mMatch = 0.f;
        if (span < 8) return t;
        mA.resize((size_t)len); mB.resize((size_t)total + 8);
        const float *__restrict l = mSr.data() + mN / 2 - mHop, *__restrict r = mSi.data() + mN / 2 - mHop;   // the last output frame, round its middle
        if (mSrc.channels == 1) for (int i = 0; i < len; ++i) mA[(size_t)i] = l[i];
        else for (int i = 0; i < len; ++i) mA[(size_t)i] = 0.6f * l[i] + 0.4f * r[i];
        mSrc.readMono(t - 2 * mHop - span, total + 8, mB.data());
        const int D = 4, nd = len / D, ld = total / D;     // roughly first, on every fourth sample's average
        mAd.resize((size_t)nd); mBd.resize((size_t)ld + 1);
        for (int i = 0; i < nd; ++i) mAd[(size_t)i] = mA[(size_t)(4 * i)] + mA[(size_t)(4 * i + 1)] + mA[(size_t)(4 * i + 2)] + mA[(size_t)(4 * i + 3)];
        for (int i = 0; i <= ld; ++i) mBd[(size_t)i] = mB[(size_t)(4 * i)] + mB[(size_t)(4 * i + 1)] + mB[(size_t)(4 * i + 2)] + mB[(size_t)(4 * i + 3)];
        float q = 0.f;
        const int c = best(mAd.data(), mBd.data(), nd, 0, 2 * span / D, span / D, 0.1f, q) * D;
        const int d = best(mA.data(), mB.data(), len, std::max(0, c - D), std::min(2 * span, c + D), span, 0.f, q);
        mMatch = q;
        return t + d - span;
    }

    /** The offset in [from, to] where [b] is most like [a]; [bias] favours the ones near [mid]. [q] = the match there, -1..1. */
    static int best(const float* __restrict a, const float* __restrict b, int n, int from, int to, int mid, float bias, float& q) {
        float xx = 1e-9f, yy = 1e-9f, top = -1e30f; int at = from;
        for (int i = 0; i < n; ++i) { xx += a[i] * a[i]; yy += b[from + i] * b[from + i]; }
        for (int d = from; d <= to; ++d) {
            float s[8] = {}; int i = 0;
            for (; i + 8 <= n; i += 8) for (int j = 0; j < 8; ++j) s[j] += a[i + j] * b[d + i + j];
            float xy = 0; for (float v : s) xy += v;
            for (; i < n; ++i) xy += a[i] * b[d + i];
            const float m = xy / std::sqrt(xx * std::max(yy, 1e-9f)), x = (float)(d - mid) / (float)std::max(1, mid);
            const float sc = m * (1.f - bias * x * x);
            if (sc > top) { top = sc; at = d; q = m; }
            yy += b[d + n] * b[d + n] - b[d] * b[d];
        }
        return at;
    }

    /**
     * The voice's spectral envelope (its vowel), and the gain that puts it where it belongs. The envelope is the
     * smooth curve through the tops of the harmonics: a cepstral lifter run again on whatever still sticks out
     * ("true envelope"), as fine as the pitch of the moment allows. Resampling will move bin k to k * pitch, so bin
     * k is given the level the envelope has at k * pitch / formant.
     */
    void envelope() {
        const int half = mN / 2, m = mEnvFft.size(), hm = m / 2;   // two bins to a point
        mEr.resize((size_t)m); mEi.resize((size_t)m); mLog.resize((size_t)hm + 1); mV.resize((size_t)hm + 1);
        const float *zr = mZr.data(), *zi = mZi.data();
        auto power = [&](int k) { const int q = (mN - k) & (mN - 1); return zr[k] * zr[k] + zi[k] * zi[k] + (q != k ? zr[q] * zr[q] + zi[q] * zi[q] : 0.f); };
        float top = 0.f;
        for (int j = 0; j <= hm; ++j) { float v = power(2 * j); if (j > 0) v = std::max(v, power(2 * j - 1)); if (j < hm) v = std::max(v, power(2 * j + 1)); mLog[(size_t)j] = v; top = std::max(top, v); }
        if (!(top > 1e-12f)) { std::fill(mGain.begin(), mGain.end(), 1.f); return; }

        // pitch of this frame, from the power spectrum's autocorrelation: how fine an envelope can be
        for (int j = 0; j < m; ++j) { const int k = j <= hm ? j : m - j; mEr[(size_t)j] = 2 * k * mSrc.sampleRate / mN > 3000 ? 0.f : std::sqrt(power(2 * k)); mEi[(size_t)j] = 0.f; }
        mEnvFft.forward(mEr.data(), mEi.data());
        // the points are two bins apart, so lags run to half a window
        const int l0 = std::max(2, mSrc.sampleRate / 900), l1 = std::min(hm - 1, mSrc.sampleRate / 75);
        int bl = 0; float bv = 0.25f * mEr[0];
        for (int l = l0; l < l1; ++l) if (mEr[(size_t)l] > bv * 1.02f && mEr[(size_t)l] >= mEr[(size_t)l - 1] && mEr[(size_t)l] >= mEr[(size_t)l + 1]) { bv = mEr[(size_t)l]; bl = l; }
        const float target = bl ? 0.5f * (float)bl : 0.0015f * (float)mSrc.sampleRate;
        mOrder = mOrder <= 0.f ? target : mOrder + 0.35f * (target - mOrder);
        const int order = std::clamp((int)mOrder, 8, hm / 2);

        const float floor = top * 1e-9f;
        for (auto& v : mLog) v = 0.5f * std::log(v + floor);
        std::copy(mLog.begin(), mLog.end(), mV.begin());
        for (int it = 0; it < 5; ++it) {
            for (int j = 0; j <= hm; ++j) mEr[(size_t)j] = mV[(size_t)j];
            for (int j = 1; j < hm; ++j) mEr[(size_t)(m - j)] = mV[(size_t)j];
            std::fill(mEi.begin(), mEi.end(), 0.f);
            mEnvFft.forward(mEr.data(), mEi.data());
            for (int q = 0; q < m; ++q) {                  // keep the slow ripples, with a soft corner
                const int c = q <= hm ? q : m - q;
                const float g = c >= order ? 0.f : (float)(0.5 + 0.5 * std::cos(kPi * std::max(0.0, 2.0 * c / order - 1.0)));
                mEr[(size_t)q] *= g / (float)m; mEi[(size_t)q] = 0.f;
            }
            mEnvFft.forward(mEr.data(), mEi.data());       // even and real: forward is its own inverse
            if (it == 4) break;
            float over = 0.f;
            for (int j = 0; j <= hm; ++j) { const float d = mLog[(size_t)j] - mEr[(size_t)j]; over = std::max(over, d); mV[(size_t)j] = std::max(mLog[(size_t)j], mEr[(size_t)j]); }
            if (over < 0.23f) break;                       // within 2 dB everywhere
        }
        const double to = mU.pitch / mU.formant;
        double e0 = 0, e1 = 0;
        for (int k = 0; k <= half; ++k) {
            auto env = [&](double b) { b = std::min(b * 0.5, (double)hm - 1e-3); const int i = (int)b; const float f = (float)(b - i); return mEr[(size_t)i] * (1.f - f) + mEr[(size_t)i + 1] * f; };
            const float g = std::exp(std::clamp(env(k * to) - env(k), -4.f, 3.f));
            mGain[(size_t)k] = g;
            const double w = power(k); e0 += w; e1 += w * g * g;
        }
        // same loudness as it went in
        const float even = (float)std::clamp(std::sqrt(e0 / std::max(e1, 1e-20)), 0.02, 60.0);
        for (auto& g : mGain) g *= even;
    }

    const Source& mSrc;
    Setup mU;
    int mN, mHop;
    bool mShape = false;
    float mOrder = 0.f, mMatch = 0.f;
    Fft mFft, mEnvFft;
    std::vector<float> mWin, mZr, mZi, mXr, mXi, mYr, mYi, mSr, mSi, mRotR, mRotI, mPow, mAcL, mAcR, mNorm, mGain;
    std::vector<float> mA, mB, mAd, mBd, mEr, mEi, mLog, mV;
    std::vector<int> mPeaks;
};

// ------------------------------------------------------------------ TEXTURE

/** A wash: quarter-second grains, eight deep, each read from a little before or after its place. Same every time. */
class Texture {
public:
    explicit Texture(const Source& s) : mSrc(s), mN(std::max(64, (int)(0.25 * s.sampleRate)) & ~7) {}

    bool render(int64_t midEnd, double alpha, Joiner& out, const Cancel& cancel) {
        const int n = (int)std::min<int64_t>(mN, std::max<int64_t>(64, mSrc.frames / 2) & ~7), hop = n / 8;
        std::vector<float> win((size_t)n), l((size_t)n), r((size_t)n), al((size_t)n, 0.f), ar((size_t)n, 0.f), nn((size_t)n, 0.f);
        for (int i = 0; i < n; ++i) win[(size_t)i] = (float)(0.5 - 0.5 * std::cos(2 * kPi * (i + 0.5) / n));
        uint32_t seed = 0x9e3779b9u;
        out.begin(0, midEnd);
        const int64_t room = std::max<int64_t>(0, mSrc.frames - n);
        for (int64_t u = -7;; ++u) {
            if ((u & 15) == 0 && cancel()) return false;
            seed = seed * 1664525u + 1013904223u;
            const double jitter = ((double)(seed >> 8) / 16777216.0 - 0.5) * n * 0.8;
            const int64_t start = u * hop;
            const int64_t src = std::clamp<int64_t>(std::llround(((double)start + n * 0.5) / alpha - n * 0.5 + jitter), 0, room);
            mSrc.read(src, n, l.data(), r.data());
            for (int i = 0; i < n; ++i) { const auto k = (size_t)i; al[k] += l[k] * win[k]; ar[k] += r[k] * win[k]; nn[k] += win[k] * win[k]; }
            if (start + hop > out.pos()) {
                for (int i = 0; i < hop; ++i) { const auto k = (size_t)i; const float g = nn[k] > 1e-4f ? 1.f / std::sqrt(nn[k]) : 0.f; al[k] *= g; ar[k] *= g; }
                const auto skip = (int)std::clamp<int64_t>(out.pos() - start, 0, hop);
                out.put(al.data() + skip, ar.data() + skip, hop - skip);
                if (out.full()) break;
            }
            for (auto* v : {&al, &ar, &nn}) { std::memmove(v->data(), v->data() + hop, sizeof(float) * (size_t)(n - hop)); std::fill(v->end() - hop, v->end(), 0.f); }
        }
        out.end();
        return true;
    }

private:
    const Source& mSrc;
    int mN;
};

} // namespace stretch
