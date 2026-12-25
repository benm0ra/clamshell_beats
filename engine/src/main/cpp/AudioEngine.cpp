// SPDX-License-Identifier: GPL-3.0-or-later
#include "AudioEngine.h"
#include "LinkSync.h"
// AudioEngine, part 1 of 3: lifecycle, the main-thread API (each call pushes a Command), sample loading
// on the worker thread, polling. The audio thread is in AudioRender.cpp, the offline bounce in AudioExport.cpp.
#include "Decoder.h"
#include "LoopFinder.h"
#include "Stretch.h"
#include <android/log.h>
#include <unistd.h>
#include <algorithm>
#include <cmath>
#include <cstring>
#include <vector>
#include <climits>
#include <thread>

#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "ThorboxEngine", __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, "ThorboxEngine", __VA_ARGS__)

AudioEngine::AudioEngine() {
    for (auto& g : mScGain) g.store(1.f, std::memory_order_relaxed);
    mMidiCh.fill(-1);
    for (auto& m : mMidiMap) for (int i = 0; i < 16; ++i) m[(size_t)i] = (uint8_t)(36 + i);   // pads / slots from C1, MPC-style
    mWorker = std::thread([this] { workerLoop(); });
}

AudioEngine::~AudioEngine() {
    stop();
    mLink.store(nullptr, std::memory_order_release);
    mLinkSession.reset();                                   // stream closed: nobody renders any more
    for (int t = 0; t < seq::kTracks; ++t) delete mSeq.setPattern(t, nullptr);   // stream is closed: safe
    mSeq.commit(0, -1);                                                            // staged scene patterns too
    while (const seq::Pattern* p = mSeq.retired()) delete p;
    for (AudioEvent ev; mAudioEvents.pop(ev);) if (ev.type == AudioEventType::PatternReleased) delete static_cast<const seq::Pattern*>(ev.ptr);   // never polled
    { std::lock_guard<std::mutex> l(mJobMtx); mQuit = true; mStretchStop.store(true, std::memory_order_relaxed); }
    mJobCv.notify_all();
    if (mWorker.joinable()) mWorker.join();
}

// ================= Lifecycle =================

bool AudioEngine::openStream() {
    // Ask for the lowest-latency output the device will give, most demanding first, and keep the
    // first that lands on the exclusive (MMAP) fast path, else the one with the smallest burst.
    // Many Qualcomm devices only grant MMAP / FAST tracks for 16-bit at the native 48 kHz with
    // Usage::Game; Float + Media is the safe fallback (what earlier builds always used).
    struct Try { oboe::SharingMode share; oboe::AudioFormat fmt; oboe::Usage usage; const char* name; };
    const Try tries[] = {
        {oboe::SharingMode::Exclusive, oboe::AudioFormat::I16,   oboe::Usage::Game,  "exclusive i16 game"},
        {oboe::SharingMode::Exclusive, oboe::AudioFormat::Float, oboe::Usage::Game,  "exclusive float game"},
        {oboe::SharingMode::Shared,    oboe::AudioFormat::I16,   oboe::Usage::Game,  "shared i16 game"},
        {oboe::SharingMode::Exclusive, oboe::AudioFormat::Float, oboe::Usage::Media, "exclusive float media"},
    };
    std::shared_ptr<oboe::AudioStream> best;
    const char* bestName = "";
    for (const Try& t : tries) {
        oboe::AudioStreamBuilder b;
        b.setDirection(oboe::Direction::Output)
            ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
            ->setSharingMode(t.share)
            ->setFormat(t.fmt)
            ->setFormatConversionAllowed(false)
            ->setChannelCount(oboe::ChannelCount::Stereo)
            ->setSampleRate(48000)
            ->setSampleRateConversionQuality(oboe::SampleRateConversionQuality::None)
            ->setUsage(t.usage)
            ->setContentType(oboe::ContentType::Music)
            ->setDataCallback(this)
            ->setErrorCallback(this);
        if (mOutputDeviceId > 0) b.setDeviceId(mOutputDeviceId);
        std::shared_ptr<oboe::AudioStream> s;
        if (b.openStream(s) != oboe::Result::OK || !s) continue;
        LOGI("try %s: %d Hz, burst %d, sharing %s, format %s", t.name, s->getSampleRate(), s->getFramesPerBurst(),
             oboe::convertToText(s->getSharingMode()), oboe::convertToText(s->getFormat()));
        const bool fmtOk = s->getFormat() == oboe::AudioFormat::Float || s->getFormat() == oboe::AudioFormat::I16;
        if (!fmtOk) { s->close(); continue; }
        const bool better = !best || (s->getSharingMode() == oboe::SharingMode::Exclusive && best->getSharingMode() != oboe::SharingMode::Exclusive)
            || (s->getSharingMode() == best->getSharingMode() && s->getFramesPerBurst() < best->getFramesPerBurst());
        if (better) { if (best) best->close(); best = s; bestName = t.name; }
        else s->close();
        if (best && best->getSharingMode() == oboe::SharingMode::Exclusive) break;   // can't do better than MMAP
    }
    if (!best) { LOGW("openStream failed for every configuration"); return false; }
    mStream = best;
    mOutI16 = mStream->getFormat() == oboe::AudioFormat::I16;
    if (mOutI16 && mI16Scratch.size() < (size_t)kI16ScratchFrames * 2) mI16Scratch.assign((size_t)kI16ScratchFrames * 2, 0.f);

    // Start at the smallest buffer the device allows; the tuner adds a burst whenever it underruns.
    mStream->setBufferSizeInFrames(mStream->getFramesPerBurst());
    mTuner = std::make_unique<oboe::LatencyTuner>(*mStream);
    mTape.reset();
    mDeviceRate.store(mStream->getSampleRate());
    LOGI("stream open (%s): %d Hz, burst %d, buffer %d, sharing %s, api %s", bestName,
         mStream->getSampleRate(), mStream->getFramesPerBurst(), mStream->getBufferSizeInFrames(),
         oboe::convertToText(mStream->getSharingMode()), oboe::convertToText(mStream->getAudioApi()));

    oboe::Result r = mStream->requestStart();
    if (r != oboe::Result::OK) { LOGW("requestStart failed: %s", oboe::convertToText(r)); mStream->close(); mStream.reset(); mTuner.reset(); return false; }
    return true;
}

bool AudioEngine::start() {
    std::lock_guard<std::mutex> l(mStreamMtx);
    mWantRunning = true;
    if (mStream) return true;
    return openStream();
}

bool AudioEngine::setOutputDevice(int deviceId) {
    std::lock_guard<std::mutex> l(mStreamMtx);
    if (deviceId < 0) deviceId = 0;
    if (deviceId == mOutputDeviceId && mStream) return true;
    mOutputDeviceId = deviceId;
    if (!mWantRunning) return true;
    if (mStream) { mStream->stop(); mStream->close(); mStream.reset(); mTuner.reset(); }
    return openStream();
}

void AudioEngine::stop() {
    std::lock_guard<std::mutex> l(mStreamMtx);
    mWantRunning = false;
    if (mStream) { mStream->stop(); mStream->close(); mStream.reset(); mTuner.reset(); }
}

void AudioEngine::onErrorAfterClose(oboe::AudioStream* stream, oboe::Result error) {
    // Called on an Oboe-owned thread (not the audio callback), so reopening here is allowed.
    // Typical cause: headphones plugged/unplugged → ErrorDisconnected.
    LOGW("stream closed with error %s", oboe::convertToText(error));
    // try_lock: if start()/stop() is mid-flight on the main thread it owns the stream's fate;
    // blocking here could deadlock against Oboe's close().
    std::unique_lock<std::mutex> l(mStreamMtx, std::try_to_lock);
    if (!l.owns_lock() || mStream.get() != stream) return;
    mStream.reset();
    if (mWantRunning) { LOGI("reopening stream"); openStream(); }
}

// ================= Real-time control (main thread) =================
// All of these only push a POD command. They never block and never allocate.

bool AudioEngine::noteOn(int pad, float velocity) {
    if (pad < 0 || pad >= kMaxPads) return false;
    return mCmds.push({CmdType::NoteOn, pad, 0, std::clamp(velocity, 0.f, 1.f), nullptr});
}
bool AudioEngine::noteOff(int pad) {
    if (pad < 0 || pad >= kMaxPads) return false;
    return mCmds.push({CmdType::NoteOff, pad, 0, 0.f, nullptr});
}
bool AudioEngine::setPitch(int pad, int semis, float cents) {
    if (pad < 0 || pad >= kMaxPads) return false;
    return mCmds.push({CmdType::SetPitch, pad, semis, cents, nullptr});
}
bool AudioEngine::setPlayMode(int pad, int mode) {
    if (pad < 0 || pad >= kMaxPads || mode < 0 || mode > 2) return false;
    return mCmds.push({CmdType::SetPlayMode, pad, mode, 0.f, nullptr});
}
static inline bool validTrack(int t) { return t >= 0 && t < seq::kTracks; }
bool AudioEngine::synthNoteOn(int track, int note, float vel) {
    if (!validTrack(track) || note < 0 || note > 127) return false;
    return mCmds.push({CmdType::SynthNoteOn, track, note, std::clamp(vel, 0.f, 1.f), nullptr});
}
bool AudioEngine::synthNoteOff(int track, int note) {
    if (!validTrack(track) || note < 0 || note > 127) return false;
    return mCmds.push({CmdType::SynthNoteOff, track, note, 0.f, nullptr});
}
bool AudioEngine::synthParam(int track, int id, float value) {
    if (!validTrack(track) || id < 0 || id >= synth::kParamCount) return false;
    return mCmds.push({CmdType::SynthParam, track, id, value, nullptr});
}
bool AudioEngine::synthAllOff(int track) { return validTrack(track) && mCmds.push({CmdType::SynthAllOff, track, 0, 0.f, nullptr}); }
bool AudioEngine::setTrackType(int track, int type) {
    if (!validTrack(track) || type < 0 || type > 3) return false;
    return mCmds.push({CmdType::SetTrackType, track, type});
}
bool AudioEngine::setFocus(int track) { return validTrack(track) && mCmds.push({CmdType::SetFocus, track}); }
void AudioEngine::getMeters(float* out) {
    for (int i = 0; i < 2 * kStrips + 2; ++i) out[i] = mMeters[i].exchange(0.f, std::memory_order_relaxed);
    for (int k = 0; k < kStrips; ++k) out[2 * kStrips + 2 + k] = mScGain[k].exchange(1.f, std::memory_order_relaxed);
}

bool AudioEngine::setTempo(float bpm) { return mCmds.push({CmdType::SetTempo, 0, 0, std::clamp(bpm, 30.f, 300.f)}); }
bool AudioEngine::setSwing(float a, int grid) {
    return mCmds.push({CmdType::SetSwing, 0, grid == 480 ? 480 : 240, std::clamp(a, 0.5f, 0.75f)});
}
bool AudioEngine::setPlaying(bool on) { return mCmds.push({CmdType::SetPlaying, 0, on ? 1 : 0}); }
bool AudioEngine::setRecording(bool on) { return mCmds.push({CmdType::SetRecording, 0, on ? 1 : 0}); }
bool AudioEngine::setMetronome(bool on) { return mCmds.push({CmdType::SetMetronome, 0, on ? 1 : 0}); }
bool AudioEngine::setClick(int param, float v) { return param >= 0 && param <= 2 && std::isfinite(v) && mCmds.push({CmdType::SetClick, 0, param, v}); }
bool AudioEngine::setCountIn(float ticks) { return std::isfinite(ticks) && mCmds.push({CmdType::SetCountIn, 0, 0, std::clamp(ticks, 0.f, 4.f * 4 * seq::kPpqn)}); }
bool AudioEngine::setMidiOut(int track, int ch) { return validTrack(track) && mCmds.push({CmdType::SetMidiOut, track, std::clamp(ch, -1, 15)}); }
bool AudioEngine::setMidiMap(int track, int note, int midiNote) {
    return validTrack(track) && note >= 0 && note < 16 && midiNote >= 0 && midiNote <= 127 && mCmds.push({CmdType::SetMidiMap, track, note, 0.f, nullptr, nullptr, midiNote});
}
bool AudioEngine::setMidiClock(bool on) { return mCmds.push({CmdType::SetMidiClock, 0, on ? 1 : 0}); }
int AudioEngine::pollMidi(int64_t* out, int max) {
    int n = 0; MidiMsg m;
    while (n < max && mMidiOut.pop(m)) {
        out[3 * n] = m.frame; out[3 * n + 1] = m.len; out[3 * n + 2] = m.b0 | (m.b1 << 8) | (m.b2 << 16);
        ++n;
    }
    return n;
}
void AudioEngine::midiAnchor(int64_t* out) {
    // the two halves are written separately; re-read until they belong together
    int64_t f, t;
    do { t = mAnchorNanos.load(std::memory_order_acquire); f = mAnchorFrame.load(std::memory_order_acquire); }
    while (t != mAnchorNanos.load(std::memory_order_acquire));
    out[0] = f; out[1] = t; out[2] = mDeviceRate.load(std::memory_order_relaxed);
}
bool AudioEngine::queuePattern(int track, seq::Pattern* owned) {
    if (track < 0 || track >= seq::kTracks) { delete owned; return false; }
    Command c{CmdType::QueuePattern, track};
    c.ptr = owned;
    if (!mCmds.push(c)) { delete owned; return false; }
    return true;
}
bool AudioEngine::commitScene(int loopTicks, int tag) {
    if (loopTicks < 0 || loopTicks > 64 * 4 * seq::kPpqn) return false;
    Command c{CmdType::CommitScene, 0, loopTicks}; c.i1 = tag;
    return mCmds.push(c);
}
// ---- LIVE ----
bool AudioEngine::launchScene(int line, int tag, int mode, float fromBars, uint32_t cut) {
    if (line < -1 || line > 1100 * 4 * seq::kPpqn || tag < 0 || mode < 0 || mode > 3 || !(fromBars >= 0.f && fromBars < 64.f)) return false;
    Command c{CmdType::LaunchScene, mode, line, fromBars}; c.i1 = tag; c.f1 = (float)(cut & live::kAll);
    return mCmds.push(c);
}
bool AudioEngine::stageLevel(int strip, float volDb, float pan) {
    if (strip < 0 || strip >= kStrips || !std::isfinite(volDb) || !std::isfinite(pan)) return false;
    Command c{CmdType::StageLevel, strip, 0, volDb}; c.f1 = pan;
    return mCmds.push(c);
}
bool AudioEngine::queueMix(int line, uint32_t mutes, uint32_t solos, bool levels) {
    if (line < -2 || line > 64 * 4 * seq::kPpqn) return false;
    Command c{CmdType::QueueMix, 0, line}; c.i1 = (int32_t)((mutes & live::kAll) | (solos & live::kAll) << 8 | (levels ? 1u << 16 : 0u));
    return mCmds.push(c);
}
bool AudioEngine::liveDrop(uint32_t cut, int line, int grace) {
    if (line < -1 || line > 64 * 4 * seq::kPpqn) return false;
    Command c{CmdType::LiveDrop, (int32_t)(cut & live::kAll), line}; c.i1 = std::clamp(grace, 0, 480);
    return mCmds.push(c);
}
bool AudioEngine::liveBuild(int bars, int parts) {
    if (bars < 0 || bars > 16) return false;
    Command c{CmdType::LiveBuild, 0, bars}; c.i1 = parts;
    return mCmds.push(c);
}
bool AudioEngine::liveBuildHand(float amount, int parts) {
    if (!std::isfinite(amount)) return false;
    Command c{CmdType::LiveBuildHand, 0, 0, std::clamp(amount, 0.f, 1.f)}; c.i1 = parts;
    return mCmds.push(c);
}
bool AudioEngine::liveRoll(int ticks) { return mCmds.push({CmdType::LiveRoll, 0, ticks}); }
bool AudioEngine::liveFill(bool on, uint32_t drums, int track, int note) {
    if (track < -1 || track >= seq::kTracks || note < -1 || note > 127) return false;
    Command c{CmdType::LiveFill, track, note, on ? 1.f : 0.f}; c.i1 = (int32_t)(drums & live::kAll);
    return mCmds.push(c);
}
void AudioEngine::getLive(double* out) { for (int i = 0; i < kLiveTel; ++i) out[i] = mTelLive[(size_t)i].load(std::memory_order_relaxed); }

void AudioEngine::freeRetired() {
    while (const seq::Pattern* p = mSeq.retired()) { AudioEvent e; e.type = AudioEventType::PatternReleased; e.ptr = p; mAudioEvents.push(e); }
}
bool AudioEngine::setPattern(int track, seq::Pattern* owned) {
    if (!owned) return false;
    if (track < 0 || track >= seq::kTracks) { delete owned; return false; }
    Command c{CmdType::SetPattern, track};
    c.ptr = owned;
    if (!mCmds.push(c)) { delete owned; return false; }
    return true;
}
bool AudioEngine::repeatOn(int track, int note, int rate, float vel) {
    if (track < 0 || track >= seq::kTracks || note < 0 || note > 127) return false;
    Command c{CmdType::RepeatOn, track, note, std::clamp(vel, 0.f, 1.f)};
    c.i1 = std::clamp(rate, 40, 1920);
    return mCmds.push(c);
}
bool AudioEngine::performConfig(int mode, int rate, float spreadMs) {
    if (mode < 0 || mode >= seq::kPerfModes || !std::isfinite(spreadMs)) return false;
    Command c{CmdType::PerformConfig, 0, mode, std::clamp(spreadMs, 0.f, 250.f)};
    c.i1 = std::clamp(rate, 40, 1920);
    return mCmds.push(c);
}
bool AudioEngine::performOn(int track, const int* notes, int n, int bass, float vel) {
    if (track < 0 || track >= seq::kTracks || n < 0 || n > seq::kPerfNotes || !std::isfinite(vel)) return false;
    uint32_t a = 0xFFFFFFFFu, b = 0xFFFFFFFFu;
    for (int i = 0; i < n; ++i) {
        const uint32_t v = (notes[i] >= 0 && notes[i] < 128) ? (uint32_t)notes[i] : 0xFFu;
        if (i < 4) a = (a & ~(0xFFu << (8 * i))) | (v << (8 * i));
        else b = (b & ~(0xFFu << (8 * (i - 4)))) | (v << (8 * (i - 4)));
    }
    const uint32_t bv = (bass >= 0 && bass < 128) ? (uint32_t)bass : 0xFFu;
    b = (b & 0x00FFFFFFu) | (bv << 24);
    Command c{CmdType::PerformOn, track, (int32_t)a, std::clamp(vel, 0.f, 1.f)};
    c.i1 = (int32_t)b;
    return mCmds.push(c);
}
bool AudioEngine::performOff(int track) {
    if (track < 0 || track >= seq::kTracks) return false;
    return mCmds.push({CmdType::PerformOff, track});
}
bool AudioEngine::repeatOff(int track, int note) { return mCmds.push({CmdType::RepeatOff, track, note}); }
bool AudioEngine::repeatVelocity(float v) { return mCmds.push({CmdType::RepeatVelocity, 0, 0, std::clamp(v, 0.f, 1.f)}); }
bool AudioEngine::setChannel(int strip, int param, float value) {
    if (strip < 0 || strip > kStrips || param < 0) return false;
    // range checks here, so bad values never reach the audio thread
    if (param >= (int)ChannelParam::EqBandEnd) return false;
    if (param >= (int)ChannelParam::EqBandBase) {
        eq::Settings probe;
        if (!eq::setBand(probe, param - (int)ChannelParam::EqBandBase, value)) return false;
    } else if (param >= (int)ChannelParam::LimBase) {
        master::LimSettings probe;
        if (strip != kStrips || !master::set(probe, param - (int)ChannelParam::LimBase, value)) return false;
    } else if (param >= (int)ChannelParam::GlueBase) {
        master::GlueSettings probe;
        if (strip != kStrips || !master::set(probe, param - (int)ChannelParam::GlueBase, value)) return false;
    } else if (param >= (int)ChannelParam::EqBase) {
        eq::Settings probe;
        if (!eq::set(probe, param - (int)ChannelParam::EqBase, value)) return false;
    } else if (param > 6 || (strip == kStrips && param != (int)ChannelParam::VolumeDb)) return false;
    return mCmds.push({CmdType::SetChannel, strip, param, value});
}

bool AudioEngine::fxOn(int id, float x, float y) {
    if (id < 0 || id >= fx::kCount) return false;
    Command c{CmdType::FxOn, 0, id, std::clamp(x, 0.f, 1.f)}; c.f1 = std::clamp(y, 0.f, 1.f);
    return mCmds.push(c);
}
bool AudioEngine::fxMove(int id, float x, float y) {
    if (id < 0 || id >= fx::kCount) return false;
    Command c{CmdType::FxMove, 0, id, std::clamp(x, 0.f, 1.f)}; c.f1 = std::clamp(y, 0.f, 1.f);
    return mCmds.push(c);
}
bool AudioEngine::fxOff(int id) { return id >= 0 && id < fx::kCount && mCmds.push({CmdType::FxOff, 0, id}); }
bool AudioEngine::fxAllOff() { return mCmds.push({CmdType::FxAllOff}); }
bool AudioEngine::fxTarget(int id, int track) {
    if (id < 0 || id >= fx::kCount || track < -1 || track >= kTracks) return false;
    if (track >= 0 && !mTrackFxOwned[track]) {
        mTrackFxOwned[track] = std::make_unique<fx::MasterFx>();          // its rings are allocated here, not on the audio thread
        Command c{CmdType::SetFxChain, track}; c.ptr = mTrackFxOwned[track].get();
        if (!mCmds.push(c)) return false;
    }
    Command c{CmdType::SetFxTarget, 0, id}; c.i1 = track;
    return mCmds.push(c);
}
bool AudioEngine::soundOff() { return mCmds.push({CmdType::SoundOff}); }

int AudioEngine::pollRecord(double* out) {
    if (mRecQueue.empty()) return 0;
    const Rec r = mRecQueue.front();
    mRecQueue.pop_front();
    out[0] = r.track; out[1] = r.note; out[2] = r.vel; out[3] = r.tick;
    return r.type;
}

void AudioEngine::getTransport(double* out) {
    out[0] = mTelTick.load(std::memory_order_relaxed);
    const int f = mTelFlags.load(std::memory_order_relaxed);
    out[1] = f & 1; out[2] = (f >> 1) & 1; out[11] = (f >> 2) & 1;
    out[3] = mTelBpm.load(std::memory_order_relaxed);
    for (int i = 0; i < 6; ++i) out[4 + i] = 0;   // meters moved to getMeters()
    out[4] = mTelQueueTag.load(std::memory_order_relaxed);   // scene queued to change (-1 none)
    out[5] = mTelQueueAt.load(std::memory_order_relaxed);    // … at this tick
    out[10] = mTelSwing.load(std::memory_order_relaxed);
    out[12] = mTelFx.load(std::memory_order_relaxed);
    out[13] = (double)mTelPads.load(std::memory_order_relaxed);
    out[14] = mTelPlayPad.load(std::memory_order_relaxed);
    out[15] = mTelEchoTail.load(std::memory_order_relaxed);   // FX tails (echo / reverb) for the pads

    out[16] = mTelOrigin.load(std::memory_order_relaxed);    // the current scene started at this tick
    out[17] = mTelScene.load(std::memory_order_relaxed);     // … and this is its tag
    out[18] = (double)mTelDrums.load(std::memory_order_relaxed);
    out[19] = mTelRevTail.load(std::memory_order_relaxed);
    out[20] = mTelPreroll.load(std::memory_order_relaxed);   // count-in ticks still to go (0 = none / done)
    out[21] = mTelLinkPeers.load(std::memory_order_relaxed);  // Link: other apps (-1 = Link off)
    out[22] = mTelLinkTempo.load(std::memory_order_relaxed);  // … the session's tempo
    out[23] = mTelLinkWait.load(std::memory_order_relaxed) ? 1 : 0;   // … PLAY waiting for the session's next bar
    out[24] = mTelSyncSrc.load(std::memory_order_relaxed);   // what [21..23] are about: 0 nothing, 1 Link, 2 MIDI clock (SYNC IN)
}

void AudioEngine::getLoad(float* out2) {
    out2[0] = mLoadAvg.load(std::memory_order_relaxed);
    out2[1] = mLoadPeak.exchange(0.f, std::memory_order_relaxed);
}

static Command midiSyncCmd(int kind, int64_t ns, int32_t value) {
    Command c{CmdType::MidiSync, (int32_t)(ns >> 32), kind};
    c.i1 = (kind == 0) ? (int32_t)(uint32_t)(ns & 0xffffffffLL) : value;
    return c;
}
bool AudioEngine::synthBend(int track, float semis) {
    if (!validTrack(track) || !std::isfinite(semis)) return false;
    return mCmds.push({CmdType::SynthBend, track, 0, std::clamp(semis, -24.f, 24.f)});
}
bool AudioEngine::midiSyncEnable(bool on) { return mCmds.push(midiSyncCmd(5, 0, on ? 1 : 0)); }
bool AudioEngine::midiSyncPulse(int64_t ns) { return ns > 0 && mCmds.push(midiSyncCmd(0, ns, 0)); }
bool AudioEngine::midiSyncTransport(int kind) { return kind >= 1 && kind <= 3 && mCmds.push(midiSyncCmd(kind, 0, 0)); }
bool AudioEngine::midiSyncSongPosition(int sixteenths) { return sixteenths >= 0 && sixteenths < 16384 && mCmds.push(midiSyncCmd(4, 0, sixteenths)); }

void AudioEngine::linkEnable(bool on) {
    if (on && !mLinkSession) mLinkSession = std::make_unique<LinkSync>(mTelBpm.load(std::memory_order_relaxed));
    if (!mLinkSession) return;
    mLinkSession->enable(on);
    linkRefreshLatency();
    mLink.store(mLinkSession.get(), std::memory_order_release);
}

void AudioEngine::linkStartStop(bool on) {
    if (!mLinkSession) mLinkSession = std::make_unique<LinkSync>(mTelBpm.load(std::memory_order_relaxed));
    mLinkSession->setStartStopSync(on);
}

int AudioEngine::linkPeers() const { return mLinkSession && mLinkSession->enabled() ? mLinkSession->peers() : -1; }

void AudioEngine::linkRefreshLatency() {
    std::lock_guard<std::mutex> l(mStreamMtx);
    if (!mStream) return;
    auto lat = mStream->calculateLatencyMillis();
    if (lat && lat.value() >= 0.0 && lat.value() < 1000.0) mLinkLatencyUs.store((int64_t)(lat.value() * 1000.0), std::memory_order_relaxed);
}

bool AudioEngine::drumTrigger(int track, int slot, float vel) {
    if (!validTrack(track) || slot < 0 || slot >= drums::kSlots) return false;
    Command c{CmdType::DrumTrigger, slot, 0, std::clamp(vel, 0.f, 1.f)}; c.i1 = track;
    return mCmds.push(c);
}
bool AudioEngine::drumParam(int track, int slot, int id, float v) {
    if (!validTrack(track) || !std::isfinite(v)) return false;
    const bool bus = slot == drums::kBusSlot && id >= 0 && id < drums::kBusParamCount;
    if (!bus && (slot < 0 || slot >= drums::kSlots || id < 0 || id >= drums::kParamCount)) return false;
    Command c{CmdType::DrumParam, slot, id, v}; c.i1 = track;
    return mCmds.push(c);
}
void AudioEngine::getDrumTelemetry(int track, float* levels, int32_t* hits) {
    if (!validTrack(track)) return;
    for (int s = 0; s < drums::kSlots; ++s) {
        levels[s] = mDrumLevel[track * drums::kSlots + s].load(std::memory_order_relaxed);
        hits[s] = mDrumHits[track * drums::kSlots + s].load(std::memory_order_relaxed);
    }
}

bool AudioEngine::setPadRegion(int pad, int64_t s, int64_t e) {
    if (pad < 0 || pad >= kMaxPads || s < 0 || s > INT32_MAX || e > INT32_MAX) return false;
    Command c{CmdType::SetPadRegion, pad, (int32_t)s}; c.i1 = (int32_t)e;
    return mCmds.push(c);
}
bool AudioEngine::setPadParam(int pad, int param, float v) {
    if (pad < 0 || pad >= kMaxPads || param < 0 || param > (int)PadParam::KeepLength || !std::isfinite(v)) return false;
    return mCmds.push({CmdType::SetPadParam, pad, param, v});
}
bool AudioEngine::setDuck(int param, float v) {
    if (param < 0 || param >= duck::kCount || !std::isfinite(v)) return false;
    return mCmds.push({CmdType::SetDuck, 0, param, v});
}
void AudioEngine::getDuck(float* out) {
    out[0] = mDuckGrMax.exchange(0.f, std::memory_order_relaxed);
    out[1] = mDuckGrNow.load(std::memory_order_relaxed);
    out[2] = mDuckKeyPk.exchange(0.f, std::memory_order_relaxed);
    out[3] = (float)mDuckTrig.load(std::memory_order_relaxed);
}
bool AudioEngine::stopPads(int track) {
    if (track < -1 || track >= kTracks) return false;
    return mCmds.push({CmdType::StopPads, track, 0, 0.f});
}
bool AudioEngine::setPadGain(int pad, float g) {
    if (pad < 0 || pad >= kMaxPads) return false;
    return mCmds.push({CmdType::SetPadGain, pad, 0, std::clamp(g, 0.f, 16.f)});
}

int AudioEngine::transients(int sampleId, float sensitivity, int maxSlices, int64_t* out) {
    std::shared_ptr<SampleBuffer> buf;
    { std::lock_guard<std::mutex> l(mRegMtx); auto it = mRegistry.find(sampleId); if (it == mRegistry.end()) return 0; buf = it->second.buf; }
    return detectTransients(buf->data.data(), buf->frames, buf->channels, buf->sampleRate, sensitivity, maxSlices, out);
}

bool AudioEngine::setMasterGainDb(float db) {
    return mCmds.push({CmdType::SetMasterGain, 0, 0, std::pow(10.f, db / 20.f), nullptr});
}

// ================= Sample management =================

void AudioEngine::loadSampleAsync(int fd, int requestId) {
    // Every load asked for is made: a project opens with up to eight at once, STEMS sends four. Whoever asks for another
    // sample on the same track cancels the one it replaces ([cancelLoad]); the engine can't tell which those are.
    { std::lock_guard<std::mutex> l(mJobMtx); mJobs.push_back({fd, requestId}); }
    mJobCv.notify_one();
}

/** Stop a load: one still waiting leaves the queue, the one being decoded stops. Either is answered with kErrCancelled. */
void AudioEngine::cancelLoad(int requestId) {
    bool waiting = false;
    {
        std::lock_guard<std::mutex> l(mJobMtx);
        for (auto it = mJobs.begin(); it != mJobs.end() && !waiting;) {
            if (it->srcSample <= 0 && it->requestId == requestId) { if (it->fd >= 0) close(it->fd); it = mJobs.erase(it); waiting = true; } else ++it;
        }
    }
    if (!waiting) { mCancelReq.store(requestId, std::memory_order_relaxed); return; }
    WorkerResult r; r.requestId = requestId; r.error = kErrCancelled;
    std::lock_guard<std::mutex> l(mResultMtx);
    mResults.push_back(r);
}

void AudioEngine::stretchSampleAsync(int sampleId, double tempo, double semis, int requestId, int64_t cropStart, int64_t cropEnd, int algo, float formant) {
    std::vector<int> dropped;
    {
        std::lock_guard<std::mutex> l(mJobMtx);
        // A whole-sample render replaces an older one of the same sample: turning the tempo or key asks for a new one at
        // every step, and only the last is wanted. Slices (WARP) are never replaced: two pads can share a slice and
        // differ in pitch. Each request still gets its answer; a replaced one fails with kErrCancelled.
        if (cropEnd <= cropStart) {
            for (auto it = mJobs.begin(); it != mJobs.end();) {
                if (it->srcSample == sampleId && it->cropEnd <= it->cropStart) { dropped.push_back(it->requestId); it = mJobs.erase(it); } else ++it;
            }
            if (mStretchWhole == sampleId) mStretchStop.store(true, std::memory_order_relaxed);
        }
        mJobs.push_back(Job{-1, requestId, sampleId, tempo, semis, cropStart, cropEnd, algo, formant});
    }
    mJobCv.notify_one();
    if (!dropped.empty()) {
        std::lock_guard<std::mutex> l(mResultMtx);
        for (int id : dropped) { WorkerResult r; r.requestId = id; r.error = kErrCancelled; mResults.push_back(r); }
    }
}

bool AudioEngine::setKeysPad(int track, int pad) {
    if (track < 0 || track >= kTracks || pad < -1 || pad >= kPreviewPad) return false;
    return mCmds.push({CmdType::SetKeysPad, track, pad});
}
bool AudioEngine::samplerKey(int track, int note, float velocity) {
    if (track < 0 || track >= kTracks || note < kKeysLow || note > 127 || !std::isfinite(velocity)) return false;
    return mCmds.push({CmdType::SamplerKey, track, note, std::clamp(velocity, 0.f, 1.f)});
}
float AudioEngine::findLoop(int sampleId, int64_t start, int64_t end, int64_t* out) {
    std::shared_ptr<SampleBuffer> buf;                      // held while we search, without the registry lock
    { std::lock_guard<std::mutex> l(mRegMtx); auto it = mRegistry.find(sampleId); if (it == mRegistry.end()) return -1.f; buf = it->second.buf; }
    if (!buf || !out) return -1.f;
    const loopfinder::Loop r = loopfinder::find(buf->data.data(), buf->frames, buf->channels, buf->sampleRate, start, end);
    if (r.score < 0.f) return -1.f;
    out[0] = r.start; out[1] = r.end;
    return r.score;
}

void AudioEngine::workerLoop() {
    struct JvmThread {
        JvmThread() { if (sThreadAttach) sThreadAttach(); }
        ~JvmThread() { if (sThreadDetach) sThreadDetach(); }
    } jvm;
    for (;;) {
        Job job{};
        {
            std::unique_lock<std::mutex> l(mJobMtx);
            mJobCv.wait(l, [this] { return mQuit || !mJobs.empty(); });
            if (mQuit) {                                    // close any fds we still own
                for (auto& j : mJobs) if (j.fd >= 0) close(j.fd);
                mJobs.clear();
                return;
            }
            job = mJobs.front();
            mJobs.pop_front();
            mStretchWhole = job.srcSample > 0 && job.cropEnd <= job.cropStart ? job.srcSample : 0;
            mStretchStop.store(false, std::memory_order_relaxed);
        }

        WorkerResult res;
        res.requestId = job.requestId;
        const char* err = nullptr;
        std::unique_ptr<SampleBuffer> decoded;
        bool analyse = true;
        if (job.srcSample > 0) {                            // stretch job: render from the source buffer
            std::shared_ptr<SampleBuffer> src;
            { std::lock_guard<std::mutex> l(mRegMtx); auto it = mRegistry.find(job.srcSample); if (it != mRegistry.end()) src = it->second.buf; }
            if (src) {
                decoded = std::make_unique<SampleBuffer>();
                decoded->sampleRate = src->sampleRate; decoded->channels = src->channels;
                const auto algo = (stretch::Algo)std::clamp(job.algo, 0, (int)stretch::Algo::Texture);
                const stretch::Cancel stop{[](void* f) { return static_cast<std::atomic<bool>*>(f)->load(std::memory_order_relaxed); }, &mStretchStop};
                if (job.cropEnd > job.cropStart && job.cropStart >= 0 && job.cropEnd <= src->frames) {
                    // one slice only (per-pad WARP): stretch just [cropStart, cropEnd)
                    const auto ch = (int64_t)src->channels;
                    std::vector<float> part(src->data.begin() + (ptrdiff_t)(job.cropStart * ch), src->data.begin() + (ptrdiff_t)(job.cropEnd * ch));
                    decoded->data = stretch::process(part, src->channels, src->sampleRate, job.tempo, job.semis, algo, job.formant, stop);
                } else {
                    decoded->data = stretch::process(src->data, src->channels, src->sampleRate, job.tempo, job.semis, algo, job.formant, stop);
                }
                decoded->frames = (int64_t)(decoded->data.size() / src->channels);
                analyse = false;                            // the UI derives key/BPM from the original
                if (decoded->frames == 0) { decoded.reset(); err = "cancelled"; }   // a newer render took its place
            }
        } else {
            mProgFrac.store(0.f); mProgStage.store(1); mProgReq.store(job.requestId);
            DecodeProgress prog;
            const int req = job.requestId;
            prog.report = [this, req](float f) { mProgFrac.store(f, std::memory_order_relaxed); return mCancelReq.load(std::memory_order_relaxed) != req; };
            decoded = decodeAudioFd(job.fd, &err, &prog);   // closes fd
            res.truncated = prog.truncated;
            res.sourceSeconds = prog.sourceSeconds;
            if (decoded && analyse) { mProgStage.store(2); mProgFrac.store(-1.f); }
        }
        if (decoded) {
            if (analyse) res.analysis = analyzeAudio(decoded->data.data(), decoded->frames, decoded->channels, decoded->sampleRate);
            res.frames = decoded->frames;
            res.sampleRate = decoded->sampleRate;
            res.channels = decoded->channels;
            std::lock_guard<std::mutex> l(mRegMtx);
            // Take the id BEFORE moving the buffer. In `mRegistry[decoded->id] = Entry{move(decoded)}` C++17
            // evaluates the right side first, so decoded is already null when the key is read: a
            // guaranteed null dereference, which the optimiser turned into a crash on every sample load.
            const int id = mNextSampleId++;
            decoded->id = id;
            res.sampleId = id;
            mRegistry[id] = RegistryEntry{std::shared_ptr<SampleBuffer>(std::move(decoded)), 0, false};
        }
        else res.error = decodeErrorCode(err);
        if (job.srcSample <= 0 && mProgReq.load() == job.requestId) { mProgStage.store(0); mProgReq.store(0); mProgFrac.store(-1.f); }
        std::lock_guard<std::mutex> l(mResultMtx);
        mResults.push_back(res);
    }
}

bool AudioEngine::assignSample(int pad, int sampleId) {
    if (pad < 0 || pad >= kMaxPads) return false;
    const SampleBuffer* raw = nullptr;
    std::lock_guard<std::mutex> l(mRegMtx);
    if (sampleId != 0) {
        auto it = mRegistry.find(sampleId);
        if (it == mRegistry.end() || it->second.pendingDelete) return false;
        raw = it->second.buf.get();
        it->second.audioRefs++;   // held until the audio thread reports BufferReleased
    }
    if (!mCmds.push({CmdType::AssignSample, pad, 0, 0.f, raw})) {
        if (sampleId != 0) mRegistry[sampleId].audioRefs--;
        return false;
    }
    return true;
}

void AudioEngine::unloadSample(int sampleId) {
    std::lock_guard<std::mutex> l(mRegMtx);
    auto it = mRegistry.find(sampleId);
    if (it == mRegistry.end()) return;
    if (it->second.audioRefs == 0) mRegistry.erase(it);   // freed here, on the main thread
    else it->second.pendingDelete = true;                 // freed when the audio thread lets go
}

void AudioEngine::releaseRef(int sampleId) {
    std::lock_guard<std::mutex> l(mRegMtx);
    auto it = mRegistry.find(sampleId);
    if (it == mRegistry.end()) return;
    if (--it->second.audioRefs <= 0 && it->second.pendingDelete) mRegistry.erase(it);
}

// ================= Polling =================

int AudioEngine::pollEvent(double* out) {
    AudioEvent ev;
    while (mAudioEvents.pop(ev)) {
        switch (ev.type) {
            case AudioEventType::BufferReleased: releaseRef(ev.i0); break;
            case AudioEventType::PatternReleased: delete static_cast<const seq::Pattern*>(ev.ptr); break;
            case AudioEventType::NoteRecorded:
                if (mRecQueue.size() < 4096) mRecQueue.push_back({1, ev.i0, ev.i1, ev.f0, ev.tick});
                break;
            case AudioEventType::NoteReleased:
                if (mRecQueue.size() < 4096) mRecQueue.push_back({2, ev.i0, ev.i1, 0.f, ev.tick});
                break;
        }
    }
    std::lock_guard<std::mutex> l(mResultMtx);
    if (mResults.empty()) return 0;
    WorkerResult r = mResults.front();
    mResults.pop_front();
    out[0] = r.requestId;
    out[1] = r.sampleId != 0 ? r.sampleId : r.error;   // a failure carries its DecodeError here
    out[2] = (double)r.frames;
    out[3] = r.sampleRate;
    out[4] = r.channels;
    out[5] = r.analysis.keyRoot;
    out[6] = r.analysis.keyMode;
    out[7] = r.analysis.keyConfidence;
    out[8] = r.analysis.bpm;
    out[9] = r.analysis.bpmConfidence;
    out[10] = r.truncated ? 1.0 : 0.0;
    out[11] = r.sourceSeconds;
    return r.sampleId != 0 ? 1 : 2;
}

bool AudioEngine::getPeaks(int sampleId, int buckets, float* out) {
    std::shared_ptr<SampleBuffer> buf;
    {
        std::lock_guard<std::mutex> l(mRegMtx);
        auto it = mRegistry.find(sampleId);
        if (it == mRegistry.end()) return false;
        buf = it->second.buf;                  // keep it alive while we read, without holding the lock
    }
    if (buckets <= 0 || buf->frames <= 0) return false;
    for (int b = 0; b < buckets; ++b) {
        const int64_t a = buf->frames * b / buckets;
        const int64_t e = std::max(a + 1, buf->frames * (b + 1) / buckets);
        float mn = 0.f, mx = 0.f;
        for (int64_t f = a; f < e && f < buf->frames; ++f) {
            float s = 0.f;
            for (int c = 0; c < buf->channels; ++c) s += buf->at(c, f);
            s /= (float)buf->channels;
            mn = std::min(mn, s); mx = std::max(mx, s);
        }
        out[2 * b] = mn; out[2 * b + 1] = mx;
    }
    return true;
}

// [min, max, rms] per bucket of the mono mix: the waveform view draws the peaks as the outline
// and the RMS as the solid body (what you hear as loudness).
bool AudioEngine::getWave(int sampleId, int buckets, float* out, int64_t from, int64_t to) {
    std::shared_ptr<SampleBuffer> buf;
    {
        std::lock_guard<std::mutex> l(mRegMtx);
        auto it = mRegistry.find(sampleId);
        if (it == mRegistry.end()) return false;
        buf = it->second.buf;
    }
    if (buckets <= 0 || buf->frames <= 0) return false;
    if (to < 0 || to > buf->frames) to = buf->frames;
    from = std::clamp<int64_t>(from, 0, std::max<int64_t>(0, to - 1));
    const int64_t span = std::max<int64_t>(1, to - from);
    const int ch = buf->channels;
    const float inv = 1.f / (float)ch;
    const float* d = buf->data.data();
    for (int b = 0; b < buckets; ++b) {
        const int64_t a = from + span * b / buckets;
        const int64_t e = std::min(to, std::max(a + 1, from + span * (b + 1) / buckets));
        float mn = 0.f, mx = 0.f; double sq = 0.0;
        for (int64_t f = a; f < e; ++f) {
            float s = d[f * ch];
            if (ch == 2) s = (s + d[f * ch + 1]) * 0.5f; else for (int c = 1; c < ch; ++c) s += d[f * ch + c] * inv;
            mn = std::min(mn, s); mx = std::max(mx, s); sq += (double)s * s;
        }
        out[3 * b] = mn; out[3 * b + 1] = mx; out[3 * b + 2] = (float)std::sqrt(sq / (double)std::max<int64_t>(1, e - a));
    }
    return true;
}

int64_t AudioEngine::readStereo(int sampleId, int64_t from, int64_t n, float* out) {
    std::shared_ptr<SampleBuffer> buf;
    {
        std::lock_guard<std::mutex> l(mRegMtx);
        auto it = mRegistry.find(sampleId);
        if (it == mRegistry.end()) return -1;
        buf = it->second.buf;
    }
    if (from < 0 || n <= 0 || from >= buf->frames) return 0;
    const int64_t m = std::min(n, buf->frames - from);
    const float* d = buf->data.data();
    if (buf->channels == 2) std::copy(d + 2 * from, d + 2 * (from + m), out);
    else for (int64_t i = 0; i < m; ++i) out[2 * i] = out[2 * i + 1] = d[from + i];
    return m;
}

bool AudioEngine::regionLevels(int sampleId, const int64_t* starts, const int64_t* ends, int n, float* outPeakDb, float* outLoudDb) {
    std::shared_ptr<SampleBuffer> buf;
    {
        std::lock_guard<std::mutex> l(mRegMtx);
        auto it = mRegistry.find(sampleId);
        if (it == mRegistry.end()) return false;
        buf = it->second.buf;
    }
    if (!buf || buf->frames <= 0) return false;
    const int64_t win = std::max<int64_t>(64, (int64_t)(0.05 * buf->sampleRate)), hop = win / 2;
    auto toDb = [](double v) { return v > 1e-9 ? (float)(20.0 * std::log10(v)) : -120.f; };
    for (int i = 0; i < n; ++i) {
        const int64_t a = std::clamp<int64_t>(starts[i], 0, buf->frames), e = std::clamp<int64_t>(ends[i], a, buf->frames);
        double pk = 0.0, best = 0.0;
        for (int64_t w0 = a; w0 < e; w0 += hop) {
            const int64_t w1 = std::min(e, w0 + win);
            double ss = 0.0;
            for (int64_t f = w0; f < w1; ++f) {
                float s = 0.f;
                for (int c = 0; c < buf->channels; ++c) s += buf->at(c, f);
                s /= (float)buf->channels;
                ss += (double)s * s;
                pk = std::max(pk, (double)std::fabs(s));
            }
            if (w1 > w0) best = std::max(best, ss / (double)(w1 - w0));
            if (w1 >= e) break;
        }
        outPeakDb[i] = toDb(pk);
        outLoudDb[i] = toDb(std::sqrt(best));
    }
    return true;
}

void AudioEngine::getSynthTelemetry(float* out, int64_t* notes) {
    for (int i = 0; i < kTel; ++i) out[i] = mTel[i].load(std::memory_order_relaxed);
    notes[0] = (int64_t)mTelNotes[0].load(std::memory_order_relaxed);
    notes[1] = (int64_t)mTelNotes[1].load(std::memory_order_relaxed);
}

int AudioEngine::getScope(float* out, int n) {
    n = std::clamp(n, 0, (int)kScope);
    const uint32_t w = mScopeWrite.load(std::memory_order_acquire);
    for (int i = 0; i < n; ++i) out[i] = mScope[(w - (uint32_t)n + (uint32_t)i) & (kScope - 1)].load(std::memory_order_relaxed);
    return n;
}

void AudioEngine::getStats(double* out) {
    std::memset(out, 0, sizeof(double) * 8);
    std::lock_guard<std::mutex> l(mStreamMtx);
    if (!mStream) return;
    out[0] = 1;
    out[1] = mStream->getSampleRate();
    out[2] = mStream->getFramesPerBurst();
    out[3] = mStream->getBufferSizeInFrames();
    auto lat = mStream->calculateLatencyMillis();
    out[4] = lat ? lat.value() : -1.0;
    auto xr = mStream->getXRunCount();
    out[5] = xr ? xr.value() : -1;
    out[6] = mStream->getSharingMode() == oboe::SharingMode::Exclusive ? 1 : 0;
    out[7] = mStream->getAudioApi() == oboe::AudioApi::AAudio ? 1 : 0;
}
