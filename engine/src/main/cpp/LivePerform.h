// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
// LIVE: what a performer does to a playing song, in time. Header-only and Android-free, so the timing
// is tested on a desktop (engine/src/test/cpp/live_test.cpp).
//
//   Gates   every track's mute, solo, song-part mask and DROP cut, each changing on an exact tick. A gate
//           moves over kFadeMs and FINISHES on its line: a track coming back is fully open on the one (the
//           kick's attack is untouched), a track going out is silent on it (its hit on the one never leaks).
//   Moves   on the whole mix, before the punch-in FX: ROLL (a beat repeat locked to the grid) and BUILD (a
//           high-pass, a tightening roll and a noise rise over N bars, all gone on the sample of the drop).
//
// Time is the sequencer's ticks (960 per beat): t0 is the first sample's tick, tps ticks per sample.
// Nothing here allocates after the constructor. With nothing engaged, Moves leaves the audio bit-exact.

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <vector>

namespace live {

constexpr int kStrips = 8;
constexpr double kBeat = 960.0, kBar = 4 * kBeat;
constexpr uint32_t kAll = (1u << kStrips) - 1;

/**
 * The next grid line (a multiple of [quant] ticks from [origin]) at or after [tick]. Up to [grace] ticks
 * after a line still counts as on it and returns [tick] itself (now): nobody lets go exactly on the one.
 */
inline double nextLine(double tick, double origin, double quant, double grace = 0.0) {
    if (quant <= 0.0) return tick;
    const double k = std::max(0.0, std::ceil((tick - origin) / quant - 1e-9));
    const double line = origin + k * quant;
    if (k >= 1.0 && line - tick > 1e-6 && tick - (line - quant) <= grace) return tick;
    return line;
}

class Gates {
public:
    static constexpr int kMaxFrames = 256;
    static constexpr float kFadeMs = 5.f;
    struct Levels { bool on = false; float volDb[kStrips] = {}, pan[kStrips] = {}; };

    // ---- now ----
    /** A mixer M / S press: at once, and a queued mix keeps it. */
    void setMute(int k, bool on) { bit(mNow.mute, k, on); bit(mAhead.mute, k, on); if (mMix.armed) bit(mMixTo.mute, k, on); }
    void setSolo(int k, bool on) { bit(mNow.solo, k, on); bit(mAhead.solo, k, on); if (mMix.armed) bit(mMixTo.solo, k, on); }

    // ---- on a tick (at <= now: at once) ----
    /** Levels that land with the next queueMix. */
    void stageLevel(int k, float volDb, float pan) {
        if (k < 0 || k >= kStrips) return;
        mStage.volDb[k] = std::clamp(volDb, -60.f, 6.f); mStage.pan[k] = std::clamp(pan, -1.f, 1.f);
    }
    /** Every track's mute and solo from tick [at] (replaces one still waiting). */
    void queueMix(double at, uint32_t mute, uint32_t solo, bool levels) {
        undoAhead(mMix, [&] { mAhead.mute = mNow.mute; mAhead.solo = mNow.solo; });
        mMixTo.mute = mute & kAll; mMixTo.solo = solo & kAll;
        mTo = mStage; mTo.on = levels;
        mMix = Ev{true, false, at};
    }
    void cancelMix() { undoAhead(mMix, [&] { mAhead.mute = mNow.mute; mAhead.solo = mNow.solo; }); mMix.armed = false; }
    /** The tracks a song part leaves out, from tick [at]: changes with the pattern. */
    void queueScene(double at, uint32_t cut) { undoAhead(mScene, [&] { mAhead.scene = mNow.scene; }); mSceneTo = cut & kAll; mScene = Ev{true, false, at}; }
    void cancelScene() { undoAhead(mScene, [&] { mAhead.scene = mNow.scene; }); mScene.armed = false; }
    /** DROP: the tracks held silent, over whatever the mixer says (0 = none). */
    void queueDrop(double at, uint32_t cut) { undoAhead(mDrop, [&] { mAhead.drop = mNow.drop; }); mDropTo = cut & kAll; mDrop = Ev{true, false, at}; }
    /** The transport started or stopped: ticks begin again, so nothing may wait for an old one. */
    void flush() { for (Ev* e : {&mMix, &mScene, &mDrop}) if (e->armed) e->at = -1e18; }
    /** PLAY: these tracks (silent right now, so nothing can click) are open or shut from the first sample, not 5 ms in. */
    void snap(uint32_t tracks) { mSnap = tracks & kAll; }

    // ---- telemetry ----
    uint32_t mutes() const { return mNow.mute; }
    uint32_t solos() const { return mNow.solo; }
    uint32_t sceneCut() const { return mNow.scene; }
    uint32_t dropCut() const { return mNow.drop; }
    double mixAt() const { return mMix.armed ? mMix.at : -1.0; }
    uint32_t nextMutes() const { return mMix.armed ? mMixTo.mute : mNow.mute; }
    uint32_t nextSolos() const { return mMix.armed ? mMixTo.solo : mNow.solo; }
    double dropAt() const { return mDrop.armed ? mDrop.at : -1.0; }
    uint32_t audible() const { return mNow.audible(); }
    uint32_t landed() const { return mLanded; }

    // ---- audio thread, once per chunk ----
    /** Works out this chunk's gains. [n] ≤ kMaxFrames. */
    void run(double t0, double tps, int n, float sr) {
        const int fade = std::max(16, (int)(kFadeMs * 0.001f * sr));
        const float step = 1.f / (float)fade;
        for (int k = 0; k < kStrips; ++k) { mKind[k] = mG[k] >= 1.f ? One : mG[k] <= 0.f ? Zero : Var; mWasClosed[k] = mKind[k] == Zero; }
        int pos = 0;
        while (pos < n) {
            int next = n;
            visit(mMix, t0, tps, fade, pos, next,
                  [&] { mAhead.mute = mMixTo.mute; mAhead.solo = mMixTo.solo; if (mTo.on) { mDue = mTo; mTo.on = false; } },
                  [&] { mNow.mute = mMixTo.mute; mNow.solo = mMixTo.solo; });
            visit(mScene, t0, tps, fade, pos, next, [&] { mAhead.scene = mSceneTo; }, [&] { mNow.scene = mSceneTo; });
            visit(mDrop, t0, tps, fade, pos, next, [&] { mAhead.drop = mDropTo; }, [&] { mNow.drop = mDropTo; });
            const uint32_t open = mAhead.audible();
            for (int k = 0; k < kStrips; ++k) {
                const float to = (open >> k) & 1u ? 1.f : 0.f;
                if (pos == 0 && (mSnap >> k) & 1u) { mG[k] = to; mKind[k] = to > 0.f ? One : Zero; mWasClosed[k] = to <= 0.f; }
                if (mG[k] != to && mKind[k] != Var) {                        // starts moving inside this chunk
                    std::fill(mGain[k], mGain[k] + pos, mKind[k] == One ? 1.f : 0.f);
                    mKind[k] = Var;
                }
                if (mKind[k] != Var) continue;
                float g = mG[k];
                for (int i = pos; i < next; ++i) {
                    if (g < to) g = std::min(to, g + step); else if (g > to) g = std::max(to, g - step);
                    mGain[k][i] = g * g * (3.f - 2.f * g);                    // eased, so a bass note doesn't tick
                }
                mG[k] = g;
            }
            pos = next;
            mSnap = 0;
        }
    }
    /** Track [k]'s gain per sample for this chunk; nullptr = 1 throughout. */
    const float* gain(int k) const { return mKind[k] == One ? nullptr : mKind[k] == Zero ? mZeros : mGain[k]; }
    /** Silent when this chunk began. */
    bool closed(int k) const { return mWasClosed[k]; }
    /** Levels that came due in run() (a snapshot): true once. */
    bool takeLevels(Levels& out) { if (!mDue.on) return false; out = mDue; mDue.on = false; return true; }

    Gates() { std::fill(mG, mG + kStrips, 1.f); }

private:
    enum Kind : uint8_t { Zero, One, Var };
    struct Set {
        uint32_t mute = 0, solo = 0, scene = 0, drop = 0;
        uint32_t audible() const { return ~mute & ~scene & ~drop & (solo ? solo : kAll) & kAll; }
    };
    struct Ev { bool armed = false, fired = false; double at = 0.0; };
    static void bit(uint32_t& m, int k, bool on) { if (k < 0 || k >= kStrips) return; if (on) m |= 1u << k; else m &= ~(1u << k); }
    /** An event replaced or cancelled while its fade was already running: the gates turn back. */
    template <typename F> static void undoAhead(Ev& e, F&& back) { if (e.armed && e.fired) back(); }

    // Each event has two moments: its fade starts [fade] samples ahead of the line, and it has landed on it.
    template <typename A, typename B>
    void visit(Ev& e, double t0, double tps, int fade, int pos, int& next, A&& start, B&& land) {
        if (!e.armed) return;
        const double o = tps > 0.0 ? std::floor((e.at - t0) / tps + 1e-6) : 0.0;
        const int at = o <= 0.0 ? 0 : o > 1e8 ? 100000000 : (int)o;
        if (!e.fired) { if (at - fade <= pos) { start(); e.fired = true; } else next = std::min(next, at - fade); }
        if (e.fired) { if (at <= pos) { land(); e.armed = false; ++mLanded; } else next = std::min(next, at); }
    }

    Set mNow, mAhead;                       // as heard (telemetry), and where the gates are heading
    Ev mMix, mScene, mDrop;
    struct { uint32_t mute = 0, solo = 0; } mMixTo;
    uint32_t mSceneTo = 0, mDropTo = 0, mLanded = 0, mSnap = 0;
    Levels mStage, mTo, mDue;
    float mG[kStrips] = {};
    Kind mKind[kStrips] = {};
    bool mWasClosed[kStrips] = {};
    float mGain[kStrips][kMaxFrames] = {};
    float mZeros[kMaxFrames] = {};
};

class Moves {
public:
    /** What a BUILD brings in. */
    enum Part : int { Filter = 1, Roll = 2, Rise = 4, Hit = 8, AllParts = 15 };
    enum State : int { Off = 0, Running = 1, Hand = 2, Leaving = 3 };

    Moves() : mRing(2 * kRing, 0.f), mSlice(2 * kSlice, 0.f) {}

    // ---- BUILD ----
    /** Starts now and drops [bars] bars after the bar line nearest to now. */
    void build(double tick, double origin, int bars, int parts) {
        mBars = std::clamp(bars, 1, 16); mParts = parts & AllParts;
        mFrom = tick;
        mTo = origin + (std::round((tick - origin) / kBar) + mBars) * kBar;
        mState = Running; mBuildWet = 1.f;
        if (mAmt <= 0.f) freshFilter();
    }
    /** BUILD by hand (the trigger): [amount] 0..1 is how far in it is. 0 = let go: it drops on the next beat. */
    void hand(double tick, double origin, float amount, int parts) {
        amount = std::clamp(amount, 0.f, 1.f);
        if (amount > 0.f) {
            if (mState != Hand) { if (mAmt <= 0.f) freshFilter(); mState = Hand; mBuildWet = 1.f; mTo = kNever; mParts = parts & AllParts; }
            mHand = amount; mTo = kNever;
        } else if (mState == Hand && mTo == kNever) {
            mTo = nextLine(tick, origin, kBeat, kGrace);
            if (mHand < 0.5f) mParts &= ~Hit;                    // a small move doesn't earn an impact
            if (mTo <= tick) mTo = tick;
        }
    }
    /** Changed your mind: it fades out over a moment, no drop. */
    void cancelBuild() { if (mState == Running || mState == Hand) { mState = Leaving; mTo = kNever; } }
    int state() const { return mState; }
    /** The drop's tick (-1: none coming). */
    double dropAt() const { return (mState == Running || mState == Hand) && mTo != kNever ? mTo : -1.0; }
    float amount() const { return mState == Off ? 0.f : mAmt; }

    // ---- ROLL ----
    /** Repeats the last grid slice of [ticks] (960 1/4, 480, 240, 120 1/32); 0 = off. */
    void roll(int ticks) { mRollTicks = (ticks == 960 || ticks == 480 || ticks == 240 || ticks == 120) ? ticks : 0; }
    /** The length repeating now, by hand or by a BUILD (0 = none). */
    int rolling() const { return (int)mL; }

    /** ALL SOUND OFF. */
    void silence() {
        mState = Off; mRollTicks = 0; mL = 0.0; mRollWet = mBuildWet = mAmt = 0.f; mThump = mCrash = 0.f;
        std::fill(mRing.begin(), mRing.end(), 0.f); std::fill(mSlice.begin(), mSlice.end(), 0.f); mGot = 0;
        freshFilter();
    }

    /** In place, interleaved stereo. [origin]: where the bars are counted from. */
    void process(float* io, int n, float sr, double t0, double tps, double origin) {
        if (mState == Off && mRollTicks == 0 && mRollWet <= 0.f && mThump <= 0.f && mCrash <= 0.f) {
            for (int i = 0; i < n; ++i) push(io[2 * i], io[2 * i + 1]);
            mL = 0.0;
            return;
        }
        int off = 0;
        while (off < n) {
            const double t = t0 + off * tps;
            // the drop, on its exact sample
            const double o = mTo == kNever || (mState != Running && mState != Hand) ? 1e9 : std::floor((mTo - t0) / tps + 1e-6);
            if (o <= off) { land(sr); }
            int m = std::min(kSub, n - off);
            if (o > off && o < 1e8) m = std::min(m, (int)o - off);
            render(io + 2 * off, m, sr, t, tps, origin, mState == Running || mState == Hand ? o - off : 1e9);
            off += m;
        }
    }

    static constexpr double kGrace = 60.0;               // 1/64: letting go a hair late still lands now

private:
    static constexpr int kRing = 1 << 18, kSlice = 1 << 18;   // a beat at 30 BPM and 96 kHz is 192000 frames
    static constexpr int kSub = 16;
    static constexpr double kNever = 1e300;

    struct Svf {
        float s1 = 0.f, s2 = 0.f;
        void run(float x, float g, float k, float& lp, float& bp) {
            const float a1 = 1.f / (1.f + g * (g + k)), v3 = x - s2;
            const float v1 = a1 * (s1 + g * v3), v2 = s2 + g * v1;
            s1 = 2.f * v1 - s1; s2 = 2.f * v2 - s2; bp = v1; lp = v2;
        }
        float hp(float x, float g, float k) { float l, b; run(x, g, k, l, b); return x - k * b - l; }
        float band(float x, float g, float k) { float l, b; run(x, g, k, l, b); return b * k; }
    };
    void freshFilter() { for (auto& f : mHp) f = Svf{}; for (auto& f : mBp) f = Svf{}; }

    void push(float l, float r) { const size_t k = 2 * (size_t)(mW & (kRing - 1)); mRing[k] = l; mRing[k + 1] = r; ++mW; }

    void land(float sr) {
        mState = Off; mAmt = 0.f; mBuildWet = 0.f; mTo = kNever;
        if (mRollTicks == 0) { mRollWet = 0.f; mL = 0.0; }          // the roll was the BUILD's: gone on the one
        if (mParts & Hit) { mThump = mCrash = 1.f; mThumpPh = 0.f; mThumpHz = 130.f; mCrashHp[0] = mCrashHp[1] = 0.f; }
        (void)sr;
    }

    /** The roll a BUILD wants at [t]: none for the first half, then 1/4, 1/8, 1/16, 1/32 as the drop nears. */
    double buildRoll(double t) const {
        if (!(mParts & Roll)) return 0.0;
        if (mState == Hand) return mAmt < 0.55f ? 0.0 : mAmt < 0.75f ? 480.0 : mAmt < 0.92f ? 240.0 : 120.0;
        if (mState != Running) return 0.0;
        const double left = (mTo - t) / (mBars * kBar);              // of the nominal length, so the changes fall on the grid
        return left > 0.5 + 1e-9 ? 0.0 : left > 0.25 + 1e-9 ? 960.0 : left > 0.125 + 1e-9 ? 480.0 : left > 0.0625 + 1e-9 ? 240.0 : 120.0;
    }

    void render(float* io, int n, float sr, double t, double tps, double origin, double toDrop) {
        // ---- BUILD: how far in ----
        if (mState == Running) {
            const double len = std::max(1.0, mTo - mFrom);
            mAmt = (float)std::clamp((t - mFrom) / len, 0.0, 1.0);
        } else if (mState == Hand) mAmt += (mHand - mAmt) * (1.f - std::exp(-(float)n / (0.02f * sr)));
        else if (mState == Leaving) {
            mBuildWet -= (float)n / (0.06f * sr);
            if (mBuildWet <= 0.f) { mBuildWet = 0.f; mAmt = 0.f; mState = Off; }
        }
        const bool building = mState != Off;
        const float a = building ? mAmt : 0.f;
        // ---- ROLL: which slice ----
        const double want = mRollTicks > 0 ? (double)mRollTicks : buildRoll(t);
        if (want != mL) {
            if (want > 0.0 && mRollWet > 0.f) mJump = true;                               // heard already: no step to the new place
            if (want > 0.0 && (mL <= 0.0 || want > mL)) grab(t, tps, origin, want, sr);   // new, or longer: a fresh slice
            mL = want;                                                                    // shorter: the same start, chopped finer
        }
        if (mL > 0.0) mLs = std::clamp(mL / tps, 32.0, (double)kSlice - 4.0);
        const float rollStep = 1.f / (0.002f * sr), rollTo = mL > 0.0 ? 1.f : 0.f;
        // ---- tones ----
        const bool hpOn = building && (mParts & Filter), riseOn = building && (mParts & Rise);
        const float fc = 20.f * std::pow(45.f, a);                                       // 20 → 900 Hz: the low end leaves
        const float g = std::tan(3.14159265f * std::min(fc / sr, 0.45f)), k = 1.35f - 0.55f * a;
        const float bg = std::tan(3.14159265f * std::min(500.f * std::pow(16.f, a) / sr, 0.45f));
        const float riseLv = riseOn ? 0.30f * a * a : 0.f;
        const float out3 = 1.f / (0.003f * sr);
        for (int i = 0; i < n; ++i) {
            const float dl = io[2 * i], dr = io[2 * i + 1];
            push(dl, dr);
            float l = dl, r = dr;
            mRollWet = mRollWet < rollTo ? std::min(rollTo, mRollWet + rollStep) : std::max(rollTo, mRollWet - rollStep);
            if (mRollWet > 0.f) {
                float sl, sr2; readSlice(sl, sr2, sr);
                if (mJump) { mJump = false; mFix = 1.f; mFixL = mLastL - sl; mFixR = mLastR - sr2; }
                if (mFix > 0.f) { const float e = mFix * mFix * (3.f - 2.f * mFix); sl += mFixL * e; sr2 += mFixR * e; mFix -= rollStep; }
                mLastL = sl; mLastR = sr2;
                l += (sl - l) * mRollWet; r += (sr2 - r) * mRollWet;
            }
            if (building) {
                // everything a BUILD adds is gone when the drop lands: the last 3 ms cross to the dry mix
                const float w = mBuildWet * (float)std::clamp((toDrop - i) * out3, 0.0, 1.0);
                if (mRollTicks == 0 && mRollWet > 0.f && w < 1.f) { l = dl + (l - dl) * w; r = dr + (r - dr) * w; }
                if (hpOn) {
                    const float fl = mHp[1].hp(mHp[0].hp(l, g, k), g, k), fr = mHp[3].hp(mHp[2].hp(r, g, k), g, k);
                    const float hw = w * std::min(1.f, a * 12.f);
                    l += (fl - l) * hw; r += (fr - r) * hw;
                }
                if (riseLv > 0.f) {
                    l += mBp[0].band(noise(), bg, 0.7f) * riseLv * w;
                    r += mBp[1].band(noise(), bg, 0.7f) * riseLv * w;
                }
            }
            if (mThump > 0.f || mCrash > 0.f) impact(l, r, sr);
            io[2 * i] = l; io[2 * i + 1] = r;
        }
    }

    /** Take the slice that starts on the last line of [len] ticks: what's gone by is in the ring, the rest is live. */
    void grab(double t, double tps, double origin, double len, float) {
        const double line = origin + std::floor((t - origin) / len + 1e-9) * len;
        mStart = mW - (int64_t)std::llround((t - line) / tps);
        mGot = 0; mNeed = (int64_t)std::min((double)kSlice - 2.0, len / tps + 2.0);
    }
    void readSlice(float& l, float& r, float sr) {
        // copy the slice out of the ring as it goes by, so a roll can be held for ever
        for (int c = 0; c < 4 && mGot < mNeed && mStart + mGot < mW; ++c, ++mGot) {
            const size_t a = 2 * (size_t)((mStart + mGot) & (kRing - 1)), b = 2 * (size_t)mGot;
            mSlice[b] = mRing[a]; mSlice[b + 1] = mRing[a + 1];
        }
        const double run = (double)(mW - 1 - mStart), q = std::fmod(std::max(0.0, run), mLs);
        const int64_t i0 = (int64_t)q; const float f = (float)(q - (double)i0);
        float al, ar, bl, br;
        at(i0, al, ar); at(std::min(i0 + 1, mW - 1 - mStart), bl, br);
        // the attack stays (0.3 ms), the end of the slice lets go over 2 ms
        const float in = run < mLs ? 1.f : std::min(1.f, (float)q / (0.0003f * sr));
        const float e = in * (float)std::clamp((mLs - q) / (0.002 * sr), 0.0, 1.0);
        l = (al + (bl - al) * f) * e; r = (ar + (br - ar) * f) * e;
    }
    void at(int64_t i, float& l, float& r) const {
        i = std::max<int64_t>(0, i);
        if (i < mGot) { l = mSlice[2 * (size_t)i]; r = mSlice[2 * (size_t)i + 1]; return; }
        const size_t k = 2 * (size_t)((mStart + i) & (kRing - 1)); l = mRing[k]; r = mRing[k + 1];
    }

    /** The drop's impact: a short sub thump and a noise crash under the mix. */
    void impact(float& l, float& r, float sr) {
        mThumpHz += (42.f - mThumpHz) / (0.045f * sr);
        mThumpPh += mThumpHz / sr; if (mThumpPh >= 1.f) mThumpPh -= 1.f;
        const float s = std::sin(6.2831853f * mThumpPh) * mThump * 0.42f;
        mThump -= mThump / (0.13f * sr); if (mThump < 1e-4f) mThump = 0.f;
        const float nl = noise(), nr = noise();
        const float cl = (nl - mCrashHp[0]) * 0.5f, cr = (nr - mCrashHp[1]) * 0.5f;
        mCrashHp[0] = nl; mCrashHp[1] = nr;
        l += s + cl * mCrash * 0.13f; r += s + cr * mCrash * 0.13f;
        mCrash -= mCrash / (0.32f * sr); if (mCrash < 1e-4f) mCrash = 0.f;
    }
    float noise() { mRng ^= mRng << 13; mRng ^= mRng >> 17; mRng ^= mRng << 5; return (float)(mRng & 0xFFFFFF) / 8388608.f - 1.f; }

    std::vector<float> mRing, mSlice;
    int64_t mW = kRing;                          // frames seen (starts one ring in, so a slice never starts below 0)
    int64_t mStart = 0, mGot = 0, mNeed = 0;     // the slice: its first frame, frames copied, frames wanted
    double mL = 0.0, mLs = 1.0;                  // its length in ticks and samples
    int mRollTicks = 0;
    float mRollWet = 0.f;
    bool mJump = false;                          // the slice changed while it's heard: what was playing eases into it over 2 ms
    float mFix = 0.f, mFixL = 0.f, mFixR = 0.f, mLastL = 0.f, mLastR = 0.f;
    int mState = Off, mBars = 4, mParts = AllParts;
    double mFrom = 0.0, mTo = kNever;
    float mAmt = 0.f, mHand = 0.f, mBuildWet = 0.f;
    Svf mHp[4], mBp[2];
    float mThump = 0.f, mCrash = 0.f, mThumpPh = 0.f, mThumpHz = 130.f, mCrashHp[2] = {0.f, 0.f};
    uint32_t mRng = 0x1D872B41u;
};

} // namespace live
