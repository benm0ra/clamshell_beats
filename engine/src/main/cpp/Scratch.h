// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
// SCRATCH (FX deck): one track on a virtual record. The track's bus (post EQ, pre fader) is always
// written into a ring of the last ~10 s. Touching the platter swaps the track's live sound for a
// read head on that ring: the head stops where the finger stops and follows the finger's motion,
// forwards or back. Letting go fades back to the live track where it would have been (a CDJ's slip
// mode), so the groove never drifts. CUT gates the scratch like a crossfader for chops and transforms.
//
// Threads: the UI writes the atomics (platter position in seconds since touch-down, touch, cut,
// track); the audio thread reads them once per block. No allocation after construction.
#include <algorithm>
#include <atomic>
#include <cmath>
#include <vector>

namespace scratch {

class Scratch {
public:
    static constexpr int kFrames = 1 << 19;                     // ≈10.9 s at 48 kHz, stereo
    Scratch() : mRing(2 * kFrames, 0.f) {}

    // ---- UI thread ----
    void setTrack(int t) { mTrack.store(t, std::memory_order_relaxed); }
    int track() const { return mTrack.load(std::memory_order_relaxed); }
    /** Finger down (true) or up. Down anchors the record where the track is now. */
    void touch(bool down) { mTouch.store(down, std::memory_order_release); }
    /** Where the record is, in seconds of audio from the touch-down point (negative = pulled back). */
    void position(double seconds) { mPos.store(seconds, std::memory_order_relaxed); }
    /** CUT held: the scratch is silent (the fader closed). */
    void cut(bool closed) { mCut.store(closed, std::memory_order_relaxed); }
    /** 0..1 how much of the track is the record right now (for the UI). */
    float mix() const { return mMixOut.load(std::memory_order_relaxed); }
    /** Seconds the record is behind the live track (for the UI's platter, ≥ 0). */
    float lag() const { return mLagOut.load(std::memory_order_relaxed); }

    // ---- audio thread ----
    /** [bus] is track [t]'s interleaved stereo block of [n] frames: recorded, then replaced while scratching. */
    void process(int t, float* bus, int n, float sr) {
        if (t != mTrack.load(std::memory_order_relaxed)) return;
        const int64_t start = mWritten;
        for (int i = 0; i < n; ++i) {                            // record the live track, always
            const size_t w = (size_t)((start + i) & (kFrames - 1));
            mRing[2 * w] = bus[2 * i]; mRing[2 * w + 1] = bus[2 * i + 1];
        }
        mWritten += n;

        const bool down = mTouch.load(std::memory_order_acquire);
        if (down && !mWasDown) {                                 // touch-down: the record is where the track is
            mAnchor = (double)start; mHead = mSmooth = mAnchor;
            const size_t a = (size_t)(start & (kFrames - 1));
            mX1L = mRing[2 * a]; mX1R = mRing[2 * a + 1]; mY1L = mY1R = 0.f;   // the blocker starts settled
        }
        mWasDown = down;
        if (!down && mMix <= 1e-4f) { mMix = 0.f; mMixOut.store(0.f, std::memory_order_relaxed); mLagOut.store(0.f, std::memory_order_relaxed); return; }

        const double target0 = mAnchor + mPos.load(std::memory_order_relaxed) * sr;
        const float kPos = 1.f - std::exp(-1.f / (0.0025f * sr));  // two 2.5 ms poles: tight to the hand, jitter still smoothed
        const float kMix = 1.f - std::exp(-1.f / ((down ? 0.002f : 0.035f) * sr));
        const float kCut = 1.f - std::exp(-1.f / (0.0015f * sr));
        const float cutTo = mCut.load(std::memory_order_relaxed) ? 0.f : 1.f;
        const float rDc = std::exp(-2.f * 3.14159265f * 20.f / sr);   // a stopped record is silent, not a held sample
        const double oldest = (double)(start + n) - (double)(kFrames - 4096);
        for (int i = 0; i < n; ++i) {
            const double live = (double)(start + i);
            double target = down ? target0 : mSmooth + 1.0;            // let go: it runs on at speed while it fades
            target = std::clamp(target, oldest, live);                 // can't scratch into the future
            mSmooth += (target - mSmooth) * kPos;
            mHead += (mSmooth - mHead) * kPos;
            mHead = std::clamp(mHead, oldest, live);
            mMix += ((down ? 1.f : 0.f) - mMix) * kMix;
            mCutG += (cutTo - mCutG) * kCut;
            const int64_t i0 = (int64_t)std::floor(mHead);
            const float fr = (float)(mHead - (double)i0);
            const size_t a = (size_t)(i0 & (kFrames - 1)), b = (size_t)((i0 + 1) & (kFrames - 1));
            const float l = mRing[2 * a] + (mRing[2 * b] - mRing[2 * a]) * fr;
            const float r = mRing[2 * a + 1] + (mRing[2 * b + 1] - mRing[2 * a + 1]) * fr;
            const float hl = l - mX1L + rDc * mY1L, hr = r - mX1R + rDc * mY1R;
            mX1L = l; mX1R = r; mY1L = hl; mY1R = hr;
            // vinyl grit: a little tape-style drive on the record only, so cuts bite like a hip-hop scratch
            const float gl = std::tanh(1.8f * hl) * 0.62f, gr = std::tanh(1.8f * hr) * 0.62f;
            const float g = mMix * mCutG;
            bus[2 * i] = bus[2 * i] * (1.f - mMix) + gl * g;
            bus[2 * i + 1] = bus[2 * i + 1] * (1.f - mMix) + gr * g;
        }
        mMixOut.store(mMix, std::memory_order_relaxed);
        mLagOut.store((float)(((double)(start + n) - mHead) / sr), std::memory_order_relaxed);
    }

private:
    std::vector<float> mRing;
    std::atomic<int> mTrack{-1};
    std::atomic<bool> mTouch{false}, mCut{false};
    std::atomic<double> mPos{0.0};
    std::atomic<float> mMixOut{0.f}, mLagOut{0.f};
    int64_t mWritten = 0;
    double mAnchor = 0.0, mHead = 0.0, mSmooth = 0.0;
    float mMix = 0.f, mCutG = 1.f;
    float mX1L = 0.f, mX1R = 0.f, mY1L = 0.f, mY1R = 0.f;
    bool mWasDown = false;
};

}  // namespace scratch
