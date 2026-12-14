// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
// SYNC IN: following an outside MIDI clock (24 pulses per beat), as a linkc::Clock so the engine locks
// to it exactly the way it locks to an Ableton Link session (tempo every block, phase by a small speed
// trim, one jump for a big gap). MIDI adds a song position: after START or CONTINUE the clock says which
// beat of the song it is, so the lock is absolute (bar 10 is bar 10), not just within the bar.
//
// Pulses arrive with timestamps (System.nanoTime = CLOCK_MONOTONIC, the clock std::chrono::steady_clock
// reads on Android) but jittery: USB and Bluetooth deliver them in bursts. A second-order phase-locked
// loop turns them into a steady line: predicted pulse time and period, nudged by each pulse's error.
//
// MIDI's rules: after START (FA) the NEXT clock pulse is the song's first beat; CONTINUE (FB) resumes
// from the last Song Position Pointer (F2, in sixteenths) at the next pulse; STOP (FC) stops. Clock keeps
// running while stopped on most gear, so the tempo and the beat line stay known.
//
// Everything here runs on the audio thread (fed from the command queue).
#include "LinkClock.h"
#include <chrono>
#include <cmath>
#include <cstdint>

namespace midisync {

class Follower final : public linkc::Clock {
public:
    void setEnabled(bool on) { if (on != mOn) { mOn = on; reset(); } }
    bool enabled() const { return mOn; }

    /** A clock pulse (F8) at [ns]. */
    void pulse(int64_t ns) {
        if (!mOn) return;
        const double dt = mLastNs ? (double)(ns - mLastNs) : 0.0;
        // a gap or a jump in tempo the loop can't follow (> 2× or < ½ the period): start the loop again
        if (mLocked && (dt <= 0.0 || dt > 2.0 * mPeriod || dt < 0.5 * mPeriod)) mLocked = false;
        if (!mLocked) {
            if (mLastNs && dt >= kMinPeriod && dt <= kMaxPeriod) { mPeriod = dt; mPred = (double)ns; mLocked = true; }
        } else {
            mPred += mPeriod;
            const double err = (double)ns - mPred;
            mPred += 0.12 * err;                          // phase: ~8 pulses (a third of a beat) to settle
            mPeriod += 0.008 * err;                       // period: slower, so jitter doesn't wobble the tempo
            if (mPeriod < kMinPeriod) mPeriod = kMinPeriod; else if (mPeriod > kMaxPeriod) mPeriod = kMaxPeriod;
        }
        mLastNs = ns;
        if (mStartPending) {                              // this pulse is the song position START / CONTINUE asked for
            mStartPending = false; mBeat = mStartBeat; mPlaying = true; mAbsolute = true;
        } else {
            mBeat += 1.0 / 24.0;
        }
        mBeatAtPred = mBeat;
    }
    /** START (FA): the next pulse is the song's first beat. */
    void start() { if (mOn) { mStartPending = true; mStartBeat = 0.0; mSpp = 0.0; } }
    /** CONTINUE (FB): the next pulse is the last Song Position. */
    void cont() { if (mOn) { mStartPending = true; mStartBeat = mSpp; } }
    /** STOP (FC). The position stays where it stopped, for a CONTINUE. */
    void stop() {
        if (!mOn) return;
        mStartPending = false; mPlaying = false;
        mSpp = std::floor(mBeat * 4.0 + 1e-6) / 4.0;
    }
    /** SONG POSITION POINTER (F2): [sixteenths] from the song's start (while stopped). */
    void songPosition(int sixteenths) { if (mOn && sixteenths >= 0) mSpp = sixteenths / 4.0; }

    // ---- linkc::Clock ----
    bool capture(int64_t heardMicros, linkc::Frame& f) override {
        if (!mOn || !mLocked) return false;
        const double now = (double)heardMicros * 1000.0;
        if (now - (double)mLastNs > kLost) { mLocked = false; return false; }   // the clock went away (0.5 s)
        f.peers = 1;
        f.tempo = 60e9 / (24.0 * mPeriod);
        f.beat = mBeatAtPred + (now - mPred) / (24.0 * mPeriod);
        f.playing = mPlaying;
        f.absolute = mAbsolute && mPlaying;
        return true;
    }
    void commitTempo(double, int64_t) override {}                 // the outside clock leads
    void commitPlaying(bool, int64_t) override {}
    bool startStopSync() const override { return true; }          // SYNC IN follows START / STOP
    int64_t nowMicros() const override {
        if (mNowFn) return mNowFn();
        return std::chrono::duration_cast<std::chrono::microseconds>(std::chrono::steady_clock::now().time_since_epoch()).count();
    }
    /** Tests: a simulated clock (microseconds) instead of steady_clock. */
    void setNowForTest(int64_t (*now)()) { mNowFn = now; }

private:
    void reset() {
        mLocked = mPlaying = mStartPending = mAbsolute = false;
        mLastNs = 0; mPeriod = 2.5e7; mPred = 0.0; mBeat = mBeatAtPred = mSpp = mStartBeat = 0.0;
    }
    static constexpr double kMinPeriod = 60e9 / (24.0 * 400.0);  // 400 BPM
    static constexpr double kMaxPeriod = 60e9 / (24.0 * 20.0);   // 20 BPM
    static constexpr double kLost = 5e8;                         // 0.5 s without a pulse
    bool mOn = false, mLocked = false, mPlaying = false, mStartPending = false, mAbsolute = false;
    int64_t mLastNs = 0;
    double mPeriod = 2.5e7, mPred = 0.0;                         // ns per pulse; predicted time of the last pulse
    double mBeat = 0.0, mBeatAtPred = 0.0;                       // beats (song position once STARTed)
    double mSpp = 0.0, mStartBeat = 0.0;
    int64_t (*mNowFn)() = nullptr;
};

}  // namespace midisync
