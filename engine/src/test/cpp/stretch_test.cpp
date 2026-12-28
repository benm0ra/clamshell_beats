// SPDX-License-Identifier: GPL-3.0-or-later
// The offline pitch and time engine: CLASSIC against a frozen copy of itself, and the modern algorithms against numbers
// a listener would care about (are the hits where they belong and still sharp, is a chord clean, did the vowel stay).
#include "Stretch.h"
#include <cmath>
#include <cstdio>
#include <ctime>
#include <functional>
#include <limits>
#include <random>

// CLASSIC as it shipped, never to be edited: projects saved before the modern engine must sound exactly the same.
namespace frozen {
// Interleaved in → interleaved out. tempo > 1 = faster/shorter. semitones = pitch change.
inline std::vector<float> process(const std::vector<float>& in, int channels, int sampleRate, double tempo, double semitones) {
    if (channels < 1 || in.size() < (size_t)channels * 8) return in;
    tempo = std::clamp(tempo, 0.25, 4.0);
    semitones = std::clamp(semitones, -24.0, 24.0);
    const double p = std::pow(2.0, semitones / 12.0);
    const double alpha = p / tempo;
    const int64_t nIn = (int64_t)(in.size() / channels);
    if (std::fabs(alpha - 1.0) < 1e-6 && std::fabs(p - 1.0) < 1e-6) return in;

    // ---- 1. WSOLA ----
    // ~23 ms grains at 50% overlap, ±~6 ms similarity search: a good, artifact-light default for
    // drums and music loops alike.
    const int N = std::max(256, (int)(0.023 * sampleRate)) & ~1;
    const int Hs = N / 2;
    const int tol = std::max(32, (int)(0.006 * sampleRate));
    std::vector<float> win(N);
    for (int i = 0; i < N; ++i) win[i] = 0.5f - 0.5f * std::cos(2.f * 3.14159265f * i / N);

    const int64_t nOut1 = (int64_t)std::ceil(nIn * alpha) + N;
    std::vector<float> mid((size_t)nOut1 * channels, 0.f), norm((size_t)nOut1, 0.f);
    auto mono = [&](int64_t i) -> float {
        if (i < 0 || i >= nIn) return 0.f;
        float s = 0.f; for (int c = 0; c < channels; ++c) s += in[(size_t)(i * channels + c)];
        return s;
    };

    int64_t prevIn = 0;                      // where the previous grain was read from
    for (int64_t outPos = 0, k = 0; outPos < nOut1 - N; outPos += Hs, ++k) {
        const int64_t nominal = (int64_t)std::llround(k * Hs / alpha);
        int64_t best = nominal;
        if (k > 0) {
            // The "natural continuation" of the previous grain is prevIn + Hs: find the candidate near
            // `nominal` whose first half best matches it (normalized cross-correlation, coarse step).
            const int64_t nat = prevIn + Hs;
            double bestScore = -1e30;
            for (int64_t d = -tol; d <= tol; d += 2) {
                const int64_t cand = nominal + d;
                if (cand < 0 || cand + N >= nIn) continue;
                double xy = 0, xx = 1e-9, yy = 1e-9;
                for (int i = 0; i < Hs; i += 2) {
                    const float a = mono(nat + i), b = mono(cand + i);
                    xy += a * b; xx += a * a; yy += b * b;
                }
                const double score = xy / std::sqrt(xx * yy);
                if (score > bestScore) { bestScore = score; best = cand; }
            }
        }
        best = std::clamp<int64_t>(best, 0, std::max<int64_t>(0, nIn - 1));
        for (int i = 0; i < N; ++i) {
            const int64_t src = best + i;
            if (src >= nIn) break;
            const float w = win[i];
            for (int c = 0; c < channels; ++c) mid[(size_t)((outPos + i) * channels + c)] += in[(size_t)(src * channels + c)] * w;
            norm[(size_t)(outPos + i)] += w;
        }
        prevIn = best;
    }
    const int64_t nMid = std::min<int64_t>(nOut1, (int64_t)std::llround(nIn * alpha));
    for (int64_t i = 0; i < nMid; ++i) {
        const float w = norm[(size_t)i] > 1e-3f ? 1.f / norm[(size_t)i] : 0.f;
        for (int c = 0; c < channels; ++c) mid[(size_t)(i * channels + c)] *= w;
    }

    // ---- 2. resample by p (4-point Hermite) ----
    const int64_t nOut = std::max<int64_t>(1, (int64_t)std::llround(nMid / p));
    std::vector<float> out((size_t)nOut * channels);
    auto at = [&](int64_t i, int c) { i = std::clamp<int64_t>(i, 0, nMid - 1); return mid[(size_t)(i * channels + c)]; };
    for (int64_t j = 0; j < nOut; ++j) {
        const double pos = j * p;
        const int64_t i = (int64_t)pos;
        const float t = (float)(pos - i);
        for (int c = 0; c < channels; ++c) {
            const float xm1 = at(i - 1, c), x0 = at(i, c), x1 = at(i + 1, c), x2 = at(i + 2, c);
            const float c1 = (x1 - xm1) * 0.5f, v = x0 - x1, w = c1 + v, a = w + v + (x2 - x0) * 0.5f, bn = w + a;
            out[(size_t)(j * channels + c)] = std::clamp((((a * t) - bn) * t + c1) * t + x0, -1.f, 1.f);
        }
    }
    return out;
}

} // namespace frozen

static int fails = 0;
#define CHECK(c, ...) do { bool ok_ = (c); char b_[180]; std::snprintf(b_, 180, __VA_ARGS__); std::printf("%-70s %s\n", b_, ok_ ? "PASS" : "FAIL"); if (!ok_) ++fails; } while (0)
static double freqOf(const std::vector<float>& x, int ch, int sr) {   // zero crossings over the middle 80%
    size_t n = x.size() / ch, a = n / 10, b = n - n / 10; int z = 0;
    for (size_t i = a + 1; i < b; ++i) if (x[(i - 1) * ch] < 0 && x[i * ch] >= 0) ++z;
    return z / ((b - a) / (double)sr);
}
using stretch::Algo;
using Buf = std::vector<float>;
static const char* kName[] = {"CLASSIC", "AUTO", "BEATS", "TONES", "VOCAL", "TEXTURE"};
constexpr int SR = 48000;

static double db(double x) { return 20 * std::log10(x + 1e-12); }
static double rmsOf(const Buf& x, size_t a, size_t b) { double s = 0; b = std::min(b, x.size()); for (size_t i = a; i < b; ++i) s += (double)x[i] * x[i]; return std::sqrt(s / std::max<size_t>(1, b - a)); }
static Buf left(const Buf& x) { Buf o(x.size() / 2); for (size_t i = 0; i < o.size(); ++i) o[i] = x[2 * i]; return o; }
static Buf side(const Buf& x, int c) { Buf o(x.size() / 2); for (size_t i = 0; i < o.size(); ++i) o[i] = x[2 * i + (size_t)c]; return o; }

/** Level of one frequency over the middle of a mono sound (Goertzel, Hann window). */
static double goertzel(const Buf& x, double hz) {
    const size_t a = x.size() / 5, n = x.size() - 2 * a;
    const double w = 2 * M_PI * hz / SR, c = 2 * std::cos(w);
    double s1 = 0, s2 = 0;
    for (size_t i = 0; i < n; ++i) { const double s = x[a + i] * (0.5 - 0.5 * std::cos(2 * M_PI * (double)i / (double)n)) + c * s1 - s2; s2 = s1; s1 = s; }
    return std::sqrt(std::max(0.0, s1 * s1 + s2 * s2 - c * s1 * s2)) * 4 / (double)n;
}
/** How many cents the partial near [hz] is off it. */
static double centsOff(const Buf& x, double hz) {
    double best = -1, at = 0;
    for (double step : {10.0, 1.0}) {
        const double from = at;
        for (int i = step > 1 ? -4 : -9; i <= (step > 1 ? 4 : 9); ++i) { const double g = goertzel(x, hz * std::pow(2, (from + i * step) / 1200)); if (g > best) { best = g; at = from + i * step; } }
    }
    return at;
}
/** Energy at the partials it should have against everything else, dB. */
static double clean(const Buf& x, const std::vector<double>& hz) {
    int n = 1; while (n * 2 <= (int)x.size()) n *= 2;
    stretch::Fft f(n);
    Buf re((size_t)n), im((size_t)n, 0.f);
    const size_t off = (x.size() - (size_t)n) / 2;
    for (int i = 0; i < n; ++i) { const double u = 2 * M_PI * i / n; re[(size_t)i] = x[off + (size_t)i] * (float)(0.35875 - 0.48829 * std::cos(u) + 0.14128 * std::cos(2 * u) - 0.01168 * std::cos(3 * u)); }
    f.forward(re.data(), im.data());
    double in = 1e-20, out = 1e-20;
    for (int k = 1; k < n / 2; ++k) {
        const double q = (double)k * SR / n, p = (double)re[(size_t)k] * re[(size_t)k] + (double)im[(size_t)k] * im[(size_t)k];
        bool mine = false;
        for (double h : hz) mine |= std::fabs(q - h) < 4.0;
        (mine ? in : out) += p;
    }
    return 10 * std::log10(in / out);
}

/** A two-bar break: kicks, snares and hats with real gaps, in stereo. [at] gets the frame of every hit. */
static Buf breakbeat(std::vector<int>* at = nullptr) {
    const int step = 6000, n = 32 * step;                   // 1/16 at 120 BPM
    Buf x((size_t)n * 2, 0.f);
    std::mt19937 g(7); std::normal_distribution<float> nd(0, 1);
    auto add = [&](int s, int len, float pan, const std::function<float(double, float)>& f) {
        if (at && (at->empty() || at->back() != s * step)) at->push_back(s * step);
        for (int i = 0; i < len && s * step + i < n; ++i) { const float v = f((double)i / SR, nd(g)); x[(size_t)(2 * (s * step + i))] += v * (1 - pan); x[(size_t)(2 * (s * step + i) + 1)] += v * (1 + pan); }
    };
    for (int s = 0; s < 32; s += 2) {
        const int b = s % 16;
        if (b == 0 || b == 10) add(s, 9000, 0.f, [](double t, float) { return 0.6f * (float)(std::sin(2 * M_PI * (50 * t + 130.0 / 35 * (1 - std::exp(-t * 35)))) * std::exp(-t * 12) * std::min(1.0, t * 2000)); });
        else if (b == 4 || b == 12) add(s, 7000, 0.1f, [](double t, float r) { return (float)((0.3 * r + 0.3 * std::sin(2 * M_PI * 190 * t)) * std::exp(-t * 25)); });
        else add(s, 2500, 0.3f, [](double t, float r) { return (float)(0.2 * r * std::exp(-t * 80)); });
    }
    return x;
}

/** Where [ref] (a short attack) sits in [x] near [around]: frames off, and how alike they are (1 = identical, level included). */
static double findAttack(const Buf& x, const Buf& ref, int around, int reach, double& alike, int step = 1) {
    double rr = 1e-12; for (float v : ref) rr += (double)v * v;
    double best = -1e30; int at = 0;
    for (int d = -reach; d <= reach; d += step) {
        double xy = 0, xx = 1e-12;
        for (size_t i = 0; i < ref.size(); ++i) { const int64_t p = around + d + (int64_t)i; const double v = p >= 0 && p < (int64_t)x.size() ? x[(size_t)p] : 0.f; xy += v * ref[i]; xx += v * v; }
        const double s = 1 - (xx + rr - 2 * xy) / rr;       // 1 when it's the same samples, below that for any difference
        if (s > best) { best = s; at = d; }
    }
    alike = best;
    return at;
}

/** A sung "ah": pulses at [f0] through one strong formant. [glide]: semitones it sways, five times a second. */
static Buf vowel(double secs, double f0, double formant, double glide = 0) {
    Buf x((size_t)(secs * SR));
    double ph = 0;
    for (size_t i = 0; i < x.size(); ++i) {
        const double f = f0 * std::pow(2, glide * std::sin(2 * M_PI * 5 * (double)i / SR) / 12);
        ph += f / SR; ph -= std::floor(ph);
        double v = 0;
        for (int h = 1; h * f0 < 5000; ++h) { const double d = (h * f - formant) / 140; v += (1 / (1 + d * d) + 0.02) * std::cos(2 * M_PI * h * ph); }
        x[i] = (float)(0.1 * v);
    }
    return x;
}
/** The formant: centre of the strongest harmonics of [f0]. */
static double formantOf(const Buf& x, double f0) {
    std::vector<double> a; for (int h = 1; h * f0 < 5000; ++h) a.push_back(goertzel(x, h * f0));
    size_t m = 0; for (size_t i = 0; i < a.size(); ++i) if (a[i] > a[m]) m = i;
    double s = 0, w = 0;
    for (size_t i = m >= 2 ? m - 2 : 0; i <= std::min(a.size() - 1, m + 2); ++i) { s += a[i] * a[i] * (double)(i + 1) * f0; w += a[i] * a[i]; }
    return s / w;
}
/** Peak against average over each 20 ms: high for a voice's sharp pulses, low once they're smeared into a chorus. */
static double pulse(const Buf& x) {
    std::vector<double> c;
    for (size_t i = x.size() / 8; i + 960 < x.size() * 7 / 8; i += 960) { double p = 0; for (size_t k = 0; k < 960; ++k) p = std::max(p, (double)std::fabs(x[i + k])); c.push_back(p / (rmsOf(x, i, i + 960) + 1e-9)); }
    std::nth_element(c.begin(), c.begin() + (long)(c.size() / 2), c.end());
    return c[c.size() / 2];
}

static void classic() {
    std::mt19937 g(3); std::uniform_real_distribution<float> u(-0.9f, 0.9f);
    Buf noise(12000); for (auto& v : noise) v = u(g);
    Buf drums = breakbeat(); drums.resize(36000);
    bool same = true; int n = 0;
    for (const auto* in : {&noise, &drums})
        for (int ch : {1, 2})
            for (auto [t, s] : {std::pair{1.0, 3.0}, {0.7, 0.0}, {1.31, -5.5}, {4.0, 24.0}, {1.0, 0.0}}) {
                const auto want = frozen::process(*in, ch, SR, t, s);
                same &= stretch::process(*in, ch, SR, t, s, Algo::Classic, 5.0) == want;
                ++n;
            }
    CHECK(same, "CLASSIC is bit-identical to the old engine (%d renders)", n);
}

static void lengthsAndEdges() {
    std::mt19937 g(5); std::uniform_real_distribution<float> u(-0.5f, 0.5f);
    bool len = true, fin = true, quiet = true; int n = 0;
    for (int a = 1; a <= 5; ++a)
        for (int ch : {1, 2})
            for (int frames : {1, 7, 239, 240, 700, 2047, 9111})
                for (auto [t, s] : {std::pair{0.25, 24.0}, {4.0, -24.0}, {0.9137, 3.0}, {1.0, -7.0}, {4.0, 24.0}, {1.7, 0.0}}) {
                    Buf x((size_t)(frames * ch)); for (auto& v : x) v = u(g);
                    const auto o = stretch::process(x, ch, SR, t, s, (Algo)a, a == 4 ? 3.0 : 0.0);
                    len &= (int64_t)o.size() == ch * std::max<int64_t>(1, std::llround(frames / t));
                    for (float v : o) fin &= !stretch::notFinite(v) && std::fabs(v) <= 2.f;
                    const auto z = stretch::process(Buf(x.size(), 0.f), ch, SR, t, s, (Algo)a);
                    for (float v : z) quiet &= v == 0.f;
                    ++n;
                }
    CHECK(len, "every length is exactly round(n / tempo) (%d renders, from 1 frame up)", n);
    CHECK(fin, "nothing is ever NaN, infinite or out of range");
    CHECK(quiet, "silence stays silent");
    CHECK(stretch::process(Buf{}, 2, SR, 2.0, 3.0, Algo::Tones).empty(), "an empty sound is left alone");
    for (int a = 1; a <= 5; ++a) {
        const auto o = stretch::process(Buf(40000, 0.25f), 1, SR, 0.8, 4, (Algo)a);
        double worst = 0; for (size_t i = 1000; i + 1000 < o.size(); ++i) worst = std::max(worst, (double)std::fabs(o[i] - 0.25f));
        // grains that don't line up add as power, so a constant (the one thing that always lines up) reads high there
        if (a != 5) CHECK(worst < 0.02, "DC stays put: %s, off by %.4f at worst", kName[a], worst);
    }
    Buf bad(20000); for (size_t i = 0; i < bad.size(); ++i) bad[i] = 0.3f * (float)std::sin((double)i * 0.05);
    bad[5000] = std::numeric_limits<float>::quiet_NaN(); bad[9000] = std::numeric_limits<float>::infinity();
    bool ok = true;
    for (int a = 1; a <= 5; ++a) { const auto o = stretch::process(bad, 1, SR, 1.2, 2, (Algo)a); for (float v : o) ok &= !stretch::notFinite(v); ok &= rmsOf(o, 0, o.size()) > 0.1; }
    CHECK(ok, "a NaN in the sample doesn't spread");
    Buf same = breakbeat();
    CHECK(stretch::process(same, 2, SR, 1, 0, Algo::Tones) == same && stretch::process(same, 2, SR, 1, 0, Algo::Vocal) == same, "tempo 1, 0 st: untouched");
    int asked = 0;
    const stretch::Cancel stop{[](void* c) { return ++*static_cast<int*>(c) > 3; }, &asked};
    CHECK(stretch::process(same, 2, SR, 0.8, 2, Algo::Tones, 0, stop).empty() && asked == 4, "a render that's told to stop gives nothing back");
}

static void pitch() {
    Buf x(SR); for (size_t i = 0; i < x.size(); ++i) x[i] = 0.4f * (float)std::sin(2 * M_PI * 440 * (double)i / SR);
    for (int a : {2, 3, 4}) {
        double worst = 0, lvl = 0;
        for (double s : {-12.0, -5.0, -0.5, 1.0, 3.0, 7.0, 12.0}) for (double t : {0.8, 1.0, 1.25}) {
            const auto o = stretch::process(x, 1, SR, t, s, (Algo)a);
            worst = std::max(worst, std::fabs(centsOff(o, 440 * std::pow(2, s / 12))));
            lvl = std::max(lvl, std::fabs(db(rmsOf(o, o.size() / 4, o.size() / 2) / rmsOf(x, 0, x.size()))));
        }
        CHECK(worst <= 3, "%s: pitch within %.0f cents over 21 settings", kName[a], worst);
        CHECK(lvl < (a == 4 ? 1.5 : 0.5), "%s: level kept (%.2f dB off at worst)", kName[a], lvl);
    }
    // aliasing: a 15 kHz tone up an octave belongs at 30 kHz, which isn't there: it must vanish, not fold to 18 kHz
    Buf hi(SR); for (size_t i = 0; i < hi.size(); ++i) hi[i] = 0.4f * (float)std::sin(2 * M_PI * 15000 * (double)i / SR);
    const double was = db(goertzel(stretch::process(hi, 1, SR, 1, 12), 18000)), now = db(goertzel(stretch::process(hi, 1, SR, 1, 12, Algo::Tones), 18000));
    CHECK(now < -80 && was > -30, "band-limited: 15 kHz up an octave folds back at %.0f dB (CLASSIC %.0f)", now, was);
}

static void beats() {
    std::vector<int> at; const auto x = breakbeat(&at);
    const auto on = stretch::OnsetDetector().run({x.data(), (int64_t)x.size() / 2, 2, SR});
    int found = 0; double off = 0;
    for (int h : at) for (const auto& o : on) if (std::llabs(o.frame - h) < 480) { ++found; off = std::max(off, std::fabs((double)(o.frame - h)) / 48); break; }
    CHECK(found == (int)at.size() && on.size() <= at.size() + 2 && off < 2, "onsets: %d of %d hits, %d extra, worst %.2f ms off", found, (int)at.size(), (int)(on.size() - (size_t)found), off);
    const auto dry = left(x);
    for (auto [t, a] : {std::pair{0.75, 2}, {0.75, 3}, {1.3, 2}, {1.3, 3}, {0.5, 2}}) {
        double late[2] = {0, 0}, same[2] = {0, 0}, worst = 1; int doubled = 0;
        for (int which = 0; which < 2; ++which) {
            const auto o = left(stretch::process(x, 2, SR, t, 0, which ? (Algo)a : Algo::Classic));
            for (int h : at) {
                const Buf ref(dry.begin() + h, dry.begin() + h + 480);     // the first 10 ms of the hit
                double alike;
                const double d = findAttack(o, ref, (int)std::lround(h / t), 600, alike);
                late[which] = std::max(late[which], std::fabs(d) / 48); same[which] += alike / (double)at.size();
                if (!which) continue;
                worst = std::min(worst, alike);
                // the same attack again a little later is a doubled hit (a kick's own next cycles look alike: only where the original doesn't)
                double again = 0, self = 0, q;
                for (int e = 600; e < 1800; e += 40) { findAttack(o, ref, (int)std::lround(h / t) + e, 20, q, 4); again = std::max(again, q); findAttack(dry, ref, h + e, 20, q, 4); self = std::max(self, q); }
                doubled += again > 0.5 && self < 0.3;
            }
        }
        CHECK(late[1] < 2 && late[1] < late[0], "%s x%.2f: every hit within %.2f ms (CLASSIC %.1f)", kName[a], t, late[1], late[0]);
        CHECK(same[1] > 0.95 && worst > 0.8 && same[1] > same[0] - 0.001, "%s x%.2f: attacks %.3f the same (CLASSIC %.3f)", kName[a], t, same[1], same[0]);
        CHECK(doubled == 0, "%s x%.2f: no hit heard twice", kName[a], t);
    }
}

static void tones() {
    const std::vector<double> notes{130.81, 164.81, 196.0};
    Buf x((size_t)SR * 4 * 2, 0.f);
    std::vector<double> partials;
    for (double f : notes) for (int h = 1; h <= 8; ++h) {
        partials.push_back(f * h);
        for (size_t i = 0; i < x.size() / 2; ++i) { const double p = 2 * M_PI * f * h * (double)i / SR + h; x[2 * i] += (float)(0.08 / h * std::sin(p)); x[2 * i + 1] += (float)(0.08 / h * std::sin(p + 0.9)); }
    }
    for (auto [t, s] : {std::pair{0.8, 0.0}, {1.25, 0.0}, {1.0, 3.0}, {1.0, -4.0}}) {
        std::vector<double> want; for (double p : partials) want.push_back(p * std::pow(2, s / 12));
        const auto o = stretch::process(x, 2, SR, t, s, Algo::Tones);
        const double was = clean(left(stretch::process(x, 2, SR, t, s)), want), now = clean(left(o), want);
        CHECK(now > 12 && now > was + 8, "TONES x%.2f %+.0f st: chord %.1f dB over the mess (CLASSIC %.1f)", t, s, now, was);
        // the right channel leads by the same angle as it did going in
        const auto l = side(o, 0), r = side(o, 1);
        double lr = 0, ll = 1e-12, rr = 1e-12; for (size_t i = l.size() / 4; i < l.size() * 3 / 4; ++i) { lr += l[i] * r[i]; ll += l[i] * l[i]; rr += r[i] * r[i]; }
        CHECK(std::fabs(lr / std::sqrt(ll * rr) - std::cos(0.9)) < 0.01, "TONES x%.2f %+.0f st: stereo image kept (%.3f, was %.3f)", t, s, lr / std::sqrt(ll * rr), std::cos(0.9));
    }
    for (int a : {2, 3, 4, 5}) {
        Buf hard((size_t)SR * 2, 0.f); for (size_t i = 0; i < hard.size() / 2; ++i) hard[2 * i] = x[2 * i];
        const auto o = stretch::process(hard, 2, SR, 0.85, 2, (Algo)a);
        CHECK(rmsOf(side(o, 1), 0, o.size()) < 1e-5 && rmsOf(side(o, 0), 0, o.size()) > 0.03, "%s: a hard-left sound stays hard left", kName[a]);
    }
    // a one-bar loop of whole cycles closes on itself: the jump over the seam is no bigger than inside the sound
    Buf loop((size_t)SR); for (size_t i = 0; i < loop.size(); ++i) loop[i] = (float)(0.3 * std::sin(2 * M_PI * 200 * (double)i / SR) + 0.1 * std::sin(2 * M_PI * 501 * (double)i / SR));
    for (int a : {2, 3, 4, 5}) {
        const auto o = stretch::process(loop, 1, SR, 0.87, 0, (Algo)a);
        double inside = 0; for (size_t i = 1; i < o.size(); ++i) inside = std::max(inside, (double)std::fabs(o[i] - o[i - 1]));
        const double seam = std::fabs(o.front() - o.back());
        CHECK(seam < inside * 1.1, "%s: the loop closes (jump %.4f at the seam, %.4f inside)", kName[a], seam, inside);
    }
}

static void vocal() {
    const double f0 = 120, fm = 1200;
    const auto x = vowel(1, f0, fm);
    for (double s : {5.0, -5.0, 9.0}) {
        const double p = std::pow(2, s / 12), was = formantOf(stretch::process(x, 1, SR, 1, s), f0 * p);
        const auto o = stretch::process(x, 1, SR, 1, s, Algo::Vocal);
        const double now = formantOf(o, f0 * p);
        CHECK(std::fabs(now - fm) < 90 && std::fabs(was - fm) > 200, "VOCAL %+.0f st: the vowel stays at %.0f Hz of %.0f (CLASSIC %.0f)", s, now, fm, was);
    }
    for (double f : {6.0, -6.0}) {
        const auto o = stretch::process(x, 1, SR, 1, 0, Algo::Vocal, f);
        const double want = fm * std::pow(2, f / 12), got = formantOf(o, f0);
        CHECK(std::fabs(got - want) < 110 && std::fabs(centsOff(o, 1200)) <= 3, "VOCAL formant %+.0f st: vowel to %.0f Hz (want %.0f), pitch still %.0f", f, got, want, f0);
    }
    const auto sung = vowel(2, f0, fm, 0.4);
    const double in = pulse(sung), v = pulse(stretch::process(sung, 1, SR, 0.75, 0, Algo::Vocal)), t = pulse(stretch::process(sung, 1, SR, 0.75, 0, Algo::Tones));
    CHECK(v > 0.9 * in && t < v, "VOCAL: a wavering voice keeps its pulses (%.2f of %.2f; TONES %.2f)", v, in, t);
}

static void autoPick() {
    auto pick = [](const Buf& x, int ch, double formant = 0) { Algo u = Algo::Auto; stretch::process(x, ch, SR, 0.9, 1, Algo::Auto, formant, {}, &u); return (int)u; };
    Buf chord((size_t)SR * 2, 0.f), bass = chord;
    for (size_t i = 0; i < chord.size(); ++i) {
        for (double f : {220.0, 277.2, 329.6}) for (int h = 1; h < 6; ++h) chord[i] += (float)(0.08 / h * std::sin(2 * M_PI * f * h * (double)i / SR + h));
        for (int h = 1; h < 12; ++h) bass[i] += (float)(0.15 / h * std::sin(2 * M_PI * 55 * h * (double)i / SR));
    }
    auto mix = breakbeat(); for (size_t i = 0; i < mix.size() / 2; ++i) { const float c = chord[i % chord.size()]; mix[2 * i] = 0.6f * mix[2 * i] + c; mix[2 * i + 1] = 0.6f * mix[2 * i + 1] + c; }
    auto hit = breakbeat(); hit.resize(2 * 9000);
    const auto drums = breakbeat();
    CHECK(pick(drums, 2) == 2, "AUTO: a break is BEATS (%s)", kName[pick(drums, 2)]);
    CHECK(pick(hit, 2) == 2, "AUTO: one drum hit is BEATS (%s)", kName[pick(hit, 2)]);
    CHECK(pick(chord, 1) == 3, "AUTO: a chord is TONES (%s)", kName[pick(chord, 1)]);
    CHECK(pick(bass, 1) == 3, "AUTO: a bass note is TONES (%s)", kName[pick(bass, 1)]);
    CHECK(pick(mix, 2) == 3, "AUTO: drums over chords is TONES (%s)", kName[pick(mix, 2)]);
    CHECK(pick(vowel(2, 130, 900, 0.5), 1) == 4, "AUTO: a voice is VOCAL");
    CHECK(pick(chord, 1, 3) == 4, "AUTO: a formant shift means VOCAL");
}

int main() {
    const int sr = 48000;
    std::vector<float> sine(sr * 2 * 2);    // 2 s stereo 440 Hz
    for (int i = 0; i < sr * 2; ++i) sine[2 * i] = sine[2 * i + 1] = 0.5f * (float)std::sin(2 * M_PI * 440 * i / sr);
    struct Case { double tempo, semis, expLen, expHz; };
    Case cs[] = {{0.5, 0, 4.0, 440}, {1.5, 0, 2.0 / 1.5, 440}, {1.0, 12, 2.0, 880}, {1.0, -5, 2.0, 440 * std::pow(2, -5 / 12.0)},
                 {140.0 / 93.0, 4, 2.0 / (140.0 / 93.0), 440 * std::pow(2, 4 / 12.0)}};
    for (auto& c : cs) {
        auto out = stretch::process(sine, 2, sr, c.tempo, c.semis);
        double len = out.size() / 2.0 / sr, hz = freqOf(out, 2, sr);
        CHECK(std::fabs(len - c.expLen) < 0.01 && std::fabs(hz - c.expHz) < c.expHz * 0.01,
              "tempo ×%.3f, %+.0f st → %.3f s (exp %.3f), %.1f Hz (exp %.1f)", c.tempo, c.semis, len, c.expLen, hz, c.expHz);
    }
    // Rhythm: clicks every 0.25 s stay evenly spaced (at 0.375 s) after a 1.5× slow-down
    std::vector<float> clicks(sr * 2, 0.f);
    for (int k = 0; k < 8; ++k) for (int i = 0; i < 200; ++i) clicks[k * sr / 4 + i] = (float)std::exp(-i / 30.0) * (i % 2 ? 1 : -1) * 0.8f;
    auto sl = stretch::process(clicks, 1, sr, 1.0 / 1.5, 0);
    int found = 0; double maxErr = 0;
    for (int k = 1; k < 8; ++k) {
        const int expect = (int)(k * 0.375 * sr); int best = -1; float bv = 0;
        for (int i = expect - 1500; i < expect + 1500 && i < (int)sl.size(); ++i) if (std::fabs(sl[i]) > bv) { bv = std::fabs(sl[i]); best = i; }
        if (bv > 0.2f) { ++found; maxErr = std::max(maxErr, std::fabs(best - expect) / (double)sr * 1000); }
    }
    CHECK(found == 7 && maxErr < 12.0, "transients keep their timing after stretch (%d/7, worst %.1f ms)", found, maxErr);
    auto same = stretch::process(sine, 2, sr, 1.0, 0.0);
    CHECK(same == sine, "tempo 1 / 0 st is a bit-exact passthrough");
    bool fin = true; for (float v : stretch::process(sine, 2, sr, 0.25, 24)) fin &= std::isfinite(v);
    CHECK(fin, "extreme settings stay finite");
    const auto t0 = std::clock();                           // CPU time: other jobs on the machine don't count
    std::vector<float> loop(sr * 8 * 2, 0.f); for (size_t i = 0; i < loop.size(); ++i) loop[i] = (float)std::sin(i * 0.01) * 0.3f;
    stretch::process(loop, 2, sr, 1.5, 3);
    double ms = 1000.0 * (double)(std::clock() - t0) / CLOCKS_PER_SEC;
    CHECK(ms < 4000, "8 s stereo loop stretched in %.0f ms (desktop, -O1 + sanitizers)", ms);
    for (int a : {2, 3, 4, 5}) {
        const auto t1 = std::clock();
        stretch::process(loop, 2, sr, 1.1, 3, (stretch::Algo)a);
        ms = 1000.0 * (double)(std::clock() - t1) / CLOCKS_PER_SEC;
        CHECK(ms < 6000, "8 s stereo loop through %s in %.0f ms", kName[a], ms);
    }
    classic();
    lengthsAndEdges();
    pitch();
    beats();
    tones();
    vocal();
    autoPick();
    {   // LINK: pitch and time together are a record at another speed. A hit keeps its shape: it's the same wave, read faster
        for (int a : {1, 2, 3, 4}) for (double tempo : {0.8, 1.25}) {
            std::vector<float> x(48000, 0.f);
            for (int i = 0; i < 24000; ++i) x[(size_t)(12000 + i)] = 0.7f * std::exp(-(float)i / 6000.f) * (float)std::sin(2 * 3.14159265358979 * 300.0 * i / 48000.0);
            const auto y = stretch::process(x, 1, 48000, tempo, 12.0 * std::log2(tempo), (stretch::Algo)a);
            double worst = 0;
            for (size_t j = 0; j < y.size(); ++j) {
                const double at = (double)j * tempo; const auto i = (size_t)at;
                if (i + 1 >= x.size() || std::fabs(at - 12000.0) < 64) continue;
                worst = std::max(worst, std::fabs((double)y[j] - (x[i] + (at - (double)i) * (x[i + 1] - x[i]))));
            }
            CHECK((int64_t)y.size() == std::llround(48000 / tempo) && worst < 0.01, "linked at x%.2f through %s is a plain resample (worst %.4f)", tempo, kName[a], worst);
        }
    }
    {   // a hit soon after the start, squashed hard: the first piece folds into the next one
        long n = 0; bool ok = true;
        for (int a : {1, 2, 3, 4, 5}) for (int ms : {15, 28, 45, 60, 90}) for (double tempo : {1.0, 1.3, 2.0}) for (double semis : {-24.0, -16.0, -5.0}) {
            std::vector<float> x(24000, 0.f); uint32_t r = 1;
            for (int at : {0, ms * 48, 12000}) for (int i = 0; i < 6000 && at + i < 24000; ++i) { r = r * 1664525u + 1013904223u; x[(size_t)(at + i)] += 0.5f * std::exp(-(float)i / 700.f) * ((float)(r >> 8) / 8388608.f - 1.f); }
            const auto y = stretch::process(x, 1, 48000, tempo, semis, (stretch::Algo)a);
            ok &= !y.empty(); for (float v : y) ok &= std::isfinite(v);
            ++n;
        }
        CHECK(ok, "hits close to the start, pitched far down or sped up: %ld renders", n);
    }
    std::printf(fails ? "\n%d FAILED\n" : "\nall passed\n", fails); return fails != 0;
}
