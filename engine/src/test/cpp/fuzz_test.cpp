// SPDX-License-Identifier: GPL-3.0-or-later
// Soak / fuzz test: drives the real AudioEngine with long random sessions, the way a player can
// (track types switched mid-play, patterns swapped and queued, chords, repeats, punch-in FX, EQ and
// mixer moves, tempo and swing changes, transport toggles), with values sent the way the JNI layer
// lets them through (finite, in range) plus out-of-range ids and indices the engine must refuse.
// Under ASan + UBSan any memory or UB error fails the build; on top, the output must stay finite
// and under the limiter's ceiling, and the engine must stay quiet once everything is stopped.
#include "AudioEngine.h"
#include "Decoder.h"
#include <memory>
#include <algorithm>
#include <cmath>
#include <cstdio>
#include <random>
#include <vector>

// The decoder is never reached here (no samples are loaded), but the engine links against it.
std::unique_ptr<SampleBuffer> decodeAudioFd(int, const char** err, DecodeProgress*) { if (err) *err = "stub"; return nullptr; }

static int fails = 0;
#define CHECK(c, ...) do { bool ok_ = (c); char b_[200]; std::snprintf(b_, 200, __VA_ARGS__); \
    std::printf("%-72s %s\n", b_, ok_ ? "PASS" : "FAIL"); if (!ok_) ++fails; } while (0)

static oboe::AudioStream gStream;

struct Rng {
    std::mt19937 g;
    explicit Rng(uint32_t seed) : g(seed) {}
    int i(int lo, int hi) { return std::uniform_int_distribution<int>(lo, hi)(g); }        // inclusive
    float f(float lo, float hi) { return std::uniform_real_distribution<float>(lo, hi)(g); }
    bool chance(float p) { return f(0.f, 1.f) < p; }
};

// Same rules as jni_bridge.cpp buildPattern: valid events only, sorted, with its reach.
static seq::Pattern* randomPattern(Rng& r, int type) {
    auto* p = new seq::Pattern();
    const int bars = r.chance(0.8f) ? r.i(1, 4) : r.i(1, seq::kMaxBars);
    p->lengthTicks = r.chance(0.1f) ? 240 * r.i(1, 15) : bars * 4 * seq::kPpqn;
    const int n = r.chance(0.05f) ? seq::kMaxEvents : r.i(0, 200);
    int c = 0;
    for (int k = 0; k < n; ++k) {
        seq::Event e;
        e.tick = r.i(0, p->lengthTicks - 1);
        e.length = r.i(1, p->lengthTicks);
        e.note = (int16_t)(type == 1 ? r.i(0, 127) : type == 2 ? r.i(0, 15) : r.i(0, 16));
        e.velocity = r.f(0.f, 1.f);
        e.probability = r.chance(0.8f) ? 1.f : r.f(0.f, 1.f);
        e.ratchet = (int8_t)r.i(1, 4);
        e.condEvery = (int8_t)r.i(1, 8);
        e.condPhase = (int8_t)r.i(0, e.condEvery - 1);
        for (int l = 0; l < seq::kLocks; ++l) {
            if (r.chance(0.2f)) { const int id = r.i(0, synth::kParamCount - 1); e.lockId[l] = (int8_t)id;
                e.lockVal[l] = r.f(synth::kRanges[id].lo, synth::kRanges[id].hi); }
        }
        p->events[c++] = e;
    }
    p->count = c;
    std::stable_sort(p->events, p->events + c, [](const seq::Event& x, const seq::Event& y) { return x.tick < y.tick; });
    int32_t reach = 0;
    for (int k = 0; k < c; ++k) if (p->events[k].ratchet > 1) reach = std::max(reach, p->events[k].length);
    p->reach = reach + 2 * 480 / 4 + 1;
    p->sorted = true;
    return p;
}

// One random action, as the app could send it.
static void act(AudioEngine& e, Rng& r, int* types) {
    const int t = r.chance(0.97f) ? r.i(0, seq::kTracks - 1) : r.i(-3, seq::kTracks + 3);   // sometimes out of range
    switch (r.i(0, 32)) {
        case 0: { const int ty = r.i(0, 3); if (e.setTrackType(t, ty) && t >= 0 && t < seq::kTracks) types[t] = ty; break; }
        case 1: e.setPattern(t, randomPattern(r, (t >= 0 && t < seq::kTracks) ? types[t] : 1)); break;
        case 2: e.queuePattern(t, randomPattern(r, (t >= 0 && t < seq::kTracks) ? types[t] : 1)); break;
        case 3: e.commitScene(r.chance(0.9f) ? r.i(1, 16) * 960 : r.i(-100, 400000), r.i(0, 99)); break;
        case 4: e.synthNoteOn(t, r.i(-2, 130), r.f(0.f, 1.f)); break;
        case 5: e.synthNoteOff(t, r.i(-2, 130)); break;
        case 6: case 7: { const int id = r.i(0, synth::kParamCount - 1);
            e.synthParam(t, id, r.f(synth::kRanges[id].lo, synth::kRanges[id].hi)); break; }
        case 8: e.synthAllOff(t); break;
        case 9: e.drumTrigger(t, r.i(0, drums::kSlots - 1), r.f(0.f, 1.f)); break;
        case 10: { const int id = r.i(0, drums::kParamCount - 1);
            e.drumParam(t, r.i(0, drums::kSlots - 1), id, r.f(drums::kRanges[id].lo, drums::kRanges[id].hi)); break; }
        case 11: e.drumParam(t, drums::kBusSlot, r.i(0, drums::kBusParamCount - 1), r.f(0.f, 1.f)); break;
        case 12: { int notes[seq::kPerfNotes]; const int n = r.i(0, seq::kPerfNotes);
            for (int k = 0; k < n; ++k) notes[k] = r.i(-1, 130);
            e.performOn(t, notes, n, r.chance(0.5f) ? r.i(24, 60) : -1, r.f(0.f, 1.f)); break; }
        case 13: e.performOff(t); break;
        case 14: e.performConfig(r.i(0, 4), r.chance(0.9f) ? r.i(40, 1920) : r.i(-50, 5000), r.f(0.f, 80.f)); break;
        case 15: e.repeatOn(t, r.i(0, 127), r.i(40, 1920), r.f(0.f, 1.f)); break;
        case 16: e.repeatOff(t, r.i(0, 127)); break;
        case 17: { const int strip = r.i(-1, AudioEngine::kTracks + 1);
            switch (r.i(0, 6)) {
                case 0: e.setChannel(strip, 0, r.f(-60.f, 6.f)); break;
                case 1: e.setChannel(strip, 1, r.f(-1.f, 1.f)); break;
                case 2: e.setChannel(strip, 2, (float)r.i(0, 1)); break;
                case 3: e.setChannel(strip, 3, (float)r.i(0, 1)); break;
                case 4: e.setChannel(strip, 4, (float)r.i(-1, AudioEngine::kTracks - 1)); break;
                case 5: e.setChannel(strip, 5, r.f(0.f, 1.f)); break;
                default: e.setChannel(strip, 6, r.f(20.f, 1000.f)); break;
            }
            break; }
        case 18: // EQ, GLUE and LIMIT: the engine range-checks these itself, so any finite value
            e.setChannel(r.i(0, AudioEngine::kTracks), (r.chance(0.6f) ? 16 : r.chance(0.5f) ? 32 : 48) + r.i(0, 15), r.f(-2000.f, 24000.f)); break;
        case 19: e.fxOn(r.i(-1, fx::kCount), r.f(0.f, 1.f), r.f(0.f, 1.f)); break;
        case 20: e.fxMove(r.i(-1, fx::kCount), r.f(0.f, 1.f), r.f(0.f, 1.f)); break;
        case 21: if (r.chance(0.5f)) e.fxOff(r.i(-1, fx::kCount)); else e.fxAllOff(); break;
        case 22: e.fxTarget(r.i(-1, fx::kCount), r.i(-2, seq::kTracks)); break;
        case 23: e.setTempo(r.chance(0.9f) ? r.f(60.f, 180.f) : r.f(-1000.f, 1000.f)); break;
        case 24: e.setSwing(r.f(0.3f, 0.9f), r.chance(0.5f) ? 240 : 480); break;
        case 25: e.setPlaying(r.chance(0.7f)); break;
        // LIVE: launches, queued mixes, DROP, BUILD, ROLL and FILL, in any order
        case 28: e.launchScene(r.chance(0.9f) ? r.i(-1, 4) * 960 : r.i(-9, 400000), r.i(0, 99), r.i(-1, 4), r.f(0.f, 4.f), (uint32_t)r.i(0, 255)); break;
        case 29: if (r.chance(0.3f)) e.stageLevel(t, r.f(-60.f, 6.f), r.f(-1.f, 1.f));
            e.queueMix(r.i(-2, 4) * (r.chance(0.8f) ? 960 : 1), (uint32_t)r.i(0, 255), r.chance(0.7f) ? 0u : (uint32_t)r.i(0, 255), r.chance(0.3f)); break;
        case 30: e.liveDrop(r.chance(0.5f) ? 0u : (uint32_t)r.i(0, 255), r.i(-1, 4) * 960, r.i(-5, 600)); break;
        case 31: if (r.chance(0.5f)) e.liveBuild(r.i(-1, 17), r.i(-1, 16)); else e.liveBuildHand(r.chance(0.3f) ? 0.f : r.f(-0.2f, 1.2f), r.i(0, 15)); break;
        case 32: if (r.chance(0.6f)) e.liveRoll(r.chance(0.3f) ? 0 : 120 << r.i(0, 3)); else e.liveFill(r.chance(0.5f), (uint32_t)r.i(0, 255), r.i(-2, 9), r.i(-2, 130)); break;
        case 26: e.setDuck(r.i(-1, duck::kCount), r.f(0.f, 1.f)); break;
        default: e.setFocus(t); e.setRecording(r.chance(0.2f)); e.setMetronome(r.chance(0.3f)); break;
    }
}

int main() {
    int seeds = 0, blocks = 0; float worst = 0.f; bool finiteAll = true, quietAll = true;
    for (uint32_t seed = 1; seed <= 12; ++seed) {
        Rng r(seed * 7919u);
        auto eHeap = std::make_unique<AudioEngine>(); AudioEngine& e = *eHeap;
        int types[seq::kTracks];
        for (int t = 0; t < seq::kTracks; ++t) { types[t] = 1 + t % 3; e.setTrackType(t, types[t]); }
        e.setTempo(120); e.setPlaying(true);
        std::vector<float> out(2 * 1024);
        double tr[32], lv[AudioEngine::kLiveTel]; float m[64]; double ev[12]; double rec[4];
        for (int b = 0; b < 1500; ++b) {
            const int n = r.i(0, 6);
            for (int k = 0; k < n; ++k) act(e, r, types);
            const int frames = r.chance(0.9f) ? 192 : r.i(1, 1024);
            e.onAudioReady(&gStream, out.data(), frames);
            for (int i = 0; i < 2 * frames; ++i) {
                if (!std::isfinite(out[i])) finiteAll = false;
                worst = std::max(worst, std::fabs(out[i]));
            }
            // the UI thread's polling, as the app does it every frame
            e.getTransport(tr); e.getLive(lv); e.getMeters(m); while (e.pollEvent(ev)) {} while (e.pollRecord(rec)) {}
            ++blocks;
        }
        // everything off: the engine must fall silent (reverb / echo tails get time to ring out)
        e.liveBuild(0, 0); e.liveRoll(0); e.liveFill(false, 0, -1, -1);
        e.setPlaying(false); e.fxAllOff(); e.soundOff();
        for (int t = 0; t < seq::kTracks; ++t) {      // one track per block: the command queue holds 1024
            e.synthAllOff(t); e.performOff(t); e.stopPads(t); for (int n = 0; n < 128; ++n) e.repeatOff(t, n);
            e.onAudioReady(&gStream, out.data(), 192);
        }
        for (int b = 0; b < 3000; ++b) e.onAudioReady(&gStream, out.data(), 192);
        float tail = 0.f;
        for (int b = 0; b < 50; ++b) { e.onAudioReady(&gStream, out.data(), 192); for (int i = 0; i < 384; ++i) tail = std::max(tail, std::fabs(out[i])); }
        if (!(tail < 1e-3f)) { quietAll = false; std::printf("  seed %u: still %.5f after stopping\n", seed, tail); }
        ++seeds;
    }
    CHECK(finiteAll, "%d random sessions, %d blocks: output always finite", seeds, blocks);
    CHECK(worst <= 1.02f, "output never above the limiter's ceiling (worst %.3f)", worst);
    CHECK(quietAll, "silent once everything is stopped");
    if (fails) { std::printf("%d FAILED\n", fails); return 1; }
    std::printf("fuzz: all passed\n");
    return 0;
}
