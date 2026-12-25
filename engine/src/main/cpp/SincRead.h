// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
// The sampler's read head: a polyphase windowed-sinc interpolator (Kaiser window, 128 phases with the
// kernel interpolated between them). Played above its own pitch a sample has more treble than the output
// can hold, which would fold back as metallic aliasing, so every range of speeds has its own kernel: the
// cutoff follows the speed, and the kernel gets longer so it stays steep.
//
// Two sets: `hq` for normal use, and a shorter one the engine picks when very many voices sound at once.
// Up to unity speed both are the same 16 taps, so switching is inaudible. RT-safe once built: call
// tables() from the main thread first (every SamplerVoice does, when the engine is constructed).

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <cstring>
#include <vector>

namespace sinc {

constexpr int kPhases = 128;
constexpr int kMaxTaps = 64;

struct Bank { float top; int taps; const float* tab; };   // used up to `top` source frames per output frame

class Tables {
public:
    static constexpr int kBanks = 12;
    Tables() {
        static constexpr float tops[kBanks] = {1.12f, 1.34f, 1.6f, 2.02f, 2.6f, 3.4f, 4.1f, 5.8f, 8.2f, 12.f, 17.f, 1e9f};
        static constexpr int hq[kBanks] = {16, 24, 24, 32, 48, 48, 64, 64, 64, 64, 64, 64};
        static constexpr int lq[kBanks] = {16, 16, 16, 24, 24, 24, 32, 32, 32, 32, 32, 32};
        size_t total = 0;
        for (int i = 0; i < kBanks; ++i) total += (size_t)(hq[i] + lq[i]) * (kPhases + 2);
        mData.resize(total);
        float* p = mData.data();
        for (int set = 0; set < 2; ++set)
            for (int i = 0; i < kBanks; ++i) {
                const int taps = set ? lq[i] : hq[i];
                const double cut = i == 0 ? 0.95 : 0.95 / std::min(tops[i], 24.f);
                build(p, taps, cut);
                mBank[set][i] = Bank{tops[i], taps, p};
                p += (size_t)taps * (kPhases + 2);
            }
    }
    const Bank& pick(double step, bool hq) const {
        const Bank* b = mBank[hq ? 0 : 1];
        int i = 0;
        while (i < kBanks - 1 && step > (double)b[i].top) ++i;
        return b[i];
    }

private:
    static double bessel0(double x) {
        double s = 1.0, t = 1.0;
        for (int k = 1; k < 40; ++k) { t *= (x / (2.0 * k)) * (x / (2.0 * k)); s += t; }
        return s;
    }
    // Row p holds the taps for a read p/128 of the way from source frame (taps/2 - 1) to the next one.
    static void build(float* out, int taps, double cut) {
        constexpr double pi = 3.14159265358979323846, beta = 6.0;
        const double half = taps * 0.5, norm = bessel0(beta);
        for (int p = 0; p <= kPhases + 1; ++p) {
            const double t = std::min(1.0, (double)p / kPhases);      // (one spare row: a fraction that rounds up to 1)
            double row[kMaxTaps], sum = 0.0;
            for (int k = 0; k < taps; ++k) {
                const double x = (double)(k - (taps / 2 - 1)) - t, w = x / half;
                const double s = std::fabs(x) < 1e-9 ? cut : std::sin(pi * cut * x) / (pi * x);
                row[k] = std::fabs(w) >= 1.0 ? 0.0 : s * bessel0(beta * std::sqrt(1.0 - w * w)) / norm;
                sum += row[k];
            }
            for (int k = 0; k < taps; ++k) *out++ = (float)(row[k] / sum);   // every phase passes DC at exactly 1
        }
    }
    std::vector<float> mData;
    Bank mBank[2][kBanks]{};
};

inline const Tables& tables() { static const Tables t; return t; }

// Four floats at a time (NEON / SSE), written out so the stereo loop doesn't depend on the compiler
// untangling interleaved samples. Without the builtin (old g++) plain loops do the same sums.
#if defined(__has_builtin)
#if __has_builtin(__builtin_shufflevector)
#define TB_SINC_V4 1
#endif
#endif
#ifdef TB_SINC_V4
typedef float V4 __attribute__((vector_size(16)));
inline V4 load4(const float* p) { V4 v; std::memcpy(&v, p, sizeof v); return v; }
#endif

// n outputs at x0, x0 + step, … (in frames of src; x0 >= N/2 - 1). CH = interleaved channels.
template <int CH, int N>
inline void readN(const float* src, double x0, double step, int n, const float* tab, float* __restrict L, float* __restrict R) {
    for (int i = 0; i < n; ++i) {
        const double x = x0 + step * i;
        const int ip = (int)x;
        const float f = (float)(x - ip) * (float)kPhases;
        const int p = (int)f;
        const float t = f - (float)p;
        const float* a = tab + (size_t)p * N;
        const float* b = a + N;
        const float* d = src + (ptrdiff_t)(ip - (N / 2 - 1)) * CH;
#ifdef TB_SINC_V4
        const V4 vt = {t, t, t, t};
        V4 s0 = {0.f, 0.f, 0.f, 0.f}, s1 = s0;
        for (int k = 0; k < N; k += 4) {
            const V4 ca = load4(a + k), c = ca + vt * (load4(b + k) - ca);
            if constexpr (CH == 1) { if (k & 4) s1 += c * load4(d + k); else s0 += c * load4(d + k); }
            else {
                s0 += __builtin_shufflevector(c, c, 0, 0, 1, 1) * load4(d + 2 * k);
                s1 += __builtin_shufflevector(c, c, 2, 2, 3, 3) * load4(d + 2 * k + 4);
            }
        }
        const V4 s = s0 + s1;
        if constexpr (CH == 1) L[i] = (s[0] + s[1]) + (s[2] + s[3]);
        else { L[i] = s[0] + s[2]; R[i] = s[1] + s[3]; }
#else
        float l = 0.f, r = 0.f;
        for (int k = 0; k < N; ++k) {
            const float c = a[k] + t * (b[k] - a[k]);
            l += c * d[CH * k];
            if constexpr (CH == 2) r += c * d[2 * k + 1];
        }
        L[i] = l;
        if constexpr (CH == 2) R[i] = r;
#endif
    }
}

template <int CH>
inline void read(const Bank& b, const float* src, double x0, double step, int n, float* L, float* R) {
    switch (b.taps) {
        case 16: readN<CH, 16>(src, x0, step, n, b.tab, L, R); break;
        case 24: readN<CH, 24>(src, x0, step, n, b.tab, L, R); break;
        case 32: readN<CH, 32>(src, x0, step, n, b.tab, L, R); break;
        case 48: readN<CH, 48>(src, x0, step, n, b.tab, L, R); break;
        default: readN<CH, 64>(src, x0, step, n, b.tab, L, R); break;
    }
}

}  // namespace sinc
