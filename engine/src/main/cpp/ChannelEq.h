// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
// A mixing EQ for one channel strip, in the spirit of a modern "draw on the curve" EQ: up to eight
// free bands. Each band has a shape (bell, low/high shelf, low/high cut, notch, band pass, tilt),
// a frequency, a gain, a Q and, for the cuts, a slope of 6 to 48 dB/oct. Bell, shelf and tilt bands
// can be DYNAMIC: a detector listens at the band's frequency and moves the gain by up to RANGE dB
// once that part of the signal passes THRESHOLD (a negative range tames a ringing note, a positive
// one brings a part up only when it plays). Biquads after the RBJ "Audio EQ Cookbook".
//
// Click-free by construction: frequency (log), gain and Q glide ~30 ms toward their targets and only
// moving bands are redesigned; switching a band on or off, or changing its shape or slope, crossfades
// it in or out (~20 ms) instead of snapping. SOLO auditions one band (what a bell or shelf touches,
// what a cut removes) and also fades. A band that's off costs nothing, so the default (every band
// off, 0 dB out) is bit-identical to no EQ.
//
// process() runs on the audio thread and allocates nothing. Header-only and Android-free
// (tested on desktop: engine/src/test/cpp/eq_test.cpp).

#include <algorithm>
#include <atomic>
#include <cmath>

namespace eq {

constexpr int kBands = 8;
constexpr int kFields = 8;                  // per band, see Field
enum Shape : int { Bell = 0, LowShelf, HighShelf, LowCut, HighCut, Notch, BandPass, Tilt, kShapes };
// Whole-EQ ids (the SetChannel command's ChannelParam::EqBase + id)
enum Param : int { On = 0, OutDb = 1, Solo = 2, kParams };
// Band ids (ChannelParam::EqBandBase + band * kFields + field)
enum Field : int { BOn = 0, BShape, BHz, BDb, BQ, BSlope, BDyn, BThresh };

constexpr float kMinHz = 10.f, kMaxHz = 22000.f;
constexpr float kMaxDb = 30.f, kMaxDyn = 24.f;
constexpr float kMinQ = 0.1f, kMaxQ = 30.f;
constexpr int kSlopes[] = {6, 12, 18, 24, 36, 48};

struct Band {
    bool on = false;
    int shape = Bell;
    float hz = 1000.f, db = 0.f, q = 0.70710678f;
    int slope = 12;                         // cuts only
    float dynDb = 0.f;                      // 0 = static
    float threshDb = -24.f;
};

struct Settings {
    bool on = true;
    float outDb = 0.f;
    int solo = -1;                          // a band to audition, -1 none
    Band b[kBands];
};

inline bool isCut(int shape) { return shape == LowCut || shape == HighCut; }
inline bool hasGain(int shape) { return shape == Bell || shape == LowShelf || shape == HighShelf || shape == Tilt; }
inline int snapSlope(float v) {
    int best = 12; float d = 1e9f;
    for (int s : kSlopes) if (std::fabs(v - (float)s) < d) { d = std::fabs(v - (float)s); best = s; }
    return best;
}

/** Range-checked whole-EQ setter: false when [id] or [v] is out of range (the caller drops it). */
inline bool set(Settings& s, int id, float v) {
    if (!std::isfinite(v)) return false;
    switch (id) {
        case On: s.on = v != 0.f; return true;
        case OutDb: if (v < -kMaxDb || v > kMaxDb) return false; s.outDb = v; return true;
        case Solo: { const int b = (int)std::lround(v); if (b < -1 || b >= kBands) return false; s.solo = b; return true; }
        default: return false;
    }
}

/** Range-checked band setter, [id] = band * kFields + field. */
inline bool setBand(Settings& s, int id, float v) {
    if (!std::isfinite(v) || id < 0 || id >= kBands * kFields) return false;
    Band& b = s.b[id / kFields];
    auto in = [&](float lo, float hi) { return v >= lo && v <= hi; };
    switch (id % kFields) {
        case BOn: b.on = v != 0.f; return true;
        case BShape: { const int sh = (int)std::lround(v); if (sh < 0 || sh >= kShapes) return false; b.shape = sh; return true; }
        case BHz: if (!in(kMinHz, kMaxHz)) return false; b.hz = v; return true;
        case BDb: if (!in(-kMaxDb, kMaxDb)) return false; b.db = v; return true;
        case BQ: if (!in(kMinQ, kMaxQ)) return false; b.q = v; return true;
        case BSlope: if (!in(6.f, 48.f)) return false; b.slope = snapSlope(v); return true;
        case BDyn: if (!in(-kMaxDyn, kMaxDyn)) return false; b.dynDb = v; return true;
        case BThresh: if (!in(-60.f, 0.f)) return false; b.threshDb = v; return true;
        default: return false;
    }
}

struct Coefs { float b0 = 1, b1 = 0, b2 = 0, a1 = 0, a2 = 0; };

// ---- RBJ cookbook designs (normalised by a0) ----
inline Coefs lowpass(double f, double q, double sr) {
    const double w = 2 * M_PI * f / sr, c = std::cos(w), al = std::sin(w) / (2 * q), a0 = 1 + al;
    return {float((1 - c) / 2 / a0), float((1 - c) / a0), float((1 - c) / 2 / a0), float(-2 * c / a0), float((1 - al) / a0)};
}
inline Coefs highpass(double f, double q, double sr) {
    const double w = 2 * M_PI * f / sr, c = std::cos(w), al = std::sin(w) / (2 * q), a0 = 1 + al;
    return {float((1 + c) / 2 / a0), float(-(1 + c) / a0), float((1 + c) / 2 / a0), float(-2 * c / a0), float((1 - al) / a0)};
}
inline Coefs lowpass1(double f, double sr) {
    const double K = std::tan(M_PI * f / sr);
    return {float(K / (1 + K)), float(K / (1 + K)), 0.f, float((K - 1) / (K + 1)), 0.f};
}
inline Coefs highpass1(double f, double sr) {
    const double K = std::tan(M_PI * f / sr);
    return {float(1 / (1 + K)), float(-1 / (1 + K)), 0.f, float((K - 1) / (K + 1)), 0.f};
}
inline Coefs bell(double f, double q, double db, double sr) {
    const double A = std::pow(10.0, db / 40), w = 2 * M_PI * f / sr, c = std::cos(w), al = std::sin(w) / (2 * q), a0 = 1 + al / A;
    return {float((1 + al * A) / a0), float(-2 * c / a0), float((1 - al * A) / a0), float(-2 * c / a0), float((1 - al / A) / a0)};
}
inline Coefs notch(double f, double q, double sr) {
    const double w = 2 * M_PI * f / sr, c = std::cos(w), al = std::sin(w) / (2 * q), a0 = 1 + al;
    return {float(1 / a0), float(-2 * c / a0), float(1 / a0), float(-2 * c / a0), float((1 - al) / a0)};
}
inline Coefs bandpass(double f, double q, double sr) {   // 0 dB at the centre
    const double w = 2 * M_PI * f / sr, c = std::cos(w), al = std::sin(w) / (2 * q), a0 = 1 + al;
    return {float(al / a0), 0.f, float(-al / a0), float(-2 * c / a0), float((1 - al) / a0)};
}
// Shelves in the Q form (Q = 0.707 is the steepest without a bump; higher Q adds the resonant dip/bump).
inline Coefs lowShelf(double f, double q, double db, double sr) {
    const double A = std::pow(10.0, db / 40), w = 2 * M_PI * f / sr, c = std::cos(w), al = std::sin(w) / (2 * q), sa = 2 * std::sqrt(A) * al;
    const double a0 = (A + 1) + (A - 1) * c + sa;
    return {float(A * ((A + 1) - (A - 1) * c + sa) / a0), float(2 * A * ((A - 1) - (A + 1) * c) / a0), float(A * ((A + 1) - (A - 1) * c - sa) / a0),
            float(-2 * ((A - 1) + (A + 1) * c) / a0), float(((A + 1) + (A - 1) * c - sa) / a0)};
}
inline Coefs highShelf(double f, double q, double db, double sr) {
    const double A = std::pow(10.0, db / 40), w = 2 * M_PI * f / sr, c = std::cos(w), al = std::sin(w) / (2 * q), sa = 2 * std::sqrt(A) * al;
    const double a0 = (A + 1) - (A - 1) * c + sa;
    return {float(A * ((A + 1) + (A - 1) * c + sa) / a0), float(-2 * A * ((A - 1) + (A + 1) * c) / a0), float(A * ((A + 1) + (A - 1) * c - sa) / a0),
            float(2 * ((A - 1) - (A + 1) * c) / a0), float(((A + 1) - (A - 1) * c - sa) / a0)};
}
// Tilt: a high shelf of +db pulled down by db/2, so it pivots at f (lows −db/2, highs +db/2).
inline Coefs tilt(double f, double q, double db, double sr) {
    Coefs k = highShelf(f, q, db, sr);
    const float g = (float)std::pow(10.0, -db / 40);
    k.b0 *= g; k.b1 *= g; k.b2 *= g;
    return k;
}

/** Butterworth stage Qs for a cut of [slope] dB/oct; [first] = a first-order stage leads. Returns the stage count. */
inline int cutStages(int slope, double* qs, bool* first) {
    *first = false;
    switch (slope) {
        case 6: *first = true; return 1;
        case 12: qs[0] = 0.70710678; return 1;
        case 18: *first = true; qs[1] = 1.0; return 2;
        case 24: qs[0] = 0.54119610; qs[1] = 1.30656296; return 2;
        case 36: qs[0] = 0.51763809; qs[1] = 0.70710678; qs[2] = 1.93185165; return 3;
        default: qs[0] = 0.50979558; qs[1] = 0.60134489; qs[2] = 0.89997622; qs[3] = 2.56291545; return 4;   // 48
    }
}

/** The biquad(s) for one band. [k] gets up to 4 stages; returns how many. */
inline int design(const Band& b, int shape, int slope, double hz, double db, double q, double sr, Coefs* k) {
    (void)b;
    const double f = std::clamp(hz, (double)kMinHz, 0.45 * sr);
    switch (shape) {
        case Bell: k[0] = bell(f, q, db, sr); return 1;
        case LowShelf: k[0] = lowShelf(f, q, db, sr); return 1;
        case HighShelf: k[0] = highShelf(f, q, db, sr); return 1;
        case Tilt: k[0] = tilt(f, q, db, sr); return 1;
        case Notch: k[0] = notch(f, q, sr); return 1;
        case BandPass: k[0] = bandpass(f, q, sr); return 1;
        case LowCut: case HighCut: {
            double qs[4]; bool first;
            const int n = cutStages(slope, qs, &first);
            const double res = q / 0.70710678;          // Q above 0.707 adds a resonant bump at the corner
            for (int i = 0; i < n; ++i) {
                if (i == 0 && first) { k[0] = shape == LowCut ? highpass1(f, sr) : lowpass1(f, sr); continue; }
                const double qi = (i == n - 1) ? qs[i] * res : qs[i];
                k[i] = shape == LowCut ? highpass(f, qi, sr) : lowpass(f, qi, sr);
            }
            return n;
        }
        default: return 0;
    }
}

/** One stereo biquad (transposed direct form II). */
struct Stage {
    Coefs k;
    float l1 = 0, l2 = 0, r1 = 0, r2 = 0;
    void clear() { l1 = l2 = r1 = r2 = 0; }
    inline void run(float* lr, int n) {
        const float b0 = k.b0, b1 = k.b1, b2 = k.b2, a1 = k.a1, a2 = k.a2;
        float L1 = l1, L2 = l2, R1 = r1, R2 = r2;
        for (int i = 0; i < n; ++i) {
            const float x = lr[2 * i], y = b0 * x + L1;
            L1 = b1 * x - a1 * y + L2; L2 = b2 * x - a2 * y; lr[2 * i] = y;
            const float xr = lr[2 * i + 1], yr = b0 * xr + R1;
            R1 = b1 * xr - a1 * yr + R2; R2 = b2 * xr - a2 * yr; lr[2 * i + 1] = yr;
        }
        // flush denormals
        if (std::fabs(L1) < 1e-25f) L1 = 0;
        if (std::fabs(L2) < 1e-25f) L2 = 0;
        if (std::fabs(R1) < 1e-25f) R1 = 0;
        if (std::fabs(R2) < 1e-25f) R2 = 0;
        l1 = L1; l2 = L2; r1 = R1; r2 = R2;
    }
};

class ChannelEq {
public:
    Settings s;   // targets (written by the command handler on the audio thread)

    ChannelEq() = default;
    ChannelEq(const ChannelEq& o) : s(o.s) {}
    ChannelEq& operator=(const ChannelEq& o) { s = o.s; reset(); return *this; }

    /** Filters [lr] (interleaved stereo, n frames) in place. */
    void process(float* lr, int n, float sr) {
        for (int off = 0; off < n; off += kBlock) processBlock(lr + 2 * off, std::min(kBlock, n - off), sr);
    }

    /** True while anything is touching the signal (for tests and the CPU budget). */
    bool active() const {
        if (mOut != 1.f || mSoloMix > 0.f) return true;
        for (auto& r : mRt) if (r.mix > 0.f) return true;
        return false;
    }

    /** The dynamic gain each band is applying right now, dB (any thread; for drawing). */
    float dynNow(int band) const { return band >= 0 && band < kBands ? mDynOut[band].load(std::memory_order_relaxed) : 0.f; }

    void reset() {
        for (auto& r : mRt) { for (auto& st : r.st) st.clear(); r.mix = 0.f; r.shape = -1; r.dyn = 0.f; r.env = 0.f; r.d1 = r.d2 = 0.f; }
        mSoloSt.clear(); mSoloMix = 0.f; mSoloBand = -1; mOut = 1.f; mSr = 0.f;
        for (auto& d : mDynOut) d.store(0.f, std::memory_order_relaxed);
    }

private:
    static constexpr int kBlock = 256;
    struct Rt {
        Stage st[4];
        int nSt = 0;
        int shape = -1, slope = 12;         // what's designed now
        float hz = 1000.f, db = 0.f, q = 0.7071f;
        float mix = 0.f;                    // 0 = out of the chain, 1 = fully in
        float dyn = 0.f;                    // dynamic offset, dB
        float env = 0.f;                    // detector power
        Coefs det; float d1 = 0.f, d2 = 0.f;   // detector band pass (mono)
        float dHz = 0.f, dQ = 0.f;          // what the detector is designed for
        bool dirty = true;
    };

    static float glideMix(float m, float tgt, float step) {
        return tgt > m ? std::min(tgt, m + step) : tgt < m ? std::max(tgt, m - step) : m;
    }

    void processBlock(float* lr, int n, float sr) {
        if (sr != mSr) { mSr = sr; for (auto& r : mRt) r.dirty = true; mSoloHz = 0.f; }
        const float k = 1.f - std::exp(-(float)n / (0.03f * sr));
        const float step = (float)n / (0.02f * sr);          // a crossfade takes ~20 ms
        // SOLO listens to the EQ's input
        const int soloWant = (s.solo >= 0 && s.solo < kBands && s.b[s.solo].on && s.on) ? s.solo : -1;
        const bool soloing = soloWant >= 0 || mSoloMix > 0.f;
        if (soloing) std::copy(lr, lr + 2 * n, mIn);

        for (int i = 0; i < kBands; ++i) {
            const Band& t = s.b[i];
            Rt& r = mRt[i];
            const bool want = s.on && t.on;
            const int tSlope = isCut(t.shape) ? t.slope : 12;
            const bool structural = r.shape != t.shape || r.slope != tSlope;
            if (r.mix <= 0.f) {
                if (!want) continue;                          // off and silent: nothing to do
                // fading in from silence: start exactly at the target (nothing to glide from)
                r.shape = t.shape; r.slope = tSlope; r.hz = t.hz; r.db = hasGain(t.shape) ? t.db : 0.f; r.q = t.q;
                r.dyn = 0.f; r.env = 0.f; r.d1 = r.d2 = 0.f;
                for (auto& st : r.st) st.clear();
                r.dirty = true;
            }
            const float target = (want && !(structural && r.mix > 0.f)) ? 1.f : 0.f;
            // glide the working values
            bool moved = r.dirty;
            auto glideLog = [&](float& cur, float tgt) {
                if (cur == tgt) return;
                const float d = std::log(tgt / cur);
                if (std::fabs(d) < 1e-3f) cur = tgt; else cur *= std::exp(d * k);
                moved = true;
            };
            glideLog(r.hz, t.hz); glideLog(r.q, t.q);
            const float tDb = hasGain(r.shape) ? t.db : 0.f;
            if (r.db != tDb) { if (std::fabs(tDb - r.db) < 0.01f) r.db = tDb; else r.db += (tDb - r.db) * k; moved = true; }
            // dynamic: detector at the band's frequency, on the signal arriving at this band
            float dynTgt = 0.f;
            const bool dynamic = t.dynDb != 0.f && hasGain(r.shape);
            if (dynamic) {
                if (r.dHz != r.hz || r.dQ != r.q) { r.det = bandpass(std::clamp((double)r.hz, (double)kMinHz, 0.45 * sr), std::max(0.5, (double)r.q), sr); r.dHz = r.hz; r.dQ = r.q; }
                const float c = 1.f - std::exp(-1.f / (0.005f * sr));
                float e = r.env, z1 = r.d1, z2 = r.d2;
                const Coefs& d = r.det;
                for (int j = 0; j < n; ++j) {
                    const float x = 0.5f * (lr[2 * j] + lr[2 * j + 1]);
                    const float y = d.b0 * x + z1;
                    z1 = d.b1 * x - d.a1 * y + z2; z2 = d.b2 * x - d.a2 * y;
                    e += c * (y * y - e);
                }
                if (std::fabs(z1) < 1e-25f) z1 = 0;
                if (std::fabs(z2) < 1e-25f) z2 = 0;
                r.env = e; r.d1 = z1; r.d2 = z2;
                const float lvl = 10.f * std::log10(e + 1e-12f) + 3.01f;   // sine RMS → peak dBFS
                const float over = std::max(0.f, lvl - t.threshDb);
                dynTgt = t.dynDb > 0.f ? std::min(t.dynDb, over * 0.5f) : std::max(t.dynDb, -over * 0.5f);
            }
            if (r.dyn != dynTgt) {
                const float tc = std::fabs(dynTgt) > std::fabs(r.dyn) ? 0.008f : 0.12f;   // attack / release
                const float kd = 1.f - std::exp(-(float)n / (tc * sr));
                r.dyn += (dynTgt - r.dyn) * kd;
                if (std::fabs(r.dyn - dynTgt) < 0.005f) r.dyn = dynTgt;
                moved = true;
            }
            mDynOut[i].store(r.dyn, std::memory_order_relaxed);
            if (moved) {
                Coefs ks[4];
                r.nSt = design(t, r.shape, r.slope, r.hz, r.db + r.dyn, r.q, sr, ks);
                for (int j = 0; j < r.nSt; ++j) r.st[j].k = ks[j];
                r.dirty = false;
            }
            // run, crossfading while the band comes in or goes out
            const float m0 = r.mix;
            const float m1 = glideMix(m0, target, step);
            if (m0 >= 1.f && m1 >= 1.f) {
                for (int j = 0; j < r.nSt; ++j) r.st[j].run(lr, n);
            } else {
                std::copy(lr, lr + 2 * n, mTmp);
                for (int j = 0; j < r.nSt; ++j) r.st[j].run(mTmp, n);
                const float dm = (m1 - m0) / (float)n;
                for (int j = 0; j < n; ++j) {
                    const float m = m0 + dm * (float)(j + 1);
                    lr[2 * j] += (mTmp[2 * j] - lr[2 * j]) * m;
                    lr[2 * j + 1] += (mTmp[2 * j + 1] - lr[2 * j + 1]) * m;
                }
            }
            r.mix = m1;
            if (r.mix <= 0.f) { mDynOut[i].store(0.f, std::memory_order_relaxed); r.dyn = 0.f; }
        }

        // SOLO: crossfade to the audition of one band
        if (soloing) {
            if (soloWant >= 0 && soloWant != mSoloBand && mSoloMix <= 0.f) { mSoloBand = soloWant; mSoloSt.clear(); mSoloHz = 0.f; }
            if (mSoloBand >= 0) {
                const Rt& r = mRt[mSoloBand];
                const int sh = s.b[mSoloBand].shape;
                if (mSoloHz != r.hz || mSoloQ != r.q || mSoloShape != sh) {
                    const double f = std::clamp((double)r.hz, (double)kMinHz, 0.45 * sr);
                    // a cut auditions what it removes, a shelf the side it works on, the rest their band
                    mSoloSt.k = sh == LowCut ? lowpass(f, 0.7071, sr) : sh == HighCut ? highpass(f, 0.7071, sr)
                              : sh == LowShelf ? lowpass(f, 0.7071, sr) : sh == HighShelf ? highpass(f, 0.7071, sr)
                              : sh == Tilt ? highpass(f, 0.5, sr) : bandpass(f, std::max(0.3, (double)r.q), sr);
                    mSoloHz = r.hz; mSoloQ = r.q; mSoloShape = sh;
                }
                mSoloSt.run(mIn, n);
            }
            const float tgt = (soloWant >= 0 && soloWant == mSoloBand) ? 1.f : 0.f;
            const float m0 = mSoloMix, m1 = glideMix(m0, tgt, step);
            const float dm = (m1 - m0) / (float)n;
            for (int j = 0; j < n; ++j) {
                const float m = m0 + dm * (float)(j + 1);
                lr[2 * j] += (mIn[2 * j] - lr[2 * j]) * m;
                lr[2 * j + 1] += (mIn[2 * j + 1] - lr[2 * j + 1]) * m;
            }
            mSoloMix = m1;
            if (m1 <= 0.f) mSoloBand = -1;
        }

        // output gain
        const float og = s.on ? std::pow(10.f, std::clamp(s.outDb, -kMaxDb, kMaxDb) / 20.f) : 1.f;
        if (og != mOut || og != 1.f) {
            const float g0 = mOut;
            float g1 = g0 + (og - g0) * k;
            if (std::fabs(g1 - og) < 1e-4f) g1 = og;
            const float dg = (g1 - g0) / (float)n;
            for (int j = 0; j < n; ++j) { const float g = g0 + dg * (float)(j + 1); lr[2 * j] *= g; lr[2 * j + 1] *= g; }
            mOut = g1;
        }
    }

    Rt mRt[kBands];
    Stage mSoloSt;
    int mSoloBand = -1, mSoloShape = -1;
    float mSoloMix = 0.f, mSoloHz = 0.f, mSoloQ = 0.f;
    float mOut = 1.f;
    float mSr = 0.f;
    float mTmp[2 * kBlock]{}, mIn[2 * kBlock]{};
    std::atomic<float> mDynOut[kBands]{};
};

}  // namespace eq
