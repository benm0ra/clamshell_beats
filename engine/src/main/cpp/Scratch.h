// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
// SCRATCH (FX deck): one track on a virtual record.
//
// The track's bus (post EQ, pre fader) is written into a ring of the last ~10 s. Touching the platter swaps
// the track's live sound for a read head on that ring:
//  - CUE: the touch lands on the last beat (BEAT, default), so the first push plays a transient, or right
//    where the track is (NOW). Grabbing a record that's still spinning holds it where it is, like vinyl.
//  - held, the head follows the finger: still = silent, forwards or back at the finger's speed;
//  - let go, the platter keeps the finger's speed and the motor pulls it back to 33⅓ (a flick backwards is a
//    spinback; a shove forwards a quick catch-up); once it's at speed it slips back to the live track, so
//    the groove never drifts;
//  - HOLD freezes the ring on the last whole bar: it stays on the record while the track plays on;
//  - the fader (a level the UI shapes: curve, cut-in, reverse) gates the record in 1.5 ms; AUTO chops it in
//    time (1/8, 1/16, 1/32) for transforms;
//  - history() keeps the last ~4 s of record position and fader, for the notation on the top screen.
// Sound: linear interpolation with a speed-tracking low-pass (no fizz on fast cuts), a DC blocker (a stopped
// record is silent), output that swells with the record's speed (like a cartridge), a little groove noise
// while it moves, and gentle drive.
//
// Threads: the UI writes the atomics; the audio thread reads them once per block. No allocation after
// construction. peaks() reads the ring from the UI thread: a benign race (floats, display only).
#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <vector>

namespace scratch {

class Scratch {
public:
    static constexpr int kFrames = 1 << 19;                     // ≈10.9 s at 48 kHz, stereo
    enum Cue { CUE_BEAT = 0, CUE_NOW = 1 };
    Scratch() : mTone(kToneMax, 0.f), mRing(2 * kFrames, 0.f) {}
    enum Source { SRC_TRACK = 0, SRC_AHH = 1, SRC_STAB = 2 };

    // ---- UI thread ----
    void setTrack(int t) { mTrack.store(t, std::memory_order_relaxed); }
    int track() const { return mTrack.load(std::memory_order_relaxed); }
    /** Finger down (true) or up. */
    void touch(bool down) { mTouch.store(down, std::memory_order_release); }
    /** Where the record is, in seconds of audio from the touch-down point (negative = pulled back). */
    void position(double seconds) { mPos.store(seconds, std::memory_order_relaxed); }
    /** The fader closed (true): the record is silent. */
    void cut(bool closed) { mFader.store(closed ? 0.f : 1.f, std::memory_order_relaxed); }
    /** The fader's level for the record, 0 (closed) .. 1 (open): the UI applies the curve, cut-in and reverse. */
    void fader(float level) { mFader.store(std::clamp(level, 0.f, 1.f), std::memory_order_relaxed); }
    /** HOLD: stop recording the track, so the same bar stays on the record. */
    void hold(bool on) { mHold.store(on, std::memory_order_relaxed); }
    void cue(int mode) { mCue.store(mode, std::memory_order_relaxed); }
    /** AUTO cut: the fader chops per 1/[div] note in time (0 = off). */
    void autoCut(int div) { mAuto.store(div, std::memory_order_relaxed); }
    /** What's on the record: the track (SRC_TRACK), or a built-in scratch sound (SRC_AHH, a sung "aaah";
     *  SRC_STAB, a brass stab), played through the track's channel. */
    void source(int s) { mSource.store(s, std::memory_order_relaxed); }
    /** 0..1: how much of the track is the record right now. */
    float mix() const { return mMixOut.load(std::memory_order_relaxed); }
    /** The record's speed (1 = 33⅓ forwards, 0 = stopped, negative = backwards), for the platter. */
    float rate() const { return mRateOut.load(std::memory_order_relaxed); }
    /** Seconds from the needle to the newest audio on the record (≥ 0). */
    float lag() const { return mLagOut.load(std::memory_order_relaxed); }
    /**
     * The record's waveform for display: [n] peaks (0..1) covering the [seconds] of audio before the newest
     * frame (oldest first). Returns where the needle is in that span, 0..1 (or -1 when it isn't on it).
     */
    float peaks(float* out, int n, float seconds, float sr) const {
        const int64_t end = mEndOut.load(std::memory_order_relaxed);
        const int64_t span = std::min<int64_t>((int64_t)(seconds * sr), kFrames - 8192);
        const int64_t from = end - span;
        const int64_t step = std::max<int64_t>(1, span / std::max(n, 1));
        for (int i = 0; i < n; ++i) {
            float m = 0.f;
            const int64_t a = from + i * step;
            for (int64_t f = a; f < a + step; f += 4) {
                const size_t k = (size_t)(f & (kFrames - 1));
                m = std::max(m, std::max(std::fabs(mRing[2 * k]), std::fabs(mRing[2 * k + 1])));
            }
            out[i] = std::min(1.f, m);
        }
        const double head = mHeadOut.load(std::memory_order_relaxed);
        if (mMixOut.load(std::memory_order_relaxed) < 0.01f || span <= 0) return -1.f;
        return (float)std::clamp((head - (double)from) / (double)span, 0.0, 1.0);
    }

    /**
     * The scratch, as turntablists notate it: the last [n] blocks (≈4 ms each, oldest first) of where the
     * record was ([pos], seconds of audio) and how much of it you heard ([gain], 0 = off the record or the
     * fader closed; the sign is lost, [on] says whether the record was what you heard at all). Returns how many.
     */
    int history(float* pos, float* gain, float* on, int n) const {
        const int w = mHistW.load(std::memory_order_acquire);
        const int m = std::min(n, kHist);
        for (int i = 0; i < m; ++i) {
            const int k = (w - m + i + 2 * kHist) % kHist;
            pos[i] = mHistPos[k]; gain[i] = mHistGain[k]; on[i] = mHistOn[k];
        }
        return m;
    }

    // ---- audio thread ----
    /**
     * [bus] is track [t]'s interleaved stereo block of [n] frames: recorded, then replaced while the record is
     * playing. [tick] is the transport at the block's first frame, [tps] ticks per frame, [ppqn] ticks a beat.
     */
    void process(int t, float* bus, int n, float sr, double tick = 0.0, double tps = 0.0, double ppqn = 96.0) {
        if (t != mTrack.load(std::memory_order_relaxed)) return;
        // a built-in scratch sound: lay it on the record once (after a little silence, so the cue is just before
        // its attack), then keep the record still like HOLD while it's selected
        const int src = mSource.load(std::memory_order_relaxed);
        if (src != mLoaded) {
            mLoaded = src;
            if (src != SRC_TRACK) {
                const int len = synthTone(src, sr);
                const int pre = (int)(0.05f * sr);
                for (int i = 0; i < pre + len; ++i) {
                    const size_t w = (size_t)((mWritten + i) & (kFrames - 1));
                    const float x = i < pre ? 0.f : mTone[i - pre];
                    mRing[2 * w] = x; mRing[2 * w + 1] = x;
                }
                mToneCue = (double)(mWritten + pre) - 0.004 * sr;
                mWritten += pre + len;
            }
        }
        const bool tone = src != SRC_TRACK;
        const bool hold = mHold.load(std::memory_order_relaxed) || tone;
        const int64_t start = mWritten;
        const double sinceBeat = tps > 0.0 ? std::fmod(std::max(tick, 0.0), ppqn) / tps : 0.0;   // frames since the beat
        if (hold && !mWasHold && !tone) {                             // HOLD: the last whole bar stays on the record
            const double bar = tps > 0.0 ? ppqn * 4.0 / tps : 2.0 * sr;
            double sinceBar = tps > 0.0 ? std::fmod(std::max(tick, 0.0), ppqn * 4.0) / tps : 0.0;
            if (sinceBar < 0.25 * sr) sinceBar += bar;                 // just past a downbeat: take the bar before
            mHoldCue = (double)start - std::min(sinceBar, (double)(kFrames / 2));
        }
        mWasHold = hold;
        if (!hold) {                                                  // record the live track
            for (int i = 0; i < n; ++i) {
                const size_t w = (size_t)((start + i) & (kFrames - 1));
                mRing[2 * w] = bus[2 * i]; mRing[2 * w + 1] = bus[2 * i + 1];
            }
            mWritten += n;
        }
        const int64_t end = mWritten;                                  // the newest frame on the record
        mEndOut.store(end, std::memory_order_relaxed);
        const double newest = (double)end - 1.0;
        const double oldest = std::max(0.0, (double)end - (double)(kFrames - 8192));   // only audio that was recorded

        const bool down = mTouch.load(std::memory_order_acquire);
        if (down && !mWasDown) {
            if (mMix > 0.02f) mAnchor = mHead;                         // grabbed while spinning: it stops where it is
            else {
                const bool beat = mCue.load(std::memory_order_relaxed) == CUE_BEAT;
                mAnchor = tone ? mToneCue : hold ? mHoldCue : beat ? (double)start - sinceBeat : (double)start;
                const size_t a = (size_t)((int64_t)std::floor(std::clamp(mAnchor, oldest, newest)) & (kFrames - 1));
                mX1L = mRing[2 * a]; mX1R = mRing[2 * a + 1]; mY1L = mY1R = 0.f; mLpL = mLpR = 0.f;
            }
            mAnchor = std::clamp(mAnchor, oldest, newest);
            mHead = mSmooth = mAnchor;
            mSpin = false;
        }
        if (!down && mWasDown) { mSpin = true; mRate = mVel; mSpinT = 0.f; }   // let go: it keeps your speed
        mWasDown = down;
        if (!down && !mSpin && mMix <= 1e-4f) {
            pushHistory((float)(((double)end) / sr), 0.f, 0.f);
            mMix = 0.f; mMixOut.store(0.f, std::memory_order_relaxed); mRateOut.store(1.f, std::memory_order_relaxed);
            mLagOut.store(0.f, std::memory_order_relaxed); return;
        }

        const double target0 = mAnchor + mPos.load(std::memory_order_relaxed) * sr;
        const float kPos = 1.f - std::exp(-1.f / (0.0025f * sr));     // two 2.5 ms poles: tight to the hand
        const float kMotor = 1.f - std::exp(-1.f / (0.12f * sr));     // the motor pulls it to speed in ~0.3 s
        const float kIn = 1.f - std::exp(-1.f / (0.002f * sr));
        const float kOut = 1.f - std::exp(-1.f / (0.03f * sr));
        const float kCut = 1.f - std::exp(-1.f / (0.0015f * sr));
        const float kVel = 1.f - std::exp(-1.f / (0.01f * sr));
        const float rDc = std::exp(-2.f * 3.14159265f * 20.f / sr);
        const float faderTo = mFader.load(std::memory_order_relaxed);
        const int div = mAuto.load(std::memory_order_relaxed);
        const double stepTicks = div > 0 ? ppqn * 4.0 / div : 0.0;
        for (int i = 0; i < n; ++i) {
            const double prev = mHead;
            if (down) {
                const double target = std::clamp(target0, oldest, newest);   // can't scratch into the future
                mSmooth += (target - mSmooth) * kPos;
                mHead += (mSmooth - mHead) * kPos;
            } else {
                mRate += (1.f - mRate) * kMotor;                               // the motor brings it back to 33⅓
                mHead += mRate;
                mSmooth = mHead;
                mSpinT += 1.f / sr;
                if (mSpin && (std::fabs(mRate - 1.f) < 0.04f || mSpinT > 1.2f)) mSpin = false;   // at speed: slip back
            }
            mHead = std::clamp(mHead, oldest, newest);
            mVel += ((float)(mHead - prev) - mVel) * kVel;
            const float onRecord = (down || mSpin) ? 1.f : 0.f;
            mMix += (onRecord - mMix) * (onRecord > mMix ? kIn : kOut);
            // the fader: by hand, or chopped in time by AUTO (open for the first half of each step)
            float open = faderTo;
            if (stepTicks > 0.0 && open > 0.f && std::fmod(std::max(tick + i * tps, 0.0), stepTicks) >= stepTicks * 0.5) open = 0.f;
            mCutG += (open - mCutG) * kCut;

            const int64_t i0 = (int64_t)std::floor(mHead);
            const float fr = (float)(mHead - (double)i0);
            const size_t a = (size_t)(i0 & (kFrames - 1)), b = (size_t)((i0 + 1) & (kFrames - 1));
            const float l = mRing[2 * a] + (mRing[2 * b] - mRing[2 * a]) * fr;
            const float r = mRing[2 * a + 1] + (mRing[2 * b + 1] - mRing[2 * a + 1]) * fr;
            // a stopped record is silent: block DC
            const float hl = l - mX1L + rDc * mY1L, hr = r - mX1R + rDc * mY1R;
            mX1L = l; mX1R = r; mY1L = hl; mY1R = hr;
            // a gentle anti-alias low-pass that follows the speed (a fast cut should zip, not go dull)
            const float speed = std::fabs(mVel);
            const float fc = std::clamp(24000.f / std::max(1.f, speed), 7000.f, 18000.f);   // only anti-alias: fast cuts stay bright
            const float kLp = 1.f - std::exp(-2.f * 3.14159265f * fc / sr);
            mLpL += (hl - mLpL) * kLp; mLpR += (hr - mLpR) * kLp;
            // groove noise: the needle in the groove, only while the record moves
            mNoise ^= mNoise << 13; mNoise ^= mNoise >> 17; mNoise ^= mNoise << 5;
            const float wn = (float)(int32_t)mNoise * (1.f / 2147483648.f);
            mNb += (wn - mNb) * 0.35f;
            const float groove = (wn - mNb) * 0.012f * std::min(1.f, speed);
            // a cartridge's output follows the stylus speed: slow drags are soft, fast cuts jump out (the swell of a
            // scratch). At 33⅓ (speed 1) it's unity, so the record matches the track it replaced.
            const float swell = std::min(1.5f, std::sqrt(speed));
            const float gl = std::tanh(1.15f * (mLpL + groove) * swell) * 0.9f, gr = std::tanh(1.15f * (mLpR + groove) * swell) * 0.9f;
            const float g = mMix * mCutG;
            bus[2 * i] = bus[2 * i] * (1.f - mMix) + gl * g;
            bus[2 * i + 1] = bus[2 * i + 1] * (1.f - mMix) + gr * g;
        }
        pushHistory((float)(mHead / sr), mMix * mCutG, mMix);
        mMixOut.store(mMix, std::memory_order_relaxed);
        mRateOut.store(down ? mVel : mRate, std::memory_order_relaxed);
        mHeadOut.store(mHead, std::memory_order_relaxed);
        mLagOut.store((float)(((double)end - mHead) / sr), std::memory_order_relaxed);
    }

private:
    static constexpr int kToneMax = 96000 * 2;           // up to 2 s at 96 kHz
    /** Renders a built-in scratch sound into mTone at [sr]; returns its length. Audio thread, no allocation. */
    int synthTone(int src, float sr) {
        constexpr float kPi = 3.14159265f;
        struct Bp { float b0 = 0, b2 = 0, a1 = 0, a2 = 0, x1 = 0, x2 = 0, y1 = 0, y2 = 0;
            void set(float f, float q, float sr) { const float w = 2.f * 3.14159265f * f / sr, al = std::sin(w) / (2.f * q), a0 = 1.f + al;
                b0 = al / a0; b2 = -al / a0; a1 = -2.f * std::cos(w) / a0; a2 = (1.f - al) / a0; }
            float run(float x) { const float y = b0 * x + b2 * x2 - a1 * y1 - a2 * y2; x2 = x1; x1 = x; y2 = y1; y1 = y; return y; } };
        uint32_t rng = 0x1234567u;
        auto noise = [&]() { rng ^= rng << 13; rng ^= rng >> 17; rng ^= rng << 5; return (float)(int32_t)rng * (1.f / 2147483648.f); };
        int len = 0; float peak = 1e-6f;
        if (src == SRC_AHH) {
            // a sung "aaah": a falling sawtooth voice through three vowel formants, a breath at the front
            len = std::min(kToneMax, (int)(1.1f * sr));
            Bp f1, f2, f3; f1.set(760.f, 5.f, sr); f2.set(1180.f, 7.f, sr); f3.set(2650.f, 9.f, sr);
            float ph = 0.f;
            for (int i = 0; i < len; ++i) {
                const float t = (float)i / sr, u = (float)i / len;
                const float f0 = 165.f * (1.f - 0.2f * u) * (1.f + 0.012f * std::sin(2.f * kPi * 5.2f * t));
                ph += f0 / sr; if (ph >= 1.f) ph -= 1.f;
                const float src0 = (2.f * ph - 1.f) + 0.08f * noise() + (t < 0.04f ? 0.5f * noise() * (1.f - t / 0.04f) : 0.f);
                const float env = std::min(1.f, t / 0.012f) * (u > 0.75f ? std::exp(-(u - 0.75f) * 14.f) : 1.f);
                const float y = (f1.run(src0) + 0.55f * f2.run(src0) + 0.28f * f3.run(src0)) * env;
                mTone[i] = y; peak = std::max(peak, std::fabs(y));
            }
        } else {
            // a brass stab: a minor chord of detuned saws, the low-pass snapping shut
            len = std::min(kToneMax, (int)(0.8f * sr));
            const float fs[5] = {130.8f, 261.6f, 311.1f, 392.0f, 523.3f};
            float ph[10] = {};
            float lp1 = 0.f, lp2 = 0.f;
            for (int i = 0; i < len; ++i) {
                const float t = (float)i / sr;
                float x = 0.f;
                for (int k = 0; k < 10; ++k) {
                    const float f = fs[k / 2] * (k % 2 ? 1.006f : 0.994f);
                    ph[k] += f / sr; if (ph[k] >= 1.f) ph[k] -= 1.f;
                    x += 2.f * ph[k] - 1.f;
                }
                const float fc = 900.f + 7000.f * std::exp(-t / 0.09f);
                const float k1 = 1.f - std::exp(-2.f * kPi * fc / sr);
                lp1 += (x - lp1) * k1; lp2 += (lp1 - lp2) * k1;
                const float env = std::min(1.f, t / 0.003f) * std::exp(-t / 0.28f);
                const float y = lp2 * env;
                mTone[i] = y; peak = std::max(peak, std::fabs(y));
            }
        }
        const float g = 0.6f / peak;
        for (int i = 0; i < len; ++i) mTone[i] *= g;
        return len;
    }
    std::vector<float> mTone;
    std::atomic<int> mSource{SRC_TRACK};
    int mLoaded = SRC_TRACK;
    double mToneCue = 0.0;
    static constexpr int kHist = 1024;
    void pushHistory(float pos, float gain, float on) {
        const int w = mHistW.load(std::memory_order_relaxed);
        mHistPos[w] = pos; mHistGain[w] = gain; mHistOn[w] = on;
        mHistW.store((w + 1) % kHist, std::memory_order_release);
    }
    float mHistPos[kHist] = {}, mHistGain[kHist] = {}, mHistOn[kHist] = {};
    std::atomic<int> mHistW{0};
    std::vector<float> mRing;
    std::atomic<int> mTrack{-1}, mCue{CUE_BEAT}, mAuto{0};
    std::atomic<bool> mTouch{false}, mHold{false};
    std::atomic<float> mFader{1.f};
    std::atomic<double> mPos{0.0}, mHeadOut{0.0};
    std::atomic<int64_t> mEndOut{0};
    std::atomic<float> mMixOut{0.f}, mLagOut{0.f}, mRateOut{1.f};
    int64_t mWritten = 0;
    double mAnchor = 0.0, mHead = 0.0, mSmooth = 0.0, mHoldCue = 0.0;
    float mMix = 0.f, mCutG = 1.f, mRate = 1.f, mVel = 0.f, mSpinT = 0.f;
    float mX1L = 0.f, mX1R = 0.f, mY1L = 0.f, mY1R = 0.f, mLpL = 0.f, mLpR = 0.f, mNb = 0.f;
    uint32_t mNoise = 0x9E3779B9u;
    bool mWasDown = false, mWasHold = false, mSpin = false;
};

}  // namespace scratch
