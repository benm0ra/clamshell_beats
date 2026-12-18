// SPDX-License-Identifier: GPL-3.0-or-later
// The VOICE engine's oscillator: three sung vowels (OOH, AH, MM; see VoiceLoops.h) looped and
// played at any pitch. VOWEL morphs across them (0 = OOH, 1 = AH, 2 = MM). Each vowel keeps its own
// read position, because each was sung at its own pitch; positions are fractions of the loop, 0..1.
#pragma once
#include <algorithm>
#include <cmath>
#include <cstdint>
#include "VoiceLoops.h"

namespace voiceosc {

constexpr int kVowels = 3;
struct Table { const int16_t* data; int len; float rootHz; };
inline constexpr Table kTables[kVowels] = {
    {voiceloops::kOoh, voiceloops::kOohLen, voiceloops::kOohRootHz},
    {voiceloops::kAh, voiceloops::kAhLen, voiceloops::kAhRootHz},
    {voiceloops::kMm, voiceloops::kMmLen, voiceloops::kMmRootHz},
};

/** VOWEL (0..2) → the weight of each vowel: a straight crossfade between neighbours. */
inline void weights(float vowel, float w[kVowels]) {
    const float v = std::clamp(vowel, 0.f, 2.f);
    w[0] = std::max(0.f, 1.f - v);
    w[1] = std::max(0.f, 1.f - std::fabs(v - 1.f));
    w[2] = std::max(0.f, v - 1.f);
}

/** How far each vowel's read position moves per output sample (as a fraction of its loop) for this pitch. */
inline float increment(int vowel, float hz, float sampleRate) {
    const Table& t = kTables[vowel];
    return hz / t.rootHz * (voiceloops::kRate / sampleRate) / (float)t.len;
}

/** One sample of a vowel at a read position (fraction of the loop), 4-point Hermite, wrapping round the loop. */
inline float read(int vowel, float pos) {
    const Table& t = kTables[vowel];
    const float x = pos * (float)t.len;
    int i = (int)x;
    const float f = x - (float)i;
    auto at = [&](int k) { k %= t.len; if (k < 0) k += t.len; return (float)t.data[k] * (1.f / 32768.f); };
    const float xm = at(i - 1), x0 = at(i), x1 = at(i + 1), x2 = at(i + 2);
    const float c = (x1 - xm) * 0.5f, v = x0 - x1, w = c + v, a = w + v + (x2 - x0) * 0.5f, b = w + a;
    return ((a * f - b) * f + c) * f + x0;
}

/** Advance a read position and keep it in 0..1. */
inline void advance(float& pos, float inc) { pos += inc; pos -= std::floor(pos); }

/** Above the sung pitch, the loop's top end would fold back (aliasing): this tames it. */
inline float brightness(float hz) {
    const float ratio = hz / kTables[1].rootHz;
    return ratio <= 2.f ? 1.f : std::clamp(1.f - (ratio - 2.f) * 0.25f, 0.4f, 1.f);
}

}  // namespace voiceosc
