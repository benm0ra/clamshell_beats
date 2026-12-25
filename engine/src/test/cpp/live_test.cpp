// SPDX-License-Identifier: GPL-3.0-or-later
// Desktop test for LIVE: launches, mutes, DROP, BUILD, ROLL and FILL land on exact samples, through the
// pure pieces (Sequencer.h, LivePerform.h) and through the whole engine.
#include "AudioEngine.h"
#include "Decoder.h"
#include <algorithm>
#include <cmath>
#include <cstdio>
#include <vector>
using namespace seq;

std::unique_ptr<SampleBuffer> decodeAudioFd(int, const char** err, DecodeProgress*) { if (err) *err = "stub"; return nullptr; }
static int fails = 0;
#define CHECK(c, ...) do { bool ok_ = (c); char b_[200]; std::snprintf(b_, 200, __VA_ARGS__); \
    std::printf("%-88s %s\n", b_, ok_ ? "PASS" : "FAIL"); if (!ok_) ++fails; } while (0)
constexpr float SR = 48000.f;
constexpr double TPS = 120.0 / 60.0 * kPpqn / SR;          // 120 BPM: a beat = 24000 samples, a bar = 96000
constexpr long BEAT = 24000, BAR = 96000;

struct Hit { long at; int track; bool on; int note; float vel; };
static std::vector<Hit> run(Sequencer& s, long frames, long base = 0, int block = 256) {
    std::vector<Hit> v; Fire f[512];
    for (long p = 0; p < frames;) { const int n = (int)std::min<long>(block, frames - p); const int c = s.process(n, SR, f, 512);
        for (int i = 0; i < c; ++i) v.push_back({base + p + f[i].offset, f[i].track, f[i].on, f[i].note, f[i].velocity});
        p += n; }
    return v;
}
static std::vector<long> ons(const std::vector<Hit>& h, int note) { std::vector<long> v; for (auto& x : h) if (x.on && x.note == note) v.push_back(x.at); return v; }
static bool near(long a, long b, long tol = 1) { return std::labs(a - b) <= tol; }

/** Gains of one strip over [frames], in chunks. */
struct GateRun {
    live::Gates g; double t = 0.0;
    std::vector<float> go(long frames, int k, int block = 256) {
        std::vector<float> v;
        for (long p = 0; p < frames;) { const int n = (int)std::min<long>(block, frames - p); g.run(t, TPS, n, SR);
            const float* x = g.gain(k); for (int i = 0; i < n; ++i) v.push_back(x ? x[i] : 1.f); t += n * TPS; p += n; }
        return v;
    }
};
static long firstBelow(const std::vector<float>& v, float x) { for (size_t i = 0; i < v.size(); ++i) if (v[i] < x) return (long)i; return -1; }
static long firstAtLeast(const std::vector<float>& v, float x, size_t from = 0) { for (size_t i = from; i < v.size(); ++i) if (v[i] >= x) return (long)i; return -1; }

static oboe::AudioStream gStream;
static std::vector<float> render(AudioEngine& e, long frames, int block = 192) {
    std::vector<float> out((size_t)frames * 2);
    for (long o = 0; o < frames; o += block) e.onAudioReady(&gStream, out.data() + 2 * o, (int)std::min<long>(block, frames - o));
    return out;
}
static float peak(const std::vector<float>& x, long a, long b) { float p = 0; for (long i = std::max(0l, a); i < b && 2 * i < (long)x.size(); ++i) p = std::max(p, std::fabs(x[2 * (size_t)i])); return p; }
static seq::Pattern* notes(int lengthTicks, std::vector<Event> ev) {
    auto* p = new Pattern(); p->lengthTicks = lengthTicks; p->count = (int)ev.size();
    for (size_t i = 0; i < ev.size(); ++i) p->events[i] = ev[i];
    return p;
}

int main() {
    // ================= lines =================
    CHECK(live::nextLine(100, 0, 960) == 960 && live::nextLine(960, 0, 960) == 960 && live::nextLine(961, 0, 960) == 1920, "nextLine: the next beat, or this one when on it");
    CHECK(live::nextLine(4000, 3840, 3840) == 7680 && live::nextLine(1000, 500, 0) == 1000, "nextLine: counted from the scene's own beat 1; 0 = now");
    CHECK(live::nextLine(3900, 0, 3840, 120) == 3900 && live::nextLine(4000, 0, 3840, 120) == 7680 && live::nextLine(3840, 0, 3840, 120) == 3840 && live::nextLine(30, 0, 3840, 120) == 30,
          "grace: just past a line lands now, further past waits for the next one");

    // ================= launches =================
    {
        Pattern A, B, C;
        A.lengthTicks = 2 * 3840; A.count = 8; for (int i = 0; i < 8; ++i) A.events[i] = Event{i * 960, 60, (int16_t)(10 + i), 1, 1};   // two bars, a note per beat
        B.lengthTicks = 3840; B.count = 4; for (int i = 0; i < 4; ++i) B.events[i] = Event{i * 960, 60, (int16_t)(30 + i), 1, 1};
        C.lengthTicks = 3840; C.count = 1; C.events[0] = Event{0, 60, 50, 1, 1};
        {   // BAR: from its top, on the bar line, mid-pattern
            Sequencer s; s.setTempo(120); s.setPattern(0, &A); s.setPlaying(true);
            run(s, BEAT + 5000);
            s.stage(0, &B); s.launch(live::nextLine(s.tick(), s.origin(), 3840), 7, Restart);
            auto h = run(s, 2 * BAR, BEAT + 5000);
            auto a = ons(h, 14), b = ons(h, 30);
            CHECK(a.empty() && b.size() >= 2 && near(b[0], BAR) && near(b[1], 2 * BAR), "BAR launch: B's beat 1 on the bar line (%ld), A's bar 2 never plays", b.empty() ? -1l : b[0]);
            CHECK(s.sceneTag() == 7 && std::fabs(s.origin() - 3840) < 1e-6, "  its tag is reported and its beat 1 is the bar line");
        }
        {   // BEAT: the bar carries on (B comes in on beat 3, playing its beat 3)
            Sequencer s; s.setTempo(120); s.setPattern(0, &A); s.setPlaying(true);
            run(s, BEAT + 5000);
            s.stage(0, &B); s.launch(live::nextLine(s.tick(), s.origin(), 960), 1, InPlace);
            auto h = run(s, 2 * BAR, BEAT + 5000);
            CHECK(!ons(h, 32).empty() && near(ons(h, 32)[0], 2 * BEAT) && near(ons(h, 30)[0], BAR) && s.origin() == 0.0, "BEAT launch: in at beat 3 on its own beat 3; the bar line stays put");
        }
        {   // NOW
            Sequencer s; s.setTempo(120); s.setPattern(0, &A); s.setPlaying(true);
            run(s, BEAT - 100);
            s.stage(0, &B); s.launch(live::nextLine(s.tick(), s.origin(), 0), 1, InPlace);
            auto h = run(s, BEAT, BEAT - 100);
            CHECK(!ons(h, 31).empty() && near(ons(h, 31)[0], BEAT) && ons(h, 11).empty(), "NOW launch: the very next note is already B's");
        }
        {   // held for a moment, then back where the old one would have been
            Sequencer s; s.setTempo(120); s.setPattern(0, &A); s.setPlaying(true);
            run(s, 1000);
            s.stage(0, &B); s.launch(3840, 1, Moment);
            run(s, BAR + 2000 - 1000, 1000);
            s.stage(0, &A); s.launch(live::nextLine(s.tick(), s.origin(), 960), 0, Slip);
            auto h = run(s, 2 * BAR, BAR + 2000);
            CHECK(!ons(h, 15).empty() && near(ons(h, 15)[0], BAR + BEAT) && near(ons(h, 10)[0], 2 * BAR) && s.origin() == 0.0,
                  "momentary: B for a beat, then A's bar 2 beat 2, as if it had never stopped");
        }
        {   // a queue replaced, then cancelled
            Sequencer s; s.setTempo(120); s.setPattern(0, &A); s.setPlaying(true);
            run(s, 1000);
            s.stage(0, &B); s.launch(3840, 1, Restart); s.stage(0, &C); s.launch(3840, 2, Restart);
            CHECK(s.retired() == &B && s.queuedTag() == 2, "tapping another pad replaces the one waiting");
            s.commit(0, -1);
            auto h = run(s, BAR + BEAT, 1000);
            CHECK(s.retired() == &C && ons(h, 50).empty() && !ons(h, 14).empty() && s.sceneTag() == 0, "cancelled: A plays on, nothing leaks");
        }
        {   // a song part: 1 bar of A, from its bar 2
            Sequencer s; s.setTempo(120); s.stage(0, &A); s.launch(0, 3, Restart, 3840); s.setPlaying(true);
            auto h = run(s, BAR);
            CHECK(std::fabs(s.origin()) < 1e-6 || s.origin() < 0, "a part can start inside its pattern");
            (void)h;
        }
        {
            Sequencer s; s.setTempo(120); s.setPattern(0, &C); s.setPlaying(true); run(s, 500);
            s.stage(0, &A); s.launch(3840, 3, Restart, 3840);
            auto h = run(s, 2 * BAR - 1000, 500);
            CHECK(!ons(h, 14).empty() && near(ons(h, 14)[0], BAR) && ons(h, 10).empty(), "  from bar 2: its bar 2 plays on the line it lands on");
        }
        {   // a note sounding across the change keeps its length
            Pattern L; L.lengthTicks = 3840; L.count = 1; L.events[0] = Event{3 * 960, 1920, 70, 1, 1};
            Sequencer s; s.setTempo(120); s.setPattern(0, &L); s.setPlaying(true); run(s, 1000);
            s.stage(0, &B); s.launch(3840, 1, Restart);
            auto h = run(s, 2 * BAR, 1000);
            long off = -1; for (auto& x : h) if (!x.on && x.note == 70) off = x.at;
            CHECK(near(off, BAR + BEAT), "a note held over the change rings its full length (released at %ld)", off);
        }
    }

    // ================= FILL =================
    {
        Pattern D; D.lengthTicks = 3840; D.count = 3;
        D.events[0] = Event{0, 60, 0, 1.f, 1}; D.events[1] = Event{960, 60, 1, 1.f, 1.f}; D.events[2] = Event{1920, 60, 2, 1.f, 0.f};
        D.events[1].condEvery = 2; D.events[1].condPhase = 1;
        Sequencer s; s.setTempo(120); s.setPattern(2, &D); s.setPlaying(true);
        s.setFill(true, 1u << 2, 2, 4);
        auto h = run(s, BAR);
        auto k = ons(h, 0), c = ons(h, 1), p = ons(h, 2), sn = ons(h, 4);
        CHECK(k.size() == 2 && near(k[1], 3000), "FILL: a drum hit doubles a 1/32 later");
        CHECK(c.size() == 2 && p.size() == 2, "FILL: a:b steps and chance steps all play");
        bool ok = sn.size() == 4; for (size_t i = 0; ok && i < 4; ++i) ok = near(sn[i], 3 * BEAT + (long)i * 6000);
        float lo = 2, hi = 0; for (auto& x : h) if (x.on && x.note == 4) { lo = std::min(lo, x.vel); hi = std::max(hi, x.vel); }
        CHECK(ok && hi > lo + 0.3f, "FILL: the snare rolls through beat 4, rising");
        s.setFill(false, 0, -1, -1);
        auto h2 = run(s, BAR);
        CHECK(ons(h2, 0).size() == 1 && ons(h2, 4).empty() && ons(h2, 2).empty(), "let go: the pattern is itself again");
        // steps kept for the FILL key
        Pattern F; F.lengthTicks = 3840; F.count = 2; F.fills = true;
        F.events[0] = Event{0, 60, 5, 1, 1}; F.events[0].condPhase = kNotInFill; F.events[1] = Event{960, 60, 6, 1, 1}; F.events[1].condPhase = kOnlyInFill;
        Sequencer q; q.setTempo(120); q.setPattern(2, &F); q.setPlaying(true);
        auto off = run(q, BAR); q.setFill(true, 4, 2, 4); auto on = run(q, BAR);
        CHECK(ons(off, 5).size() == 1 && ons(off, 6).empty() && ons(on, 5).empty() && ons(on, 6).size() == 1 && ons(on, 4).empty(), "steps set to FILL / NOT FILL swap over, and nothing is added");
    }

    // ================= gates =================
    {
        GateRun r; r.go(1000, 0);
        r.g.queueMix(3840, 1, 0, false);                          // mute track 1 on the bar
        auto v = r.go(BAR, 0);                                       // from sample 1000
        const long line = BAR - 1000;
        CHECK(v[(size_t)line - 260] == 1.f && v[(size_t)line] == 0.f && v[(size_t)line - 120] > 0.2f && v[(size_t)line - 120] < 0.8f,
              "mute on the bar: full until 5 ms before, silent on the line's own sample");
        CHECK(r.g.mutes() == 1 && r.g.mixAt() < 0 && r.g.landed() == 1, "  reported once it has landed");
        r.g.queueMix(7680, 0, 0, false);
        v = r.go(BAR, 0);
        const long open = firstAtLeast(v, 1.f);
        CHECK(near(open, 2 * BAR - (BAR + 1000), 2) && firstAtLeast(v, 0.001f) > open - 245, "unmute on the bar: fully open on the one (off by %ld samples)", open - (BAR - 1000));
    }
    {   // odd block sizes land on the same sample
        long first = -1; bool same = true;
        for (int block : {256, 192, 37, 1}) { GateRun r; r.g.queueMix(960, 1, 0, false); const long z = firstBelow(r.go(BEAT + 500, 0, block), 1e-9f); if (first < 0) first = z; same &= near(z, first); }
        CHECK(same && near(first, BEAT), "the same sample whatever the block size (%ld)", first);
    }
    {   // a group, solos, and DROP over the mixer
        GateRun r; r.g.queueMix(960, 0b0110, 0, false);
        std::vector<float> a = r.go(BEAT + 10, 1); GateRun q; q.g.queueMix(960, 0b0110, 0, false); auto b = q.go(BEAT + 10, 2);
        CHECK(a == b, "a group of mutes moves as one");
        r.g.queueMix(1920, 0b0110, 0b0011, false); r.go(BEAT, 0);
        CHECK(r.g.audible() == 0b0001, "solo keeps to its tracks, a muted one stays muted");
        r.g.queueMix(0, 0, 0, false); r.go(2000, 0);
        r.g.queueDrop(0, live::kAll & ~1u); auto d = r.go(2000, 3), e = r.go(2000, 0);
        CHECK(firstBelow(d, 1e-6f) >= 0 && firstBelow(d, 1e-6f) <= 241 && firstBelow(e, 1.f) < 0 && r.g.mutes() == 0, "DROP: everything but the kept track is out within 5 ms; the mixer is untouched");
        const double line = live::nextLine(r.t, 0, 3840, 60);
        r.g.queueDrop(line, 0);
        const long want = (long)std::lround((line - r.t) / TPS);
        CHECK(near(firstAtLeast(r.go(want + 2000, 3), 1.f), want, 2), "DROP let go: back in, wide open, on the one");
    }
    {   // cancelled or replaced while its fade was already running
        GateRun r; r.g.queueMix(960, 1, 0, false); r.go(BEAT - 100, 0); r.g.cancelMix(); auto v = r.go(2000, 0);
        CHECK(v.back() == 1.f && r.g.mutes() == 0, "cancelled mid-fade: it turns back, nothing is muted");
        r.g.queueMix(9e9, 1, 0, false); r.g.setMute(3, true); r.g.flush(); r.go(2000, 0);
        CHECK(r.g.mutes() == 0b1001, "stopping lets what's queued land; a mixer press meanwhile is kept");
    }

    // ================= BUILD and ROLL =================
    auto tone = [](long i) { return 0.3f * (float)std::sin(2 * M_PI * 60.0 * i / SR); };
    auto moves = [&](live::Moves& m, long from, long frames, auto src) {
        std::vector<float> v((size_t)frames * 2);
        for (long i = 0; i < frames; ++i) v[2 * (size_t)i] = v[2 * (size_t)i + 1] = src(from + i);
        for (long p = 0; p < frames; p += 256) m.process(v.data() + 2 * p, (int)std::min(256l, frames - p), SR, (from + p) * TPS, TPS, 0.0);
        return v;
    };
    {
        live::Moves m; auto v = moves(m, 0, 4800, tone); bool same = true; for (long i = 0; i < 4800; ++i) same &= v[2 * (size_t)i] == tone(i);
        CHECK(same, "nothing engaged: the mix passes bit for bit");
        m.build(4800 * TPS, 0, 2, live::Moves::Filter | live::Moves::Rise | live::Moves::Roll);
        CHECK(std::fabs(m.dropAt() - 7680) < 1e-6, "BUILD 2 bars, pressed just after the bar: drops on bar 3 (tick %.0f)", m.dropAt());
        auto w = moves(m, 4800, 3 * BAR, tone);
        const long drop = 2 * BAR - 4800;
        float lowIn = 0, late = 0; for (long i = 2000; i < 8000; ++i) lowIn = std::max(lowIn, std::fabs(w[2 * (size_t)i]));
        for (long i = drop / 2 - 8000; i < drop / 2; ++i) late = std::max(late, std::fabs(w[2 * (size_t)i]));
        CHECK(lowIn > 0.25f && late < 0.6f * lowIn + 0.09f, "  the low end leaves as it builds (%.2f → %.2f)", lowIn, late);
        bool exact = true; for (long i = drop; i < 3 * BAR; ++i) exact &= w[2 * (size_t)i] == tone(4800 + i);
        CHECK(exact, "  from the drop's own sample on, the mix is itself again, bit for bit");
        float pk = 0; for (float x : w) pk = std::max(pk, std::fabs(x));
        CHECK(std::isfinite(pk) && pk < 0.9f && m.state() == live::Moves::Off, "  never louder than the mix can take (peak %.2f)", pk);
        live::Moves m2; m2.build(0, 0, 1, live::Moves::Filter | live::Moves::Roll);     // (the rise is noise: nothing but steps)
        w = moves(m2, 0, BAR + 4800, tone);
        double j = 0; for (long i = BAR - 200; i < BAR + 50; ++i) j = std::max(j, (double)std::fabs(w[2 * (size_t)i] - w[2 * (size_t)i - 2]));
        CHECK(j < 0.05, "  no click at the drop (largest step %.3f)", j);
    }
    {   // pressed a touch early or late, the drop is where you meant
        live::Moves m; m.build(3840 - 100, 0, 4, 15); const double a = m.dropAt(); m.build(3840 + 100, 0, 4, 15);
        CHECK(a == 5 * 3840 && m.dropAt() == 5 * 3840, "BUILD pressed a hair early or late drops on the same bar");
        m.cancelBuild(); auto v = moves(m, 97000, 9600, tone); bool dry = true; for (long i = 4800; i < 9600; ++i) dry &= v[2 * (size_t)i] == tone(97000 + i);
        CHECK(dry && m.dropAt() < 0, "BUILD pressed again: it fades away, no drop");
    }
    {   // ROLL: the last 1/8, over and over, on the grid
        auto ramp = [](long i) { return (float)((i % 96000) / 96000.0); };          // the value says which sample you hear
        live::Moves m; moves(m, 0, BEAT + 2000, ramp);                                // 2000 samples into beat 2
        m.roll(480);
        auto v = moves(m, BEAT + 2000, 3 * BEAT, ramp);
        bool ok = true;
        for (long i = 500; i < 3 * BEAT; ++i) { const long q = (2000 + i) % 12000; if (q < 40 || q > 11800) continue;
            ok &= std::fabs(v[2 * (size_t)i] - (float)((BEAT + q) / 96000.0)) < 2e-5f; }
        CHECK(ok, "ROLL 1/8: the slice from the line repeats exactly, however late you pressed");
        m.roll(120); v = moves(m, 4 * BEAT + 2000, 12 * BAR, ramp);                     // held for 24 s: the ring has long moved on
        ok = true; for (long i = 11 * BAR; i < 12 * BAR; ++i) { const long q = (2000 + i) % 3000; if (q < 40 || q > 2800) continue; ok &= std::fabs(v[2 * (size_t)i] - (float)((BEAT + q) / 96000.0)) < 2e-5f; }
        CHECK(ok, "ROLL 1/32 of the same slice, still exact after 24 s");
        m.roll(0); v = moves(m, 0, 4800, ramp); ok = true; for (long i = 200; i < 4800; ++i) ok &= v[2 * (size_t)i] == ramp(i);
        CHECK(ok, "let go: the mix is back within 4 ms");
    }
    {   // by hand
        live::Moves m; m.hand(100, 0, 0.8f, 15); moves(m, 0, 4800, tone); const float a = m.amount();
        m.hand(4800 * TPS, 0, 0.f, 15);
        CHECK(a > 0.7f && m.dropAt() == 960, "BUILD by hand follows the trigger; let go and it drops on the next beat");
    }

    // ================= through the engine =================
    {
        AudioEngine e; e.setTrackType(0, 2); e.setTrackType(1, 2);      // two synths
        for (int t = 0; t < 2; ++t) { e.synthParam(t, (int)synth::AmpR, 5.f); }
        e.setTempo(120);
        e.setPattern(0, notes(3840, {Event{0, 3800, 48, 1, 1}})); e.setPattern(1, notes(3840, {Event{0, 3800, 72, 1, 1}}));
        e.setPlaying(true); render(e, 9600);
        double lv[16];
        e.queueMix(3840, 0b11, 0, false); render(e, 192); e.getLive(lv);
        CHECK(lv[0] == 0 && lv[5] == 3 && std::fabs(lv[4] - 3840) < 1e-6, "engine: mutes wait for the bar and say so");
        auto x = render(e, BAR); e.getLive(lv);
        const long line = BAR - 9600 - 192;
        CHECK(peak(x, line - 3000, line - 300) > 0.02f && peak(x, line + 300, line + 40000) < 1e-3f && lv[0] == 3, "engine: both tracks are out from the bar line on");
        e.liveDrop(0, 0, 0); e.queueMix(0, 0, 0, false); render(e, 4800);
        e.liveDrop(0xFF, 0, 0); auto cut = render(e, 9600);
        CHECK(peak(cut, 2000, 9600) < 1e-3f, "engine: DROP cuts the mix");
        e.liveDrop(0, 3840, 60); render(e, 192); e.getLive(lv);
        const long at = (long)std::lround((lv[7] - lv[15]) / TPS);
        auto back = render(e, at + 4800);
        CHECK(lv[7] > 0 && peak(back, 0, at - 260) < 1e-3f && peak(back, at + 100, at + 2000) > 0.02f, "engine: and it slams back in on the one");
        // launch with a part's mask: track 2 stays out of the new pattern
        e.queuePattern(0, notes(3840, {Event{0, 1900, 50, 1, 1}})); e.queuePattern(1, notes(3840, {Event{0, 1900, 74, 1, 1}}));
        e.launchScene(3840, 5, seq::Restart, 0.f, 0b10); render(e, BAR); e.getLive(lv);
        double tr[32]; e.getTransport(tr);
        CHECK((int)tr[17] == 5 && lv[2] == 2 && (int)lv[13] % 4 == 1, "engine: a song part can leave tracks out");
        e.setPlaying(false); render(e, 192); e.getLive(lv);
        CHECK(lv[2] == 0, "engine: stopped, every track plays under your hands again");
        e.liveBuild(4, 15); render(e, 192); e.getLive(lv);
        CHECK(lv[8] == 0, "engine: no BUILD while stopped");
        e.setPlaying(true); render(e, 4800); e.liveBuild(1, 15); render(e, 192); e.getLive(lv);
        CHECK(lv[8] == 1 && lv[10] == 3840, "engine: BUILD runs to the next bar");
        e.queuePattern(0, notes(3840, {Event{0, 1900, 52, 1, 1}})); e.launchScene(-1, 6, seq::Restart, 0.f, 0); render(e, 192); e.getTransport(tr);
        CHECK(tr[4] == 6 && tr[5] == 3840, "engine: a pattern launched during a BUILD waits for its drop");
        auto all = render(e, 2 * BAR); float pk = peak(all, 0, 2 * BAR); e.getTransport(tr);
        CHECK((int)tr[17] == 6 && pk <= 1.f && std::isfinite(pk), "engine: and lands on it");
        // a snapshot's levels land with its mutes
        for (int k = 0; k < 8; ++k) e.stageLevel(k, k == 0 ? -60.f : 0.f, 0.f);
        e.queueMix(0, 0, 0, true); render(e, 9600); float m1[26]; e.getMeters(m1); render(e, 24000); e.getMeters(m1);
        CHECK(m1[0] < 0.002f, "engine: a snapshot's levels land with it");
        CHECK(!e.launchScene(-5, 0, 0, 0, 0) && !e.queueMix(-9, 0, 0, false) && !e.liveBuild(99, 0) && !e.stageLevel(9, 0, 0) && !e.launchScene(0, 0, 9, 0, 0), "engine: nonsense is refused");
        render(e, 192); double ev[12]; while (e.pollEvent(ev)) {}        // hands the replaced patterns back
    }
    {   // ================= PLAY and STOP with tracks left out, and changes under a held key =================
        auto synth = [](int track) { auto e = std::make_unique<AudioEngine>(); e->setTempo(120); e->synthParam(track, synth::AmpS, 1); e->synthParam(track, synth::AmpR, 3000); return e; };
        {
            auto e = synth(1);
            e->queuePattern(1, notes(3840, {Event{0, 3800, 60, 1, 1}})); e->launchScene(0, 32, seq::Restart, 0.f, 0b10); e->setPlaying(true);
            auto a = render(*e, BAR / 2);
            CHECK(peak(a, 0, BAR / 2) < 1e-4f, "PLAY: a part's left-out track is silent from its first sample (%.4f)", peak(a, 0, BAR / 2));
            e->setPlaying(false); auto b = render(*e, BAR);
            CHECK(peak(b, 0, BAR) < 1e-4f, "STOP: what it was playing unheard doesn't burst in (%.4f)", peak(b, 0, BAR));
            e->synthNoteOn(1, 60, 1.f); auto c = render(*e, 9600);
            CHECK(peak(c, 0, 9600) > 0.02f, "and it plays under your hands again");
        }
        {
            Sequencer s; s.setTempo(120); run(s, 20 * BEAT * 2);
            s.repeatOn(0, 5, 480, 1.f); run(s, BEAT); s.setPlaying(true);
            CHECK(ons(run(s, 4 * BEAT), 5).size() == 8, "PLAY: a held note repeat goes on, on the new beat");
        }
        {
            Sequencer s; s.setTempo(120); run(s, 20 * BEAT * 2);
            s.repeatOn(0, 5, 960, 1.f); run(s, 1000); s.repeatOff(0, 5); s.setPlaying(true);
            const auto h = run(s, BEAT); bool off = false; for (auto& x : h) off |= !x.on && x.note == 5;
            CHECK(off, "PLAY: a note waiting for its end still ends");
        }
        {
            live::Moves m; std::vector<float> io(512); double t = 0; float worst = 0, last = 0; long at = 0;
            auto go = [&](long n) { for (long p = 0; p < n; p += 256) {
                for (int i = 0; i < 256; ++i, ++at) io[2 * (size_t)i] = io[2 * (size_t)i + 1] = 0.5f * std::sin(6.2831853f * 110.f * (float)at / SR);
                m.process(io.data(), 256, SR, t, TPS, 0.0); t += 256 * TPS;
                for (int i = 0; i < 256; ++i) { if (at > 256) worst = std::max(worst, std::fabs(io[2 * (size_t)i] - last)); last = io[2 * (size_t)i]; } } };
            go(2 * BEAT + 3000); m.roll(240); go(7000); worst = 0; m.roll(120); go(256); const float shorter = worst;
            go(7000); worst = 0; m.roll(480); go(256);
            CHECK(shorter < 0.03f && worst < 0.03f, "ROLL: changing its length while it's held doesn't click (%.3f, %.3f)", shorter, worst);
        }
    }
    std::printf(fails ? "\n%d FAILED\n" : "\nall passed\n", fails);
    return fails != 0;
}
