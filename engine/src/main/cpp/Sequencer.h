// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
// Sample-accurate clock + pattern sequencer + note repeat + metronome.
// Header-only and Android-free, so it's tested on a desktop (engine/src/test/cpp/sequencer_test.cpp).
//
// Time is in TICKS (960 per quarter note). The clock always runs, so note repeat works with the
// transport stopped, like an MPC. PLAY resets it to bar 1 and enables pattern playback.
//
// Groove: MPC-style swing delays every odd grid step (1/8 or 1/16) by
//     (swing - 0.5) * 2 * gridTicks,  swing ∈ [0.50, 0.75]   (50% straight, ~66% triplet shuffle)
// applied at playback, so changing swing never rewrites the pattern. Only notes within ±1/8 of
// a grid step of an odd grid position are swung, so triplets and free timing stay put.
//
// RT-safety: process() never allocates. Patterns are immutable POD blocks allocated on the main
// thread and swapped in by pointer (ownership returns through the engine's event queue).

#include <algorithm>
#include <cmath>
#include <cstdint>

namespace seq {

constexpr int kPpqn = 960;
constexpr int kTracks = 8;            // any mix of sampler (note = pad), synth (note = MIDI) and drum (note = slot) tracks
constexpr int kMaxEvents = 4096;      // per pattern (64 bars of 16ths, with chords and drum layers)
constexpr int kMaxBars = 64;
constexpr int kMaxPendingOffs = 256;
constexpr int kMaxRepeats = 16;
constexpr int kPerfNotes = 7;          // chord notes the performer holds (plus a bass note)

// How the chord performer plays a held chord.
enum PerfMode : int { PerfChord = 0, PerfStrum, PerfSlop, PerfArp, PerfArp2, kPerfModes };

constexpr int kLocks = 2;     // parameter locks per step
constexpr int kOnlyInFill = 1, kNotInFill = 2;   // Event::condPhase when condEvery is 1
constexpr int kFillGap = 120;                    // FILL on a pattern without FILL steps: each drum hit doubles a 1/32 later

/** Where a launched scene's beat 1 is. */
enum LaunchMode : int {
    Restart = 0,   // from its top, on the line it lands on
    InPlace = 1,   // the bar carries on: the new patterns take over at the same place (NOW and BEAT launches)
    Moment = 2,    // like Restart, but remember where the old scene was …
    Slip = 3,      // … and come back to it as if it had never stopped
};

struct Event {
    int32_t tick = 0;      // 0 .. lengthTicks-1, unswung
    int32_t length = 120;  // ticks
    int16_t note = 0;
    float velocity = 0.8f; // 0..1
    float probability = 1.f;
    // Step components
    int8_t ratchet = 1;    // 1..4 retriggers spread across the note's length
    int8_t condEvery = 1;  // play on loop `condPhase` of every `condEvery` loops (1 = always)
    int8_t condPhase = 0;  // with condEvery 1: kOnlyInFill / kNotInFill, the FILL key's own steps
    int8_t lockId[kLocks] = {-1, -1};   // synth::Param ids (-1 = none)
    float lockVal[kLocks] = {0.f, 0.f};
};

struct Pattern {
    int32_t lengthTicks = 16 * 240;
    int32_t count = 0;
    // When the events are sorted by tick (buildPattern does it), each block only looks at the ones
    // that can land in it: ticks in [from - reach, to), reach = how far a note can sound after its
    // tick (swing delay + ratchet spread). Unsorted patterns (hand-built in tests) are scanned whole.
    bool sorted = false;
    int32_t reach = 0;
    bool fills = false;    // has steps for the FILL key (set where the pattern is built)
    Event events[kMaxEvents];
};

struct Fire {
    int32_t offset;   // sample offset in block
    int8_t track;     // -1 = metronome
    bool on;
    int16_t note;     // metronome: 1 = downbeat
    float velocity;
    bool fromRepeat;  // note-repeat hits are recorded like finger hits
    const Event* src; // pattern event (for parameter locks), or nullptr
};

class Sequencer {
public:
    // ---- control (audio thread, from drained commands) ----
    void setTempo(float bpm) { mBpm = std::clamp(bpm, 30.f, 300.f); }
    /** A small speed trim on top of the tempo (Ableton Link pulling the phase in): 0.9..1.1, 1 = none. */
    void setRate(double r) { mRate = std::clamp(r, 0.9, 1.1); }
    double rate() const { return mRate; }
    /** Move the playhead by [ticks] (Link joining a session mid-bar). Playing only; never before 0. */
    void shift(double ticks) { if (mPlaying && mPreroll <= 0.0) mTick = std::max(mOrigin, mTick + ticks); }
    void setSwing(float amount, int gridTicks) {
        mSwing = std::clamp(amount, 0.5f, 0.75f);
        mSwingGrid = (gridTicks == 480) ? 480 : 240;
    }
    void setPlaying(bool p) {
        if (p && !mPlaying) {
            // the clock ran on while stopped: a note repeat or an arp held through PLAY starts over with it, and notes
            // still waiting to end do so now
            for (auto& r : mRepeats) r.lastGrid = -1;
            for (auto& p : mPerf) { p.lastGrid = -1; for (double& at : p.onAt) at -= mTick; }
            mFlushOffs = true;
            mTick = 0.0; mOrigin = 0.0; for (auto& l : mLastLive) for (auto& v : l) v = -1e18;
            mPreroll = mCountInTotal = mCountIn;                 // count-in: clicks first, then bar 1
            if (mPreroll <= 0.0) mStartPending = true;
        }
        if (!p && mPlaying) { mFlushOffs = true; mPreroll = 0.0; mStopPending = true; }   // stop → release everything the pattern started
        mPlaying = p;
    }
    /** FILL held: FILL steps, every a:b step and every chance step play. A track in [drums] whose pattern has
     *  no FILL steps doubles its hits instead, and [note] on [track] (a snare; -1 none) rolls through each bar's
     *  last beat. Not recorded; letting go is immediate. */
    void setFill(bool on, uint32_t drums, int track, int note) {
        mFill = on; mFillMask = drums;
        mFillTrack = track >= 0 && track < kTracks && note >= 0 && note < 128 ? track : -1; mFillNote = note;
    }
    bool filling() const { return mFill; }
    void setMetronome(bool on) { mMetro = on; }
    /** Ticks of count-in clicks before the next PLAY reaches bar 1 (0 = none). */
    void setCountIn(double ticks) { mCountIn = std::clamp(ticks, 0.0, 4.0 * 4 * kPpqn); }
    /** Count-in ticks still to go (0 once bar 1 has started). */
    double preroll() const { return mPreroll; }
    /** Where in the last process() block bar 1 started (PLAY, or the end of a count-in), else -1. Clears. */
    int takeStart() { const int s = mStartAt; mStartAt = -1; return s; }
    /** True once after the transport stopped. Clears. */
    bool takeStop() { const bool s = mStopPending; mStopPending = false; return s; }
    // Returns the previous pattern (caller hands it back to the main thread for deletion).
    const Pattern* setPattern(int track, const Pattern* p) {
        if (track < 0 || track >= kTracks) return p;
        const Pattern* old = mPattern[track];
        mPattern[track] = p;
        return old;
    }
    const Pattern* pattern(int track) const { return (track >= 0 && track < kTracks) ? mPattern[track] : nullptr; }

    // ---- scenes: a whole set of patterns that changes together, exactly on a loop boundary ----
    // stage() parks a track's next pattern (nullptr = empty); commit() arms the change for the next
    // multiple of [loopTicks] counted from the current pattern's start (the origin), and tags it so
    // the app can tell when it happened. Stopped, or loopTicks <= 0: the change is immediate. Every
    // pattern this lets go of (the replaced ones, an overwritten stage) is handed out by retired().
    void stage(int track, const Pattern* p) {
        if (track < 0 || track >= kTracks) { retire(p); return; }
        if (mStaged[track]) retire(mStage[track]);
        mStage[track] = p; mStaged[track] = true;
    }
    void commit(int loopTicks, int tag) {
        if (tag < 0) {                                           // cancel: drop what's staged
            for (int t = 0; t < kTracks; ++t) if (mStaged[t]) { retire(mStage[t]); mStage[t] = nullptr; mStaged[t] = false; }
            mArmed = false; return;
        }
        mQueueTag = tag; mQueueMode = Restart; mQueueFrom = 0.0;
        if (!mPlaying || loopTicks <= 0) { swapScene(mPlaying ? mTick : 0.0); return; }
        const double k = std::ceil((mTick - mOrigin) / loopTicks - 1e-9);
        mQueueAt = mOrigin + std::max(0.0, k) * loopTicks;
        mArmed = true;
    }
    /**
     * LIVE and the song: like commit(), but on tick [at] itself (now or earlier: at once), entering as [mode]
     * says, [from] ticks into the new scene. The caller works out the line (live::nextLine).
     */
    void launch(double at, int tag, int mode, double from = 0.0) {
        mQueueTag = tag; mQueueMode = std::clamp(mode, 0, 3); mQueueFrom = std::max(0.0, from);
        if (!mPlaying || at <= mTick) { swapScene(mPlaying ? mTick : 0.0); return; }
        mQueueAt = at; mArmed = true;
    }
    double origin() const { return mOrigin; }
    int sceneTag() const { return mSceneTag; }
    int queuedTag() const { return mArmed ? mQueueTag : -1; }
    double queuedAt() const { return mArmed ? mQueueAt : -1.0; }
    /** Patterns let go of since the last call (the caller frees them off the audio thread). */
    const Pattern* retired() { return mRetiredCount > 0 ? mRetired[--mRetiredCount] : nullptr; }

    void repeatOn(int track, int note, int rateTicks, float vel) {
        if (track < 0 || track >= kTracks) return;
        rateTicks = std::clamp(rateTicks, 40, 1920);
        Repeat* free = nullptr;
        for (auto& r : mRepeats) {
            if (r.active && r.track == track && r.note == note) { free = &r; break; }
            if (!r.active && !free) free = &r;
        }
        if (!free) return;
        free->active = true; free->track = track; free->note = note; free->rate = rateTicks; free->vel = vel;
        free->fireNow = true;                                  // first hit is immediate (feels tight)
    }
    void repeatOff(int track, int note) {
        for (auto& r : mRepeats) if (r.active && r.track == track && r.note == note) r.active = false;
    }
    void setRepeatVelocity(float v) { for (auto& r : mRepeats) if (r.active) r.vel = std::clamp(v, 0.f, 1.f); }

    // ---- the chord performer (the KEYS deck's CHORDS layout) ----
    // A chord is held until performOff: CHORD plays it at once, STRUM low to high [spread] ms apart,
    // SLOP each note up to [spread] ms late at random (a human, loose hand), ARP / ARP2 one note at a
    // time on the [rate] grid of the always-running clock (swung, like note repeat), over one or two
    // octaves. The bass note sounds under it for as long as the chord is held. Every note is
    // recorded like a finger hit, and the held modes record their release too (so their length).
    void performConfig(int mode, int rateTicks, float spreadMs) {
        mPerfMode = std::clamp(mode, 0, (int)kPerfModes - 1);
        mPerfRate = std::clamp(rateTicks, 40, 1920);
        mPerfSpread = std::clamp(spreadMs, 0.f, 250.f);
    }
    void performOn(int track, const int* notes, int n, int bass, float vel) {
        if (track < 0 || track >= kTracks) return;
        Perform& p = mPerf[track];
        releasePerform(p);
        p.n = 0;
        for (int i = 0; i < n && p.n < kPerfNotes; ++i) if (notes[i] >= 0 && notes[i] < 128) p.notes[p.n++] = (int16_t)notes[i];
        std::sort(p.notes, p.notes + p.n);
        p.bass = (bass >= 0 && bass < 128) ? (int16_t)bass : (int16_t)-1;
        if (p.n == 0 && p.bass < 0) return;
        p.active = true; p.started = false; p.vel = std::clamp(vel, 0.f, 1.f);
        p.mode = mPerfMode; p.rate = mPerfRate; p.spread = mPerfSpread;
        p.step = 0; p.lastGrid = -1;
        for (int i = 0; i <= kPerfNotes; ++i) { p.fired[i] = false; p.sounding[i] = false; }
    }
    void performOff(int track) {
        if (track < 0 || track >= kTracks) return;
        releasePerform(mPerf[track]);
    }
    bool performing(int track) const { return track >= 0 && track < kTracks && mPerf[track].active; }

    // A live (finger) hit was just recorded at the current tick: suppress the pattern's copy of it
    // for the next 1/16 so a forward-quantized recording doesn't double-trigger on this pass.
    void noteLiveHit(int track, int note) {
        if (track < 0 || track >= kTracks || note < 0 || note > 127) return;
        mLastLive[track][note] = mTick;
    }

    double tick() const { return mTick; }
    double ticksPerSample(float sr) const { return (double)mBpm / 60.0 * kPpqn / (double)sr * mRate; }
    float swing() const { return mSwing; }
    bool playing() const { return mPlaying; }
    float bpm() const { return mBpm; }

    // Produces Fires for the next n frames, sorted by offset. Returns the count.
    int process(int n, float sr, Fire* out, int max) {
        mStartAt = -1;
        if (mStartPending) { mStartPending = false; mStartAt = 0; }
        if (!mPlaying || mPreroll <= 0.0) return processFrom(0, n, sr, out, max);
        // Count-in: the pattern clock waits at 0 while the clicks count the bars in.
        const double tps = (double)mBpm / 60.0 * kPpqn / (double)sr * mRate;
        const int m = std::min(n, (int)std::ceil(mPreroll / tps - 1e-9));
        const double p0 = mCountInTotal - mPreroll, p1 = p0 + m * tps;
        int count = 0;
        for (int64_t b = (int64_t)std::ceil(p0 / kPpqn); (double)b * kPpqn < p1 && (double)b * kPpqn < mCountInTotal - 1e-6 && count < max; ++b)
            out[count++] = Fire{std::clamp((int)std::floor(((double)b * kPpqn - p0) / tps), 0, m - 1), -1, true, (int16_t)((b % 4 == 0) ? 1 : 0), 1.f, false, nullptr};
        if (mFlushOffs) {
            for (int i = 0; i < mOffCount && count < max; ++i) out[count++] = Fire{0, mOffs[i].track, false, mOffs[i].note, 0.f, false, nullptr};
            mOffCount = 0; mFlushOffs = false;
            std::sort(out, out + count, [](const Fire& a, const Fire& b) { return a.offset < b.offset; });
        }
        mPreroll -= m * tps;
        if (mPreroll <= 1e-6) { mPreroll = 0.0; mStartAt = m < n ? m : n - 1; }
        if (m < n) count += processFrom(m, n - m, sr, out + count, max - count);
        return count;
    }

private:
    // process() for frames [base, base + n) of the caller's block.
    int processFrom(int base, int n, float sr, Fire* out, int max) {
        int count = 0;
        const double tps = (double)mBpm / 60.0 * kPpqn / (double)sr * mRate;  // ticks per sample
        const double t0 = mTick, t1 = mTick + tps * n;
        // Blocks partition the tick line exactly ([t0, t1) then [t1, …)), so every event lands in
        // exactly one block: never missed, never doubled. Rounding can put it ±1 sample off.
        bool rep = false;   // set while emitting note-repeat hits
        const Event* cur = nullptr;   // pattern event being emitted (carries p-locks on its first hit)
        auto emit = [&](double atTick, int track, bool on, int note, float vel) {
            if (count >= max) return;
            const int off = (int)std::floor((atTick - t0) / tps);
            out[count++] = Fire{base + std::clamp(off, 0, n - 1), (int8_t)track, on, (int16_t)note, vel, rep, cur};
        };

        if (mFlushOffs) {
            for (int i = 0; i < mOffCount; ++i) emit(t0, mOffs[i].track, false, mOffs[i].note, 0.f);
            mOffCount = 0; mFlushOffs = false;
        }

        // Pending note-offs
        for (int i = 0; i < mOffCount;) {
            if (mOffs[i].tick < t1) { emit(std::max(t0, mOffs[i].tick), mOffs[i].track, false, mOffs[i].note, 0.f); mOffs[i] = mOffs[--mOffCount]; }
            else ++i;
        }

        // Pattern events in [a, b), each track's loop counted from the scene's origin.
        auto patterns = [&](double a, double b) {
            for (int tr = 0; tr < kTracks; ++tr) {
                const Pattern* p = mPattern[tr];
                if (!p || p->lengthTicks <= 0 || b <= a) continue;
                const double len = p->lengthTicks;
                const int64_t k0 = (int64_t)std::floor((a - mOrigin) / len), k1 = (int64_t)std::floor((b - mOrigin) / len);
                // k0-1: a swung note near the loop end can spill into the next loop's first block.
                for (int64_t k = k0 - 1; k <= k1; ++k) {
                    if (k < 0) continue;
                    int e0 = 0, e1 = p->count;
                    if (p->sorted) {                                  // only the events that can land in [a, b)
                        const double base = mOrigin + (double)k * len;
                        const double lo = a - base - p->reach - (mFill ? kFillGap : 0), hi = b - base;
                        int L = 0, R = p->count;
                        while (L < R) { const int M = (L + R) / 2; if ((double)p->events[M].tick < lo) L = M + 1; else R = M; }
                        e0 = L; R = p->count;
                        while (L < R) { const int M = (L + R) / 2; if ((double)p->events[M].tick < hi) L = M + 1; else R = M; }
                        e1 = L;
                    }
                    for (int e = e0; e < e1; ++e) {
                        const Event& ev = p->events[e];
                        const double st = swung(ev.tick);
                        const int rat = std::clamp<int>(ev.ratchet, 1, 4);
                        const double sub = std::max(10.0, (double)ev.length / rat);   // ratchet spacing
                        // Trig condition: loop k plays if k mod every == phase (loops count from the scene's start = 0).
                        // FILL held: they all play, and so do the steps kept for it.
                        if (ev.condEvery > 1 ? (!mFill && (k % ev.condEvery) != std::clamp<int>(ev.condPhase, 0, ev.condEvery - 1))
                                             : ((ev.condPhase == kOnlyInFill && !mFill) || (ev.condPhase == kNotInFill && mFill))) continue;
                        const bool doubled = mFill && !p->fills && rat == 1 && (mFillMask >> tr & 1u);
                        for (int r = 0; r < rat + (doubled ? 1 : 0); ++r) {
                            const double at = mOrigin + (double)k * len + st + r * (doubled ? (double)kFillGap : sub);
                            if (at < a || at >= b) continue;
                            if (r == 0 && ev.note >= 0 && ev.note < 128 && at - mLastLive[tr][ev.note] < 240.0 && at >= mLastLive[tr][ev.note]) continue;
                            // Probability is decided once per step (on its first hit); ratchet hits follow it.
                            if (r == 0) mStepPass[tr] = mFill || !(ev.probability < 1.f && rand01() >= ev.probability);
                            if (!mStepPass[tr] && !doubled) continue;
                            cur = (r == 0) ? &ev : nullptr;
                            // Ratchet hits after the first get a gentle velocity fall-off, like a drum roll.
                            emit(at, tr, true, ev.note, ev.velocity * (doubled && r > 0 ? 0.6f : 1.f - 0.12f * r));
                            cur = nullptr;
                            addOff(at + (rat > 1 ? sub * 0.6 : std::max(10, ev.length)), tr, ev.note);
                        }
                    }
                }
            }
        };
        if (mPlaying) {
            if (mArmed && mQueueAt < t1) {
                // the scene changes inside this block: the old patterns up to the boundary, the new ones after
                const double cut = std::max(mQueueAt, t0);
                patterns(t0, cut);
                swapScene(mQueueAt);
                patterns(cut, t1);
            } else patterns(t0, t1);
            if (mFill && mFillTrack >= 0 && !(mPattern[mFillTrack] && mPattern[mFillTrack]->fills)) {
                // the roll into the next bar: 1/16s through beat 4, rising
                for (int64_t s = (int64_t)std::floor((t0 - mOrigin) / 240.0) - 1; mOrigin + (double)s * 240.0 < t1; ++s) {
                    const int64_t in = ((s % 16) + 16) % 16;
                    const double at = mOrigin + swung((double)s * 240.0);
                    if (in < 12 || at < t0 || at >= t1) continue;
                    emit(at, mFillTrack, true, mFillNote, 0.55f + 0.15f * (float)(in - 12));
                    addOff(at + 100.0, mFillTrack, mFillNote);
                }
            }
            if (mMetro) {
                for (int64_t b = (int64_t)std::ceil(t0 / kPpqn); (double)b * kPpqn < t1; ++b)
                    emit((double)b * kPpqn, -1, true, (b % 4 == 0) ? 1 : 0, 1.f);
            }
        }

        // Note repeat: fires on the (swung) repeat grid of the always-running clock.
        rep = true;
        for (auto& r : mRepeats) {
            if (!r.active) continue;
            if (r.fireNow) {
                r.fireNow = false;
                emit(t0, r.track, true, r.note, r.vel);
                addOff(t0 + r.rate * 0.5, r.track, r.note);
                r.lastGrid = std::floor(t0 / r.rate);           // don't double-fire this grid step
            }
            // Start one step back: a swung (delayed) step from before t0 may land inside this block.
            for (double g = std::max(std::floor(t0 / r.rate) - 1.0, r.lastGrid + 1); g * r.rate < t1 + r.rate; g += 1.0) {
                const double at = swung(g * r.rate);
                if (at >= t1) break;
                if (at < t0) continue;
                emit(at, r.track, true, r.note, r.vel);
                r.lastGrid = g;
                addOff(at + r.rate * 0.5, r.track, r.note);
            }
        }

        // The chord performer (rep is still set: its notes are recorded like finger hits).
        const double tpms = (double)mBpm / 60.0 * kPpqn / 1000.0;       // ticks per millisecond
        for (int tr = 0; tr < kTracks; ++tr) {
            Perform& p = mPerf[tr];
            for (int i = 0; i < p.offN; ++i) emit(t0, tr, false, p.offs[i], 0.f);
            p.offN = 0;
            if (!p.active) continue;
            if (!p.started) {
                p.started = true;
                p.start = t0;
                for (int i = 0; i < p.n; ++i) {
                    double ms = 0.0;
                    if (p.mode == PerfStrum) ms = i * p.spread;
                    else if (p.mode == PerfSlop) ms = rand01() * p.spread;
                    p.onAt[i] = t0 + ms * tpms;
                }
                p.onAt[kPerfNotes] = t0;                                  // the bass lands first
            }
            if (p.bass >= 0 && !p.fired[kPerfNotes]) {
                emit(t0, tr, true, p.bass, p.vel);
                p.fired[kPerfNotes] = p.sounding[kPerfNotes] = true;
            }
            if (p.mode == PerfArp || p.mode == PerfArp2) {
                if (p.n == 0) continue;
                const int len = p.n * (p.mode == PerfArp2 ? 2 : 1);
                auto noteAt = [&](int k) { k %= len; return std::min(127, p.notes[k % p.n] + 12 * (k / p.n)); };
                if (p.lastGrid < 0) {                                     // first note at once (feels tight)
                    const int nt = noteAt(p.step++);
                    emit(t0, tr, true, nt, p.vel);
                    addOff(t0 + p.rate * 0.6, tr, nt);
                    p.lastGrid = std::floor(t0 / p.rate);
                }
                for (double g = std::max(std::floor(t0 / p.rate) - 1.0, p.lastGrid + 1); g * p.rate < t1 + p.rate; g += 1.0) {
                    const double at = swung(g * p.rate);
                    if (at >= t1) break;
                    if (at < t0) continue;
                    const int nt = noteAt(p.step++);
                    emit(at, tr, true, nt, p.vel);
                    addOff(at + p.rate * 0.6, tr, nt);
                    p.lastGrid = g;
                }
            } else {
                for (int i = 0; i < p.n; ++i) {
                    if (p.fired[i] || p.onAt[i] >= t1) continue;
                    // a strum gets a touch softer as it rises, like a pick across strings
                    const float v = p.mode == PerfStrum ? p.vel * (1.f - 0.04f * i) : p.vel;
                    emit(std::max(p.onAt[i], t0), tr, true, p.notes[i], v);
                    p.fired[i] = p.sounding[i] = true;
                }
            }
        }

        rep = false;
        mTick = t1;
        (void)base;
        std::sort(out, out + count, [](const Fire& a, const Fire& b) {
            return a.offset != b.offset ? a.offset < b.offset : (!a.on && b.on);   // offs before ons at the same sample
        });
        return count;
    }

public:
    // Exposed for tests and for the UI's playhead maths.
    double swung(double tick) const {
        if (mSwing <= 0.5f) return tick;
        const double g = mSwingGrid;
        const double idx = std::round(tick / g);
        if (std::fabs(tick - idx * g) > g / 8.0) return tick;            // not on the grid (triplets, free timing)
        if (((int64_t)idx & 1) == 0) return tick;                        // even steps stay put
        return tick + (mSwing - 0.5) * 2.0 * g;
    }

private:
    struct Off { double tick; int8_t track; int16_t note; };
    struct Repeat { bool active = false, fireNow = false; int track = 0, note = 0; double rate = 240; float vel = 0.8f; double lastGrid = -1; };

    struct Perform {
        bool active = false, started = false;
        int16_t notes[kPerfNotes] = {}; int n = 0;
        int16_t bass = -1;
        float vel = 0.8f, spread = 0.f;
        int mode = PerfChord;
        double rate = 240, start = 0, lastGrid = -1;
        int step = 0;
        double onAt[kPerfNotes + 1] = {};
        bool fired[kPerfNotes + 1] = {}, sounding[kPerfNotes + 1] = {};   // [kPerfNotes] = the bass
        int16_t offs[kPerfNotes + 1] = {}; int offN = 0;                  // releases to send next block
    };
    // Stops a held chord: what's sounding is released at the start of the next block (recorded), what
    // hasn't been strummed yet never plays, and an arp's last note ends on its own.
    void releasePerform(Perform& p) {
        if (!p.active) return;
        for (int i = 0; i < p.n; ++i) if (p.sounding[i] && p.offN <= kPerfNotes) p.offs[p.offN++] = p.notes[i];
        if (p.sounding[kPerfNotes] && p.bass >= 0 && p.offN <= kPerfNotes) p.offs[p.offN++] = p.bass;
        for (int i = 0; i <= kPerfNotes; ++i) p.sounding[i] = false;
        p.active = false;
    }

    void addOff(double at, int track, int note) {
        if (mOffCount < kMaxPendingOffs) mOffs[mOffCount++] = Off{at, (int8_t)track, (int16_t)note};
    }
    float rand01() {   // xorshift32
        mRng ^= mRng << 13; mRng ^= mRng >> 17; mRng ^= mRng << 5;
        return (float)(mRng & 0xFFFFFF) / 16777216.f;
    }

    double mTick = 0.0;
    double mRate = 1.0;
    float mBpm = 90.f;
    float mSwing = 0.5f;
    int mSwingGrid = 240;
    bool mPlaying = false, mMetro = false, mFlushOffs = false;
    double mCountIn = 0.0, mCountInTotal = 0.0, mPreroll = 0.0;
    bool mStartPending = false, mStopPending = false;
    int mStartAt = -1;
    const Pattern* mPattern[kTracks] = {};
    Off mOffs[kMaxPendingOffs];
    int mOffCount = 0;
    Repeat mRepeats[kMaxRepeats];
    Perform mPerf[kTracks];
    int mPerfMode = PerfChord, mPerfRate = 240;
    float mPerfSpread = 25.f;
    double mLastLive[kTracks][128];
    uint32_t mRng = 0xC0FFEEu;
    bool mStepPass[kTracks] = {true, true, true, true, true, true, true, true};
    // scenes
    double mOrigin = 0.0, mQueueAt = 0.0, mSlipOrigin = 0.0, mQueueFrom = 0.0;
    int mQueueMode = Restart;
    bool mFill = false;
    uint32_t mFillMask = 0;
    int mFillTrack = -1, mFillNote = -1;
    bool mArmed = false;
    int mQueueTag = 0, mSceneTag = 0;
    const Pattern* mStage[kTracks] = {};
    bool mStaged[kTracks] = {};
    const Pattern* mRetired[4 * kTracks] = {};
    int mRetiredCount = 0;
    void retire(const Pattern* p) { if (p && mRetiredCount < 4 * kTracks) mRetired[mRetiredCount++] = p; }   // (full: leak, never a use-after-free)
    void swapScene(double at) {
        for (int t = 0; t < kTracks; ++t) if (mStaged[t]) { retire(mPattern[t]); mPattern[t] = mStage[t]; mStage[t] = nullptr; mStaged[t] = false; }
        if (mQueueMode == Moment) mSlipOrigin = mOrigin;
        if (mQueueMode == Slip) mOrigin = std::min(mSlipOrigin, at);
        else if (mQueueMode != InPlace) mOrigin = at - mQueueFrom;
        else if (!mPlaying) mOrigin = 0.0;
        mSceneTag = mQueueTag; mArmed = false;
    }

public:
    Sequencer() { for (auto& l : mLastLive) for (auto& v : l) v = -1e18; }
};

} // namespace seq
