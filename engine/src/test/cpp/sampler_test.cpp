// SPDX-License-Identifier: GPL-3.0-or-later
// The sampler voice: loops (crossfade, ping-pong, reverse, tail, live edits), LATCH, KEYS, pitch without a
// change of length, FIND LOOP, aliasing, voice stealing, and that none of it allocates on the audio thread.
// The first half drives SamplerVoice alone, the second half the whole engine (fake Oboe stream, stub decoder).
#include "AudioEngine.h"
#include "Decoder.h"
#include "LoopFinder.h"
#include <memory>
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <new>
#include <thread>
#include <vector>

// Count allocations made while gWatch is on (the engine's worker thread is idle then).
static std::atomic<bool> gWatch{false};
static std::atomic<int> gAllocs{0};
void* operator new(size_t n) { if (gWatch) ++gAllocs; if (void* p = std::malloc(n ? n : 1)) return p; std::abort(); }
void* operator new[](size_t n) { return ::operator new(n); }
void operator delete(void* p) noexcept { std::free(p); }
void operator delete[](void* p) noexcept { std::free(p); }
void operator delete(void* p, size_t) noexcept { std::free(p); }
void operator delete[](void* p, size_t) noexcept { std::free(p); }

static int fails = 0;
#define CHECK(c, ...) do { bool ok_ = (c); char b_[200]; std::snprintf(b_, 200, __VA_ARGS__); \
    std::printf("%-92s %s\n", b_, ok_ ? "PASS" : "FAIL"); if (!ok_) ++fails; } while (0)

constexpr int SR = 48000;
constexpr double kPi = 3.14159265358979323846;
using Buf = std::vector<float>;                               // stereo out, interleaved

static std::vector<SampleBuffer> gBufs;                       // fd 5000 + i "decodes" to gBufs[i]
std::unique_ptr<SampleBuffer> decodeAudioFd(int fd, const char** err, DecodeProgress*) {
    if (fd < 5000 || fd - 5000 >= (int)gBufs.size()) { if (err) *err = "stub"; return nullptr; }
    return std::make_unique<SampleBuffer>(gBufs[(size_t)(fd - 5000)]);
}

static SampleBuffer make(int64_t frames, int rate, int ch, auto&& f) {
    SampleBuffer b; b.sampleRate = rate; b.channels = ch; b.frames = frames; b.data.resize((size_t)(frames * ch));
    for (int64_t i = 0; i < frames; ++i) for (int c = 0; c < ch; ++c) b.data[(size_t)(i * ch + c)] = (float)f(i, c);
    return b;
}
static SampleBuffer sine(double hz, double secs, double amp = 0.5, int rate = SR) {
    return make((int64_t)(secs * rate), rate, 1, [=](int64_t i, int) { return amp * std::sin(2 * kPi * hz * (double)i / rate); });
}
static double rmsOf(const Buf& x, int from, int n, int ch = 0) {
    double s = 0; for (int i = from; i < from + n; ++i) s += (double)x[(size_t)(2 * i + ch)] * x[(size_t)(2 * i + ch)];
    return std::sqrt(s / n);
}
// The loudest bend in the wave: a click shows up as a jump in it, however loud the sound is.
static double bend(const Buf& x, int from, int to) {
    double m = 0; for (int i = std::max(2, from); i < to; ++i) m = std::max(m, std::fabs((double)x[(size_t)(2 * i)] - 2.0 * x[(size_t)(2 * i - 2)] + x[(size_t)(2 * i - 4)]));
    return m;
}
// How much of frequency hz is in the sound (amplitude), Hann-windowed.
static double tone(const Buf& x, int from, int n, double hz, int ch = 0) {
    double re = 0, im = 0;
    for (int i = 0; i < n; ++i) {
        const double w = 0.5 - 0.5 * std::cos(2 * kPi * i / n), p = 2 * kPi * hz * i / SR;
        re += w * x[(size_t)(2 * (from + i) + ch)] * std::cos(p); im += w * x[(size_t)(2 * (from + i) + ch)] * std::sin(p);
    }
    return 4.0 * std::hypot(re, im) / n;
}
static double db(double r) { return 20.0 * std::log10(std::max(r, 1e-12)); }
static Buf play(SamplerVoice& v, int frames, int block = 192) {
    Buf o((size_t)(2 * frames), 0.f);
    for (int i = 0; i < frames; i += block) v.render(o.data() + 2 * i, std::min(block, frames - i), SR);
    return o;
}

// The reader this replaced (4-point Hermite, one frame at a time), as the yardstick.
static Buf oldVoice(const SampleBuffer& b, double ratio, int frames, int64_t lo, int64_t hi, bool loop, bool rev) {
    Buf o((size_t)(2 * frames), 0.f);
    const double step = ratio * b.sampleRate / SR, len = (double)(hi - lo);
    double pos = rev ? (double)(hi - 1) : (double)lo; float env = 0.f; const float es = 1.f / 48.f;
    auto at = [&](int c, int64_t i) { if (loop) { i %= b.frames; if (i < 0) i += b.frames; } return b.at(c, std::clamp<int64_t>(i, 0, b.frames - 1)); };
    for (int i = 0; i < frames; ++i) {
        env = std::min(1.f, env + es);
        if (!rev && pos >= (double)hi) { if (!loop) break; pos -= len; }
        else if (rev && pos < (double)lo) { if (!loop) break; pos += len; }
        const int64_t k = (int64_t)pos; const float t = (float)(pos - (double)k);
        for (int c = 0; c < 2; ++c) {
            const int q = std::min(c, b.channels - 1);
            const float xm = at(q, k - 1), x0 = at(q, k), x1 = at(q, k + 1), x2 = at(q, k + 2);
            const float cc = (x1 - xm) * 0.5f, v = x0 - x1, w = cc + v, a = w + v + (x2 - x0) * 0.5f, bn = w + a;
            o[(size_t)(2 * i + c)] = ((((a * t) - bn) * t + cc) * t + x0) * env;
        }
        pos += rev ? -step : step;
    }
    return o;
}
static double worst(const Buf& a, const Buf& b) { double m = 0; for (size_t i = 0; i < a.size(); ++i) m = std::max(m, std::fabs((double)a[i] - b[i])); return m; }

static void voiceTests() {
    uint32_t rng = 1; auto rnd = [&] { rng = rng * 1664525u + 1013904223u; return (float)((rng >> 8) & 0xFFFF) / 32768.f - 1.f; };
    {   // ---- the default loop is the old loop ----
        const SampleBuffer n = make(9000, SR, 2, [&](int64_t, int) { return 0.4f * rnd(); });
        for (int rev = 0; rev < 2; ++rev) {
            VoiceOpts o; o.reverse = rev;
            SamplerVoice v; v.start(&n, 0, 1.f, 1.f, PlayMode::Loop, SR, 1, 1000, 7001, o);
            CHECK(worst(play(v, 40000, 333), oldVoice(n, 1.0, 40000, 1000, 7001, true, rev)) < 1e-6, "default LOOP at unity%s: the same samples as before, 6 passes of noise", rev ? ", reversed" : "");
        }
        // pitched: only the interpolation differs. On a smooth wave (whole periods in the loop) old and new agree
        const SampleBuffer s = sine(300, 1.0);
        SamplerVoice v; v.start(&s, 0, 1.2599f, 1.f, PlayMode::Loop, SR, 1);
        const double d = worst(play(v, 96000), oldVoice(s, 1.2599f, 96000, 0, s.frames, true, false));
        CHECK(d < 1e-3, "default LOOP, +4 st: within the interpolation change (%.1f dB apart)", db(d / 0.5));
    }
    {   // ---- the crossfaded seam: a sine cut at the worst place, and two unrelated halves of noise ----
        const SampleBuffer s = sine(220, 2.0);
        const float a = 0.25f; const double T = 48000.0 / 220.0;
        const float b = (float)((0.25 * 96000 + 200.5 * T) / 96000.0);           // half a period off: the hard wrap flips phase
        auto run = [&](float xf, float ratio) { VoiceOpts o; o.loopStart = a; o.loopEnd = b; o.loopXfade = xf; SamplerVoice v; v.start(&s, 0, ratio, 1.f, PlayMode::Loop, SR, 1, 0, -1, o); return play(v, 6 * SR); };
        const Buf hard = run(0.f, 1.f), soft = run(0.2f, 1.f), up = run(0.2f, 1.335f);
        const double clean = bend(hard, 100, 20000);
        CHECK(bend(hard, 20000, 6 * SR) > 4 * clean, "a hard wrap at a bad place clicks (bend ×%.0f)", bend(hard, 20000, 6 * SR) / clean);
        CHECK(bend(soft, 20000, 6 * SR) < 1.6 * clean && bend(up, 20000, 6 * SR) < 1.6 * 1.335 * 1.335 * clean, "crossfaded: no click (bend ×%.2f, pitched ×%.2f)",
              bend(soft, 20000, 6 * SR) / clean, bend(up, 20000, 6 * SR) / clean / 1.782);
        auto swing = [&](const Buf& x, int from) { double lo = 9, hi = 0; for (int i = from; i + 960 <= 6 * SR; i += 240) { const double r = rmsOf(x, i, 960); lo = std::min(lo, r); hi = std::max(hi, r); } return db(hi / lo); };
        // loop points that match: the crossfade must not bump the level (equal power would add 3 dB)
        VoiceOpts o; o.loopStart = a; o.loopEnd = (float)((0.25 * 96000 + 200 * T) / 96000.0); o.loopXfade = 1.f;
        SamplerVoice v; v.start(&s, 0, 1.f, 1.f, PlayMode::Loop, SR, 1, 0, -1, o);
        const double lv = swing(play(v, 6 * SR), 4800);
        CHECK(lv < 0.35, "a matched sine loop with a full crossfade: level steady to %.2f dB", lv);
        const SampleBuffer n = make(2 * SR, SR, 1, [&](int64_t, int) { return 0.4f * rnd(); });
        VoiceOpts q; q.loopStart = 0.3f; q.loopEnd = 0.9f; q.loopXfade = 0.6f;
        SamplerVoice w; w.start(&n, 0, 1.f, 1.f, PlayMode::Loop, SR, 1, 0, -1, q);
        const double nl = swing(play(w, 6 * SR), 4800);
        CHECK(nl < 1.6, "unrelated noise either side: equal power, level steady to %.2f dB (20 ms windows)", nl);
    }
    {   // ---- sung vowels held for six seconds: a voice's harmonics under two formants, its pitch and level never quite still ----
        struct { double hz, f1, f2; const char* name; } sung[] = {{206, 320, 800, "OOH"}, {196, 750, 1200, "AH"}, {185, 260, 1100, "MM"}};
        uint32_t rng = 1; auto rnd = [&] { rng = rng * 1664525u + 1013904223u; return (float)((rng >> 8) & 0xFFFF) / 32768.f - 1.f; };
        for (auto& x : sung) {
            const int n = 14000; double ph = 0;
            const SampleBuffer s = make(n, 32000, 1, [&](int64_t i, int) {
                const double t = (double)i / 32000; double y = 0;
                ph += x.hz * (1 + 0.003 * std::sin(2 * kPi * 5.1 * t)) / 32000;
                for (int h = 1; h <= 14; ++h) { const double a = (h * x.hz - x.f1) / 160, b = (h * x.hz - x.f2) / 220; y += (0.05 + 1 / (1 + a * a) + 0.5 / (1 + b * b)) / h * std::sin(2 * kPi * h * ph); }
                return 0.3 * y * (1 + 0.05 * std::sin(2 * kPi * 3.3 * t)) + 0.01 * rnd(); });   // and a little breath
            const auto f = loopfinder::find(s.data.data(), s.frames, 1, 32000, 0, 0);
            VoiceOpts o; o.loopStart = (float)((double)f.start / n); o.loopEnd = (float)((double)f.end / n); o.loopXfade = 0.3f;
            SamplerVoice v; v.start(&s, 0, 1.f, 0.7f, PlayMode::Loop, SR, 1, 0, -1, o);
            const Buf r = play(v, 6 * SR);
            const int once = (int)(f.start * 1.5);
            SamplerVoice p; p.start(&s, 0, 1.f, 0.7f, PlayMode::OneShot, SR, 1);
            const Buf plain = play(p, (int)(n * 1.5) - 400);
            double lo = 9, hi = 0, plo = 9, phi = 0;
            for (int i = std::max(480, once); i + 1920 <= 6 * SR; i += 480) { const double l = rmsOf(r, i, 1920); lo = std::min(lo, l); hi = std::max(hi, l); }
            for (int i = 480; i + 1920 <= (int)(n * 1.5) - 400; i += 480) { const double l = rmsOf(plain, i, 1920); plo = std::min(plo, l); phi = std::max(phi, l); }
            const double be = bend(r, 480, 6 * SR), bp = bend(plain, 480, (int)(n * 1.5) - 400);
            CHECK(f.score > 0.8f && be < 1.6 * bp && db(hi / lo) < db(phi / plo) + 1.0, "sung %s: FIND %.2f, 6 s held, bend ×%.2f of the recording, level moves %.1f dB (recording %.1f)",
                  x.name, f.score, be / bp, db(hi / lo), db(phi / plo));
        }
    }
    {   // ---- directions, on a ramp: the output says which frame is playing ----
        const SampleBuffer r = make(10000, SR, 1, [](int64_t i, int) { return (double)i / 10000.0; });
        VoiceOpts o; o.loopStart = 0.2f; o.loopEnd = 0.6f; o.loopDir = 1;
        SamplerVoice v; v.start(&r, 0, 1.f, 1.f, PlayMode::Loop, SR, 1, 0, -1, o);
        Buf x = play(v, 30000);
        auto at = [&](int i) { return (int)std::lround(x[(size_t)(2 * i)] * 10000.0); };
        CHECK(at(5999) == 5999 && at(6000) == 5999 && at(7000) == 4999 && at(9999) == 2000 && at(10000) == 2000 && at(11000) == 3000 && at(14000) == 5999, "ping-pong: up to the loop's end, back to its start, and up again");
        o.loopDir = 2;
        SamplerVoice w; w.start(&r, 0, 1.f, 1.f, PlayMode::Loop, SR, 1, 0, -1, o); x = play(w, 30000);
        CHECK(at(5999) == 5999 && at(6001) == 5998 && at(9999) == 2000 && at(10000) == 5999 && at(13999) == 2000 && at(14000) == 5999, "reverse: forward once, then the loop runs backwards");
        // a REVERSE pad loops the same audio, from its other side
        o.loopDir = 0; o.reverse = true;
        SamplerVoice z; z.start(&r, 0, 1.f, 1.f, PlayMode::Loop, SR, 1, 0, -1, o); x = play(z, 30000);
        CHECK(at(100) == 9899 && at(7999) == 2000 && at(8000) == 5999, "a reversed pad loops the same stretch, backwards");
        // tail
        VoiceOpts t; t.loopStart = 0.2f; t.loopEnd = 0.6f; t.loopTail = true; t.releaseMs = 5.f;
        for (int d = 0; d < 3; ++d) {
            t.loopDir = d;
            SamplerVoice u; u.start(&r, 0, 1.f, 1.f, PlayMode::Loop, SR, 1, 0, -1, t);
            play(u, 13000); const bool held = u.active(); u.noteOff(SR); x = play(u, 20000);
            int end = 0; for (int i = 0; i < 20000; ++i) if (x[(size_t)(2 * i)] != 0.f) end = i;
            const double e = bend(x, 3, end - 300);
            CHECK(held && !u.active() && at(end - 250) > 9700 && (d == 2 || e < 0.0002), "TAIL, %s: leaves the loop and plays on to the slice's end", d == 0 ? "forward" : d == 1 ? "ping-pong" : "reverse");
        }
        SamplerVoice u; t.loopDir = 0; u.start(&r, 0, 1.f, 1.f, PlayMode::Loop, SR, 1, 0, -1, t);
        play(u, 9000); u.noteOff(SR); play(u, 480); u.release(10.f, SR); play(u, 600);
        CHECK(!u.active(), "STOP during the tail still stops it");
    }
    {   // ---- loop points moved while it sounds ----
        const SampleBuffer s = sine(220, 2.0);
        for (float ratio : {1.f, 1.5f}) {
            VoiceOpts o; o.loopStart = 0.2f; o.loopEnd = 0.7f; o.loopXfade = 0.1f; o.keepLength = ratio > 1.2f;
            SamplerVoice v; v.start(&s, 0, ratio, 1.f, PlayMode::Loop, SR, 1, 0, -1, o);
            Buf all; bool inside = true;
            for (int k = 0; k < 600; ++k) {
                o.loopStart = 0.45f * (0.5f + 0.5f * rnd()); o.loopEnd = o.loopStart + 0.02f + 0.5f * (0.5f + 0.5f * rnd()); o.loopXfade = 0.5f + 0.25f * rnd();
                if (k % 7 == 0) o.loopDir = (k / 7) % 3;
                v.setLoop(0, -1, o, SR);
                const Buf x = play(v, k % 40 == 39 ? 4000 : 200); all.insert(all.end(), x.begin(), x.end());
                if (k % 40 == 39 && o.loopEnd < 1.f && (v.position() < o.loopStart * 96000 - 2 || v.position() > o.loopEnd * 96000 + 2) && v.position() > o.loopEnd * 96000) inside = false;
            }
            double step = 0, pk = 0; for (size_t i = 2; i < all.size(); i += 2) { step = std::max(step, (double)std::fabs(all[i] - all[i - 2])); pk = std::max(pk, (double)std::fabs(all[i])); }
            CHECK(v.active() && inside && step < 0.035 && pk < 0.75, "600 loop edits under a sounding voice%s: no jump (largest step %.3f), stays in the loop", ratio > 1.2f ? " with KEEP LENGTH" : "", step);
        }
    }
    {   // ---- aliasing: a 15 kHz tone an octave up belongs at 30 kHz, which isn't there to be heard ----
        const SampleBuffer s = sine(15000, 1.5);
        SamplerVoice v; v.start(&s, 0, 2.f, 1.f, PlayMode::OneShot, SR, 1); const Buf x = play(v, 30000);
        SamplerVoice l; l.start(&s, 0, 2.f, 1.f, PlayMode::OneShot, SR, 1);
        Buf y(60000, 0.f); l.render(y.data(), 30000, SR, false);
        const Buf o = oldVoice(s, 2.0, 30000, 0, s.frames, false, false);
        const double was = db(rmsOf(o, 2000, 20000) / 0.3535), now = db(rmsOf(x, 2000, 20000) / 0.3535), few = db(rmsOf(y, 2000, 20000) / 0.3535);
        CHECK(now < -55 && few < -28 && was > -6, "octave up: aliasing %.0f dB (short kernel %.0f dB), was %.0f dB", now, few, was);
        const SampleBuffer h = sine(12000, 1.5, 0.5, 44100);                       // 44.1 kHz file at its own pitch: images and treble
        SamplerVoice p; p.start(&h, 0, 1.f, 1.f, PlayMode::OneShot, SR, 1); const Buf q = play(p, 30000);
        const Buf ho = oldVoice(h, 1.0, 30000, 0, h.frames, false, false);
        const double t = tone(q, 4000, 16000, 12000), err = rmsOf(q, 4000, 16000), t0 = tone(ho, 4000, 16000, 12000), e0 = rmsOf(ho, 4000, 16000);
        const double junk = std::sqrt(std::max(0.0, err * err - t * t / 2)), junk0 = std::sqrt(std::max(0.0, e0 * e0 - t0 * t0 / 2));
        CHECK(std::fabs(db(t / 0.5)) < 0.3 && db(junk / 0.3535) < -55, "44.1 kHz file, 12 kHz tone: %.2f dB, junk %.0f dB (was %.2f dB, junk %.0f dB)", db(t / 0.5), db(junk / 0.3535), db(t0 / 0.5), db(junk0 / 0.3535));
    }
    {   // ---- KEEP LENGTH ----
        const SampleBuffer s = sine(330, 1.0);
        for (int st : {-12, -5, 3, 7, 12}) {
            const float ratio = std::pow(2.f, (float)st / 12.f);
            VoiceOpts o; o.keepLength = true;
            SamplerVoice v; v.start(&s, 0, ratio, 1.f, PlayMode::OneShot, SR, 1, 0, -1, o);
            const Buf x = play(v, 2 * SR);
            int end = 0; for (int i = 0; i < 2 * SR; ++i) if (x[(size_t)(2 * i)] != 0.f) end = i;
            const double t = tone(x, 6000, 32000, 330.0 * ratio); double lo = 9, hi = 0;
            for (int i = 2000; i < 44000; i += 480) { const double l = rmsOf(x, i, 960); lo = std::min(lo, l); hi = std::max(hi, l); }
            CHECK(std::fabs(end / 48.0 - 1000.0) < 30 && db(t / 0.5) > -0.5 && db(hi / lo) < 1.2, "KEEP LENGTH %+d st: %.0f ms, %.0f Hz at %.2f dB, level steady to %.2f dB", st, end / 48.0, 330 * ratio, db(t / 0.5), db(hi / lo));
        }
        // hits: a decaying knock every 250 ms. Each must be heard once, on time and as sharp as it was
        const SampleBuffer k = make(SR + 12000, SR, 1, [](int64_t i, int) { const double t = (double)(i % 12000) / SR; return 0.8 * std::exp(-t * 30) * std::sin(2 * kPi * 180 * t + 1.0); });
        for (int st : {-7, 5, 12}) {
            VoiceOpts o; o.keepLength = true;
            SamplerVoice v; v.start(&k, 0, std::pow(2.f, (float)st / 12.f), 1.f, PlayMode::OneShot, SR, 1, 0, -1, o);
            const Buf x = play(v, SR + 12000);
            int hits = 0; double late = 0, soft = 9;
            float before = 0.f;
            for (int i = 96; i + 96 < SR + 12000; i += 48) {
                float now = 0.f; for (int j = i; j < i + 96; ++j) now = std::max(now, std::fabs(x[(size_t)(2 * j)]));
                if (now > 0.35f && before < 0.12f) { ++hits; const double at = i / 48.0; late = std::max(late, std::fabs(at - 250.0 * std::round(at / 250.0))); 
                    float top = 0.f; for (int j = i; j < i + 720; ++j) top = std::max(top, std::fabs(x[(size_t)(2 * j)]));
                    soft = std::min(soft, (double)top); i += 4800; }
                before = 0.f; for (int j = std::max(0, i - 480); j < i; ++j) before = std::max(before, std::fabs(x[(size_t)(2 * j)]));
            }
            CHECK(hits == 5 && late < 25 && soft > 0.5, "KEEP LENGTH %+d st on hits: %d of 5 heard once, within %.0f ms, softest peak %.2f", st, hits, late, soft);
        }
    }
    {   // ---- FIND LOOP ----
        const double hz = 196.0, T = SR / hz;
        const SampleBuffer s = make(3 * SR, SR, 2, [&](int64_t i, int c) {
            const double t = (double)i / SR, env = t < 0.3 ? t / 0.3 : t < 2.2 ? 1.0 : std::exp(-(t - 2.2) * 5);
            return 0.3 * env * (std::sin(2 * kPi * hz * t) + 0.5 * std::sin(4 * kPi * hz * t + c) + 0.25 * std::sin(6 * kPi * hz * t) + (t < 0.2 ? 0.3 * rnd() : 0.0)); });
        const auto t0 = std::chrono::steady_clock::now();
        const auto f = loopfinder::find(s.data.data(), s.frames, 2, SR, 0, 0);
        const double ms = std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t0).count();
        const double periods = (double)(f.end - f.start) / T;
        CHECK(f.score > 0.97f && std::fabs(periods - std::round(periods)) < 0.02 && f.start > 0.25 * SR && f.end < 2.35 * SR && f.end - f.start > SR / 2,
              "FIND on a held note: %.2f, %.2f periods, %.2f to %.2f s (%.0f ms, sanitized)", f.score, periods, (double)f.start / SR, (double)f.end / SR, ms);
        const SampleBuffer d = make(2 * SR, SR, 1, [&](int64_t i, int) {
            const double b = std::fmod((double)i / SR, 0.5), h = std::fmod((double)i / SR, 0.125);
            const bool sn = ((int64_t)(i / (SR / 2)) & 1) != 0;
            return 0.7 * (sn ? 0.6 * rnd() * std::exp(-b * 18) : std::exp(-b * 14) * std::sin(2 * kPi * (50 + 120 * std::exp(-b * 40)) * b)) + 0.12 * rnd() * std::exp(-h * 60); });
        const auto g = loopfinder::find(d.data.data(), d.frames, 1, SR, 0, 0);
        CHECK(g.start == 0 && g.end == d.frames && g.score >= 0.f && g.score < 0.5f, "FIND on a drum loop: the whole slice, not called seamless (%.2f)", g.score);
        CHECK(loopfinder::find(s.data.data(), s.frames, 2, SR, 100, 500).score < 0.f, "FIND on 8 ms: none");
        const SampleBuffer z = make(SR, SR, 1, [](int64_t, int) { return 0.0; });
        CHECK(loopfinder::find(z.data.data(), z.frames, 1, SR, 0, 0).score == 0.f, "FIND on silence: 0");
    }
}

// ---------------------------------------------------------------- the whole engine
static oboe::AudioStream gStream;
static Buf render(AudioEngine& e, int frames, int block = 192) {
    Buf out((size_t)(2 * frames));
    for (int off = 0; off < frames; off += block) e.onAudioReady(&gStream, out.data() + 2 * off, std::min(block, frames - off));
    return out;
}
static int load(AudioEngine& e, int which) {
    e.loadSampleAsync(5000 + which, 1);
    double ev[12] = {};
    for (int i = 0; i < 2000; ++i) { if (e.pollEvent(ev) == 1) return (int)ev[1]; std::this_thread::sleep_for(std::chrono::milliseconds(5)); }
    return 0;
}
static seq::Pattern* notes(std::initializer_list<seq::Event> ev, int len = 3840) {
    auto* p = new seq::Pattern(); p->lengthTicks = len;
    for (auto& x : ev) p->events[p->count++] = x;
    return p;
}

static void engineTests() {
    gBufs.push_back(sine(220, 1.0, 0.3));                          // 0: whole periods in 1 s
    gBufs.push_back(sine(440, 1.0, 0.3));                          // 1
    gBufs.push_back(sine(220, 1.0, 0.01));                         // 2: quiet, for piles of voices
    using P = PadParam;
    auto loopPad = [](AudioEngine& e, int pad, int sid) { e.assignSample(pad, sid); e.setPlayMode(pad, 2); };
    auto on = [](AudioEngine& e) { return rmsOf(render(e, 4800), 2400, 2400) > 0.01; };
    {   // ---- LATCH ----
        auto eHeap = std::make_unique<AudioEngine>(); AudioEngine& e = *eHeap; const int s = load(e, 0); loopPad(e, 0, s); e.setPadParam(0, (int)P::Latch, 1);
        e.setTempo(120);
        e.noteOn(0, 1.f); render(e, 960); e.noteOff(0); const bool runs = on(e);
        e.noteOn(0, 1.f); render(e, 960); e.noteOff(0); const bool stops = !on(e);
        e.noteOn(0, 1.f); render(e, 960); const bool again = on(e);
        CHECK(runs && stops && again, "LATCH: a hit starts it, letting go doesn't stop it, the next hit does, the next starts it");
        e.stopPads(0); render(e, 2400); const bool cut = !on(e); e.noteOn(0, 1.f); e.noteOff(0); render(e, 960);
        CHECK(cut && on(e), "STOP PADS stops a latched pad, and the next hit starts it");
        e.setPlaying(true); render(e, 4800); e.setPlaying(false); render(e, 4800);
        CHECK(on(e), "a pad you latched by hand keeps running when the transport stops");
        e.setPadParam(0, (int)P::Latch, 0); render(e, 2400);
        CHECK(!on(e), "switching LATCH off stops what was latched");
        e.setPadParam(0, (int)P::Latch, 1);
        // pattern: starts it on beat 1, stops it on beat 3 (0.5 s a beat at 120)
        e.setPattern(0, notes({{0, 120, 0, 1.f}, {1920, 120, 0, 1.f}}));
        e.setPlaying(true);
        const Buf x = render(e, 4 * SR);
        CHECK(rmsOf(x, 40000, 4000) > 0.01 && rmsOf(x, 52000, 40000) < 1e-3 && rmsOf(x, 100000, 40000) > 0.01 && rmsOf(x, 148000, 40000) < 1e-3, "LATCH from the sequencer: beat 1 starts it, beat 3 stops it, every pass");
        render(e, 12000); const bool playing = on(e); e.setPlaying(false); render(e, 2400);
        CHECK(playing && !on(e), "a latched pad the pattern started stops with the transport");
        // mute group
        loopPad(e, 1, s); for (int p : {0, 1}) e.setPadParam(p, (int)P::MuteGroup, 2);
        e.setPadParam(1, (int)P::Pan, 1.f); e.setPadParam(0, (int)P::Pan, -1.f);
        e.setPattern(0, notes({})); e.noteOn(0, 1.f); render(e, 960); e.noteOn(1, 1.f); render(e, 2400);
        const Buf m = render(e, 4800); e.noteOff(1); render(e, 2400);
        e.noteOn(0, 1.f); render(e, 2400); const Buf m2 = render(e, 2400);
        CHECK(rmsOf(m, 0, 4800, 0) < 1e-3 && rmsOf(m, 0, 4800, 1) > 0.01 && rmsOf(m2, 0, 2400, 0) > 0.01, "a mute group cuts a latched pad, and its next hit starts it");
    }
    {   // ---- KEYS ----
        auto eHeap = std::make_unique<AudioEngine>(); AudioEngine& e = *eHeap; const int s = load(e, 0); loopPad(e, 3, s);
        e.setChannel(0, (int)ChannelParam::VolumeDb, 0.f);
        CHECK(!e.samplerKey(0, 23, 1.f) && !e.setKeysPad(0, 16) && !e.setKeysPad(-1, 0), "KEYS: notes under 24 and bad pads refused");
        e.samplerKey(0, 60, 1.f); CHECK(!on(e), "KEYS off: its notes are silent");
        e.setKeysPad(0, 3); e.setPitch(3, 0, 0.f);
        e.samplerKey(0, 60, 1.f); e.samplerKey(0, 67, 1.f); e.samplerKey(0, 72, 1.f); render(e, 4800);
        Buf x = render(e, 24000);
        const double g5 = 220 * std::pow(2, 7 / 12.0), a = tone(x, 0, 24000, 220), b = tone(x, 0, 24000, g5), c = tone(x, 0, 24000, 440);
        CHECK(a > 0.1 && std::fabs(db(b / a)) < 0.5 && std::fabs(db(c / a)) < 0.5, "KEYS: 60, 67 and 72 sound together at 220, 330 and 440 Hz");
        e.samplerKey(0, 67, 0.f); render(e, 4800); x = render(e, 24000);
        CHECK(tone(x, 0, 24000, g5) < 1e-3 && tone(x, 0, 24000, 220) > 0.1 && tone(x, 0, 24000, 440) > 0.1, "each note is released on its own");
        e.setPitch(3, 12, 0.f); render(e, 4800); x = render(e, 24000);
        CHECK(tone(x, 0, 24000, 880) > 0.1 && tone(x, 0, 24000, 440) > 0.1 && tone(x, 0, 24000, 220) < 1e-3, "the pad's own pitch moves held notes too");
        e.setPitch(3, 0, 0.f); e.samplerKey(0, 60, 0.f); e.samplerKey(0, 72, 0.f); render(e, 4800);
        // pads and keys side by side, one at a time on: chops don't cut held notes
        e.assignSample(0, load(e, 1)); for (int p : {0, 3}) e.setPadParam(p, (int)P::ChokeAll, 1.f);
        e.samplerKey(0, 57, 1.f); render(e, 960); e.noteOn(0, 1.f); render(e, 4800); x = render(e, 24000);
        CHECK(tone(x, 0, 24000, 220 * std::pow(2, -3 / 12.0)) > 0.1, "1 AT A TIME: a pad hit doesn't cut held keys");
        e.stopPads(0); render(e, 4800);
        // recording, note repeat, chords, MIDI out
        double rec[4]; while (e.pollRecord(rec)) {}
        e.setMidiOut(0, 2); e.setTempo(120); e.setRecording(true); e.setPlaying(true); render(e, 960);
        std::vector<int64_t> mm(3 * 256); while (e.pollMidi(mm.data(), 256) > 0) {}
        e.samplerKey(0, 64, 0.8f); render(e, 9600); e.samplerKey(0, 64, 0.f); render(e, 960);
        double ev[12]; e.pollEvent(ev);
        const int t1 = e.pollRecord(rec), n1 = (int)rec[1]; const double k1 = rec[3]; const int t2 = e.pollRecord(rec);
        CHECK(t1 == 1 && n1 == 64 && t2 == 2 && (int)rec[1] == 64 && std::fabs(rec[3] - k1 - 384) < 10, "KEYS notes are recorded, with their length");
        int nm = e.pollMidi(mm.data(), 256);
        CHECK(nm == 2 && mm[2] == (0x92 | (64 << 8) | ((int64_t)std::lround(0.8f * 127) << 16)) && (mm[5] & 0xFFFF) == (0x82 | (64 << 8)), "KEYS notes go to MIDI out at their real pitch");
        e.repeatOn(0, 60, 480, 1.f); render(e, 48000); e.repeatOff(0, 60); render(e, 24000); e.pollEvent(ev);
        int hits = 0, offs = 0; while (int t = e.pollRecord(rec)) { if ((int)rec[1] == 60) (t == 1 ? hits : offs)++; }
        (void)offs;                                               // (like synth notes: repeats record hits, the app gives them their length)
        CHECK(hits >= 4 && hits <= 6, "note repeat plays and records a KEYS note (%d hits in 1 s of 1/8)", hits);
        const int ch[3] = {60, 64, 67}; e.performConfig(0, 240, 0.f); e.performOn(0, ch, 3, 48, 1.f); render(e, 4800); x = render(e, 24000);
        CHECK(tone(x, 0, 24000, 110) > 0.1 && tone(x, 0, 24000, 220) > 0.1 && tone(x, 0, 24000, g5) > 0.1, "a chord plays on KEYS (bass 48 + 60 64 67)");
        e.performOff(0); render(e, 9600); CHECK(!on(e), "… and lets go");
        e.setRecording(false); e.setPlaying(false); render(e, 960);
        // from a pattern: notes 24+ on the keys pad, 0-15 on their pads
        e.setPadParam(0, (int)P::ChokeAll, 0.f); e.setPlayMode(0, 1);
        e.setPattern(0, notes({{0, 1700, 60, 1.f}, {960, 2500, 55, 1.f}, {1920, 400, 0, 1.f}}));
        e.setPlaying(true); x = render(e, 2 * SR);
        const double d3 = 220 * std::pow(2, -5 / 12.0);
        CHECK(tone(x, 2400, 19200, 220) > 0.1 && tone(x, 2400, 19200, d3) < 0.01 && tone(x, 26000, 14000, 220) > 0.1 && tone(x, 26000, 14000, d3) > 0.1 &&
              tone(x, 56000, 24000, 220) < 0.01 && tone(x, 56000, 24000, d3) > 0.1 && tone(x, 48500, 9000, 440) > 0.05, "a pattern's KEYS notes start and end on their own; pad notes still play pads");
        e.setPlaying(false); render(e, 4800);
        // export renders the same notes
        CHECK(e.exportBegin(48000), "export starts");
        e.setPlaying(true); e.exportRender(4800); const float pk = e.exportRender(8192); e.setPlaying(false); e.exportRender(8192); const float quiet = e.exportRender(8192); e.exportEnd();
        CHECK(pk > 0.1f && quiet < 1e-3f, "EXPORT renders KEYS notes (peak %.2f), and they stop with it", pk);
        e.samplerKey(0, 60, 1.f); render(e, 960); e.setKeysPad(0, -1); render(e, 2400);
        CHECK(!on(e), "turning KEYS off lets go of its notes");
        // a WARP pad on KEYS: an octave up, the same length
        e.setKeysPad(0, 3); e.setPlayMode(3, 0); e.setPadParam(3, (int)P::KeepLength, 1.f);
        e.samplerKey(0, 72, 1.f); x = render(e, 2 * SR); int end = 0; for (int i = 0; i < 2 * SR; ++i) if (std::fabs(x[(size_t)(2 * i)]) > 1e-3) end = i;
        CHECK(std::fabs(end / 48.0 - 1000) < 40 && tone(x, 4800, 36000, 440) > 0.1, "KEYS on a WARP pad: an octave up, still %.0f ms long", end / 48.0);
    }
    {   // ---- the app re-sends pads, and WARP renders arrive, under a running loop ----
        auto eHeap = std::make_unique<AudioEngine>(); AudioEngine& e = *eHeap; const int s = load(e, 0), t = load(e, 1); loopPad(e, 0, s);
        e.noteOn(0, 1.f); render(e, 4800); e.assignSample(0, s); e.setPadRegion(0, 0, -1); e.setPitch(0, 0, 0.f);
        Buf x = render(e, 9600);
        CHECK(rmsOf(x, 0, 960) > 0.05 && bend(x, 0, 9600) < 0.001, "assigning the same sample again doesn't touch a running loop");
        e.assignSample(0, t); x = render(e, 14400);
        double lo = 9; for (int i = 0; i < 12000; i += 120) lo = std::min(lo, rmsOf(x, i, 480));
        CHECK(tone(x, 2400, 12000, 440) > 0.1 && lo > 0.03, "a new sample under a running loop: it carries on (quietest 10 ms %.3f)", lo);
        e.noteOff(0); render(e, 2400); CHECK(!on(e), "… and still answers its note-off");
        e.noteOn(0, 1.f); render(e, 960); e.assignSample(0, 0); render(e, 960);
        CHECK(!on(e), "clearing the pad stops it");
        double ev[12]; e.pollEvent(ev); e.unloadSample(s); e.unloadSample(t);
    }
    {   // ---- stealing ----
        auto eHeap = std::make_unique<AudioEngine>(); AudioEngine& e = *eHeap; const int s = load(e, 2); loopPad(e, 0, s); e.setPadParam(0, (int)P::Poly, 1.f);
        e.setChannel(8, (int)ChannelParam::VolumeDb, 0.f);
        for (int i = 0; i < 48; ++i) { e.noteOn(0, 1.f); render(e, 192 + i); }
        Buf x = render(e, 4800); const double calm = bend(x, 0, 4800);
        for (int i = 0; i < 20; ++i) { e.noteOn(0, 1.f); const Buf y = render(e, 480); x.insert(x.end(), y.begin(), y.end()); }
        const double st = bend(x, 4800, (int)x.size() / 2);
        CHECK(st < 2.5 * calm + 0.0006, "20 steals out of 48 voices: no click (bend %.5f, steady %.5f)", st, calm);
        // a voice on its way out goes first: the held keys survive a flurry of short hits
        auto kHeap = std::make_unique<AudioEngine>(); AudioEngine& k = *kHeap; const int a = load(k, 0); loopPad(k, 3, a); k.assignSample(0, a); k.setPadParam(0, (int)P::Pan, 1.f); k.setPadParam(3, (int)P::Pan, -1.f);
        k.setPadParam(0, (int)P::ReleaseMs, 3000.f); k.setPlayMode(0, 1); k.setPadParam(0, (int)P::Poly, 1.f); k.setKeysPad(0, 3); k.setPadGain(0, 0.02f);
        k.samplerKey(0, 55, 1.f); render(k, 960);
        for (int i = 0; i < 80; ++i) { k.noteOn(0, 1.f); render(k, 192); k.noteOff(0); render(k, 192); }
        CHECK(tone(render(k, 24000), 0, 24000, 220 * std::pow(2, -5 / 12.0)) > 0.1, "stealing takes releasing voices before a held note");
    }
    {   // ---- the audio thread never allocates ----
        auto eHeap = std::make_unique<AudioEngine>(); AudioEngine& e = *eHeap; const int s = load(e, 0), t = load(e, 1);
        for (int p = 0; p < 16; ++p) { loopPad(e, p, p & 1 ? t : s); e.setPadParam(p, (int)P::Poly, 1.f); e.setPitch(p, p - 8, 0.f); e.setPadParam(p, (int)P::KeepLength, (float)(p & 1)); e.setPadParam(p, (int)P::LoopXfade, 0.3f); }
        e.setKeysPad(0, 5);
        Buf out(2 * 192); uint32_t r = 7; auto ri = [&](int n) { r = r * 1664525u + 1013904223u; return (int)((r >> 10) % (uint32_t)n); };
        bool finite = true;
        gWatch = true;
        for (int b = 0; b < 1500; ++b) {
            const int p = ri(16);
            switch (ri(8)) {
                case 0: e.noteOn(p, 1.f); break; case 1: e.noteOff(p); break;
                case 2: e.samplerKey(0, 24 + ri(104), 1.f); break; case 3: e.samplerKey(0, 24 + ri(104), 0.f); break;
                case 4: e.setPadParam(p, 13 + ri(7), (float)ri(1000) / 1000.f); break;
                case 5: e.setPadParam(p, (int)P::LoopDir, (float)ri(3)); break;
                case 6: { const int a = ri(40000); e.setPadRegion(p, a, a + ri(8000)); break; }
                default: if (ri(4) == 0) e.assignSample(p, ri(2) ? t : s); else e.setPitch(p, ri(49) - 24, 0.f); break;
            }
            e.onAudioReady(&gStream, out.data(), 192);
            for (float v : out) finite &= std::isfinite(v) && std::fabs(v) <= 1.02f;
        }
        gWatch = false;
        CHECK(gAllocs == 0 && finite, "1500 blocks of loops, KEYS, pitch, edits and new samples: %d allocations, output finite", gAllocs.load());
        int64_t pt[2] = {0, 0};
        CHECK(e.findLoop(s, 0, 48000, pt) > 0.95f && pt[1] > pt[0] && e.findLoop(9999, 0, 1, pt) == -1.f, "findLoop through the engine (%d frames), unknown sample: -1", (int)(pt[1] - pt[0]));
        for (int b = 0; b < 4; ++b) { double ev[12]; e.pollEvent(ev); }
    }
}

int main() {
    voiceTests();
    engineTests();
    std::printf(fails ? "\n%d FAILED\n" : "\nall passed\n", fails);
    return fails != 0;
}
