// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
#include <algorithm>
#include <climits>
#include <cmath>
#include <cstdint>
#include <cstring>
#include "Commands.h"
#include "SampleBuffer.h"
#include "SincRead.h"

// Per-hit sound settings from the pad (PAD EDIT page). Defaults = the plain old behaviour.
struct VoiceOpts {
    float pan = 0.f;          // -1 … 1, equal power (unity in the centre)
    float attackMs = 1.f;     // ≥ 1 ms (de-click)
    float decayMs = 0.f;      // 0 = hold; else fades to silence over this long after the attack ("decay from start")
    float releaseMs = 15.f;   // the fade on note-off / choke / stop
    float cutoff = 1.f;       // 0 … 1 (20 Hz … 20 kHz, log); 1 = filter off
    float reso = 0.f;         // 0 … 1
    bool reverse = false;     // plays the slice backwards
    // LOOP mode: the loop inside the slice
    float loopStart = 0.f;    // 0 … 1 of the slice. What's before it (the attack) plays once
    float loopEnd = 1.f;
    float loopXfade = 0.f;    // 0 … 1 of the longest crossfade (half the loop)
    int loopDir = 0;          // 0 forward, 1 ping-pong, 2 reverse (forward to the loop's end once, then backwards)
    bool loopTail = false;    // note-off plays on out of the loop to the slice's end, instead of the release fade
    bool keepLength = false;  // pitch changes don't change the length
};

// Where a voice is in its slice. A voice counts source frames on one endless line u = 0, 1, 2 …; the map
// turns u into the frame (or, across a crossfaded seam, the two frames and their mix) heard there. The
// interpolator, KEEP LENGTH and the crossfades all read that line, so a loop has no special cases: the
// kernel sees the join exactly as if the sample had been printed out looped.
//
// Positions v are frames into the slice as it's played (a REVERSE pad's v = 0 is the slice's last frame).
struct LoopMap {
    struct Run { int64_t v; int dir; int64_t v2; int dir2; int64_t w; int64_t len; bool blend; const float* r; };
    static constexpr int kKnots = 8;             // the likeness is measured at 9 places along a crossfade
    static constexpr int64_t kFar = INT64_MAX / 4;

    int64_t start = 0, end = 0, frames = 0;     // the slice in the buffer, the buffer's length
    int64_t len = 0, a = 0, b = 0, X = 0, T = 1, off = 0;
    int64_t exitK = -1;                          // the seam that isn't taken (LoopTail), -1 = loops forever
    int dir = 0;
    bool loop = false, reverse = false;
    float r0[kKnots + 1] = {}, r1[kKnots + 1] = {};   // how alike the two sides of each crossfade are, along it

    /**
     * CROSSFADE: across the loop's last X frames the sound that leads into the loop's start fades in, so
     * the jump lands on what's already playing. That lead-in is the audio before the loop start (also
     * before the slice, if there is any: a chop's own run-up), and the loop keeps its exact length. Only
     * when the sample has too little before it does the loop overlap itself instead and get shorter.
     */
    void build(const SampleBuffer& buf, int64_t s, int64_t e, bool rev, bool looped, const VoiceOpts& o) {
        frames = buf.frames; start = s; end = e; reverse = rev; loop = looped && e - s >= 2; len = e - s;
        exitK = -1; X = 0; off = 0; dir = std::clamp(o.loopDir, 0, 2);
        if (!loop) return;
        // the loop points mark the same audio whichever way the pad plays
        const double p0 = rev ? 1.0 - (double)o.loopEnd : (double)o.loopStart, p1 = rev ? 1.0 - (double)o.loopStart : (double)o.loopEnd;
        const int64_t minLen = std::min<int64_t>(len, 16);
        a = std::clamp<int64_t>(std::llround(p0 * (double)len), 0, len - minLen);
        b = std::clamp<int64_t>(std::llround(p1 * (double)len), a + minLen, len);
        const int64_t L = b - a;
        X = std::clamp<int64_t>(std::llround((double)std::clamp(o.loopXfade, 0.f, 1.f) * (double)(L / 2)), 0, L / 2);
        const int64_t before = (rev ? frames - end : start) + a, after = (rev ? start : frames - end) + (len - b);
        if (dir == 1) T = 2 * L - 2 * X;
        else { off = std::min(X, dir == 0 ? before : after); T = L - (X - off); }
        if (X > 0) {
            alike(buf, b - X, r0);
            if (dir != 0) alike(buf, dir == 1 ? b - X + (L - X) : firstBack(), r1);
        }
    }
    int64_t firstBack() const { return (b - X) + (b - a - X); }   // REVERSE: where the first backward pass nears the loop's start

    Run at(int64_t u) const {
        if (!loop) return plain(u, 1, kFar);
        const int64_t u0 = b - X;
        if (u < u0) return plain(u, 1, u0 - u);
        if (dir == 0) {
            const int64_t k = (u - u0) / T;
            if (exitK >= 0 && k >= exitK) return plain(u - exitK * T, 1, kFar);
            const int64_t w = (u - u0) - k * T;
            if (w < X) return mix(b - X + w, 1, b - X + w - T, 1, w, r0);
            return plain(b - X + w - T, 1, T - w);
        }
        if (dir == 1) {
            const int64_t k = (u - u0) / T, h = b - a - X;
            if (exitK >= 0 && k >= exitK) return plain(u - exitK * T, 1, kFar);
            const int64_t w = (u - u0) - k * T;
            if (w < X) return mix(b - X + w, 1, b - 1 - w, -1, w, r0);
            if (w < h) return plain(b - 1 - w, -1, h - w);
            const int64_t q = w - h;
            if (q < X) return mix(a + X - 1 - q, -1, a + q, 1, q, r1);
            return plain(a + q, 1, h - q);
        }
        const int64_t w0 = u - u0, u1 = firstBack();
        if (u < u1) return w0 < X ? mix(b - X + w0, 1, b - 1 - w0, -1, w0, r0) : plain(b - 1 - w0, -1, u1 - u);
        const int64_t k = (u - u1) / T;
        if (exitK >= 0 && k >= exitK) {
            const int64_t w = (u - u1) - exitK * T;
            return w < X ? mix(a + X - 1 - w, -1, b + w, 1, w, kUnlike) : plain(b + w, 1, kFar);
        }
        const int64_t w = (u - u1) - k * T;
        if (w < X) return mix(a + X - 1 - w, -1, a + X - 1 - w + T, -1, w, r1);
        return plain(a + X - 1 - w + T, -1, T - w);
    }

    /** Where the voice ends (u), or kFar while it loops. */
    int64_t endU() const {
        if (!loop) return len;
        if (exitK < 0) return kFar;
        return dir == 2 ? firstBack() + exitK * T + (len - b) : len + exitK * T;
    }
    /** Leave the loop at its first seam from u on, and play to the slice's end. */
    void leave(int64_t u) {
        const int64_t s0 = dir == 2 ? firstBack() : b - X;
        exitK = u <= s0 ? 0 : (u - s0 + T - 1) / T;
    }
    /** The u that plays position v moving in direction d (for changing the loop under a sounding voice). */
    double find(double v, int d) const {
        if (v < 0.0) return 0.0;
        if (!loop) return v;
        if (d < 0 && dir != 0 && v >= (double)(a + X) && v <= (double)(b - 1 - X)) return (double)(b - X) + ((double)(b - 1) - v);
        if (v < (double)b) return v;
        return (double)a + std::fmod(v - (double)a, (double)(b - a));
    }
    int64_t frame(int64_t v) const { return reverse ? end - 1 - v : start + v; }
    double framePos(double u) const {
        const int64_t i = (int64_t)std::floor(u);
        const Run r = at(i);
        const bool in = r.blend && 2 * r.w >= X;                   // past the middle of a crossfade: the side coming in
        const double v = (double)(in ? r.v2 : r.v) + (double)(in ? r.dir2 : r.dir) * (u - (double)i);
        return reverse ? (double)(end - 1) - v : (double)start + v;
    }
    int dirAt(double u) const { const Run r = at((int64_t)std::floor(u)); return r.blend && 2 * r.w >= X ? r.dir2 : r.dir; }

private:
    static Run plain(int64_t v, int d, int64_t n) { return Run{v, d, 0, 0, 0, n, false, nullptr}; }
    Run mix(int64_t v, int d, int64_t v2, int d2, int64_t w, const float* r) const { return Run{v, d, v2, d2, w, X - w, true, r}; }
    static constexpr float kUnlike[kKnots + 1] = {};
    // Correlation of the two sides of the crossfade starting at u, at kKnots + 1 places along it. A voice's
    // pitch wanders, so the sides can agree at one end and cancel in the middle: measured like this the
    // crossfade can hold its level through both.
    void alike(const SampleBuffer& buf, int64_t u, float* r) const {
        const int64_t half = std::clamp<int64_t>(std::max<int64_t>(X / (2 * kKnots), buf.sampleRate / 200), 1, X);
        for (int k = 0; k <= kKnots; ++k) {
            const int64_t mid = X * k / kKnots, lo = std::max<int64_t>(0, mid - half), hi = std::min<int64_t>(X, mid + half);
            const int n = (int)std::min<int64_t>(96, hi - lo);
            double xy = 0, xx = 1e-9, yy = 1e-9;
            for (int j = 0; j < n; ++j) {
                const Run q = at(u + lo + (2 * j + 1) * (hi - lo) / (2 * n));
                const float x = mono(buf, frame(q.v)), y = mono(buf, frame(q.v2));
                xy += x * y; xx += x * x; yy += y * y;
            }
            r[k] = (float)std::clamp(xy / std::sqrt(xx * yy), -0.7, 1.0);
        }
    }
    static float mono(const SampleBuffer& buf, int64_t f) {
        f = std::clamp<int64_t>(f, 0, buf.frames - 1);
        return buf.channels == 1 ? buf.at(0, f) : buf.at(0, f) + buf.at(1, f);
    }
};

// One playing instance of a sample: a band-limited varispeed read (SincRead.h; sample-exact at unity
// speed), loops with crossfades, pitch without a change of length, an attack / decay / release envelope,
// equal-power pan, an optional 2-pole low-pass (TPT state variable filter) and reverse.
// It works in blocks of up to 64 frames. Everything here is RT-safe.
class SamplerVoice {
public:
    bool active() const { return mStage != Stage::Off; }
    int pad() const { return mPad; }
    const SampleBuffer* buffer() const { return mBuf; }
    /** The source frame being read. */
    double position() const { return mBuf ? mMap.framePos(mRd.a) : 0.0; }
    bool sounding() const { return mStage == Stage::Attack || mStage == Stage::Sustain; }
    uint64_t startedAt() const { return mStartStamp; }
    bool releasing() const { return mStage == Stage::Release; }
    float releaseMs() const { return mReleaseMs; }
    /** Let go with LoopTail: on its way out of the loop to the slice's end. */
    bool tailing() const { return mMap.exitK >= 0; }
    /** Its level now, for picking a voice to steal (a hit still in its attack counts as fully up). */
    float level() const { return mStage == Stage::Attack ? mGain : mGain * mEnv; }

    // Set by the engine right after start(), and cleared by it.
    int note = -1;            // KEYS: the note that plays it (-1 = a pad hit)
    float keyRatio = 1.f;     // … and that note's share of the pitch
    bool latched = false;     // LATCH: ignores its note-off
    bool fromSeq = false;     // started by a pattern (a latched one stops with the transport)

    // [startFrame, endFrame) is the slice this hit plays (the whole buffer if endFrame <= startFrame).
    void start(const SampleBuffer* buf, int pad, float pitchRatio, float gain, PlayMode mode,
               float deviceRate, uint64_t stamp, int64_t startFrame = 0, int64_t endFrame = -1,
               const VoiceOpts& o = VoiceOpts()) {
        mBuf = buf; mPad = pad; mGain = gain; mMode = mode;
        setPitchRatio(pitchRatio);
        note = -1; keyRatio = 1.f; latched = fromSeq = false;
        mLoopTail = o.loopTail; mKeep = o.keepLength;
        int64_t s, e; clampSlice(buf, startFrame, endFrame, s, e);
        mWant = Want{s, e, o.loopStart, o.loopEnd, o.loopXfade, o.loopDir};
        mMap = LoopMap();
        if (buf && buf->frames >= 2) mMap.build(*buf, s, e, o.reverse, mode == PlayMode::Loop, o);
        mRd = Reader{};
        mSwap = 0; mPending = false; mParked = 0; mRamp = 0;
        mStartStamp = stamp;
        mEnv = 0.f;
        mStage = Stage::Attack;
        mEnvStep = 1.f / std::max(1.f, std::max(1.f, o.attackMs) * 0.001f * deviceRate);
        mDecayStep = o.decayMs > 0.f ? 1.f / std::max(1.f, o.decayMs * 0.001f * deviceRate) : 0.f;
        mReleaseMs = std::max(1.f, o.releaseMs);
        const float ang = (std::clamp(o.pan, -1.f, 1.f) + 1.f) * 0.78539816f;   // equal power, unity at centre
        mPanL = std::cos(ang) * 1.41421356f; mPanR = std::sin(ang) * 1.41421356f;
        mFilter = o.cutoff < 0.995f;
        if (mFilter) {
            const float fc = std::min(20.f * std::pow(1000.f, std::clamp(o.cutoff, 0.f, 1.f)), 0.45f * deviceRate);
            const float g = std::tan(3.14159265f * fc / deviceRate);
            const float k = 2.f - 1.9f * std::clamp(o.reso, 0.f, 1.f);
            mA1 = 1.f / (1.f + g * (g + k)); mA2 = g * mA1; mA3 = g * mA2;
            mIc1[0] = mIc1[1] = mIc2[0] = mIc2[1] = 0.f;
        }
        if (mKeep) mRd.hop = spliceTimes(deviceRate).hop;
    }

    /** The key or pad was let go: out of the loop to the slice's end (LoopTail), or the release fade. */
    void noteOff(float deviceRate) {
        if (mStage == Stage::Off || mStage == Stage::Release || tailing()) return;
        if (mLoopTail && mMap.loop && !mParked) {
            const double u = std::max(mRd.fade > 0 ? std::max(mRd.a, mRd.b) : mRd.a, mRd.t);
            mMap.leave((int64_t)u + sinc::kMaxTaps / 2 + 8);         // far enough ahead that no kernel sees the line change
            mPending = false;
        } else release(mReleaseMs, deviceRate);
    }
    /** Fade out over the pad's own release time. */
    void release(float deviceRate) { release(mReleaseMs, deviceRate); }
    void release(float ms, float deviceRate) {
        if (mStage == Stage::Off) return;
        if (mParked) { kill(); return; }                             // silent while it waits for its new sample
        mStage = Stage::Release;
        mEnvStep = mEnv / std::max(1.f, ms * 0.001f * deviceRate);
        if (mEnvStep <= 0.f) mStage = Stage::Off;
    }

    void kill() { mStage = Stage::Off; mBuf = nullptr; mParked = 0; }
    void setPitchRatio(float r) { mPitchRatio = std::clamp(r, 1.f / 64.f, 64.f); }
    void setLoopTail(bool on) { mLoopTail = on; }
    PlayMode mode() const { return mMode; }

    /**
     * New loop points (or a moved slice) under a sounding LOOP voice: it carries on from the same frame of
     * the sample, or from inside the new loop if that frame is now outside, with a 5 ms crossfade. Changes
     * that come faster than that are collected.
     */
    void setLoop(int64_t startFrame, int64_t endFrame, const VoiceOpts& o, float deviceRate) {
        if (!active() || !mMap.loop || !mBuf || mParked || releasing() || tailing()) return;
        int64_t s, e; clampSlice(mBuf, startFrame, endFrame, s, e);
        const Want w{s, e, o.loopStart, o.loopEnd, o.loopXfade, o.loopDir};
        if (w == mWant) return;
        mWant = w;
        if (e - s < 2) { release(4.f, deviceRate); return; }
        if (mSwap > 0) mPending = true; else beginSwap(deviceRate);
    }

    /**
     * The pad got another sample (a WARP render arrived) while this voice loops: go silent and remember the
     * place. The caller has already faded the old sound out; resume() picks it up from the new sample.
     */
    bool park(float deviceRate) {
        if (!mMap.loop || !mBuf || releasing() || tailing() || mParked) return false;
        const double v = std::fabs((mMap.reverse ? (double)(mMap.end - 1) : (double)mMap.start) - mMap.framePos(mRd.t));
        const double base = (double)mBuf->sampleRate / (double)deviceRate;
        mParkAt = v / (double)mMap.len;
        mParkDir = mMap.dirAt(mRd.t);
        mParkStep = (keeping() ? base : base * (double)mPitchRatio) / (double)mMap.len;
        mParked = 1; mParkFrames = 0; mBuf = nullptr;
        return true;
    }
    bool parked() const { return mParked != 0; }
    /** Called before each block: true once the pad's other settings have surely followed its new sample. */
    bool parkWait(int frames, float deviceRate) {
        if ((float)mParkFrames >= 0.004f * deviceRate) return true;
        mParkFrames += frames;
        return false;
    }
    void resume(const SampleBuffer* buf, float pitchRatio, int64_t startFrame, int64_t endFrame, const VoiceOpts& o, float deviceRate) {
        int64_t s, e; clampSlice(buf, startFrame, endFrame, s, e);
        mParked = 0;
        if (!buf || buf->frames < 2 || e - s < 2) { kill(); return; }
        mBuf = buf; setPitchRatio(pitchRatio);
        mWant = Want{s, e, o.loopStart, o.loopEnd, o.loopXfade, o.loopDir};
        mMap.build(*buf, s, e, mMap.reverse, true, o);
        mRd = Reader{};
        mRd.t = mRd.a = mMap.find((mParkAt + mParkDir * mParkStep * mParkFrames) * (double)mMap.len, mParkDir);
        mSwap = 0; mPending = false;
        mKeep = o.keepLength;
        if (mKeep) mRd.hop = spliceTimes(deviceRate).hop;
        mRampLen = mRamp = std::max(1, (int)(0.008f * deviceRate));
    }

    // Adds into an interleaved stereo buffer. hq = false: shorter kernels (many voices at once).
    void render(float* out, int numFrames, float deviceRate, bool hq = true) {
        if (mParked) return;
        if (!active() || !mBuf || mBuf->frames < 2) { mStage = Stage::Off; return; }
        if (mBuf->channels == 1) renderT<1>(out, numFrames, deviceRate, hq);
        else renderT<2>(out, numFrames, deviceRate, hq);
    }

private:
    enum class Stage { Off, Attack, Sustain, Decay, Release };
    static constexpr int kBlk = 64;         // frames per inner block
    static constexpr int kTmp = 1024;       // frames of the line laid out for one read

    struct Want {
        int64_t start = 0, end = 0; float ls = 0.f, le = 1.f, xf = 0.f; int dir = 0;
        bool operator==(const Want& o) const { return start == o.start && end == o.end && ls == o.ls && le == o.le && xf == o.xf && dir == o.dir; }
    };
    // The read head(s) on the line. Normally one: a. KEEP LENGTH reads at the pitched speed but must
    // follow t, which runs at the sample's own speed: every hop, a second head b starts nearer to t at a
    // place where the wave matches, and takes over in a short crossfade.
    struct Reader {
        double t = 0.0, a = 0.0, b = 0.0;
        int fade = 0, fadeLen = 1, hop = 0;     // output frames left of the crossfade / until the next splice
        float r = 1.f;
    };
    struct Splice { int hop, fade; };

    static void clampSlice(const SampleBuffer* buf, int64_t from, int64_t to, int64_t& s, int64_t& e) {
        const int64_t n = buf ? buf->frames : 0;
        s = std::clamp<int64_t>(from, 0, std::max<int64_t>(0, n - 2));
        e = (to <= s || to > n) ? n : to;
    }
    bool keeping() const { return mKeep && std::fabs(mPitchRatio - 1.f) > 1e-5f; }
    // Long hops when the pitch is near the original (fewer joins), short ones when the head runs away fast.
    Splice spliceTimes(float deviceRate) const {
        const float drift = std::max(1e-4f, std::fabs(mPitchRatio - 1.f));
        const float hop = std::clamp(0.012f / drift, 0.018f, 0.090f) * deviceRate;
        return Splice{std::max(8, (int)hop), std::max(4, (int)std::min(0.008f * deviceRate, 0.4f * hop))};
    }

    void beginSwap(float deviceRate) {
        mOldMap = mMap; mOldRd = mRd;
        const int d = mMap.dirAt(mRd.a);
        const double f = mMap.framePos(mRd.a);
        VoiceOpts o; o.loopStart = mWant.ls; o.loopEnd = mWant.le; o.loopXfade = mWant.xf; o.loopDir = mWant.dir;
        mMap.build(*mBuf, mWant.start, mWant.end, mMap.reverse, true, o);
        const double v = mMap.reverse ? (double)(mMap.end - 1) - f : f - (double)mMap.start;
        const double move = mMap.find(v, d) - mRd.a;
        mRd.a += move; mRd.b += move; mRd.t += move;
        mSwapLen = mSwap = std::max(1, (int)(0.005f * deviceRate));
        mPending = false;
    }

    // The gains of a crossfade: power stays level whatever the two sides have in common (r = 1: the same
    // wave, a straight crossfade; r = 0: unrelated, equal power).
    static inline void fadeGains(float t, float r, float& ga, float& gb) {
        const float b = t * t * (3.f - 2.f * t), a = 1.f - b;
        const float g = 1.f / std::sqrt(a * a + b * b + 2.f * r * a * b);
        ga = a * g; gb = b * g;
    }

    // ---- laying out the line ----
    template <int CH>
    void gather(const LoopMap& m, int64_t u, int n, float* o) const {
        const float* d = mBuf->data.data();
        const int64_t last = m.frames - 1;
        while (n > 0) {
            const LoopMap::Run r = m.at(u);
            const int k = (int)std::min<int64_t>(n, r.len);
            const int64_t s = m.frame(r.v), sd = m.reverse ? -r.dir : r.dir;
            const int64_t z = s + sd * (k - 1);
            if (!r.blend) {
                if (s >= 0 && s <= last && z >= 0 && z <= last) {
                    if (sd > 0) std::memcpy(o, d + s * CH, sizeof(float) * (size_t)k * CH);
                    else for (int i = 0; i < k; ++i) for (int c = 0; c < CH; ++c) o[i * CH + c] = d[(s - i) * CH + c];
                } else for (int i = 0; i < k; ++i) {
                    const int64_t f = std::clamp<int64_t>(s + sd * i, 0, last);
                    for (int c = 0; c < CH; ++c) o[i * CH + c] = d[f * CH + c];
                }
            } else {
                const int64_t s2 = m.frame(r.v2), sd2 = m.reverse ? -r.dir2 : r.dir2;
                const float inv = 1.f / (float)m.X;
                for (int i = 0; i < k; ++i) {
                    float ga, gb;
                    const float t = ((float)(r.w + i) + 0.5f) * inv, q = t * (float)LoopMap::kKnots;
                    const int j = std::min((int)q, LoopMap::kKnots - 1);
                    fadeGains(t, r.r[j] + (q - (float)j) * (r.r[j + 1] - r.r[j]), ga, gb);
                    const int64_t f = std::clamp<int64_t>(s + sd * i, 0, last), f2 = std::clamp<int64_t>(s2 + sd2 * i, 0, last);
                    for (int c = 0; c < CH; ++c) o[i * CH + c] = ga * d[f * CH + c] + gb * d[f2 * CH + c];
                }
            }
            o += k * CH; u += k; n -= k;
        }
    }
    // n frames of the line from u: straight out of the sample where it plays forwards, else laid out in tmp.
    template <int CH>
    const float* line(const LoopMap& m, int64_t u, int n, float* tmp) const {
        const LoopMap::Run r = m.at(u);
        if (!r.blend && r.len >= n && (r.dir > 0) != m.reverse) {
            const int64_t f = m.frame(r.v);
            if (f >= 0 && f + n <= m.frames) return mBuf->data.data() + f * CH;
        }
        gather<CH>(m, u, n, tmp);
        return tmp;
    }

    template <int CH>
    void readAt(const LoopMap& m, double pos, double step, int n, bool hq, float* L, float* R) const {
        float tmp[kTmp * CH];
        const double fl = std::floor(pos);
        const int64_t i0 = (int64_t)fl;
        const double frac = pos - fl;
        if (step == 1.0 && frac == 0.0) {                              // the sample exactly as it is
            const float* s = line<CH>(m, i0, n, tmp);
            if constexpr (CH == 1) std::memcpy(L, s, sizeof(float) * (size_t)n);
            else for (int i = 0; i < n; ++i) { L[i] = s[2 * i]; R[i] = s[2 * i + 1]; }
            return;
        }
        const sinc::Bank& b = mSinc->pick(step, hq);
        const int half = b.taps / 2 - 1;
        const int span = (int)(frac + step * (n - 1)) + b.taps + 1;
        sinc::read<CH>(b, line<CH>(m, i0 - half, span, tmp), half + frac, step, n, L, R);
    }

    // ---- the heads ----
    int room(const Reader& rd) const { return rd.fade > 0 ? rd.fade : keeping() ? std::max(1, rd.hop) : INT_MAX; }

    template <int CH>
    void readHeads(const LoopMap& m, Reader& rd, double base, double step, int n, bool hq, float deviceRate, float* L, float* R) {
        readAt<CH>(m, rd.a, step, n, hq, L, R);
        rd.a += step * n;
        if (rd.fade > 0) {
            float l2[kBlk], r2[kBlk];
            readAt<CH>(m, rd.b, step, n, hq, l2, r2);
            rd.b += step * n;
            const float inv = 1.f / (float)rd.fadeLen, t0 = ((float)(rd.fadeLen - rd.fade) + 0.5f) * inv;
            for (int i = 0; i < n; ++i) {
                float ga, gb; fadeGains(t0 + (float)i * inv, rd.r, ga, gb);
                L[i] = ga * L[i] + gb * l2[i];
                if constexpr (CH == 2) R[i] = ga * R[i] + gb * r2[i];
            }
            rd.fade -= n;
            if (rd.fade <= 0) { rd.fade = 0; rd.a = rd.b; const Splice s = spliceTimes(deviceRate); rd.hop = s.hop - s.fade; }
        } else if (keeping()) {
            rd.hop -= n;
            if (rd.hop <= 0) { rd.t += base * n; splice<CH>(m, rd, base, step, deviceRate); return; }
        }
        if (mKeep) rd.t += base * n; else rd.t = rd.a;
    }

    // Mono, averaged down by D: enough to line waves up, cheap to compare.
    template <int CH>
    void thin(const LoopMap& m, int64_t u, int n, int D, float* o) const {
        float tmp[kTmp * CH];
        const int per = kTmp / D;
        while (n > 0) {
            const int k = std::min(n, per);
            const float* s = line<CH>(m, u, k * D, tmp);
            for (int i = 0; i < k; ++i) {
                float x = 0.f;
                for (int j = 0; j < D * CH; ++j) x += s[i * D * CH + j];
                o[i] = x;
            }
            o += k; u += (int64_t)k * D; n -= k;
        }
    }

    // KEEP LENGTH: start head b where the wave best continues what head a is about to play, within 10 ms
    // of where the time says it should be, and never so that an attack is cut off or played twice: if every
    // place would do that, wait a little and try again.
    template <int CH>
    void splice(const LoopMap& m, Reader& rd, double base, double step, float deviceRate) {
        const Splice st = spliceTimes(deviceRate);
        const int rate = mBuf->sampleRate;
        const int D = std::clamp((int)std::lround(rate / 12000.0), 1, 32);
        const int nW = std::clamp(rate / 100 / D, 8, 200), nS = std::clamp(rate / 50 / D, 8, 400), nP = nW + nW / 5;   // 10, 20, 12 ms
        const double drift = (double)st.hop * (step - base);
        const int64_t ha = (int64_t)std::floor(rd.a);
        const int64_t want = (int64_t)std::max(0.0, rd.t - 0.5 * drift);
        const int64_t u0 = want - (int64_t)(nS / 2 + nP) * D;                          // first frame laid out
        float tpl[200], c[200 + 400 + 240 + 1];
        thin<CH>(m, ha, nW, D, tpl);
        thin<CH>(m, u0, nP + nS + nW, D, c);
        // attacks: a millisecond that is four times (6 dB twice) louder than anything in the 12 ms before it
        const int q = std::max(1, rate / 1000 / D), nq = (nP + nS + nW) / q;
        float e[900]; float top = 1e-9f;
        for (int j = 0; j < nq; ++j) { float s = 0.f; for (int i = 0; i < q; ++i) s += c[j * q + i] * c[j * q + i]; e[j] = s; top = std::max(top, s); }
        int64_t hits[16]; int nh = 0;
        for (int j = 6; j < nq && nh < 16; ++j) {
            float before = 1e-7f;
            for (int i = std::max(0, j - 12); i < j; ++i) before = std::max(before, e[i]);
            if (e[j] > 4.f * before && e[j] > 0.05f * top) { hits[nh++] = u0 + (int64_t)j * q * D; j += 3; }
        }
        const int64_t fadeSrc = (int64_t)(st.fade * step) + 1;
        float eT = 1e-9f; for (int i = 0; i < nW; ++i) eT += tpl[i] * tpl[i];
        float eC = 1e-9f; for (int i = 0; i < nW; ++i) eC += c[nP + i] * c[nP + i];
        float best = -10.f, bestR = 0.f; int64_t at = want; bool clean = false;
        for (int l = 0; l <= nS; ++l) {
            const int64_t u = u0 + (int64_t)(nP + l) * D;
            const float* x = c + nP + l;
            float xy = 0.f; for (int i = 0; i < nW; ++i) xy += tpl[i] * x[i];
            const float ncc = xy / std::sqrt(eT * std::max(eC, 1e-9f));
            if (l < nS) eC += x[nW] * x[nW] - x[0] * x[0];
            if (u < 0) continue;
            bool hurt = false;
            const int64_t lo = std::min(ha, u), hi = std::max(ha, u) + fadeSrc;
            for (int h = 0; h < nh; ++h) hurt |= hits[h] >= lo && hits[h] < hi;
            const float s = ncc - 0.15f * std::fabs((float)(2 * l - nS)) / (float)nS - (hurt ? 2.f : 0.f);
            if (s > best) { best = s; bestR = ncc; at = u; clean = !hurt; }
        }
        if (!clean && std::fabs(rd.a - rd.t) < 0.045 * rate) { rd.hop = std::max(1, (int)(0.004f * deviceRate)); return; }
        if (D > 1) {                                                    // … to the exact frame
            const int n = std::min(nW * D, 480);
            float t1[480], c1[480 + 2 * 32 + 1];
            thin<CH>(m, ha, n, 1, t1);
            const int64_t f0 = std::max<int64_t>(0, at - D);
            thin<CH>(m, f0, n + 2 * D, 1, c1);
            float top1 = -2.f;
            for (int l = 0; l <= 2 * D; ++l) {
                float xy = 0.f, xx = 1e-9f, yy = 1e-9f;
                for (int i = 0; i < n; i += 2) { xy += t1[i] * c1[l + i]; xx += t1[i] * t1[i]; yy += c1[l + i] * c1[l + i]; }
                const float ncc = xy / std::sqrt(xx * yy);
                if (ncc > top1) { top1 = ncc; at = f0 + l; }
            }
            bestR = top1;
        }
        rd.b = (double)at + (rd.a - (double)ha);
        rd.r = std::clamp(bestR, 0.f, 1.f);
        rd.fadeLen = rd.fade = st.fade;
    }

    // ---- the block loop ----
    // The envelope for up to n frames; fewer when it reaches silence (the voice is then Off).
    int fillEnv(float* g, int n) {
        int i = 0;
        while (i < n) {
            switch (mStage) {
                case Stage::Attack:
                    for (; i < n; ++i) {
                        mEnv += mEnvStep;
                        if (mEnv >= 1.f) { mEnv = 1.f; g[i++] = 1.f; mStage = mDecayStep > 0.f ? Stage::Decay : Stage::Sustain; break; }
                        g[i] = mEnv;
                    }
                    break;
                case Stage::Sustain:
                    for (; i < n; ++i) g[i] = mEnv;
                    break;
                case Stage::Decay: case Stage::Release: {
                    const float step = mStage == Stage::Decay ? mDecayStep : mEnvStep;
                    for (; i < n; ++i) { mEnv -= step; if (mEnv <= 0.f) { mStage = Stage::Off; return i; } g[i] = mEnv; }
                    break;
                }
                default: return i;
            }
        }
        return n;
    }

    template <int CH>
    void renderT(float* out, int numFrames, float deviceRate, bool hq) {
        const double base = (double)mBuf->sampleRate / (double)deviceRate;
        const double step = std::min(128.0, (double)mPitchRatio * base);
        const int cap = std::clamp((int)((kTmp - sinc::kMaxTaps - 2) / step), 1, kBlk);
        const double fadeLen = std::max(1.0, 0.004 * (double)mBuf->sampleRate);
        const float invFade = (float)(1.0 / fadeLen);
        float L[kBlk], R[kBlk], g[kBlk];
        for (int done = 0; done < numFrames;) {
            int n = std::min({cap, numFrames - done, room(mRd)});
            if (mSwap > 0) n = std::min({n, mSwap, room(mOldRd)});
            // the slice's end: stop there, after fading out its last ~4 ms
            const int64_t endU = mMap.endU();
            const double head = mRd.fade > 0 ? mRd.b : mRd.a;
            bool last = false;
            if (endU < LoopMap::kFar) {
                const double left = std::min(((double)endU - head) / step, keeping() ? ((double)endU - mRd.t) / base : 1e18);
                if (left <= (double)n) { n = std::max(0, (int)std::ceil(left)); last = true; }
            }
            const double t0 = mRd.t;
            n = fillEnv(g, n);
            if (n <= 0) { mStage = Stage::Off; return; }
            readHeads<CH>(mMap, mRd, base, step, n, hq, deviceRate, L, R);
            if (mSwap > 0) swapFade<CH>(base, step, n, hq, deviceRate, L, R);
            if (endU < LoopMap::kFar) {
                const double edge = (double)endU - (mMap.reverse ? 1.0 : 0.0);
                if (edge - head - step * n < fadeLen || edge - t0 - base * n < fadeLen)
                    for (int i = 0; i < n; ++i) {
                        const double left = std::min(edge - (head + step * i), keeping() ? edge - (t0 + base * i) : 1e18);
                        if (left < fadeLen) g[i] *= std::max(0.f, (float)left * invFade);
                    }
            }
            if (mRamp > 0)
                for (int i = 0; i < n && mRamp > 0; ++i, --mRamp) g[i] *= 1.f - (float)mRamp / (float)mRampLen;
            if (mFilter) svf<CH>(L, R, n);
            const float* r = CH == 1 ? L : R;
            float* o = out + 2 * done;
            for (int i = 0; i < n; ++i) {
                const float a = mGain * g[i];
                o[2 * i]     += L[i] * a * mPanL;
                o[2 * i + 1] += r[i] * a * mPanR;
            }
            if (last || mStage == Stage::Off) { mStage = Stage::Off; return; }
            done += n;
        }
    }

    template <int CH>
    void swapFade(double base, double step, int n, bool hq, float deviceRate, float* L, float* R) {
        float l2[kBlk], r2[kBlk];
        readHeads<CH>(mOldMap, mOldRd, base, step, n, hq, deviceRate, l2, r2);
        const float inv = 1.f / (float)mSwapLen;
        for (int i = 0; i < n; ++i) {
            const float w = (float)(mSwap - i) * inv;                  // the old loop's share
            L[i] += w * (l2[i] - L[i]);
            if constexpr (CH == 2) R[i] += w * (r2[i] - R[i]);
        }
        mSwap -= n;
        if (mSwap == 0 && mPending) beginSwap(deviceRate);
    }

    // TPT state-variable low-pass (Zavalishin), one state pair per channel, both sides in one pass.
    template <int CH>
    void svf(float* L, float* R, int n) {
        const float a1 = mA1, a2 = mA2, a3 = mA3;
        float l1 = mIc1[0], l2 = mIc2[0], r1 = mIc1[1], r2 = mIc2[1];
        for (int i = 0; i < n; ++i) {
            const float x = L[i] - l2, v1 = a1 * l1 + a2 * x, v2 = l2 + a2 * l1 + a3 * x;
            l1 = 2.f * v1 - l1; l2 = 2.f * v2 - l2; L[i] = v2;
            if constexpr (CH == 2) {
                const float y = R[i] - r2, w1 = a1 * r1 + a2 * y, w2 = r2 + a2 * r1 + a3 * y;
                r1 = 2.f * w1 - r1; r2 = 2.f * w2 - r2; R[i] = w2;
            }
        }
        mIc1[0] = l1; mIc2[0] = l2; mIc1[1] = r1; mIc2[1] = r2;
    }

    const sinc::Tables* mSinc = &sinc::tables();
    const SampleBuffer* mBuf = nullptr;
    int mPad = -1;
    LoopMap mMap, mOldMap;
    Reader mRd, mOldRd;
    Want mWant;
    int mSwap = 0, mSwapLen = 1;             // output frames left of the crossfade from the old loop to the new
    bool mPending = false;
    int mParked = 0, mParkDir = 1;
    int64_t mParkFrames = 0;
    double mParkAt = 0.0, mParkStep = 0.0;   // fractions of the slice
    int mRamp = 0, mRampLen = 1;             // the fade-in after resume()
    float mPitchRatio = 1.f;
    float mGain = 1.f;
    float mEnv = 0.f;
    float mEnvStep = 0.f;
    float mDecayStep = 0.f;
    float mReleaseMs = 15.f;
    float mPanL = 1.f, mPanR = 1.f;
    bool mFilter = false, mLoopTail = false, mKeep = false;
    float mA1 = 1.f, mA2 = 0.f, mA3 = 0.f;
    float mIc1[2] = {0.f, 0.f}, mIc2[2] = {0.f, 0.f};
    PlayMode mMode = PlayMode::OneShot;
    Stage mStage = Stage::Off;
    uint64_t mStartStamp = 0;
};
