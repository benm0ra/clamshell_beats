// SPDX-License-Identifier: GPL-3.0-or-later
// The VOICE engine's oscillator: loops are seamless, play at the asked pitch, and VOWEL morphs.
#include "VoiceOsc.h"
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <vector>

static int fails = 0;
#define CHECK(c, ...) do { if (!(c)) { std::printf("FAIL %s:%d: ", __FILE__, __LINE__); std::printf(__VA_ARGS__); std::printf("\n"); ++fails; } } while (0)

static double goertzel(const std::vector<float>& x, double hz, double sr) {
    const double w = 2.0 * M_PI * hz / sr, c = 2.0 * std::cos(w);
    double s1 = 0, s2 = 0;
    for (float v : x) { const double s = v + c * s1 - s2; s2 = s1; s1 = s; }
    return std::sqrt(s1 * s1 + s2 * s2 - c * s1 * s2) / (double)x.size();
}

int main() {
    using namespace voiceosc;
    // 1) every loop is long enough, loud enough and closes on itself without a click
    for (int v = 0; v < kVowels; ++v) {
        const Table& t = kTables[v];
        CHECK(t.len > 8000 && t.len < 32000, "vowel %d: %d frames", v, t.len);
        double sum = 0, med = 0; int peak = 0;
        std::vector<int> steps;
        for (int i = 0; i < t.len; ++i) {
            sum += (double)t.data[i] * t.data[i]; peak = std::max(peak, std::abs((int)t.data[i]));
            steps.push_back(std::abs((int)t.data[(i + 1) % t.len] - (int)t.data[i]));
        }
        std::vector<int> sorted = steps; std::nth_element(sorted.begin(), sorted.begin() + sorted.size() / 2, sorted.end());
        med = sorted[sorted.size() / 2];
        const double rms = std::sqrt(sum / t.len) / 32768.0;
        CHECK(rms > 0.08 && peak > 20000, "vowel %d: rms %.3f peak %d", v, rms, peak);
        const int seam = steps[t.len - 1];
        CHECK(seam < 4 * med + 200, "vowel %d: the loop's seam jumps %d (median step %.0f)", v, seam, med);
    }
    // 2) each vowel, played at A3 (220 Hz), puts its energy at 220 Hz, not at the pitch it was sung at
    const float sr = 48000.f;
    for (int v = 0; v < kVowels; ++v) {
        std::vector<float> out(24000);
        float pos = 0.f;
        const float inc = increment(v, 220.f, sr);
        for (auto& s : out) { s = read(v, pos); advance(pos, inc); }
        const double at = goertzel(out, 220.0, sr), sung = goertzel(out, kTables[v].rootHz, sr);
        const double off = std::max(goertzel(out, 220.0 * 1.06, sr), goertzel(out, 220.0 / 1.06, sr));
        CHECK(at > 3.0 * off && at > 2.0 * sung, "vowel %d at 220 Hz: %.4f vs neighbours %.4f, sung pitch %.4f", v, at, off, sung);
    }
    // 3) VOWEL's weights always sum to one and pick out a single vowel at 0, 1 and 2
    for (float x = 0.f; x <= 2.f; x += 0.05f) {
        float w[kVowels]; weights(x, w);
        CHECK(std::fabs(w[0] + w[1] + w[2] - 1.f) < 1e-5f, "weights at %.2f sum %.4f", x, w[0] + w[1] + w[2]);
    }
    float w[kVowels];
    weights(0.f, w); CHECK(w[0] == 1.f, "OOH");
    weights(1.f, w); CHECK(w[1] == 1.f, "AH");
    weights(2.f, w); CHECK(w[2] == 1.f, "MM");
    // 4) reading wraps at both ends and never leaves the table (ASan would catch a stray read)
    for (int v = 0; v < kVowels; ++v) {
        CHECK(std::isfinite(read(v, 0.f)) && std::isfinite(read(v, 0.99999f)), "edges of vowel %d", v);
        float pos = 0.9f; for (int i = 0; i < 100000; ++i) advance(pos, 0.0137f);
        CHECK(pos >= 0.f && pos < 1.f, "position %.4f", pos);
    }
    CHECK(brightness(100.f) == 1.f && brightness(2000.f) < 1.f, "brightness");
    if (fails) { std::printf("%d failure(s)\n", fails); return 1; }
    std::printf("voiceosc: ok\n");
    return 0;
}
