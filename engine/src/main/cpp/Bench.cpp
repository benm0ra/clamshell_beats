// SPDX-License-Identifier: GPL-3.0-or-later
// LOAD TEST (SET → SYSTEM): how much of one CPU core a deliberately heavy 8-track scene takes on this
// device. It runs in its own temporary engine, offline (the export path: no audio device, no Link),
// so the player's project and the live audio are untouched; only the time it takes is measured.
//
// The scene is worse than a busy song: two FM pads and two big VA pads playing 4-note chords with
// unison 4, sub and chorus (most of 16 voices sounding), a mono bass with unison 2 on 16ths, three drum
// tracks on 16ths, and the reverb and echo on everything.
#include "AudioEngine.h"
#include <chrono>

namespace {

seq::Pattern* chords(int root) {
    auto* p = new seq::Pattern();
    p->lengthTicks = 4 * 4 * seq::kPpqn;                       // 4 bars
    int c = 0;
    static const int shape[4] = {0, 4, 7, 11};
    for (int beat = 0; beat < 16; beat += 2)
        for (int k = 0; k < 4; ++k) {
            seq::Event e; e.tick = beat * seq::kPpqn; e.length = 2 * seq::kPpqn;
            e.note = (int16_t)(root + shape[k] + (beat / 4 % 2) * 5); e.velocity = 0.8f;
            p->events[c++] = e;
        }
    p->count = c; p->sorted = true; p->reach = 2 * 480 / 4 + 1;
    return p;
}

seq::Pattern* sixteenths(int note, int every) {
    auto* p = new seq::Pattern();
    p->lengthTicks = 4 * seq::kPpqn;
    int c = 0;
    for (int s = 0; s < 16; s += every) {
        seq::Event e; e.tick = s * seq::kPpqn / 4; e.length = seq::kPpqn / 4; e.note = (int16_t)note; e.velocity = 0.9f;
        p->events[c++] = e;
    }
    p->count = c; p->sorted = true; p->reach = 2 * 480 / 4 + 1;
    return p;
}

}  // namespace

float AudioEngine::benchHeavy(float seconds, int sampleRate, float* peakOut) {
    const auto owned = std::make_unique<AudioEngine>();        // nearly a megabyte: too much for an app thread's stack
    AudioEngine& e = *owned;
    using namespace synth;
    constexpr int kSynth = (int)TrackType::Synth, kDrums = (int)TrackType::Drums;
    for (int t = 0; t < 4; ++t) {                              // pads: FM, FM, VA, VA
        e.setTrackType(t, kSynth);
        const bool fm = t < 2;
        e.synthParam(t, Engine, fm ? 1.f : 0.f);
        e.synthParam(t, Unison, 4.f); e.synthParam(t, Spread, 0.6f); e.synthParam(t, Sub, 0.4f); e.synthParam(t, Chorus, 0.7f);
        e.synthParam(t, FilterType, 1.f); e.synthParam(t, CutoffHz, 3000.f); e.synthParam(t, Resonance, 0.3f);
        e.synthParam(t, AmpA, 30.f); e.synthParam(t, AmpR, 1500.f); e.synthParam(t, Drive, 0.3f);
        if (fm) { e.synthParam(t, FmIndex, 0.6f); e.synthParam(t, FmFeedback, 0.4f); }
        e.setPattern(t, chords(48 + t * 5));
    }
    e.setTrackType(4, kSynth);                                 // bass: mono, unison 2, 16ths
    e.synthParam(4, Mono, 1.f); e.synthParam(4, Unison, 2.f); e.synthParam(4, Osc1Octave, -1.f); e.synthParam(4, Drive, 0.5f);
    e.setPattern(4, sixteenths(36, 1));
    for (int t = 5; t < 8; ++t) {                              // drums on 16ths
        e.setTrackType(t, kDrums);
        e.setPattern(t, sixteenths(t - 5, 1));
    }
    e.fxOn(fx::Reverb, 0.7f, 0.6f);
    e.fxOn(fx::Echo, 0.5f, 0.5f);
    e.setTempo(128.f);
    if (!e.exportBegin(sampleRate)) return -1.f;
    e.setPlaying(true);
    e.exportRender(256);                                       // settle: commands applied, buffers touched
    const int total = (int)(seconds * (float)sampleRate), block = 256;
    float peak = 0.f;
    const auto t0 = std::chrono::steady_clock::now();
    for (int done = 0; done < total; done += block) peak = std::max(peak, e.exportRender(std::min(block, total - done)));
    if (peakOut) *peakOut = peak;
    const double took = std::chrono::duration<double>(std::chrono::steady_clock::now() - t0).count();
    e.exportEnd();
    return (float)(took / seconds);                            // 0.25 = a quarter of one core
}
