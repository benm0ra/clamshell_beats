// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
// The FFT behind the pitch and time engine: complex, power-of-two, Stockham radix-4 on split re / im arrays, so
// the inner loops vectorise (NEON on the device) and nothing needs bit reversal. Header-only, Android-free.
// The tables are built once per size; transforms don't allocate.
#include <cmath>
#include <utility>
#include <vector>

namespace stretch {

constexpr double kPi = 3.14159265358979323846;

class Fft {
public:
    explicit Fft(int n) : mN(n), mTwR((size_t)n), mTwI((size_t)n), mTr((size_t)n), mTi((size_t)n) {
        for (int k = 0; k < n; ++k) { mTwR[(size_t)k] = (float)std::cos(2 * kPi * k / n); mTwI[(size_t)k] = (float)-std::sin(2 * kPi * k / n); }
        const int m = n / 4;
        for (int j = 0; j < 3; ++j) {
            mW1[j].resize((size_t)m); mW1[j + 3].resize((size_t)m);
            for (int p = 0; p < m; ++p) { mW1[j][(size_t)p] = mTwR[(size_t)((j + 1) * p)]; mW1[j + 3][(size_t)p] = mTwI[(size_t)((j + 1) * p)]; }
        }
    }
    int size() const { return mN; }

    void forward(float* re, float* im) { run(re, im); }
    /** Unscaled inverse: divide by size() yourself. */
    void inverse(float* re, float* im) { run(im, re); }

private:
    void run(float* re, float* im) {
        float *xr = re, *xi = im, *yr = mTr.data(), *yi = mTi.data();
        int n = mN, s = 1;
        while (n >= 4) {
            if (s == 1) first(n, xr, xi, yr, yi);
            else if (s == 4) stage<4>(n, 4, xr, xi, yr, yi);
            else stage<0>(n, s, xr, xi, yr, yi);
            std::swap(xr, yr); std::swap(xi, yi);
            n /= 4; s *= 4;
        }
        if (n == 2) {
            last2(s, xr, xi, yr, yi);
            std::swap(xr, yr); std::swap(xi, yi);
        }
        if (xr != re) for (int i = 0; i < mN; ++i) { re[i] = xr[i]; im[i] = xi[i]; }
    }

    static void last2(int s, const float* __restrict xr, const float* __restrict xi, float* __restrict yr, float* __restrict yi) {
        for (int q = 0; q < s; ++q) {
            const float ar = xr[q], ai = xi[q], br = xr[q + s], bi = xi[q + s];
            yr[q] = ar + br; yi[q] = ai + bi; yr[q + s] = ar - br; yi[q + s] = ai - bi;
        }
    }

    void first(int n, const float* __restrict xr, const float* __restrict xi, float* __restrict yr, float* __restrict yi) const {
        const int m = n / 4;
        const float *__restrict w1r = mW1[0].data(), *__restrict w2r = mW1[1].data(), *__restrict w3r = mW1[2].data();
        const float *__restrict w1i = mW1[3].data(), *__restrict w2i = mW1[4].data(), *__restrict w3i = mW1[5].data();
        for (int p = 0; p < m; ++p) {
            const float ar = xr[p], ai = xi[p], br = xr[p + m], bi = xi[p + m];
            const float cr = xr[p + 2 * m], ci = xi[p + 2 * m], dr = xr[p + 3 * m], di = xi[p + 3 * m];
            const float s0r = ar + cr, s0i = ai + ci, s1r = ar - cr, s1i = ai - ci;
            const float s2r = br + dr, s2i = bi + di, s3r = bi - di, s3i = dr - br;      // -j(b - d)
            const float t1r = s1r + s3r, t1i = s1i + s3i, t2r = s0r - s2r, t2i = s0i - s2i, t3r = s1r - s3r, t3i = s1i - s3i;
            yr[4 * p] = s0r + s2r;                         yi[4 * p] = s0i + s2i;
            yr[4 * p + 1] = t1r * w1r[p] - t1i * w1i[p];   yi[4 * p + 1] = t1r * w1i[p] + t1i * w1r[p];
            yr[4 * p + 2] = t2r * w2r[p] - t2i * w2i[p];   yi[4 * p + 2] = t2r * w2i[p] + t2i * w2r[p];
            yr[4 * p + 3] = t3r * w3r[p] - t3i * w3i[p];   yi[4 * p + 3] = t3r * w3i[p] + t3i * w3r[p];
        }
    }

    template <int S> void stage(int n, int sRun, const float* __restrict xr, const float* __restrict xi, float* __restrict yr, float* __restrict yi) const {
        const int s = S ? S : sRun, m = n / 4;
        for (int p = 0; p < m; ++p) {
            const int k = p * s;
            const float w1r = mTwR[(size_t)k], w1i = mTwI[(size_t)k], w2r = mTwR[(size_t)(2 * k)], w2i = mTwI[(size_t)(2 * k)], w3r = mTwR[(size_t)(3 * k)], w3i = mTwI[(size_t)(3 * k)];
            const float *__restrict a = xr + s * p, *__restrict ai_ = xi + s * p;
            float *__restrict o = yr + s * 4 * p, *__restrict oi = yi + s * 4 * p;
            const int m1 = s * m, m2 = 2 * m1, m3 = 3 * m1;
            for (int q = 0; q < s; ++q) {
                const float s0r = a[q] + a[q + m2], s0i = ai_[q] + ai_[q + m2], s1r = a[q] - a[q + m2], s1i = ai_[q] - ai_[q + m2];
                const float s2r = a[q + m1] + a[q + m3], s2i = ai_[q + m1] + ai_[q + m3], s3r = ai_[q + m1] - ai_[q + m3], s3i = a[q + m3] - a[q + m1];
                const float t1r = s1r + s3r, t1i = s1i + s3i, t2r = s0r - s2r, t2i = s0i - s2i, t3r = s1r - s3r, t3i = s1i - s3i;
                o[q] = s0r + s2r;                       oi[q] = s0i + s2i;
                o[q + s] = t1r * w1r - t1i * w1i;       oi[q + s] = t1r * w1i + t1i * w1r;
                o[q + 2 * s] = t2r * w2r - t2i * w2i;   oi[q + 2 * s] = t2r * w2i + t2i * w2r;
                o[q + 3 * s] = t3r * w3r - t3i * w3i;   oi[q + 3 * s] = t3r * w3i + t3i * w3r;
            }
        }
    }

    int mN;
    std::vector<float> mTwR, mTwI, mTr, mTi, mW1[6];
};

} // namespace stretch
