// SPDX-License-Identifier: GPL-3.0-or-later
#include "AudioEngine.h"
#include <algorithm>
#include <cmath>
#include <cstring>
#include <chrono>

// AudioEngine, part 2 of 3: the audio thread. Everything here runs inside onAudioReady (or an export
// render, which takes its place): no allocation, no locks, no syscalls, no logging. See CONTRIBUTING.md.
// Part 1 (AudioEngine.cpp): lifecycle, the main-thread API, sample loading, polling.
// Part 3 (AudioExport.cpp): the offline bounce.

static inline void atomicMax(std::atomic<float>& a, float v) {
    float cur = a.load(std::memory_order_relaxed);
    while (v > cur && !a.compare_exchange_weak(cur, v, std::memory_order_relaxed)) {}
}

// ================= Audio thread =================

// A free voice, or the one that will be missed least: a voice already fading out (the quietest), then one
// that has all but died away, then the oldest. What it was playing fades out over 3 ms (fadeTail), so a
// steal never clicks.
SamplerVoice* AudioEngine::allocVoice(float sr) {
    SamplerVoice* pick = nullptr;
    int rank = 3;
    for (auto& v : mVoices) {
        if (!v.active()) return &v;
        const int r = v.releasing() ? 0 : v.level() < 0.03f ? 1 : 2;
        if (r < rank || (r == rank && (r == 2 ? v.startedAt() < pick->startedAt() : v.level() < pick->level()))) { pick = &v; rank = r; }
    }
    fadeTail(*pick, 3.f, sr);
    return pick;
}

// Renders the voice's own quick fade-out into its track's tail ring, which plays from the current frame on:
// the voice (and its sample) can then be reused at once.
void AudioEngine::fadeTail(SamplerVoice& v, float ms, float sr) {
    if (!v.active() || !v.buffer()) return;
    std::array<float, 2 * kTailFrames> tmp;
    const int n = std::min(kTailFrames, (int)(ms * 0.001f * sr) + 2);
    std::fill(tmp.begin(), tmp.begin() + 2 * n, 0.f);
    SamplerVoice f = v;                                     // (a copy: the caller decides what becomes of the voice)
    f.release((float)(n - 2) * 1000.f / sr, sr);
    f.render(tmp.data(), n, sr, false);
    Tail& t = mTails[(size_t)(v.pad() / kPadsPerTrack)];
    for (int i = 0; i < n; ++i) {
        const int k = (t.pos + i) & (kTailFrames - 1);
        t.lr[(size_t)(2 * k)] += tmp[(size_t)(2 * i)]; t.lr[(size_t)(2 * k + 1)] += tmp[(size_t)(2 * i + 1)];
    }
    t.left = std::max(t.left, n);
}

// The tick a LIVE command lands on (see CmdType::LaunchScene).
double AudioEngine::liveLine(int line, double grace) const {
    if (!mSeq.playing() || line == 0) return mSeq.tick();
    if (line < 0) { const double d = mMoves.dropAt(); if (d >= 0.0) return d; line = (int)live::kBar; }
    return live::nextLine(mSeq.tick(), mSeq.origin(), line, grace);
}

// Every start and stop goes through here: ticks begin again at 0, so nothing LIVE queued may wait for an old one.
void AudioEngine::play(bool on) {
    if (on == mSeq.playing()) return;
    mSeq.setPlaying(on);
    mGates.flush();
    mMoves.cancelBuild();
    uint32_t sounding = 0;
    for (const auto& v : mVoices) if (v.active()) sounding |= 1u << (v.pad() / kPadsPerTrack);
    for (int t = 0; t < kTracks; ++t) {
        if (mSynths[(size_t)t].anyActive() || mTails[(size_t)t].left > 0) sounding |= 1u << t;
        for (int s = 0; s < drums::kSlots; ++s) if (mDrums[(size_t)t].active(s)) sounding |= 1u << t;
    }
    if (on) { mGates.snap(~sounding); return; }
    // a song part's left-out tracks play again under your hands. What ran on behind their gate ends here, unheard.
    const uint32_t cut = mGates.sceneCut();
    for (auto& v : mVoices) if (v.active() && (cut >> (v.pad() / kPadsPerTrack)) & 1u) v.kill();
    for (int t = 0; t < kTracks; ++t) if ((cut >> t) & 1u) { mSynths[(size_t)t].killAll(); mDrums[(size_t)t].killAll(); mTails[(size_t)t] = Tail{}; }
    mGates.queueScene(mSeq.tick(), 0);
}

void AudioEngine::handleCommand(const Command& c) {
    const float sr = (float)mDeviceRate.load(std::memory_order_relaxed);
    switch (c.type) {
        case CmdType::NoteOn:
            startPad(c.pad, c.f0, sr);
            if (c.pad % kPadsPerTrack != kPreviewPad) midiNote(c.pad / kPadsPerTrack, c.pad % kPadsPerTrack, true, c.f0, mFrames);
            if (c.pad % kPadsPerTrack != kPreviewPad)
                recordEvent(AudioEventType::NoteRecorded, c.pad / kPadsPerTrack, c.pad % kPadsPerTrack, c.f0, mSeq.tick());
            break;
        case CmdType::NoteOff:
            releasePad(c.pad, sr);
            if (c.pad % kPadsPerTrack != kPreviewPad) midiNote(c.pad / kPadsPerTrack, c.pad % kPadsPerTrack, false, 0.f, mFrames);
            if (c.pad % kPadsPerTrack != kPreviewPad)
                recordEvent(AudioEventType::NoteReleased, c.pad / kPadsPerTrack, c.pad % kPadsPerTrack, 0.f, mSeq.tick());
            break;
        case CmdType::SetPitch: {
            const float ratio = std::pow(2.f, ((float)c.i0 + c.f0 / 100.f) / 12.f);
            mPads[c.pad].pitchRatio = ratio;
            for (auto& v : mVoices) if (v.active() && v.pad() == c.pad) v.setPitchRatio(ratio * v.keyRatio);   // live repitch
            break;
        }
        case CmdType::SetPlayMode:
            mPads[c.pad].mode = (PlayMode)c.i0;
            break;
        case CmdType::SynthNoteOn:
            mSynths[c.pad].noteOn(c.i0, c.f0);
            midiNote(c.pad, c.i0, true, c.f0, mFrames);
            recordEvent(AudioEventType::NoteRecorded, c.pad, c.i0, c.f0, mSeq.tick());
            break;
        case CmdType::SynthNoteOff:
            mSynths[c.pad].noteOff(c.i0);
            midiNote(c.pad, c.i0, false, 0.f, mFrames);
            recordEvent(AudioEventType::NoteReleased, c.pad, c.i0, 0.f, mSeq.tick());
            break;
        case CmdType::SetTempo:
            mSeq.setTempo(c.f0);
            // our tempo changed (not just following the session): the session takes it
            if (mLinkOn && !mCapturing && std::fabs(c.f0 - mLinkTempo) > 0.06) if (auto* lk = mSyncSrc) {
                lk->commitTempo(c.f0, lk->nowMicros()); mLinkTempo = c.f0;
            }
            break;
        case CmdType::SetSwing: mSeq.setSwing(c.f0, c.i0); break;
        case CmdType::MidiSync: {
            const int64_t ns = ((int64_t)c.pad << 32) | (int64_t)(uint32_t)c.i1;
            switch (c.i0) {
                case 0: mMidiFollow.pulse(ns); break;
                case 1: mMidiFollow.start(); break;
                case 2: mMidiFollow.cont(); break;
                case 3: mMidiFollow.stop(); break;
                case 4: mMidiFollow.songPosition(c.i1); break;
                case 5: mMidiFollow.setEnabled(c.i1 != 0); break;
                default: break;
            }
            break;
        }
        case CmdType::SetPlaying:
            if (mLinkOn && !mCapturing) linkLocalPlay(c.i0 != 0);   // (an export plays on its own timeline)
            else play(c.i0 != 0);
            break;
        case CmdType::SetRecording: mRecording = c.i0 != 0; break;
        case CmdType::SetMetronome: mMetroOn = c.i0 != 0; mSeq.setMetronome(mMetroOn); break;
        case CmdType::SetClick:
            if (c.i0 == (int)ClickParam::Sound) mClickSound = std::clamp((int)c.f0, 0, 3);
            else if (c.i0 == (int)ClickParam::Level) mClickLevel = std::clamp(c.f0, 0.f, 1.f);
            else if (c.i0 == (int)ClickParam::Accent) mClickAccent = c.f0 > 0.5f;
            break;
        case CmdType::SetCountIn: mSeq.setCountIn(c.f0); break;
        case CmdType::SetMidiOut:
            if (c.pad >= 0 && c.pad < kTracks) {
                const int old = mMidiCh[(size_t)c.pad];
                if (old >= 0 && old != c.i0) midiPush(mFrames, (uint8_t)(0xB0 | old), 123, 0);   // all notes off on the old channel
                mMidiCh[(size_t)c.pad] = (int8_t)c.i0;
            }
            break;
        case CmdType::SetMidiMap: if (c.pad >= 0 && c.pad < kTracks && c.i0 >= 0 && c.i0 < 16) mMidiMap[(size_t)c.pad][(size_t)c.i0] = (uint8_t)std::clamp(c.i1, 0, 127); break;
        case CmdType::SetMidiClock:
            if (mMidiClock && c.i0 == 0 && mSeq.playing()) midiPush(mFrames, 0xFC, 0, 0, 1);
            mMidiClock = c.i0 != 0; mClockToNext = 0.0;
            break;
        case CmdType::QueuePattern: mSeq.stage(c.pad, static_cast<const seq::Pattern*>(c.ptr)); break;
        case CmdType::CommitScene:
            mSeq.commit(c.i0, c.i1);
            if (c.i1 < 0) mGates.cancelScene(); else mGates.queueScene(mSeq.queuedTag() >= 0 ? mSeq.queuedAt() : mSeq.tick(), 0);
            break;
        case CmdType::LaunchScene: {
            const double at = liveLine(c.i0);
            mSeq.launch(at, c.i1, c.pad, c.f0 * live::kBar);
            mGates.queueScene(at, (uint32_t)c.f1);
            break;
        }
        case CmdType::StageLevel: mGates.stageLevel(c.pad, c.f0, c.f1); break;
        case CmdType::QueueMix:
            if (c.i0 == -2) mGates.cancelMix();
            else mGates.queueMix(liveLine(c.i0), (uint32_t)c.i1 & live::kAll, (uint32_t)c.i1 >> 8 & live::kAll, (c.i1 >> 16 & 1) != 0);
            break;
        case CmdType::LiveDrop: mGates.queueDrop(liveLine(c.i0, c.i1), (uint32_t)c.pad); break;
        case CmdType::LiveBuild:
            if (c.i0 <= 0 || !mSeq.playing()) mMoves.cancelBuild(); else mMoves.build(mSeq.tick(), mSeq.origin(), c.i0, c.i1);
            break;
        case CmdType::LiveBuildHand: mMoves.hand(mSeq.tick(), mSeq.origin(), c.f0, c.i1); break;
        case CmdType::LiveRoll: mMoves.roll(c.i0); break;
        case CmdType::LiveFill: mSeq.setFill(c.f0 > 0.5f, (uint32_t)c.i1, c.pad, c.i0); break;
        case CmdType::SetPattern: {
            const seq::Pattern* old = mSeq.setPattern(c.pad, static_cast<const seq::Pattern*>(c.ptr));
            if (old) { AudioEvent e; e.type = AudioEventType::PatternReleased; e.ptr = old; mAudioEvents.push(e); }  // full queue → leak, never UAF
            break;
        }
        case CmdType::RepeatOn: mSeq.repeatOn(c.pad, c.i0, c.i1, c.f0); break;
        case CmdType::RepeatOff: mSeq.repeatOff(c.pad, c.i0); break;
        case CmdType::RepeatVelocity: mSeq.setRepeatVelocity(c.f0); break;
        case CmdType::PerformConfig: mSeq.performConfig(c.i0, c.i1, c.f0); break;
        case CmdType::PerformOn: {
            int notes[seq::kPerfNotes]; int n = 0;
            const uint32_t a = (uint32_t)c.i0, b = (uint32_t)c.i1;
            for (int i = 0; i < 4; ++i) { const int v = (int)((a >> (8 * i)) & 0xFF); if (v < 128) notes[n++] = v; }
            for (int i = 0; i < 3; ++i) { const int v = (int)((b >> (8 * i)) & 0xFF); if (v < 128) notes[n++] = v; }
            const int bass = (int)((b >> 24) & 0xFF);
            mSeq.performOn(c.pad, notes, n, bass < 128 ? bass : -1, c.f0);
            break;
        }
        case CmdType::PerformOff: mSeq.performOff(c.pad); break;
        case CmdType::SetPadRegion:
            if (mPads[c.pad].start != c.i0 || mPads[c.pad].end != c.i1) touchLoop(c.pad);
            mPads[c.pad].start = c.i0; mPads[c.pad].end = c.i1;
            break;
        case CmdType::SetKeysPad:
            if (mKeysPad[(size_t)c.pad] == c.i0) break;
            for (auto& v : mVoices) if (v.active() && v.note >= 0 && !v.releasing() && v.pad() / kPadsPerTrack == c.pad) v.release(sr);
            mKeysPad[(size_t)c.pad] = (int8_t)c.i0;
            break;
        case CmdType::SamplerKey: {
            const bool on = c.f0 > 0.f;
            if (mTrackType[(size_t)c.pad] != TrackType::Sampler) break;
            if (on) startKey(c.pad, c.i0, c.f0, sr); else releaseKey(c.pad, c.i0, sr);
            midiNote(c.pad, c.i0, on, c.f0, mFrames);
            recordEvent(on ? AudioEventType::NoteRecorded : AudioEventType::NoteReleased, c.pad, c.i0, c.f0, mSeq.tick());
            break;
        }
        case CmdType::SetPadGain: mPads[c.pad].gain = c.f0; break;
        case CmdType::SetPadParam: {
            PadState& p = mPads[c.pad];
            const float v = c.f0;
            switch ((PadParam)c.i0) {
                case PadParam::Pan:         p.opts.pan = std::clamp(v, -1.f, 1.f); break;
                case PadParam::AttackMs:    p.opts.attackMs = std::clamp(v, 1.f, 5000.f); break;
                case PadParam::DecayMs:     p.opts.decayMs = std::clamp(v, 0.f, 20000.f); break;
                case PadParam::ReleaseMs:   p.opts.releaseMs = std::clamp(v, 1.f, 5000.f); break;
                case PadParam::Cutoff:      p.opts.cutoff = std::clamp(v, 0.f, 1.f); break;
                case PadParam::Reso:        p.opts.reso = std::clamp(v, 0.f, 1.f); break;
                case PadParam::Reverse:     p.opts.reverse = v >= 0.5f; break;
                case PadParam::MuteGroup:   p.muteGroup = std::clamp((int)std::lround(v), 0, 16); break;
                case PadParam::MuteTargetA: p.muteA = std::clamp((int)std::lround(v), -1, kPreviewPad - 1); break;
                case PadParam::MuteTargetB: p.muteB = std::clamp((int)std::lround(v), -1, kPreviewPad - 1); break;
                case PadParam::Poly:        p.poly = v >= 0.5f; break;
                case PadParam::VelSens:     p.velSens = std::clamp(v, 0.f, 1.f); break;
                case PadParam::ChokeAll:    p.chokeAll = v >= 0.5f; break;
                case PadParam::LoopStart:   p.opts.loopStart = std::clamp(v, 0.f, 1.f); touchLoop(c.pad); break;
                case PadParam::LoopEnd:     p.opts.loopEnd = std::clamp(v, 0.f, 1.f); touchLoop(c.pad); break;
                case PadParam::LoopXfade:   p.opts.loopXfade = std::clamp(v, 0.f, 1.f); touchLoop(c.pad); break;
                case PadParam::LoopDir:     p.opts.loopDir = std::clamp((int)std::lround(v), 0, 2); touchLoop(c.pad); break;
                case PadParam::LoopTail:
                    p.opts.loopTail = v >= 0.5f;
                    for (auto& x : mVoices) if (x.active() && x.pad() == c.pad) x.setLoopTail(p.opts.loopTail);
                    break;
                case PadParam::Latch:
                    // switched off while it runs on its own: nobody is holding it, so it stops
                    if (p.latch && v < 0.5f)
                        for (auto& x : mVoices) if (x.active() && x.pad() == c.pad && x.latched) { x.latched = false; x.noteOff(sr); }
                    p.latch = v >= 0.5f;
                    break;
                case PadParam::KeepLength:  p.opts.keepLength = v >= 0.5f; break;   // from the next hit on
            }
            break;
        }
        case CmdType::SetDuck: {
            const bool was = mDuck.s.active();
            mDuck.s.set(c.i0, c.f0);
            if (was && !mDuck.s.active()) mDuck.reset();
            break;
        }
        case CmdType::StopPads:
            for (auto& v : mVoices)
                if (v.active() && !v.releasing() && (c.pad < 0 || v.pad() / kPadsPerTrack == c.pad)) v.release(25.f, sr);
            break;
        case CmdType::FxOn:   fxFor(c.i0).engage(c.i0, c.f0, c.f1); break;
        case CmdType::FxMove: fxFor(c.i0).move(c.i0, c.f0, c.f1); break;
        case CmdType::FxOff:  fxFor(c.i0).release(c.i0); break;
        case CmdType::FxAllOff: mFx.releaseAll(); for (auto* f : mTrackFx) if (f) f->releaseAll(); break;
        case CmdType::SetFxChain: mTrackFx[c.pad] = static_cast<fx::MasterFx*>(const_cast<void*>(c.ptr)); break;
        case CmdType::SetFxTarget:
            if (c.i0 >= 0 && c.i0 < fx::kCount && mFxTarget[c.i0] != c.i1) {
                fxFor(c.i0).release(c.i0);                 // let go where it was (a tail rings out there)
                mFxTarget[c.i0] = c.i1;
            }
            break;
        case CmdType::SoundOff: if (mSoundOff == 0) mSoundOff = 1; break;
        case CmdType::DrumTrigger: mDrums[c.i1].trigger(c.pad, c.f0); midiNote(c.i1, c.pad, true, c.f0, mFrames); recordEvent(AudioEventType::NoteRecorded, c.i1, c.pad, c.f0, mSeq.tick()); break;
        case CmdType::DrumParam: mDrums[c.i1].setParam(c.pad, c.i0, c.f0); break;
        case CmdType::SetTrackType: {
            const TrackType t = (TrackType)c.i0;
            if (mTrackType[c.pad] == t) break;
            // Silence whatever the track was playing before it changes instrument.
            for (auto& v : mVoices) if (v.active() && v.pad() / kPadsPerTrack == c.pad) v.release(5.f, sr);
            mSynths[c.pad].allNotesOff();
            mTrackType[c.pad] = t;
            break;
        }
        case CmdType::SetFocus:
            if (mTrackType[c.pad] == TrackType::Synth) mFocusSynth = c.pad;
            else if (mTrackType[c.pad] == TrackType::Sampler) mFocusSampler = c.pad;
            break;
        case CmdType::SetChannel: {
            if (c.pad == kStrips) {                       // master: volume, EQ, GLUE, LIMIT
                if (c.i0 >= (int)ChannelParam::EqBandBase) eq::setBand(mMasterEq.s, c.i0 - (int)ChannelParam::EqBandBase, c.f0);
                else if (c.i0 == (int)ChannelParam::VolumeDb) mMasterGainTarget = std::pow(10.f, std::clamp(c.f0, -60.f, 6.f) / 20.f);
                else if (c.i0 >= (int)ChannelParam::LimBase) master::set(mLimiter.s, c.i0 - (int)ChannelParam::LimBase, c.f0);
                else if (c.i0 >= (int)ChannelParam::GlueBase) master::set(mGlue.s, c.i0 - (int)ChannelParam::GlueBase, c.f0);
                else if (c.i0 >= (int)ChannelParam::EqBase) eq::set(mMasterEq.s, c.i0 - (int)ChannelParam::EqBase, c.f0);
                break;
            }
            Strip& s = mStrips[c.pad];
            if (c.i0 >= (int)ChannelParam::EqBandBase) { eq::setBand(s.eq.s, c.i0 - (int)ChannelParam::EqBandBase, c.f0); break; }
            if (c.i0 >= (int)ChannelParam::EqBase) { eq::set(s.eq.s, c.i0 - (int)ChannelParam::EqBase, c.f0); break; }
            switch ((ChannelParam)c.i0) {
                case ChannelParam::VolumeDb: s.volDb = std::clamp(c.f0, -60.f, 6.f); break;
                case ChannelParam::Pan: s.pan = std::clamp(c.f0, -1.f, 1.f); break;
                case ChannelParam::Mute: mGates.setMute(c.pad, c.f0 != 0.f); break;
                case ChannelParam::Solo: mGates.setSolo(c.pad, c.f0 != 0.f); break;
                case ChannelParam::ScSource: { const int src = (int)c.f0; s.scSrc = (src >= 0 && src < kStrips && src != c.pad) ? src : -1; break; }
                case ChannelParam::ScAmount: s.scAmount = std::clamp(c.f0, 0.f, 1.f); break;
                case ChannelParam::ScRelease: s.scReleaseMs = std::clamp(c.f0, 20.f, 1000.f); break;
                case ChannelParam::EqBase: case ChannelParam::GlueBase: case ChannelParam::LimBase:
                case ChannelParam::EqBandBase: case ChannelParam::EqBandEnd: break;   // handled above
            }
            break;
        }
        case CmdType::SynthParam:   mSynths[c.pad].setParam(c.i0, c.f0); break;
        case CmdType::SynthAllOff:  mSynths[c.pad].allNotesOff(); break;
        case CmdType::SynthBend:    mSynths[c.pad].setBend(c.f0); break;
        case CmdType::SetMasterGain:
            mMasterGainTarget = c.f0;
            break;
        case CmdType::AssignSample: {
            PadState& p = mPads[c.pad];
            const SampleBuffer* old = p.buf;
            // Voices on this pad may be reading the old buffer: they fade out from a rendered tail before it's
            // given back. A looping one carries on from the same place in the new sample (a WARP render that
            // just arrived). The same sample again (the app re-sends its pads) changes nothing.
            if (c.buf != old)
                for (auto& v : mVoices) {
                    if (!v.active() || v.pad() != c.pad) continue;
                    fadeTail(v, 8.f, sr);
                    if (!c.buf || !(v.parked() || v.park(sr))) v.kill();
                }
            p.buf = c.buf;
            if (old) {
                // If this push ever failed, the buffer would just leak (never be freed while in use).
                // That's safe: leaking is better than a use-after-free. 256 slots is far more than needed.
                mAudioEvents.push({AudioEventType::BufferReleased, old->id});
            }
            break;
        }
    }
}

// The pad's mute group and targets, and (pads only) CHOKE ALL: which other sounds on the track a hit cuts off.
void AudioEngine::chokeOthers(int pad, bool key, float sr) {
    const PadState& p = mPads[(size_t)pad];
    const bool all = p.chokeAll && !key;
    if (p.muteGroup <= 0 && p.muteA < 0 && p.muteB < 0 && !all) return;
    const int track = pad / kPadsPerTrack;
    for (auto& v : mVoices) {
        if (!v.active() || v.releasing() || v.pad() == pad || v.pad() / kPadsPerTrack != track) continue;
        const int other = v.pad() % kPadsPerTrack;
        if (other == kPreviewPad) continue;
        // Mute group: every other pad on this track in the same group is cut (open / closed hat).
        // Mute targets: up to two specific pads this one cuts.
        const bool grouped = p.muteGroup > 0 && mPads[(size_t)v.pad()].muteGroup == p.muteGroup;
        // CHOKE ALL (the track's "one at a time" setting): every other pad is cut, but not notes held on KEYS.
        if ((all && v.note < 0) || grouped || other == p.muteA || other == p.muteB) v.release(10.f, sr);
    }
}

static inline float velocityGain(float vel, float sens) {
    const float curve = 0.1f + 0.9f * vel * vel;   // a gentle curve: soft taps stay audible
    return 1.f + (curve - 1.f) * sens;
}

void AudioEngine::startPad(int pad, float vel, float sr, bool fromSeq) {
    if (pad < 0 || pad >= kMaxPads) return;
    PadState& p = mPads[pad];
    if (!p.buf) return;
    // LATCH: the hit after the one that started it stops it (its release, or out through the loop's tail).
    if (p.latch) {
        bool stopped = false;
        for (auto& v : mVoices)
            if (v.active() && v.pad() == pad && v.latched && !v.releasing() && !v.tailing()) { v.noteOff(sr); stopped = true; }
        if (stopped) return;
    }
    // MONO pads (the default, like classic samplers): a retrigger fades the previous hit out over 4 ms.
    // POLY pads let hits overlap.
    if (!p.poly)
        for (auto& v : mVoices)
            if (v.active() && v.pad() == pad && v.note < 0 && !v.releasing()) v.release(4.f, sr);
    chokeOthers(pad, false, sr);
    SamplerVoice* v = allocVoice(sr);
    v->start(p.buf, pad, p.pitchRatio, velocityGain(vel, p.velSens) * p.gain, p.mode, sr, ++mVoiceStamp, p.start, p.end, p.opts);
    v->latched = p.latch;
    v->fromSeq = fromSeq;
}

void AudioEngine::releasePad(int pad, float sr) {
    for (auto& v : mVoices)
        if (v.active() && v.pad() == pad && v.note < 0 && v.mode() != PlayMode::OneShot && !v.latched)
            v.noteOff(sr);                                // the pad's own release time, or out of its loop
}

// KEYS: a note of the track plays its keys pad chromatically, 60 = the pad's own pitch. Notes overlap, and
// each is held until its own note-off (also on a ONE SHOT pad); looping, envelope and filter are the pad's.
void AudioEngine::startKey(int track, int note, float vel, float sr) {
    const int local = mKeysPad[(size_t)track];
    if (local < 0 || note < kKeysLow || note > 127) return;
    const int pad = track * kPadsPerTrack + local;
    const PadState& p = mPads[(size_t)pad];
    if (!p.buf) return;
    for (auto& v : mVoices)
        if (v.active() && v.pad() == pad && v.note == note && !v.releasing()) v.release(4.f, sr);
    chokeOthers(pad, true, sr);
    const float ratio = std::pow(2.f, (float)(note - 60) / 12.f);
    SamplerVoice* v = allocVoice(sr);
    v->start(p.buf, pad, p.pitchRatio * ratio, velocityGain(vel, p.velSens) * p.gain,
             p.mode == PlayMode::Loop ? PlayMode::Loop : PlayMode::Gate, sr, ++mVoiceStamp, p.start, p.end, p.opts);
    v->note = note; v->keyRatio = ratio;
}

void AudioEngine::releaseKey(int track, int note, float sr) {
    for (auto& v : mVoices)
        if (v.active() && v.note == note && v.pad() / kPadsPerTrack == track) v.noteOff(sr);
}

// Once per block, after the commands: loops whose points moved, and voices waiting for their new sample.
void AudioEngine::updateVoices(int numFrames, float sr) {
    int sounding = 0;
    for (auto& v : mVoices) {
        if (!v.active()) continue;
        ++sounding;
        const PadState& p = mPads[(size_t)v.pad()];
        if (v.parked()) {
            if (v.parkWait(numFrames, sr)) v.resume(p.buf, p.pitchRatio * v.keyRatio, p.start, p.end, p.opts, sr);
        } else if (mLoopTouched && p.touched) v.setLoop(p.start, p.end, p.opts, sr);
    }
    if (mLoopTouched) { for (auto& p : mPads) p.touched = false; mLoopTouched = false; }
    mHqVoices = sounding <= kHqVoices;
}

// Live hits are recorded only while recording AND playing. They're also registered with the
// sequencer so the quantized copy doesn't double-trigger later in the same pass.
void AudioEngine::recordEvent(AudioEventType t, int track, int note, float vel, double tick) {
    if (!mRecording || !mSeq.playing()) return;
    if (t == AudioEventType::NoteRecorded) mSeq.noteLiveHit(track, note);
    AudioEvent e; e.type = t; e.i0 = track; e.i1 = note; e.f0 = vel; e.tick = tick;
    mAudioEvents.push(e);   // full queue → the hit just isn't recorded; playback is unaffected
}

void AudioEngine::applyFire(const seq::Fire& f, double tickAtChunk, double tps, float sr) {
    if (f.track < 0) {                                // metronome click
        const bool accent = mClickAccent && f.note;
        mClickEnv = 1.f; mClickPhase = mClickPhase2 = 0.f; mClickHp = 0.f;
        mClickAmp = mClickLevel * (accent ? 0.6f : (mClickAccent ? 0.42f : 0.5f));
        switch (mClickSound) {
            case (int)ClickSound::Wood:    mClickFreq = accent ? 1250.f : 1000.f; mClickDecay = 0.018f; break;
            case (int)ClickSound::Cowbell: mClickFreq = accent ? 620.f : 540.f;   mClickDecay = 0.07f;  break;
            case (int)ClickSound::Hat:     mClickFreq = 0.f;                      mClickDecay = accent ? 0.045f : 0.025f; break;
            default:                       mClickFreq = accent ? 2400.f : 1600.f; mClickDecay = 0.012f; break;
        }
        return;
    }
    midiNote(f.track, f.note, f.on, f.velocity, mChunkFrame + f.offset);   // a track sent to MIDI plays out too
    const TrackType type = (f.track >= 0 && f.track < kTracks) ? mTrackType[f.track] : TrackType::None;
    if (type == TrackType::Sampler) {
        if (f.note >= 0 && f.note < kPreviewPad) {
            const int pad = f.track * kPadsPerTrack + f.note;
            if (f.on) startPad(pad, f.velocity, sr, !f.fromRepeat); else releasePad(pad, sr);
        } else if (f.note >= kKeysLow) { if (f.on) startKey(f.track, f.note, f.velocity, sr); else releaseKey(f.track, f.note, sr); }
    }
    else if (type == TrackType::Drums) { if (f.on) mDrums[f.track].trigger(f.note, f.velocity); }   // one-shots: note-offs ignored
    else if (type == TrackType::Synth) {
        synth::Synth& mSynth = mSynths[f.track];
        if (f.on && f.src) {
            // Pattern hit: its p-locks apply now and hold until the next step without them.
            bool any = false;
            for (int i = 0; i < seq::kLocks; ++i) any |= f.src->lockId[i] >= 0;
            if (any) { mSynth.unlockAll(); for (int i = 0; i < seq::kLocks; ++i) if (f.src->lockId[i] >= 0) mSynth.lockParam(f.src->lockId[i], f.src->lockVal[i]); }
            else mSynth.unlockAll();
        }
        if (f.on) mSynth.noteOn(f.note, f.velocity); else mSynth.noteOff(f.note);
    }
    else return;
    if (f.fromRepeat) recordEvent(f.on ? AudioEventType::NoteRecorded : AudioEventType::NoteReleased, f.track, f.note, f.velocity, tickAtChunk + f.offset * tps);
}

void AudioEngine::renderSegment(int a, int b, float sr, uint32_t& w) {
    const int n = b - a;
    if (n <= 0) return;
    for (auto& v : mVoices) if (v.active()) v.render(mBus[v.pad() / kPadsPerTrack].data() + 2 * a, n, sr, mHqVoices);
    for (int t = 0; t < kTracks; ++t) {                     // the last few ms of voices that were stolen or lost their sample
        Tail& tl = mTails[(size_t)t];
        if (tl.left <= 0) continue;
        const int m = std::min(n, tl.left);
        float* bus = mBus[t].data() + 2 * a;
        for (int i = 0; i < m; ++i) {
            const size_t k = (size_t)(2 * tl.pos);
            bus[2 * i] += tl.lr[k]; bus[2 * i + 1] += tl.lr[k + 1];
            tl.lr[k] = tl.lr[k + 1] = 0.f;
            tl.pos = (tl.pos + 1) & (kTailFrames - 1);
        }
        tl.left -= m;
    }
    bool scoped = false;
    const bool waved = mWaveOn.load(std::memory_order_relaxed);
    for (int t = 0; t < kTracks; ++t) {
        if (mTrackType[t] == TrackType::Synth) {
            const bool focus = t == mFocusSynth;
            mSynths[t].render(mBus[t].data() + 2 * a, focus ? mSynthScratch.data() + a : nullptr, n, focus && waved ? &mWaveTap : nullptr);
            scoped |= focus;
        } else if (mTrackType[t] == TrackType::Drums) {
            // DUCK keyed off one drum voice: that voice is also written (mono) into the key
            const bool tap = mDuck.s.active() && mDuck.s.source == t && mDuck.s.sourceSlot >= 0;
            mDrums[t].render(mBus[t].data() + 2 * a, n, tap ? mDuckKey.data() + a : nullptr, tap ? mDuck.s.sourceSlot : -1);
        }
    }
    if (!scoped) std::fill(mSynthScratch.begin() + a, mSynthScratch.begin() + b, 0.f);
    if (waved && !scoped) mWaveTap.silence(n);
    for (int i = 0; i < n; ++i) mScope[(w++) & (kScope - 1)].store(mSynthScratch[a + i], std::memory_order_relaxed);
    if (mClickEnv > 1e-4f) {
        // The metronome: CLICK (a sine blip), WOOD (two inharmonic partials), COWBELL (two clipped
        // tones, 808-style), HAT (high-passed noise). Beat 1 is higher and louder when ACCENT is on.
        const float dec = std::exp(-1.f / (mClickDecay * sr));
        const float inc = mClickFreq / sr;
        const float inc2 = (mClickSound == (int)ClickSound::Cowbell ? 1.48f : 2.76f) * inc;
        for (int i = 0; i < n; ++i) {
            const float p1 = synth::fastSin(synth::kTwoPi * mClickPhase - synth::kPi) * -1.f;
            float s;
            switch (mClickSound) {
                case (int)ClickSound::Wood: s = p1 + 0.5f * (synth::fastSin(synth::kTwoPi * mClickPhase2 - synth::kPi) * -1.f); s *= 0.7f; break;
                case (int)ClickSound::Cowbell: s = std::tanh(2.5f * (p1 + synth::fastSin(synth::kTwoPi * mClickPhase2 - synth::kPi) * -1.f)) * 0.55f; break;
                case (int)ClickSound::Hat: {
                    mClickNoise ^= mClickNoise << 13; mClickNoise ^= mClickNoise >> 17; mClickNoise ^= mClickNoise << 5;
                    const float w = (float)(mClickNoise & 0xFFFF) / 32768.f - 1.f;
                    s = (w - mClickHp) * 0.6f; mClickHp = w;          // first difference: the highs of white noise
                    break;
                }
                default: s = p1; break;
            }
            s *= mClickAmp * mClickEnv;
            mClickPhase += inc; if (mClickPhase >= 1.f) mClickPhase -= 1.f;
            mClickPhase2 += inc2; if (mClickPhase2 >= 1.f) mClickPhase2 -= 1.f;
            mClickEnv *= dec;
            mClickBus[2 * (a + i)] += s; mClickBus[2 * (a + i) + 1] += s;
        }
    }
}

// Channel strips → master. Gains are smoothed per sample (~5 ms) so fader moves and mutes never click.
void AudioEngine::mixChunk(float* out, int n, float sr, double tick, double tps) {
    if (mSoundOff == 2) {                                   // ALL SOUND OFF: the output faded last block; now silence everything
        for (auto& v : mVoices) v.kill();
        for (auto& t : mTails) t = Tail{};
        for (auto& sy : mSynths) sy.killAll();
        for (auto& d : mDrums) d.killAll();
        mFx.silence();
        for (auto* f : mTrackFx) if (f) f->silence();
        mMoves.silence();
        mSoundOff = 0;
    }
    // mutes, solos, a song part's mask and DROP: each on its own sample
    mGates.run(tick, tps, n, sr);
    if (live::Gates::Levels lv; mGates.takeLevels(lv)) for (int k = 0; k < kStrips; ++k) {
        Strip& s = mStrips[k];
        s.volDb = lv.volDb[k]; s.pan = lv.pan[k];
        if (mGates.closed(k)) s.gL = s.gR = -1.f;                       // silent until now: no glide from the old level
    }
    const float coeff = 1.f - std::exp(-1.f / (0.005f * sr));
    const float mcoeff = 1.f - std::exp(-1.f / (0.01f * sr));
    // Each strip's EQ first, like an insert: the fader, pan, ducking and the key the others duck to
    // all see the EQ'd track (a high-passed kick keys the sidechain without its sub).
    const int eqTap = mEqTap.load(std::memory_order_relaxed);
    if (eqTap >= 0 && eqTap < kStrips) eqTapWrite(mBus[eqTap].data(), n, false);
    for (int k = 0; k < kStrips; ++k) mStrips[k].eq.process(mBus[k].data(), n, sr);
    if (eqTap >= 0 && eqTap < kStrips) eqTapWrite(mBus[eqTap].data(), n, true);
    // SCRATCH: the platter's track is recorded, and replaced by the record while it's touched (post EQ, pre duck/fader)
    if (const int st = mScratch.track(); st >= 0 && st < kStrips) mScratch.process(st, mBus[st].data(), n, sr, tick, tps, seq::kPpqn);
    // punch-in effects routed to a track (FX deck → TO): on its channel, post EQ, pre duck/fader
    for (int t = 0; t < kTracks && t < kStrips; ++t) if (mTrackFx[t]) mTrackFx[t]->process(mBus[t].data(), n, sr, mSeq.bpm(), tick, tps);
    // DUCK: one key (a track, one drum voice, or the beat) ducks every target track. The key is read
    // from the raw buses before anything is turned down, so it never ducks itself into silence.
    if (mDuck.s.active()) {
        const duck::Settings& d = mDuck.s;
        const bool beat = d.source == duck::kBeat;
        const bool slotKey = !beat && d.source < kTracks && d.sourceSlot >= 0 && mTrackType[d.source] == TrackType::Drums;
        if (beat) {
            const bool run = mSeq.playing();
            for (int i = 0; i < n; ++i) mDuckKey[i] = run ? duck::beatPulse(tick + i * tps, seq::kPpqn, sr, tps) : 0.f;
        } else if (!slotKey && d.source < kTracks) {
            const float* key = mBus[d.source].data();
            for (int i = 0; i < n; ++i) mDuckKey[i] = std::max(std::fabs(key[2 * i]), std::fabs(key[2 * i + 1]));
        }
        mDuck.process(mDuckKey.data(), n, sr, mDuckGain.data());
        const float makeup = std::pow(10.f, d.makeupDb / 20.f);
        for (int k = 0; k < kStrips; ++k) {
            if (!(d.targets & (1u << k))) continue;
            if (!beat && !slotKey && k == d.source) continue;                 // a whole track never ducks itself
            float* bus = mBus[k].data();
            float gmin = mStrips[k].scGainMin;
            for (int i = 0; i < n; ++i) {
                const float g = mDuckGain[i];
                bus[2 * i] *= g; bus[2 * i + 1] *= g;
                gmin = std::min(gmin, g / makeup);                             // the mixer's PUMP bar: reduction only
            }
            mStrips[k].scGainMin = gmin;
        }
    }
    // Sidechain ("pump"): each ducked strip follows its source strip's PRE-fader level (instant
    // attack, release ms) and turns the gain down by up to `amount`. Keys are read from the raw
    // buses before any ducking, so ducking order never matters.
    for (int k = 0; k < kStrips; ++k) {
        Strip& s = mStrips[k];
        if (s.scSrc < 0 || s.scAmount <= 0.f) { s.scEnv = 0.f; continue; }
        const float* key = mBus[s.scSrc].data();
        const float rel = std::exp(-1.f / (s.scReleaseMs * 0.001f * sr));
        float env = s.scEnv, gmin = s.scGainMin;
        float* bus = mBus[k].data();
        for (int i = 0; i < n; ++i) {
            const float x = std::max(std::fabs(key[2 * i]), std::fabs(key[2 * i + 1]));
            env = x > env ? x : env * rel;
            const float g = 1.f - s.scAmount * std::min(1.f, env * 2.5f);
            gmin = std::min(gmin, g);
            bus[2 * i] *= g; bus[2 * i + 1] *= g;
        }
        s.scEnv = env; s.scGainMin = gmin;
    }
    for (int k = 0; k < kStrips; ++k) {
        Strip& s = mStrips[k];
        const float lin = std::pow(10.f, s.volDb / 20.f);
        const float ang = (s.pan + 1.f) * synth::kPi * 0.25f;       // equal-power, unity at centre
        const float tL = lin * std::cos(ang) * 1.41421356f, tR = lin * std::sin(ang) * 1.41421356f;
        const float* bus = mBus[k].data();
        if (s.gL < 0.f) { s.gL = tL; s.gR = tR; }
        const float* gate = mGates.gain(k);
        float pL = s.peakL, pR = s.peakR;
        // EXPORT stem: this strip post fader/pan/duck (master gain applied below), pre master FX
        float* st = (mCapturing && mExpStemSlot[k] >= 0) ? mCapStem[k].data() + 2 * mCapOff : nullptr;
        for (int i = 0; i < n; ++i) {
            s.gL += (tL - s.gL) * coeff; s.gR += (tR - s.gR) * coeff;
            const float gt = gate ? gate[i] : 1.f;
            const float l = bus[2 * i] * s.gL * gt, r = bus[2 * i + 1] * s.gR * gt;
            out[2 * i] += l; out[2 * i + 1] += r;
            pL = std::max(pL, std::fabs(l)); pR = std::max(pR, std::fabs(r));
            if (st) { st[2 * i] = l; st[2 * i + 1] = r; }
        }
        s.peakL = pL; s.peakR = pR;
    }
    mMoves.process(out, n, sr, tick, tps, mSeq.origin());   // LIVE: BUILD and ROLL, so echo and reverb can ring over the drop
    mFx.process(out, n, sr, mSeq.bpm(), tick, tps);   // punch-in FX: post-mix, pre master fader
    // the master bus: EQ and GLUE before the fader, LIMIT after it (so the ceiling holds whatever the fader does)
    if (eqTap == kStrips) eqTapWrite(out, n, false);
    mMasterEq.process(out, n, sr);
    if (eqTap == kStrips) eqTapWrite(out, n, true);
    mGlue.process(out, n, sr);
    for (int i = 0; i < n; ++i) {
        mMasterGain += (mMasterGainTarget - mMasterGain) * mcoeff;
        mGainScratch[i] = mMasterGain;
        const float off = mSoundOff == 1 ? 1.f - (float)(i + 1) / (float)n : 1.f;   // ALL SOUND OFF: fade out over this block
        out[2 * i] *= mMasterGain * off; out[2 * i + 1] *= mMasterGain * off;
    }
    if (mSoundOff == 1) mSoundOff = 2;
    mLimiter.process(out, n, sr);
    if (!exporting()) mTape.push(out, n); // post-master, before the monitor click
    atomicMax(mGlueGr, mGlue.grMax); mGlue.grMax = 0.f;
    atomicMax(mLimGr, mLimiter.grMax); mLimiter.grMax = 0.f;
    float mL = mMasterPeakL, mR = mMasterPeakR;
    uint32_t tw = mMasterTapWrite.load(std::memory_order_relaxed);
    for (int i = 0; i < n; ++i) {
        const float l = std::clamp(out[2 * i], -1.f, 1.f);
        const float r = std::clamp(out[2 * i + 1], -1.f, 1.f);
        mL = std::max(mL, std::fabs(l)); mR = std::max(mR, std::fabs(r));
        mMasterSide[tw & (kScope - 1)].store(0.5f * (l - r), std::memory_order_relaxed);
        mMasterTap[(tw++) & (kScope - 1)].store(0.5f * (l + r), std::memory_order_relaxed);
        mLoud.process(l, r);
        out[2 * i] = std::clamp(l + mClickBus[2 * i], -1.f, 1.f);         // click: monitoring only, after master
        out[2 * i + 1] = std::clamp(r + mClickBus[2 * i + 1], -1.f, 1.f);
        if (mCapturing) { mCapMix[2 * (mCapOff + i)] = l; mCapMix[2 * (mCapOff + i) + 1] = r; }   // EXPORT: no click
    }
    if (mCapturing)
        for (int k = 0; k < kStrips; ++k) {
            if (mExpStemSlot[k] < 0) continue;
            float* st = mCapStem[k].data() + 2 * mCapOff;
            for (int i = 0; i < n; ++i) { st[2 * i] *= mGainScratch[i]; st[2 * i + 1] *= mGainScratch[i]; }
        }
    mMasterPeakL = mL; mMasterPeakR = mR;
    mMasterTapWrite.store(tw, std::memory_order_release);
}

void AudioEngine::getVisual(float* bands, int nBands, float* wave, int nWave, float* energy, int nEnergy) {
    const uint32_t w = mMasterTapWrite.load(std::memory_order_acquire);
    for (int i = 0; i < viz::kFft; ++i)
        mVizIn[i] = mMasterTap[(w - (uint32_t)viz::kFft + (uint32_t)i) & (kScope - 1)].load(std::memory_order_relaxed);
    const float sr = (float)mDeviceRate.load(std::memory_order_relaxed);
    mSpectrum.analyze(mVizIn.data(), sr, bands, nBands, &energy[0], &energy[1], &energy[2],
                      nEnergy >= 5 ? &energy[3] : nullptr, nEnergy >= 5 ? &energy[4] : nullptr);
    nWave = std::clamp(nWave, 0, viz::kFft);
    for (int i = 0; i < nWave; ++i) wave[i] = mVizIn[viz::kFft - nWave + i];
}

// The EQ sheet's analyzer: the tapped strip before and after its EQ (mono), written pre then post.
void AudioEngine::eqTapWrite(const float* lr, int n, bool post) {
    const uint32_t w = mEqTapWrite.load(std::memory_order_relaxed);
    auto& ring = post ? mEqPost : mEqPre;
    for (int i = 0; i < n; ++i) ring[(w + (uint32_t)i) & (kScope - 1)].store(0.5f * (lr[2 * i] + lr[2 * i + 1]), std::memory_order_relaxed);
    if (post) mEqTapWrite.store(w + (uint32_t)n, std::memory_order_release);
}

void AudioEngine::getEqSpectrum(float* pre, float* post, int nBands, float* dyn8) {
    const uint32_t w = mEqTapWrite.load(std::memory_order_acquire);
    const float sr = (float)mDeviceRate.load(std::memory_order_relaxed);
    float e0, e1, e2;
    for (int pass = 0; pass < 2; ++pass) {
        auto& ring = pass ? mEqPost : mEqPre;
        for (int i = 0; i < viz::kFft; ++i) mEqIn[i] = ring[(w - (uint32_t)viz::kFft + (uint32_t)i) & (kScope - 1)].load(std::memory_order_relaxed);
        mEqSpectrum.analyze(mEqIn.data(), sr, pass ? post : pre, nBands, &e0, &e1, &e2);
    }
    const int t = mEqTap.load(std::memory_order_relaxed);
    const eq::ChannelEq* e = t == kStrips ? &mMasterEq : (t >= 0 && t < kStrips ? &mStrips[t].eq : nullptr);
    for (int b = 0; b < eq::kBands; ++b) dyn8[b] = e ? e->dynNow(b) : 0.f;
}

void AudioEngine::getLoudness(float* out) const {
    out[0] = mLoud.momentary(); out[1] = mLoud.shortTerm(); out[2] = mLoud.integrated();
    out[3] = mLoud.peakDbL(); out[4] = mLoud.peakDbR(); out[5] = mLoud.seconds();
}

int AudioEngine::getStereo(float* mid, float* side, int n) const {
    n = std::clamp(n, 0, (int)kScope);
    const uint32_t w = mMasterTapWrite.load(std::memory_order_acquire);
    for (int i = 0; i < n; ++i) {
        const uint32_t k = (w - (uint32_t)n + (uint32_t)i) & (kScope - 1);
        mid[i] = mMasterTap[k].load(std::memory_order_relaxed);
        side[i] = mMasterSide[k].load(std::memory_order_relaxed);
    }
    return n;
}

oboe::DataCallbackResult AudioEngine::onAudioReady(oboe::AudioStream* stream, void* audioData, int32_t numFrames) {
    if (mTuner) mTuner->tune();
    // EXPORT handshake (Dekker): announce we're in, then look. exportBegin sets mOffline and waits for
    // mInRender to clear, so either we see mOffline here or it sees us and waits for this block.
    mInRender.store(true, std::memory_order_seq_cst);
    if (mOffline.load(std::memory_order_seq_cst)) {
        mInRender.store(false, std::memory_order_release);
        std::memset(audioData, 0, (size_t)numFrames * 2 * (mOutI16 ? sizeof(int16_t) : sizeof(float)));
        return oboe::DataCallbackResult::Continue;
    }
    const float sr = (float)stream->getSampleRate();
    // MIDI timing: frame mFrames starts now (steady_clock is CLOCK_MONOTONIC, like System.nanoTime)
    const int64_t now = std::chrono::duration_cast<std::chrono::nanoseconds>(std::chrono::steady_clock::now().time_since_epoch()).count();
    mAnchorFrame.store(mFrames, std::memory_order_release);
    mAnchorNanos.store(now, std::memory_order_release);
    struct Out { std::atomic<bool>& f; ~Out() { f.store(false, std::memory_order_release); } } out{mInRender};
    // load: this block's render time over the time it lasts (1 = the whole budget: the next one is late)
    struct Load {
        AudioEngine& e; int64_t t0; double budgetNs;
        ~Load() {
            const int64_t t1 = std::chrono::duration_cast<std::chrono::nanoseconds>(std::chrono::steady_clock::now().time_since_epoch()).count();
            const float l = budgetNs > 0 ? (float)((double)(t1 - t0) / budgetNs) : 0.f;
            e.mLoadAvg.store(e.mLoadAvg.load(std::memory_order_relaxed) * 0.97f + l * 0.03f, std::memory_order_relaxed);
            if (l > e.mLoadPeak.load(std::memory_order_relaxed)) e.mLoadPeak.store(l, std::memory_order_relaxed);
        }
    } load{*this, now, sr > 0 ? numFrames / (double)sr * 1e9 : 0.0};
    if (!mOutI16) { renderFloat(sr, static_cast<float*>(audioData), numFrames); return oboe::DataCallbackResult::Continue; }
    // 16-bit device: render float into scratch, then convert (with clipping) in slices.
    auto* dst = static_cast<int16_t*>(audioData);
    for (int32_t off = 0; off < numFrames; off += kI16ScratchFrames) {
        const int32_t n = std::min<int32_t>(kI16ScratchFrames, numFrames - off);
        renderFloat(sr, mI16Scratch.data(), n);
        for (int32_t i = 0; i < 2 * n; ++i) {
            const float v = std::clamp(mI16Scratch[(size_t)i], -1.f, 1.f);
            dst[2 * off + i] = (int16_t)std::lrint(v * 32767.f);
        }
    }
    return oboe::DataCallbackResult::Continue;
}

void AudioEngine::renderFloat(float sr, float* audioData, int32_t numFrames) {
#if defined(__aarch64__)
    // Flush denormals to zero: filter and envelope tails decaying toward 0 would otherwise hit
    // ~100× slower subnormal arithmetic and cause CPU spikes exactly when notes release.
    { uint64_t fpcr; __asm__ volatile("mrs %0, fpcr" : "=r"(fpcr)); __asm__ volatile("msr fpcr, %0" :: "r"(fpcr | (1ull << 24))); }
#endif
    Command c;
    while (mCmds.pop(c)) handleCommand(c);
    updateVoices(numFrames, sr);
    freeRetired();
    // Link steers the live clock only: an export / resample renders faster than real time, on its own timeline
    if (!mCapturing) linkBlock(sr, numFrames); else mSeq.setRate(1.0);

    float* out = static_cast<float*>(audioData);
    std::memset(out, 0, sizeof(float) * (size_t)numFrames * 2);
    for (auto& sy : mSynths) sy.setSampleRate(sr);
    for (auto& d : mDrums) d.setSampleRate(sr);
    mLoud.setSampleRate(sr);
    for (auto& s : mStrips) { s.peakL = s.peakR = 0.f; s.scGainMin = 1.f; }
    mMasterPeakL = mMasterPeakR = 0.f;
    uint32_t w = mScopeWrite.load(std::memory_order_relaxed);

    for (int off = 0; off < numFrames; off += kChunk) {
        const int len = std::min(kChunk, numFrames - off);
        const double tickAtChunk = mSeq.tick();
        const double tps = mSeq.ticksPerSample(sr);
        const int nf = mSeq.process(len, sr, mFires.data(), (int)mFires.size());
        mChunkFrame = mFrames + off;
        midiChunk(len, tps);
        // synced LFOs: where the song is (from the pattern's start; a count-in hasn't started it yet)
        for (auto& sy : mSynths) sy.setClock((tickAtChunk - mSeq.origin()) / seq::kPpqn, tps / seq::kPpqn, mSeq.playing() && mSeq.preroll() <= 0.0);
        for (auto& b : mBus) std::fill(b.begin(), b.begin() + 2 * len, 0.f);
        std::fill(mDuckKey.begin(), mDuckKey.begin() + len, 0.f);
        std::fill(mClickBus.begin(), mClickBus.begin() + 2 * len, 0.f);

        // Sample-accurate: render up to each event, apply it, continue.
        int pos = 0;
        for (int i = 0; i < nf; ++i) {
            const seq::Fire& f = mFires[i];
            if (f.offset > pos) { renderSegment(pos, f.offset, sr, w); pos = f.offset; }
            applyFire(f, tickAtChunk, tps, sr);
        }
        renderSegment(pos, len, sr, w);
        mCapOff = off;
        mixChunk(out + 2 * off, len, sr, tickAtChunk, tps);
    }
    mScopeWrite.store(w, std::memory_order_release);
    if (!mCapturing) mFrames += numFrames;                 // the MIDI timeline only counts what's heard
    mTelPreroll.store((float)mSeq.preroll(), std::memory_order_relaxed);
    freeRetired();
    mTelOrigin.store(mSeq.origin(), std::memory_order_relaxed);
    mTelScene.store(mSeq.sceneTag(), std::memory_order_relaxed);
    mTelQueueTag.store(mSeq.queuedTag(), std::memory_order_relaxed);
    mTelQueueAt.store(mSeq.queuedAt(), std::memory_order_relaxed);
    {
        const double lv[kLiveTel] = {(double)mGates.mutes(), (double)mGates.solos(), (double)mGates.sceneCut(), (double)mGates.dropCut(),
            mGates.mixAt(), (double)mGates.nextMutes(), (double)mGates.nextSolos(), mGates.dropAt(),
            (double)mMoves.state(), mMoves.amount(), mMoves.dropAt(), (double)mMoves.rolling(),
            mSeq.filling() ? 1.0 : 0.0, (double)mGates.audible(), (double)mGates.landed(), mSeq.tick()};
        for (int i = 0; i < kLiveTel; ++i) mTelLive[(size_t)i].store(lv[i], std::memory_order_relaxed);
    }

    // ---- telemetry ----
    {
        const synth::Telemetry& t = mSynths[mFocusSynth].telemetry();
        const float vals[kTel] = {t.lfoValue, t.lfoPhase, t.ampLevel, t.ampStage, t.ampStageTime,
                                  t.fenvLevel, t.fenvStage, t.fenvStageTime, t.cutoffHz, t.activeVoices,
                                  t.newestNote, mMasterGain,
                                  t.lfo2Value, t.lfo2Phase, t.mod[synth::DstPitch], t.mod[synth::DstShape], t.mod[synth::DstRetired3],
                                  t.mod[synth::DstPan], t.mod[synth::DstLevel], t.mod[synth::DstCutoff]};
        for (int i = 0; i < kTel; ++i) mTel[i].store(vals[i], std::memory_order_relaxed);
        mTelNotes[0].store(t.notes[0], std::memory_order_relaxed);
        mTelNotes[1].store(t.notes[1], std::memory_order_relaxed);
    }
    mTelTick.store(mSeq.tick(), std::memory_order_relaxed);
    mTelFlags.store((mSeq.playing() ? 1 : 0) | (mRecording ? 2 : 0) | (mMetroOn ? 4 : 0), std::memory_order_relaxed);
    mTelBpm.store(mSeq.bpm(), std::memory_order_relaxed);
    mTelSwing.store(mSeq.swing(), std::memory_order_relaxed);
    { int m = mFx.activeMask(); for (auto* f : mTrackFx) if (f) m |= f->activeMask(); mTelFx.store(m, std::memory_order_relaxed); }
    mTelEchoTail.store(mFx.echoTail(), std::memory_order_relaxed);
    mTelRevTail.store(mFx.reverbTail(), std::memory_order_relaxed);
    for (int k = 0; k < kStrips; ++k) {
        atomicMax(mMeters[2 * k], mStrips[k].peakL); atomicMax(mMeters[2 * k + 1], mStrips[k].peakR);
        // keep the deepest ducking until read (min): stored as 1 - g so atomicMax works
        const float gr = mStrips[k].scGainMin;
        float cur = mScGain[k].load(std::memory_order_relaxed);
        while (gr < cur && !mScGain[k].compare_exchange_weak(cur, gr, std::memory_order_relaxed)) {}
    }
    atomicMax(mMeters[2 * kStrips], mMasterPeakL); atomicMax(mMeters[2 * kStrips + 1], mMasterPeakR);
    atomicMax(mDuckGrMax, mDuck.grMax); atomicMax(mDuckKeyPk, mDuck.keyPeak);
    mDuck.grMax = 0.f; mDuck.keyPeak = 0.f;
    mDuckGrNow.store(mDuck.s.active() ? mDuck.grDb() : 0.f, std::memory_order_relaxed);
    mDuckTrig.store(mDuck.triggers, std::memory_order_relaxed);
    {
        uint32_t dm = 0;
        for (int t = 0; t < kTracks; ++t) {
            if (mTrackType[t] != TrackType::Drums) continue;
            for (int s = 0; s < drums::kSlots; ++s) {
                if (mDrums[t].active(s)) dm |= 1u << s;
                mDrumLevel[t * drums::kSlots + s].store(mDrums[t].slotLevel(s), std::memory_order_relaxed);
                mDrumHits[t * drums::kSlots + s].store((int32_t)mDrums[t].hitCount(s), std::memory_order_relaxed);
            }
        }
        mTelDrums.store(dm, std::memory_order_relaxed);
    }
    atomicMax(mPeak, std::max(mMasterPeakL, mMasterPeakR));

    // Playhead (position in the whole sample) of the newest voice, which pad it's on, and the pad activity mask.
    float ph = -1.f;
    int phPad = -1;
    uint64_t newest = 0;
    uint32_t mask = 0;
    for (auto& v : mVoices) {
        if (!v.active() || !v.buffer()) continue;
        if (v.pad() / kPadsPerTrack != mFocusSampler) continue;      // pad telemetry = the focused sampler track
        const int local = v.pad() % kPadsPerTrack;
        if (v.sounding()) mask |= 1u << local;
        if (v.startedAt() >= newest) {
            newest = v.startedAt(); phPad = local;
            ph = (float)(v.position() / (double)v.buffer()->frames);
        }
    }
    mPlayhead.store(ph, std::memory_order_relaxed);
    mTelPads.store(mask, std::memory_order_relaxed);
    mTelPlayPad.store(phPad, std::memory_order_relaxed);
    return;
}

// ------------------------------------------------------------------------------------------ MIDI out
// Everything here is a push onto a lock-free ring (no syscalls); the app's MIDI thread turns frames
// into timestamps with midiAnchor() and hands them to Android's MIDI service, which sends them on time.

void AudioEngine::midiPush(int64_t frame, uint8_t b0, uint8_t b1, uint8_t b2, uint8_t len) {
    if (mCapturing) return;                                 // an EXPORT renders silently to MIDI too
    MidiMsg m; m.frame = frame; m.len = len; m.b0 = b0; m.b1 = b1; m.b2 = b2;
    mMidiOut.push(m);                                       // full (no MIDI thread running): dropped
}

void AudioEngine::midiNote(int track, int note, bool on, float vel, int64_t frame) {
    if (track < 0 || track >= kTracks) return;
    const int ch = mMidiCh[(size_t)track];
    if (ch < 0 || note < 0) return;
    const TrackType type = mTrackType[(size_t)track];
    int n = note;
    if (type == TrackType::Sampler && note >= kKeysLow) { if (mKeysPad[(size_t)track] < 0) return; }   // KEYS: real pitches
    else if (type == TrackType::Sampler || type == TrackType::Drums) { if (note >= 16) return; n = mMidiMap[(size_t)track][(size_t)note]; }
    if (n > 127) return;
    if (on) {
        midiPush(frame, (uint8_t)(0x90 | ch), (uint8_t)n, (uint8_t)std::clamp((int)std::lround(vel * 127.f), 1, 127));
        // drum hits are one-shots here, so they get their own note-off a little later
        if (type == TrackType::Drums && mMidiOffCount < (int)mMidiOffs.size())
            mMidiOffs[(size_t)mMidiOffCount++] = MidiOff{frame + 4800, (uint8_t)ch, (uint8_t)n};
    } else if (type != TrackType::Drums) midiPush(frame, (uint8_t)(0x80 | ch), (uint8_t)n, 0);
}

void AudioEngine::midiChunk(int len, double tps) {
    const int start = mSeq.takeStart();                     // bar 1 began in this chunk (PLAY, or after a count-in)
    const bool stopped = mSeq.takeStop();
    if (stopped) {                                          // latched pads the pattern started stop with it; yours keep running
        const float sr = (float)mDeviceRate.load(std::memory_order_relaxed);
        for (auto& v : mVoices) if (v.active() && v.latched && v.fromSeq && !v.releasing()) v.release(sr);
    }
    if (mCapturing) return;
    for (int i = 0; i < mMidiOffCount;) {                   // pending drum note-offs
        if (mMidiOffs[(size_t)i].frame < mChunkFrame + len) {
            const MidiOff& o = mMidiOffs[(size_t)i];
            midiPush(std::max(o.frame, mChunkFrame), (uint8_t)(0x80 | o.ch), o.note, 0);
            mMidiOffs[(size_t)i] = mMidiOffs[(size_t)--mMidiOffCount];
        } else ++i;
    }
    if (!mMidiClock) return;
    if (stopped) midiPush(mChunkFrame, 0xFC, 0, 0, 1);
    // MIDI clock: 24 per quarter note = every 40 ticks, always running; START lines up with a clock
    double t = 0.0;
    if (start >= 0) { midiPush(mChunkFrame + start, 0xFA, 0, 0, 1); mClockToNext = 0.0; t = start * tps; }
    double next = t + mClockToNext;
    const double span = len * tps;
    while (next < span - 1e-9) {
        midiPush(mChunkFrame + std::clamp((int)std::floor(next / tps), 0, len - 1), 0xF8, 0, 0, 1);
        next += seq::kPpqn / 24.0;
    }
    mClockToNext = next - span;
}

// ---------------- Ableton Link ----------------
// Every block: follow the session's tempo, start on its bar line, and keep our bar phase on its phase.
// Small phase errors are pulled in by trimming the playback speed a little for a moment (no jump, no
// click); a big one (joining a session mid-bar) is one jump of the playhead.

void AudioEngine::linkLocalPlay(bool p) {
    auto* lk = mSyncSrc;
    if (!lk) { play(p); return; }
    const int64_t heard = lk->nowMicros() + mLinkLatencyUs.load(std::memory_order_relaxed);
    if (p) {
        if (mSeq.playing() || mLinkStartPending) return;
        // with others in the session, wait for its next bar line (like Live); alone, start now and make it bar 1
        if (mLinkPeersRT > 0) mLinkStartPending = true; else play(true);
        lk->commitPlaying(true, heard);
    } else {
        const bool was = mSeq.playing() || mLinkStartPending;
        mLinkStartPending = false;
        play(false);
        if (was) lk->commitPlaying(false, heard);
    }
}

void AudioEngine::linkBlock(float sr, int32_t n) {
    // the source: an outside MIDI clock (SYNC IN) while it's running, else the Link session
    linkc::Frame f;
    const int64_t lat = mLinkLatencyUs.load(std::memory_order_relaxed);
    linkc::Clock* lk = nullptr;
    int src = 0;
    if (n > 0 && mMidiFollow.enabled() && mMidiFollow.capture(mMidiFollow.nowMicros() + lat, f)) { lk = &mMidiFollow; src = 2; }
    else if (auto* l = mLink.load(std::memory_order_acquire); n > 0 && l && l->capture(l->nowMicros() + lat, f)) { lk = l; src = 1; }
    if (lk != mSyncSrc) mLinkSessionPlaying = f.playing && lk != nullptr && src == 1;   // a new source: its transport edge starts fresh
    mSyncSrc = lk;
    mTelSyncSrc.store(src, std::memory_order_relaxed);
    if (!lk) {
        if (mLinkOn) { mSeq.setRate(1.0); if (mLinkStartPending) { mLinkStartPending = false; play(true); } }
        mLinkOn = false;
        mTelLinkPeers.store(-1, std::memory_order_relaxed); mTelLinkWait.store(false, std::memory_order_relaxed);
        return;
    }
    mLinkOn = true;
    mLinkPeersRT = f.peers;
    const double Q = linkc::kQuantum;
    // the session's tempo is ours
    if (std::isfinite(f.tempo) && f.tempo >= 20.0 && f.tempo <= 999.0) {
        mLinkTempo = f.tempo;
        if (std::fabs(f.tempo - mSeq.bpm()) > 1e-4) mSeq.setTempo((float)f.tempo);
    }
    // start / stop shared with the session
    if (lk->startStopSync()) {
        if (f.playing && !mLinkSessionPlaying && !mSeq.playing()) mLinkStartPending = true;
        if (!f.playing && mLinkSessionPlaying && (mSeq.playing() || mLinkStartPending)) { mLinkStartPending = false; play(false); }
        mLinkSessionPlaying = f.playing;
    }
    double phase = std::fmod(f.beat, Q); if (phase < 0) phase += Q;
    const double beatsPerFrame = mSeq.bpm() / 60.0 / sr;
    // a waiting PLAY starts on the session's bar line (this block, if the line is within half a block);
    // with a song position (MIDI START / CONTINUE) at once: the lock below puts it on the right beat
    if (mLinkStartPending) {
        const double toLine = std::min(phase, Q - phase);
        if (f.absolute || toLine <= beatsPerFrame * n * 0.5) { mLinkStartPending = false; play(true); }
    }
    // phase lock (once bar 1 has started: not during a count-in)
    if (mSeq.playing() && mSeq.preroll() <= 0.0) {
        double d;
        if (f.absolute) {
            d = f.beat - mSeq.tick() / seq::kPpqn;                    // beat for beat: the song position
        } else {
            double ours = std::fmod(mSeq.tick() / seq::kPpqn, Q); if (ours < 0) ours += Q;
            d = phase - ours;
            if (d > Q / 2) d -= Q; else if (d < -Q / 2) d += Q;
        }
        if (std::fabs(d) > 0.25) {
            // too far to slide: jump (forward if going back would leave the pattern's start)
            if (d < 0 && mSeq.tick() + d * seq::kPpqn < mSeq.origin()) d += Q;
            mSeq.shift(d * seq::kPpqn);
            mSeq.setRate(1.0);
        } else {
            // close ~15 % of the gap per block: a few hundred ms to lock, inaudible
            const double blockBeats = beatsPerFrame * n;
            mSeq.setRate(1.0 + std::clamp(0.15 * d / std::max(blockBeats, 1e-6), -0.08, 0.08));
        }
    } else {
        mSeq.setRate(1.0);
    }
    mTelLinkPeers.store(f.peers, std::memory_order_relaxed);
    mTelLinkTempo.store((float)mLinkTempo, std::memory_order_relaxed);
    mTelLinkWait.store(mLinkStartPending, std::memory_order_relaxed);
}
