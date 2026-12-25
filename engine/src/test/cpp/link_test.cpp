// SPDX-License-Identifier: GPL-3.0-or-later
// Ableton Link in the engine, against a scripted session (no network): tempo follows the session,
// PLAY waits for its bar line, our bar phase locks onto its phase (and is pulled back in smoothly when
// it drifts), start / stop is shared, our tempo changes reach the session, and turning Link off hands
// the clock back. Time is simulated: each audio block advances the session clock by exactly its length.
#include "AudioEngine.h"
#include "Decoder.h"
#include <memory>
#include <cmath>
#include <cstdio>
#include <vector>

std::unique_ptr<SampleBuffer> decodeAudioFd(int, const char** err, DecodeProgress*) { if (err) *err = "stub"; return nullptr; }

static int fails = 0;
#define CHECK(c, ...) do { bool ok_ = (c); char b_[200]; std::snprintf(b_, 200, __VA_ARGS__); \
    std::printf("%-76s %s\n", b_, ok_ ? "PASS" : "FAIL"); if (!ok_) ++fails; } while (0)

// The session: a beat timeline (beat = beat0 + (t - t0) · tempo / 60 s), peers, transport.
struct FakeSession final : linkc::Clock {
    bool on = true, sync = false, playing = false;
    int peers = 1;
    double tempo = 120.0, beat0 = 0.0;
    int64_t t0 = 0, now = 0;
    double lastCommitTempo = -1; int commitsPlay = 0; bool lastCommitPlaying = false;
    double beatAt(int64_t t) const { return beat0 + (double)(t - t0) / 60e6 * tempo; }
    bool capture(int64_t heard, linkc::Frame& f) override {
        if (!on) return false;
        f.peers = peers; f.tempo = tempo; f.beat = beatAt(heard); f.playing = playing; return true;
    }
    void commitTempo(double bpm, int64_t at) override { beat0 = beatAt(at); t0 = at; tempo = bpm; lastCommitTempo = bpm; }
    void commitPlaying(bool p, int64_t at) override {
        ++commitsPlay; lastCommitPlaying = p;
        if (p && peers == 0) { beat0 = 0.0; t0 = at; }        // alone: beat 0 is now
        if (sync) playing = p;
    }
    bool startStopSync() const override { return sync; }
    int64_t nowMicros() const override { return now; }
    // a remote app nudges the session's phase by [beats]
    void nudge(double beats) { beat0 += beats; }
};

static oboe::AudioStream gStream;
static constexpr int kBlock = 192;
static constexpr double kSr = 48000.0;

struct Rig {
    std::unique_ptr<AudioEngine> eHeap = std::make_unique<AudioEngine>(); AudioEngine& e = *eHeap;
    FakeSession s;
    std::vector<float> buf = std::vector<float>(2 * kBlock);
    double tr[32]{};
    Rig() { e.setLinkClockForTest(&s); }
    void block() {
        e.onAudioReady(&gStream, buf.data(), kBlock);
        s.now += (int64_t)std::llround(kBlock / kSr * 1e6);
        e.getTransport(tr);
    }
    void run(double seconds) { for (int i = 0; i < (int)(seconds * kSr / kBlock); ++i) block(); }
    bool playing() const { return tr[1] != 0; }
    // our bar phase vs the session's, in beats, at the end of the last block (the playhead the engine
    // reports is where the next block starts, heard at the session clock's "now")
    double phaseError() const {
        const double ours = std::fmod(tr[0] / seq::kPpqn, linkc::kQuantum);
        double theirs = std::fmod(s.beatAt(s.now), linkc::kQuantum);
        if (theirs < 0) theirs += linkc::kQuantum;
        double d = theirs - ours;
        if (d > 2) d -= 4; else if (d < -2) d += 4;
        return d;
    }
};

int main() {
    {   // tempo comes from the session
        Rig r; r.s.tempo = 133.0; r.block(); r.block();
        CHECK(std::fabs(r.tr[3] - 133.0) < 1e-3, "tempo follows the session (133 BPM): %.3f", r.tr[3]);
        CHECK(r.tr[21] == 1 && std::fabs(r.tr[22] - 133.0) < 1e-3, "peers and the session's tempo reported (%.0f, %.1f)", r.tr[21], r.tr[22]);
    }
    {   // PLAY with others in the session: wait for its next bar line, then start in phase
        Rig r; r.s.beat0 = 1.3; r.block();
        r.e.setPlaying(true); r.block();
        CHECK(!r.playing() && r.tr[23] == 1, "PLAY waits for the session's bar line (beat 1.3 of 4)");
        int blocks = 0; while (!r.playing() && blocks < 2000) { r.block(); ++blocks; }
        const double waited = blocks * kBlock / kSr, expect = (4.0 - 1.3) * 60.0 / 120.0;
        CHECK(r.playing() && std::fabs(waited - expect) < 0.02, "… starts on it: after %.3f s (the line was %.3f s away)", waited, expect);
        r.run(1.0);
        CHECK(std::fabs(r.phaseError()) < 0.002, "… and stays in phase: %+.4f beats after 1 s", r.phaseError());
    }
    {   // the session's phase moves a little (another app nudged): slide back in, no jump
        Rig r; r.s.peers = 0; r.e.setPlaying(true); r.block(); r.s.peers = 1; r.run(1.0);
        r.s.nudge(0.1);
        double last = r.tr[0]; bool monotonic = true;
        for (int i = 0; i < (int)(1.0 * kSr / kBlock); ++i) { r.block(); if (r.tr[0] < last) monotonic = false; last = r.tr[0]; }
        CHECK(std::fabs(r.phaseError()) < 0.002, "a 0.1-beat nudge is pulled back in within 1 s (%+.4f)", r.phaseError());
        CHECK(monotonic, "… by sliding, never stepping back");
    }
    {   // joining a session that's a long way off: one jump, then locked
        Rig r; r.s.peers = 0; r.e.setPlaying(true); r.block(); r.s.peers = 1;
        r.s.nudge(1.7); r.run(0.5);
        CHECK(std::fabs(r.phaseError()) < 0.002, "a 1.7-beat gap is closed with one jump (%+.4f after 0.5 s)", r.phaseError());
    }
    {   // alone: PLAY starts at once and makes it bar 1 for whoever joins
        Rig r; r.s.peers = 0; r.s.beat0 = 2.2; r.block();
        r.e.setPlaying(true); r.block();
        CHECK(r.playing() && r.s.commitsPlay == 1 && r.s.lastCommitPlaying, "alone: PLAY starts at once and tells the session");
        r.run(1.0);
        CHECK(std::fabs(r.phaseError()) < 0.002, "… the session's beat 0 is our bar 1 (%+.4f)", r.phaseError());
    }
    {   // start / stop sync: the session starts us (on its bar line) and stops us
        Rig r; r.s.sync = true; r.s.beat0 = 0.5; r.block();
        r.s.playing = true; r.block();
        CHECK(!r.playing() && r.tr[23] == 1, "start / stop sync: the session plays, we wait for its bar line");
        r.run(2.0);
        CHECK(r.playing() && std::fabs(r.phaseError()) < 0.002, "… then play in phase (%+.4f)", r.phaseError());
        r.s.playing = false; r.block();
        CHECK(!r.playing(), "… and stop when it stops");
        r.e.setPlaying(true); r.run(2.0);
        CHECK(r.s.playing && r.playing(), "our PLAY starts the session too");
    }
    {   // without start / stop sync the session's transport doesn't move ours
        Rig r; r.s.playing = true; r.run(2.0);
        CHECK(!r.playing(), "without sync, the session playing doesn't start us");
    }
    {   // our tempo changes go to the session; following the session doesn't echo back
        Rig r; r.block();
        r.e.setTempo(140.f); r.block(); r.block();
        CHECK(std::fabs(r.s.lastCommitTempo - 140.0) < 1e-3 && std::fabs(r.tr[3] - 140.0) < 1e-3, "our tempo change reaches the session (140)");
        r.s.lastCommitTempo = -1; r.s.tempo = 97.0; r.block(); r.e.setTempo(97.f); r.block();
        CHECK(r.s.lastCommitTempo < 0, "following the session's tempo isn't sent back to it");
    }
    {   // Link off: the clock is ours again (no trim left behind), PLAY is immediate
        Rig r; r.s.peers = 0; r.e.setPlaying(true); r.block(); r.s.peers = 1; r.s.nudge(0.2); r.block();
        r.s.on = false; r.run(0.5);
        CHECK(r.tr[21] == -1, "Link off reported");
        const double a = r.tr[0]; r.block();
        const double perBlock = r.tr[0] - a, expect = 120.0 / 60.0 * seq::kPpqn * kBlock / kSr;
        CHECK(std::fabs(perBlock - expect) < 1e-6, "… and the playhead runs at the plain tempo again");
        r.e.setPlaying(false); r.block(); r.e.setPlaying(true); r.block();
        CHECK(r.playing(), "… PLAY starts at once");
    }
    {   // an export (offline, faster than real time) ignores Link: its PLAY starts at once, its clock is plain
        Rig r; r.s.beat0 = 1.0; r.block(); r.block();          // Link on, one other app
        r.e.exportBegin(48000);
        r.e.setPlaying(true);
        r.e.exportRender(4800); r.e.getTransport(r.tr);
        const double expect = 120.0 / 60.0 * seq::kPpqn * 4800 / 48000.0;
        CHECK(r.tr[1] != 0 && std::fabs(r.tr[0] - expect) < 1.0, "an export's PLAY starts at once, at the plain tempo (%.1f of %.1f ticks)", r.tr[0], expect);
        CHECK(r.s.commitsPlay == 0, "… and doesn't start the session");
        r.e.exportEnd();
    }
    if (fails) { std::printf("%d FAILED\n", fails); return 1; }
    std::printf("link: all passed\n");
    return 0;
}
