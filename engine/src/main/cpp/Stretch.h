// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
// Offline time-stretch + pitch-shift for KEY MATCH, STRETCH and per-pad WARP ("keep tempo when you change key,
// keep key when you change tempo"). Runs on the worker thread and always renders from the ORIGINAL sample, so
// repeated key or BPM changes never stack up quality loss. Header-only and Android-free (tested on desktop).
//
// Two generations live here. `process(in, ch, sr, tempo, semis)` is CLASSIC, the one-size WSOLA older projects were
// made with: it must stay bit-identical (stretch_test holds a frozen copy to compare with). The overload that takes
// an Algo is the modern engine: BEATS, TONES, VOCAL, TEXTURE and AUTO, in StretchRender.h and StretchDetect.h.
//
// CLASSIC's method: WSOLA (waveform-similarity overlap-add) changes duration without changing pitch, then a
// cubic resampler changes pitch (and duration back). For pitch p (ratio) and tempo t (ratio):
//   1. WSOLA stretch by  alpha = p / t   (length × p/t, pitch unchanged)
//   2. resample by p                     (length ÷ p, pitch × p)
//   → final length = original / t, pitch × p.

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <vector>

#include "StretchDetect.h"
#include "StretchRender.h"

namespace stretch {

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

/** Ordinals match com.thorbox.model.StretchAlgo. */
enum class Algo : int { Classic, Auto, Beats, Tones, Vocal, Texture };

/**
 * AUTO's rule, on numbers from describe():
 *  1. a formant shift is asked for → VOCAL (nothing else can do it)
 *  2. hits that start at their loudest and die away before the next one: drums, or a single drum → BEATS
 *  3. one repeating pitch that slides or wavers the way a voice does, without a drum loop's hits → VOCAL
 *  4. anything else that dies away between hits, or plain noise → BEATS
 *  5. the rest (chords, pads, basses, full mixes) → TONES, which keeps clear attacks too
 * TEXTURE and CLASSIC are never picked: they are a choice, not a fit.
 */
inline Algo choose(const Content& c, double formant) {
    if (std::fabs(formant) > 0.01) return Algo::Vocal;
    const bool dies = c.sustain < 0.25f && c.tonal < 0.8f;
    if (dies && c.punch > 0.8f) return Algo::Beats;
    if (c.hitRate < 2.f && c.periodic > 0.6f && c.glide > 6.f) return Algo::Vocal;
    if (c.hitRate < 2.f && c.periodic > 0.95f && c.glide > 1.2f) return Algo::Vocal;
    if (dies) return Algo::Beats;
    if (c.tonal < 0.1f && c.periodic < 0.35f) return Algo::Beats;
    return Algo::Tones;
}

/**
 * The modern engine. Interleaved in → interleaved out, exactly round(frames / tempo) long, with an onset at input
 * frame b landing at b / tempo. tempo 0.25..4 (> 1 = faster / shorter), semitones -24..+24, formant -12..+12 semitones
 * (VOCAL: how far the voice's character moves; its pitch doesn't touch it). [cancel] is asked as it goes; a stopped
 * render returns nothing. [used] gets what AUTO picked.
 */
inline std::vector<float> process(const std::vector<float>& in, int channels, int sampleRate, double tempo, double semitones,
                                  Algo algo, double formant = 0.0, const Cancel& cancel = {}, Algo* used = nullptr) {
    if (used) *used = algo;
    if (algo == Algo::Classic || channels < 1 || channels > 2 || sampleRate < 4000) return process(in, channels, sampleRate, tempo, semitones);
    tempo = std::clamp(tempo, 0.25, 4.0);
    semitones = std::clamp(semitones, -24.0, 24.0);
    formant = std::clamp(formant, -12.0, 12.0);
    const auto n = (int64_t)(in.size() / (size_t)channels);
    if (n == 0) return in;
    const bool shifts = (algo == Algo::Vocal || algo == Algo::Auto) && std::fabs(formant) > 0.01;
    if (std::fabs(tempo - 1.0) < 1e-9 && std::fabs(semitones) < 1e-9 && !shifts) return in;

    // One bad sample would poison every bin of its frames: swap any out first (rare, so only then is a copy made).
    std::vector<float> clean;
    if (std::any_of(in.begin(), in.end(), notFinite)) { clean = in; for (auto& v : clean) if (notFinite(v)) v = 0.f; }
    const Source src{clean.empty() ? in.data() : clean.data(), n, channels, sampleRate};

    const double pitch = std::pow(2.0, semitones / 12.0), alpha = pitch / tempo;
    const int64_t nOut = std::max<int64_t>(1, std::llround((double)n / tempo));
    // Under 5 ms there's no pitch to keep: play it at the new length. And pitch and time moved by the same amount (LINK) is
    // a record at another speed: nothing to take apart.
    if (n < sampleRate / 200 || (std::fabs(alpha - 1.0) < 1e-6 && !shifts && algo != Algo::Texture)) {
        Sink plain(nOut, channels, (double)n / (double)nOut);
        float l[4096], r[4096];
        for (int64_t at = 0; at < n; at += 4096) {
            if (cancel()) return {};
            const int k = (int)std::min<int64_t>(4096, n - at);
            src.read(at, k, l, r);
            plain.push(l, r, k);
        }
        return plain.finish();
    }

    const auto onsets = OnsetDetector().run(src);
    if (algo == Algo::Auto) algo = choose(describe(src, onsets), formant);
    if (used) *used = algo;
    if (cancel()) return {};

    const auto midEnd = std::max<int64_t>(1, std::llround((double)n * alpha));
    Sink sink(nOut, channels, pitch);
    Joiner join(sink, (int)std::clamp<int64_t>(sampleRate / 500, 2, std::max<int64_t>(2, midEnd / 8)));
    bool done = false;
    auto strong = [&](float over) { std::vector<Onset> v; for (const auto& o : onsets) if (o.strength > over) v.push_back(o); return v; };
    switch (algo) {
        case Algo::Beats:
            done = Beats(src).render(pieces(onsets, n, alpha, midEnd, (int64_t)(0.028 * sampleRate), 4 * join.fade()), join, cancel);
            break;
        case Algo::Texture:
            done = Texture(src).render(midEnd, alpha, join, cancel);
            break;
        default: {
            const bool voice = algo == Algo::Vocal;
            // Held notes are cleaner through a longer window; anything that moves, or has hits, wants the shorter one.
            const auto hits = strong(0.9f);
            const bool held = !voice && (double)onsets.size() * sampleRate < 1.5 * (double)n + sampleRate && smear(src) < 1.25f;
            Vocoder v(src, {voice, voice ? 0.043 : held ? 0.17 : 0.085, pitch, voice ? std::pow(2.0, formant / 12.0) : pitch});
            done = v.render(pieces(hits, n, alpha, midEnd, (int64_t)((voice ? 0.06 : 0.1) * sampleRate), sampleRate / 40), join, cancel);
        }
    }
    if (!done) return {};
    std::vector<float> out = sink.finish();
    seam(src, sink.sinc(), out, nOut, pitch, algo == Algo::Vocal ? 0.004 : 0.010, algo == Algo::Texture);
    for (auto& v : out) v = notFinite(v) ? 0.f : std::clamp(v, -2.f, 2.f);
    return out;
}

} // namespace stretch
