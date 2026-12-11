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
// record is silent), a little groove noise while it moves, and tape-style drive.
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
    Scratch() : mRing(2 * kFrames, 0.f) {}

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
        const bool hold = mHold.load(std::memory_order_relaxed);
        const int64_t start = mWritten;
        const double sinceBeat = tps > 0.0 ? std::fmod(std::max(tick, 0.0), ppqn) / tps : 0.0;   // frames since the beat
        if (hold && !mWasHold) {                                      // HOLD: the last whole bar stays on the record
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
                mAnchor = hold ? mHoldCue : beat ? (double)start - sinceBeat : (double)start;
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
            // the faster it moves, the lower the low-pass (fast cuts stay clean instead of fizzing)
            const float speed = std::fabs(mVel);
            const float fc = std::min(16000.f, 14000.f / std::max(1.f, speed));
            const float kLp = 1.f - std::exp(-2.f * 3.14159265f * fc / sr);
            mLpL += (hl - mLpL) * kLp; mLpR += (hr - mLpR) * kLp;
            // groove noise: the needle in the groove, only while the record moves
            mNoise ^= mNoise << 13; mNoise ^= mNoise >> 17; mNoise ^= mNoise << 5;
            const float wn = (float)(int32_t)mNoise * (1.f / 2147483648.f);
            mNb += (wn - mNb) * 0.35f;
            const float groove = (wn - mNb) * 0.012f * std::min(1.f, speed);
            const float gl = std::tanh(1.8f * (mLpL + groove)) * 0.62f, gr = std::tanh(1.8f * (mLpR + groove)) * 0.62f;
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
