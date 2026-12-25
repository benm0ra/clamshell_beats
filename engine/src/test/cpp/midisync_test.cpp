// SPDX-License-Identifier: GPL-3.0-or-later
// SYNC IN against a simulated MIDI master: 24 clock pulses a beat delivered with USB-like jitter, plus
// START, STOP, Song Position and CONTINUE. The engine must find the tempo while stopped, start with the
// master and play beat for beat with it (song position included), follow a tempo change, and hand the
// clock back when the master goes away. Time is simulated (the follower reads the test's clock).
#include "AudioEngine.h"
#include "Decoder.h"
#include <memory>
#include <cmath>
#include <cstdio>
#include <random>
#include <vector>

std::unique_ptr<SampleBuffer> decodeAudioFd(int, const char** err, DecodeProgress*) { if (err) *err = "stub"; return nullptr; }

static int fails = 0;
#define CHECK(c, ...) do { bool ok_ = (c); char b_[200]; std::snprintf(b_, 200, __VA_ARGS__); \
    std::printf("%-76s %s\n", b_, ok_ ? "PASS" : "FAIL"); if (!ok_) ++fails; } while (0)

static int64_t gNowNs = 1'000'000'000'000;                       // an arbitrary monotonic start
static int64_t nowUs() { return gNowNs / 1000; }

static oboe::AudioStream gStream;
static constexpr int kBlock = 192;
static constexpr double kSr = 48000.0;
static constexpr int64_t kBlockNs = (int64_t)(kBlock / kSr * 1e9);

// The master: an ideal pulse train at [bpm]; each pulse's timestamp arrives with ±jitter.
struct Master {
    double bpm = 125.0;
    int64_t nextNs = gNowNs + 1'000'000;
    bool playing = false;
    int64_t beat0Ns = 0;          // when (ideal) the song's beat [beat0] was
    double beat0 = 0.0;
    std::mt19937 rng{7};
    double periodNs() const { return 60e9 / (24.0 * bpm); }
    double beatAt(int64_t ns) const { return beat0 + (double)(ns - beat0Ns) / 1e9 * bpm / 60.0; }
};

struct Rig {
    std::unique_ptr<AudioEngine> eHeap = std::make_unique<AudioEngine>(); AudioEngine& e = *eHeap;
    Master m;
    std::vector<float> buf = std::vector<float>(2 * kBlock);
    double tr[32]{};
    bool startNext = false;        // a START / CONTINUE was sent: the next pulse is the song position
    double startBeat = 0.0;
    Rig() { e.setSyncNowForTest(&nowUs); e.midiSyncEnable(true); }
    void block(bool pulses = true) {
        // deliver the pulses due by now (they arrive before this block is rendered)
        while (pulses && (double)m.nextNs <= (double)gNowNs) {
            std::uniform_real_distribution<double> j(-0.8e6, 0.8e6);
            if (startNext) { startNext = false; m.playing = true; m.beat0Ns = m.nextNs; m.beat0 = startBeat; }
            e.midiSyncPulse(m.nextNs + (int64_t)j(m.rng));
            m.nextNs += (int64_t)m.periodNs();
        }
        e.onAudioReady(&gStream, buf.data(), kBlock);
        gNowNs += kBlockNs;
        e.getTransport(tr);
    }
    void run(double s, bool pulses = true) { for (int i = 0; i < (int)(s * kSr / kBlock); ++i) block(pulses); }
    bool playing() const { return tr[1] != 0; }
    double beatError() const { return m.beatAt(gNowNs) - tr[0] / seq::kPpqn; }    // the playhead is where the next block starts
    void start() { e.midiSyncTransport(1); startNext = true; startBeat = 0.0; }
    void cont(double fromBeat) { e.midiSyncTransport(2); startNext = true; startBeat = fromBeat; }
    void stop() { e.midiSyncTransport(3); m.playing = false; }
};

int main() {
    Rig r;
    r.run(1.5);
    CHECK(r.tr[24] == 2 && std::fabs(r.tr[22] - 125.0) < 0.3, "clock running, stopped: SYNC IN has the tempo (%.2f of 125)", r.tr[22]);
    CHECK(!r.playing(), "… and doesn't start without START");

    r.start(); r.run(0.05);
    CHECK(r.playing(), "START: playing with the master's first beat");
    r.run(2.0);
    double worst = 0; for (int i = 0; i < 200; ++i) { r.block(); worst = std::max(worst, std::fabs(r.beatError())); }
    CHECK(worst < 0.01, "beat for beat with the master, despite ±0.8 ms jitter (worst %.4f beats)", worst);
    CHECK(std::fabs(r.tr[3] - 125.0) < 0.3, "tempo steady at %.2f", r.tr[3]);

    r.stop(); r.block(); r.block();
    CHECK(!r.playing(), "STOP stops");

    r.e.midiSyncSongPosition(32);                                   // bar 3 (8 beats)
    r.cont(8.0); r.run(0.6);
    CHECK(r.playing() && std::fabs(r.beatError()) < 0.01, "song position + CONTINUE: playing from beat 8 (off by %+.4f)", r.beatError());
    CHECK(r.tr[0] / seq::kPpqn > 8.0, "… the playhead really is past bar 3 (beat %.2f)", r.tr[0] / seq::kPpqn);

    // the master changes tempo while playing
    const int64_t at = r.m.nextNs; const double b = r.m.beatAt(at);
    r.m.beat0Ns = at; r.m.beat0 = b; r.m.bpm = 100.0;
    r.run(3.0);
    worst = 0; for (int i = 0; i < 200; ++i) { r.block(); worst = std::max(worst, std::fabs(r.beatError())); }
    CHECK(std::fabs(r.tr[3] - 100.0) < 0.3 && worst < 0.01, "a tempo change to 100 is followed (%.2f BPM, worst %.4f beats)", r.tr[3], worst);

    // the master goes away: the clock is ours again
    r.run(1.0, false);
    CHECK(r.tr[24] == 0, "no pulses for a second: SYNC IN lets go");
    const double a = r.tr[0]; r.block(false);
    CHECK(std::fabs((r.tr[0] - a) - r.tr[3] / 60.0 * seq::kPpqn * kBlock / kSr) < 1e-6, "… and the playhead runs at the plain tempo");

    {   // SYNC IN off: pulses are ignored
        Rig q; q.e.midiSyncEnable(false); q.run(1.0);
        CHECK(q.tr[24] == 0, "SYNC IN off: an outside clock is ignored");
    }
    if (fails) { std::printf("%d FAILED\n", fails); return 1; }
    std::printf("midisync: all passed\n");
    return 0;
}
