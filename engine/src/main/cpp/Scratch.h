// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
// SCRATCH (FX deck): one track on a virtual record, played like a turntable and a scratch mixer.
//
// The track's bus (post EQ, pre fader) is written into a ring of the last ~10 s. Touching the platter swaps
// the track's live sound for a read head on that ring:
//  - CUE: the touch lands on the last beat (BEAT, default), so the first push plays a transient, or right
//    where the track is (NOW). Grabbing a record that's still spinning catches it under the finger (a few ms
//    of slip, like vinyl under a slipmat) and then holds it.
//  - held, the record follows the hand 1:1: still = silent, forwards or back at the hand's speed;
//  - let go, the platter keeps the hand's speed and the motor's torque pulls it back to 33⅓ in the START
//    time (a flick backwards is a spinback that the motor fights; a shove forwards a quick catch-up); once
//    it's at speed it slips back to the live track, so the groove never drifts;
//  - motor off (STOP): the platter winds down in the STOP time (a brake / power-down) and stays on the
//    record, silent when it has stopped; START spins it back up and it slips back to the track;
//  - HOLD freezes the ring on the last whole bar: it stays on the record while the track plays on;
//  - the fader (a level the UI shapes: curve, cut-in, reverse) opens and closes in a 0.8 ms linear ramp:
//    instant to the ear, never a click; AUTO chops it in time (1/8, 1/16, 1/32) for transforms;
//  - history() keeps the last ~4 s of record position and fader, for the notation on the top screen.
//
// Hand input: the UI sends every touch sample with its own timestamp (touchAt / positionAt / faderAt, in
// seconds on CLOCK_MONOTONIC, which is what Android's event times use). The audio thread maps those onto
// its own sample clock, smooths the millisecond-rounded timestamps, measures how late events arrive and
// plays the hand back a fixed, small delay behind (a jitter buffer): between touch samples the position is a
// cubic Hermite curve, so the record's speed is continuous instead of stepping at the touch rate (no zipper),
// and the fader's cuts land exactly where they happened relative to the record's motion. Calls without a
// timestamp (touch / position / fader) still work: they count as arriving now.
//
// Sound: a windowed-sinc read head (16 taps; wider and low-passed when the record runs faster than 33⅓,
// so fast cuts and backspins don't alias), a DC blocker (a stopped record is silent), output that swells
// with the record's speed (like a cartridge), a little groove noise while it moves, and gentle drive.
//
// Threads: the UI thread(s) push events into a lock-free queue and write a few atomics; the audio thread
// drains them once per block. No allocation, locks or logging after construction. peaks() reads the ring
// from the UI thread: a benign race (floats, display only).
#include <algorithm>
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstdint>
#include <vector>

namespace scratch {

class Scratch {
public:
    static constexpr int kFrames = 1 << 19;                     // ≈10.9 s at 48 kHz, stereo
    enum Cue { CUE_BEAT = 0, CUE_NOW = 1 };
    enum Source { SRC_TRACK = 0, SRC_AHH = 1, SRC_STAB = 2 };
    /** A timestamp meaning "now" (the event has no time of its own). */
    static constexpr double kNow = -1.0;

    Scratch() : mTone(kToneMax, 0.f), mRing(2 * kFrames, 0.f) {
        for (uint32_t i = 0; i < kQ; ++i) mQ[i].seq.store(i, std::memory_order_relaxed);
        // the read head's kernel: a Blackman-windowed sinc, kZ zero crossings each side, kRes steps per crossing
        for (int i = 0; i <= kZ * kRes + 1; ++i) {
            const double x = (double)i / kRes, u = std::min(1.0, x / kZ), pi = 3.14159265358979;
            const double sinc = i == 0 ? 1.0 : std::sin(pi * x) / (pi * x);
            const double w = 0.42 + 0.5 * std::cos(pi * u) + 0.08 * std::cos(2.0 * pi * u);
            mSinc[i] = x >= kZ ? 0.f : (float)(sinc * w);
        }
    }

    // ---- UI thread ----
    void setTrack(int t) { mTrack.store(t, std::memory_order_relaxed); }
    int track() const { return mTrack.load(std::memory_order_relaxed); }
    /** Finger down (true) or up. */
    void touch(bool down) { touchAt(down, kNow); }
    /** Finger down or up at [t] seconds (CLOCK_MONOTONIC, e.g. a MotionEvent's time; kNow = now). */
    void touchAt(bool down, double t) { mTouch.store(down, std::memory_order_relaxed); push(down ? EV_DOWN : EV_UP, 0.0, t); }
    /** Where the record is, in seconds of audio from the touch-down point (negative = pulled back). */
    void position(double seconds) { positionAt(seconds, kNow); }
    /** The same, sampled at [t] seconds (CLOCK_MONOTONIC). Send every touch sample (historical ones too). */
    void positionAt(double seconds, double t) { mPos.store(seconds, std::memory_order_relaxed); push(EV_POS, seconds, t); }
    /** The fader closed (true): the record is silent. */
    void cut(bool closed) { fader(closed ? 0.f : 1.f); }
    /** The fader's level for the record, 0 (closed) .. 1 (open): the UI applies the curve, cut-in and reverse. */
    void fader(float level) { faderAt(level, kNow); }
    /** The same, moved at [t] seconds (CLOCK_MONOTONIC), so a cut lands where it happened against the record. */
    void faderAt(float level, double t) {
        level = std::clamp(level, 0.f, 1.f);
        mFader.store(level, std::memory_order_relaxed); push(EV_FADER, level, t);
    }
    /** The turntable's START/STOP: off, the platter winds down in the stop time; on, it spins up in the start time. */
    void motor(bool on) { mMotor.store(on, std::memory_order_relaxed); }
    /** Torque: seconds from standstill to 33⅓ with the motor on, and from 33⅓ to standstill with it off. */
    void torque(float startSec, float stopSec) {
        mStart.store(std::clamp(startSec, 0.05f, 10.f), std::memory_order_relaxed);
        mStop.store(std::clamp(stopSec, 0.05f, 10.f), std::memory_order_relaxed);
    }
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
    /** Seconds the hand is played back behind its timestamps (the jitter buffer), for tests and the curious. */
    float latency() const { return mLatOut.load(std::memory_order_relaxed); }
    /** Where the record is relative to the touch-down point, in seconds of audio (tests). */
    double hand() const { return mHandOut.load(std::memory_order_relaxed); }
    /** Tests: the clock touch/position/fader timestamps are on (default: CLOCK_MONOTONIC via steady_clock). */
    void setClock(double (*clock)()) { mClock = clock ? clock : &monoNow; }
    /**
     * The record's waveform for display: [n] peaks (0..1) covering the [seconds] of audio before the newest
     * frame (oldest first). Returns where the needle is in that span, 0..1 (or -1 when it isn't on it).
     */
    float peaks(float* out, int n, float seconds, float sr) const {
        const int64_t end = mEndOut.load(std::memory_order_acquire);
        const int64_t first = mFirst.load(std::memory_order_relaxed);
        const int64_t span = std::min<int64_t>((int64_t)(seconds * sr), kFrames - 8192);
        const int64_t from = end - span;
        const int64_t step = std::max<int64_t>(1, span / std::max(n, 1));
        for (int i = 0; i < n; ++i) {
            float m = 0.f;
            const int64_t a = from + i * step;
            for (int64_t f = std::max(first, a); f < std::min(end, a + step); f += 4) {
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
        if (t != mTrack.load(std::memory_order_relaxed) || n <= 0) return;
        // a built-in scratch sound: lay it on the record once (after a little silence, so the cue is just before
        // its attack), then keep the record still like HOLD while it's selected
        const int src = mSource.load(std::memory_order_relaxed);
        if (src != mLoaded || t != mLoadedTrack) {
            // Keep the ring clock monotonic, but never read back a different record.
            mFirst.store(mWritten, std::memory_order_relaxed);
            mLoadedTrack = t;
            mWasHold = mSpin = false;
            mMix = mVel = mSlipV = 0.f;
            mX1L = mX1R = mY1L = mY1R = 0.f;
            mAnchor = mHead = mSmooth = (double)mWritten;
            mSlipOff = 0.0;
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
        const int64_t first = mFirst.load(std::memory_order_relaxed);
        // HOLD needs at least one recorded block, even if requested before the first callback.
        const bool hold = tone || (mHold.load(std::memory_order_relaxed) && mWritten > first);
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
        mEndOut.store(end, std::memory_order_release);
        const double newest = (double)end - 1.0;
        const double oldest = std::max((double)first, (double)end - (double)(kFrames - 8192));   // only audio that was recorded

        // ---- the hand: drain the UI's events onto this block's clock ----
        const double T0 = (double)mClockFrames / sr;                  // the audio clock at this block's first frame
        mClockFrames += n;
        drain(T0, n, sr);
        const double blockEnd = T0 + (double)n / sr - mD;              // render time at the block's end

        const bool motorOn = mMotor.load(std::memory_order_relaxed);
        const float startT = mStart.load(std::memory_order_relaxed), stopT = mStop.load(std::memory_order_relaxed);
        if (motorOn && !mMotorWas && !mDown && mMix > 0.02f) { mSpin = true; mSpinT = 0.f; mSpinFrom = mRate; }   // START: spin up, then slip
        if (!motorOn && mMotorWas && !mDown && !mSpin && mMix < 0.02f) {   // STOP while live: the record takes over at speed
            mHead = mSmooth = (double)start; mRate = 1.f; mVel = 1.f;
            const size_t a = (size_t)(start & (kFrames - 1));
            mX1L = mRing[2 * a]; mX1R = mRing[2 * a + 1]; mY1L = mY1R = 0.f;
        }
        mMotorWas = motorOn;

        // nothing on the record and nothing due: the track plays as it is
        if (!mDown && !mSpin && motorOn && mMix <= 1e-4f && !downDue(blockEnd)) {
            while (mPendN > 0 && mPend[mPendA].t <= blockEnd) applyEvent(mPend[mPendA], start, 0, sinceBeat, tone, hold, oldest, newest);
            prunePoints(blockEnd);
            pushHistory((float)(((double)end) / sr), 0.f, 0.f);
            mMix = 0.f; mMixOut.store(0.f, std::memory_order_relaxed); mRateOut.store(1.f, std::memory_order_relaxed);
            mLagOut.store(0.f, std::memory_order_relaxed);
            return;
        }

        const float kPos = 1.f - std::exp(-1.f / (0.001f * sr));      // two 1 ms poles: the hand is already smooth
        const float kIn = 1.f - std::exp(-1.f / (0.002f * sr));
        const float kOut = 1.f - std::exp(-1.f / (0.03f * sr));
        const float kVel = 1.f - std::exp(-1.f / (0.01f * sr));
        const float kGrab = std::exp(-1.f / (0.006f * sr));            // a grabbed record slips ~6 ms under the finger
        const float kEdge = 1.f - std::exp(-1.f / (0.005f * sr));
        const float cutStep = 1.f / (0.0008f * sr);                    // the fader: a full cut in 0.8 ms, linear
        const float rDc = std::exp(-2.f * 3.14159265f * 20.f / sr);
        // the motor: constant torque (a straight ramp to speed in the START time), easing in over the last tenth
        const float aMax = 1.f / (startT * sr);                        // speed change per frame at full torque
        const float tauSettle = 0.1f * startT * sr;
        const float aBrake = 1.f / (stopT * sr);
        const int div = mAuto.load(std::memory_order_relaxed);
        const double stepTicks = div > 0 ? ppqn * 4.0 / div : 0.0;
        const double hiHead = std::max(oldest, newest);
        for (int i = 0; i < n; ++i) {
            const double tr = T0 + (double)i / sr - mD;                // the hand's time this frame plays
            while (mPendN > 0 && mPend[mPendA].t <= tr) applyEvent(mPend[mPendA], start, i, sinceBeat, tone, hold, oldest, newest);
            const double prev = mHead;
            if (mDown) {
                mSlipOff += mSlipV; mSlipV *= kGrab;
                const double target = std::clamp(mAnchor + handAt(tr) * sr + mSlipOff, oldest, hiHead);   // can't scratch into the future
                mSmooth += (target - mSmooth) * kPos;
                mHead += (mSmooth - mHead) * kPos;
            } else {
                if (motorOn) mRate += std::clamp((1.f - mRate) / tauSettle, -aMax, aMax);   // the motor brings it to 33⅓
                else mRate = std::fabs(mRate) <= aBrake ? 0.f : mRate - std::copysign(aBrake, mRate);   // no motor: it winds down
                mHead += mRate;
                mSmooth = mHead;
                mSpinT += 1.f / sr;
                const float cap = 1.5f * startT * std::max(1.f, std::fabs(mSpinFrom - 1.f)) + 0.5f;
                if (mSpin && motorOn && (std::fabs(mRate - 1.f) < 0.02f || mSpinT > cap)) mSpin = false;   // at speed: slip back
            }
            mHead = std::clamp(mHead, oldest, hiHead);
            mVel += ((float)(mHead - prev) - mVel) * kVel;
            const bool onRecord = mDown || mSpin || !motorOn;
            const float on = onRecord ? 1.f : 0.f;
            mMix += (on - mMix) * (on > mMix ? kIn : kOut);
            // off the end of the ring (left stopped for ten seconds): fade rather than drag old audio along
            mEdgeG += (((!mDown && mHead <= oldest + 1.0) ? 0.f : 1.f) - mEdgeG) * kEdge;
            // the fader: by hand, or chopped in time by AUTO (open for the first half of each step); a 0.8 ms ramp
            float open = mFaderT;
            if (stepTicks > 0.0 && open > 0.f && std::fmod(std::max(tick + i * tps, 0.0), stepTicks) >= stepTicks * 0.5) open = 0.f;
            mCutG += std::clamp(open - mCutG, -cutStep, cutStep);

            const float speed = std::fabs(mVel);
            float l, r;
            read(mHead, std::clamp(speed, 1.f, 4.f), oldest, newest, l, r);
            // a stopped record is silent: block DC
            const float hl = l - mX1L + rDc * mY1L, hr = r - mX1R + rDc * mY1R;
            mX1L = l; mX1R = r; mY1L = hl; mY1R = hr;
            // groove noise: the needle in the groove, only while the record moves
            mNoise ^= mNoise << 13; mNoise ^= mNoise >> 17; mNoise ^= mNoise << 5;
            const float wn = (float)(int32_t)mNoise * (1.f / 2147483648.f);
            mNb += (wn - mNb) * 0.35f;
            const float groove = (wn - mNb) * 0.012f * std::min(1.f, speed);
            // a cartridge's output follows the stylus speed: slow drags are soft, fast cuts jump out (the swell of a
            // scratch). At 33⅓ (speed 1) it's unity, so the record matches the track it replaced.
            const float swell = std::min(1.5f, std::sqrt(speed));
            const float gl = std::tanh(1.15f * (hl + groove) * swell) * 0.9f, gr = std::tanh(1.15f * (hr + groove) * swell) * 0.9f;
            const float g = mMix * mCutG * mEdgeG;
            bus[2 * i] = bus[2 * i] * (1.f - mMix) + gl * g;
            bus[2 * i + 1] = bus[2 * i + 1] * (1.f - mMix) + gr * g;
        }
        prunePoints(blockEnd);
        pushHistory((float)(mHead / sr), mMix * mCutG, mMix);
        mMixOut.store(mMix, std::memory_order_relaxed);
        mRateOut.store(mDown ? mVel : mRate, std::memory_order_relaxed);
        mHeadOut.store(mHead, std::memory_order_relaxed);
        mHandOut.store((mHead - mAnchor) / sr, std::memory_order_relaxed);
        mLagOut.store((float)(((double)end - mHead) / sr), std::memory_order_relaxed);
    }

private:
    // ---- the event queue (many producers, the audio thread consumes; Vyukov's bounded queue) ----
    enum EvType { EV_DOWN = 0, EV_UP = 1, EV_POS = 2, EV_FADER = 3 };
    static constexpr uint32_t kQ = 1024;
    struct Slot { std::atomic<uint32_t> seq{0}; int type = 0; double v = 0.0, t = 0.0; };
    struct Ev { int type = 0; double v = 0.0, t = 0.0; };
    void push(int type, double v, double t) {
        uint32_t pos = mQHead.load(std::memory_order_relaxed);
        Slot* s = nullptr;
        for (;;) {
            s = &mQ[pos & (kQ - 1)];
            const uint32_t seq = s->seq.load(std::memory_order_acquire);
            const int32_t dif = (int32_t)(seq - pos);
            if (dif == 0) { if (mQHead.compare_exchange_weak(pos, pos + 1, std::memory_order_relaxed)) break; }
            else if (dif < 0) { mOverflow.store(true, std::memory_order_relaxed); return; }   // full (audio stopped)
            else pos = mQHead.load(std::memory_order_relaxed);
        }
        s->type = type; s->v = v; s->t = t;
        s->seq.store(pos + 1, std::memory_order_release);
    }
    bool pop(Ev& e) {
        Slot& s = mQ[mQTail & (kQ - 1)];
        if ((int32_t)(s.seq.load(std::memory_order_acquire) - (mQTail + 1)) < 0) return false;
        e.type = s.type; e.v = s.v; e.t = s.t;
        s.seq.store(mQTail + kQ, std::memory_order_release);
        ++mQTail;
        return true;
    }
    static double monoNow() {
        return std::chrono::duration<double>(std::chrono::steady_clock::now().time_since_epoch()).count();
    }

    /** Moves the UI's events onto the audio clock: times mapped and smoothed, lateness measured, positions kept as points. */
    void drain(double T0, int n, float sr) {
        // the UI's clock against ours: a slow lock that rides out callback jitter, re-locking after a stall
        const double measured = mClock() - T0;
        if (!mOffOk || std::fabs(measured - mOff) > 0.1) { mOff = measured; mOffOk = true; }
        else mOff += (measured - mOff) * 0.01;
        if (mOverflow.exchange(false, std::memory_order_relaxed)) {
            // events were lost while the audio was stopped: start from what the UI holds now
            Ev e;
            while (pop(e)) {}
            mPendN = 0; mPtsN = 0;
            const bool down = mTouch.load(std::memory_order_relaxed);
            if (down != mDown) addPend({down ? EV_DOWN : EV_UP, 0.0, T0 - mLate});
            if (down) addPoint(T0 - mLate, mPos.load(std::memory_order_relaxed), false);
            mFaderT = mFader.load(std::memory_order_relaxed);
        }
        Ev e;
        while (pop(e)) {
            double t;
            const bool timed = e.t >= 0.0 && std::fabs(e.t - mOff - T0) < 0.5;   // a stamp on another clock counts as now
            if (timed) {
                t = e.t - mOff;
                // how late events reach us: rises fast, falls slowly, and one stall can't blow it up
                const double late = std::clamp(T0 - t, 0.0, mLate + 0.004);
                mLate += (late - mLate) * (late > mLate ? 0.25 : 0.005);
            } else { t = T0 - mLate; mLate *= 0.995; }               // untimed: assume the usual lateness
            if (e.type == EV_POS) addPoint(t, e.v, timed);
            else addPend({e.type, e.v, t});
        }
        // the jitter buffer: late enough that the next touch sample is (almost always) already here
        const double want = std::min(0.035, mLate + (double)n / sr);
        const double dt = (double)n / sr;
        if (!mDown && mPendN == 0) mD = want;                           // nothing under the hand: settle at once
        else if (want > mD + 0.002) mD += std::min(want - mD, 0.05 * dt);   // under the hand it only grows, gliding, when
                                                                        // events start missing it: the record never wobbles
        mLatOut.store((float)mD, std::memory_order_relaxed);
    }
    void addPend(const Ev& e) {
        if (mPendN >= kPend) return;
        // sorted by time (events from one thread arrive in order; this only fixes rare interleaving)
        int k = mPendN;
        while (k > 0 && mPend[(mPendA + k - 1) % kPend].t > e.t) {
            mPend[(mPendA + k) % kPend] = mPend[(mPendA + k - 1) % kPend]; --k;
        }
        mPend[(mPendA + k) % kPend] = e;
        ++mPendN;
    }
    bool downDue(double tEnd) const {
        for (int k = 0; k < mPendN; ++k) {
            const Ev& e = mPend[(mPendA + k) % kPend];
            if (e.t > tEnd) break;
            if (e.type == EV_DOWN) return true;
        }
        return false;
    }
    void applyEvent(const Ev& e, int64_t start, int i, double sinceBeat, bool tone, bool hold, double oldest, double newest) {
        mPendA = (mPendA + 1) % kPend; --mPendN;
        if (e.type == EV_FADER) { mFaderT = (float)e.v; return; }
        if (e.type == EV_UP) {
            if (!mDown) return;
            mDown = false; mSpin = true; mRate = mVel; mSpinT = 0.f; mSpinFrom = mRate;   // let go: it keeps your speed
            return;
        }
        if (mDown) return;                                             // EV_DOWN
        mDown = true;
        // this gesture's points start here: drop the last one's
        int keep = 0;
        for (int k = 0; k < mPtsN; ++k) if (mPts[k].t >= e.t) mPts[keep++] = mPts[k];
        mPtsN = keep;
        if (mMix > 0.02f) {                                            // grabbed while spinning: caught where it is
            mAnchor = mHead; mSlipV = mRate; mSlipOff = 0.0;
        } else {
            const bool beat = mCue.load(std::memory_order_relaxed) == CUE_BEAT;
            mAnchor = tone ? mToneCue : hold ? mHoldCue : beat ? (double)start - sinceBeat : (double)(start + i);
            const size_t a = (size_t)((int64_t)std::floor(std::clamp(mAnchor, oldest, newest)) & (kFrames - 1));
            mX1L = mRing[2 * a]; mX1R = mRing[2 * a + 1]; mY1L = mY1R = 0.f;
            mSlipV = 0.f; mSlipOff = 0.0;
        }
        mAnchor = std::clamp(mAnchor, oldest, std::max(oldest, newest));
        if (mMix <= 0.02f) { mHead = mSmooth = mAnchor; mVel = 0.f; }
        else mSmooth = mHead;
        mSpin = false;
    }

    // ---- the hand's position: timestamped points, a cubic Hermite between them ----
    struct Pt { double t, v; };
    static constexpr int kPts = 64;
    void addPoint(double t, double v, bool timed) {
        if (timed) {
            // touch timestamps come rounded to the millisecond: lean them onto the touch rate's regular grid
            if (mPtsN > 0 && t > mRawT && t - mRawT < 3.0 * mIval) {
                const double pred = mPts[mPtsN - 1].t + mIval;
                double ts = pred + (t - pred) * 0.3;
                ts = std::clamp(ts, t - 0.0012, t + 0.0012);
                ts = std::max(ts, mPts[mPtsN - 1].t + 0.0002);
                mIval = std::clamp(mIval + ((ts - mPts[mPtsN - 1].t) - mIval) * 0.05, 0.001, 0.03);
                mRawT = t; t = ts;
            } else mRawT = t;
        }
        if (mPtsN > 0) {
            Pt& last = mPts[mPtsN - 1];
            if (t <= last.t + 1e-6) { if (t >= last.t - 1e-6) { last.v = v; return; } }   // same time: the latest wins
            else if (t - last.t > 3.0 * mIval && mPtsN < kPts) {
                // the hand was still (no samples): it was still right up to one sample before this one
                mPts[mPtsN++] = {std::max(last.t + 1e-4, t - mIval), last.v};
            }
        }
        if (mPtsN >= kPts) { for (int k = 1; k < kPts; ++k) mPts[k - 1] = mPts[k]; --mPtsN; }
        int k = mPtsN;
        while (k > 0 && mPts[k - 1].t > t) { mPts[k] = mPts[k - 1]; --k; }
        mPts[k] = {t, v};
        ++mPtsN;
    }
    void prunePoints(double tNow) {
        // keep two points before now (the curve needs one behind the segment it's in)
        int first = 0;
        while (first + 2 < mPtsN && mPts[first + 2].t <= tNow) ++first;
        if (first > 0) { for (int k = first; k < mPtsN; ++k) mPts[k - first] = mPts[k]; mPtsN -= first; }
    }
    /** The hand at time [tr], in seconds of audio from the touch-down point. */
    double handAt(double tr) const {
        if (mPtsN == 0) return 0.0;
        if (tr < mPts[0].t) return mPts[0].v;
        int k = 0;
        while (k + 1 < mPtsN && mPts[k + 1].t <= tr) ++k;
        const Pt& p1 = mPts[k];
        if (k + 1 >= mPtsN) {
            // past the newest sample: carry on at the last speed, easing to a stop (a still finger sends nothing)
            const double v = k > 0 ? (p1.v - mPts[k - 1].v) / std::max(1e-4, p1.t - mPts[k - 1].t) : 0.0;
            const double tau = 0.006;
            return p1.v + v * tau * (1.0 - std::exp(-(tr - p1.t) / tau));
        }
        const Pt& p2 = mPts[k + 1];
        const double h = std::max(1e-6, p2.t - p1.t);
        const double s12 = (p2.v - p1.v) / h;
        const double m1 = k > 0 ? (p2.v - mPts[k - 1].v) / std::max(1e-6, p2.t - mPts[k - 1].t) : s12;
        const double m2 = k + 2 < mPtsN ? (mPts[k + 2].v - p1.v) / std::max(1e-6, mPts[k + 2].t - p1.t) : s12;
        const double u = std::clamp((tr - p1.t) / h, 0.0, 1.0), u2 = u * u, u3 = u2 * u;
        return (2 * u3 - 3 * u2 + 1) * p1.v + (u3 - 2 * u2 + u) * h * m1 + (-2 * u3 + 3 * u2) * p2.v + (u3 - u2) * h * m2;
    }
    // ---- the read head: a windowed sinc, widened (and low-passed) by the record's speed above 33⅓ ----
    static constexpr int kZ = 8, kRes = 64;
    void read(double pos, float speed, double lo, double hi, float& l, float& r) const {
        const float c = 1.f / speed;                                   // the cutoff, as a fraction of Nyquist
        const double half = kZ / (double)c;
        const int64_t k0 = (int64_t)std::ceil(pos - half), k1 = (int64_t)std::floor(pos + half);
        const int64_t ilo = (int64_t)std::ceil(lo), ihi = (int64_t)std::floor(hi);
        float al = 0.f, ar = 0.f, ws = 0.f;
        for (int64_t k = k0; k <= k1; ++k) {
            const float u = (float)std::fabs(pos - (double)k) * c * kRes;
            const int j = (int)u;
            if (j >= kZ * kRes) continue;
            const float w = mSinc[j] + (mSinc[j + 1] - mSinc[j]) * (u - (float)j);
            const size_t a = (size_t)(std::clamp(k, ilo, std::max(ilo, ihi)) & (kFrames - 1));
            al += mRing[2 * a] * w; ar += mRing[2 * a + 1] * w; ws += w;
        }
        const float g = ws > 1e-3f ? 1.f / ws : 0.f;                   // exact unity gain (a held record holds its sample)
        l = al * g; r = ar * g;
    }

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
    int mLoaded = SRC_TRACK, mLoadedTrack = -1;
    std::atomic<int64_t> mFirst{0};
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
    float mSinc[kZ * kRes + 2] = {};
    // UI → audio
    Slot mQ[kQ];
    std::atomic<uint32_t> mQHead{0};
    uint32_t mQTail = 0;
    std::atomic<bool> mOverflow{false};
    std::atomic<int> mTrack{-1}, mCue{CUE_BEAT}, mAuto{0};
    std::atomic<bool> mTouch{false}, mHold{false}, mMotor{true};
    std::atomic<float> mFader{1.f}, mStart{0.45f}, mStop{0.8f};
    std::atomic<double> mPos{0.0}, mHeadOut{0.0}, mHandOut{0.0};
    std::atomic<int64_t> mEndOut{0};
    std::atomic<float> mMixOut{0.f}, mLagOut{0.f}, mRateOut{1.f}, mLatOut{0.f};
    double (*mClock)() = &monoNow;
    // audio thread
    static constexpr int kPend = 256;
    Ev mPend[kPend];
    int mPendA = 0, mPendN = 0;
    Pt mPts[kPts] = {};
    int mPtsN = 0;
    double mRawT = 0.0, mIval = 0.008;
    int64_t mClockFrames = 0;
    double mOff = 0.0, mLate = 0.012, mD = 0.016;   // a 120 Hz screen's touch batching, until measured
    bool mOffOk = false;
    int64_t mWritten = 0;
    double mAnchor = 0.0, mHead = 0.0, mSmooth = 0.0, mHoldCue = 0.0, mSlipOff = 0.0;
    float mMix = 0.f, mCutG = 1.f, mFaderT = 1.f, mRate = 1.f, mVel = 0.f, mSpinT = 0.f, mSpinFrom = 1.f, mSlipV = 0.f, mEdgeG = 1.f;
    float mX1L = 0.f, mX1R = 0.f, mY1L = 0.f, mY1R = 0.f, mNb = 0.f;
    uint32_t mNoise = 0x9E3779B9u;
    bool mDown = false, mWasHold = false, mSpin = false, mMotorWas = true;
};

}  // namespace scratch
