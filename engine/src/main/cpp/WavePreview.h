// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
// What a patch will sound like, for the synth display while nothing plays: one note of the patch rendered by the
// real Synth (not a drawing of it), read through the same tap as the live picture. So the predicted wave is the
// engine's own for every engine, the sung vowels included, and can't drift away from it when the DSP changes.
// Not real-time: call it from one worker thread. It allocates, and takes a few milliseconds.
#include <algorithm>
#include <cmath>
#include <memory>
#include "Synth.h"
#include "WaveTap.h"

namespace wavetap {

class Preview {
public:
    static constexpr int kRows = 32, kRowPoints = 128;
    static constexpr float kSr = 48000.f;
    struct Info {
        float hz = 0.f, cycles = 2.f, peakPre = 0.f, peakPost = 0.f;
        float cutoffHz = 0.f;            // where the filter stood at the moment shown
        float seconds = 0.f;             // the stretch of time the rows cover, attack to release
    };

    /**
     * params: every synth::Param in engine units. pre / post: kPoints each, the body of the note (the last moment in its
     * first part that is still at least half as loud as its loudest). rows: kRows × kRowPoints of post, oldest first.
     */
    bool render(const float* params, int count, int note, float vel, float* pre, float* post, float* rows, Info& info) {
        mSynth = std::make_unique<synth::Synth>();      // from scratch: the same patch always gives the same picture
        mTap = std::make_unique<WaveTap>();
        synth::Synth& s = *mSynth;
        s.setSampleRate(kSr);
        for (int i = 0; i < std::min(count, (int)synth::kParamCount); ++i) if (std::isfinite(params[i])) s.setParam(i, params[i]);
        const bool follow = s.param(synth::VoxLevel) > 0.5f || s.param(synth::Chorus) > 0.f;

        const float hold = holdMs(s), total = hold + 0.8f * std::clamp(s.param(synth::AmpR), 60.f, 600.f);
        const int frames = (int)(total * 0.001f * kSr), off = (int)(hold * 0.001f * kSr);
        info = Info{}; info.seconds = total * 0.001f;
        float peaks[kRows] = {};
        int body = -1; float loudest = 0.f;
        Picture pic{};
        s.noteOn(std::clamp(note, 0, 127), vel);
        int done = 0; bool held = true;
        for (int r = 0; r < kRows; ++r) {
            const int to = (int)((int64_t)frames * (r + 1) / kRows);
            while (done < to) {
                if (held && done >= off) { s.noteOff(std::clamp(note, 0, 127)); held = false; }
                const int n = std::min({256, to - done, held ? std::max(1, off - done) : 256});
                std::fill(mOut, mOut + 512, 0.f);
                s.render(mOut, nullptr, n, mTap.get());
                done += n;
            }
            float* row = rows + r * kRowPoints;
            if (!mTap->read(pic, kSr, follow)) { std::fill(row, row + kRowPoints, 0.f); continue; }
            constexpr int d = kPoints / kRowPoints;
            for (int i = 0; i < kRowPoints; ++i) { float a = 0.f; for (int k = 0; k < d; ++k) a += pic.post[i * d + k]; row[i] = a / d; }
            peaks[r] = pic.peakPost;
            loudest = std::max(loudest, pic.peakPost);
            const bool early = body < 0 || done <= (int)(0.4f * kSr) || peaks[r] > peaks[body] * 1.05f;
            if (held && early && pic.peakPost >= 0.5f * loudest && pic.peakPost > 0.f) {
                body = r;
                std::copy(pic.pre, pic.pre + kPoints, pre); std::copy(pic.post, pic.post + kPoints, post);
                info.hz = pic.hz; info.cycles = pic.cycles; info.peakPre = pic.peakPre; info.peakPost = pic.peakPost;
                info.cutoffHz = s.telemetry().cutoffHz;
            }
        }
        if (body < 0) { std::fill(pre, pre + kPoints, 0.f); std::fill(post, post + kPoints, 0.f); info.cutoffHz = s.param(synth::CutoffHz); }
        return body >= 0;
    }

private:
    /** Long enough to see the envelopes and one turn of the LFO, short enough to stay cheap. */
    static float holdMs(const synth::Synth& s) {
        float ms = 1.2f * s.param(synth::AmpA) + 0.8f * std::min(1200.f, std::max(s.param(synth::AmpD), s.param(synth::FEnvD))) + 200.f;
        if (s.param(synth::Engine) >= 0.5f) ms = std::max(ms, 900.f);
        if (s.param(synth::LfoDepth) > 0.f) ms = std::max(ms, std::min(1800.f, 1000.f / s.param(synth::LfoRateHz)));
        return std::clamp(ms, 450.f, 2200.f);
    }
    std::unique_ptr<synth::Synth> mSynth;
    std::unique_ptr<WaveTap> mTap;
    float mOut[512] = {};
};

}  // namespace wavetap
