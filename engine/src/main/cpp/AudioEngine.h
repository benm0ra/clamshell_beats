// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
#include "LiveTape.h"
#include "Scratch.h"
#include <oboe/Oboe.h>
#include <array>
#include <atomic>
#include <condition_variable>
#include <deque>
#include <memory>
#include <mutex>
#include <thread>
#include <unordered_map>
#include <vector>
#include "Analysis.h"
#include "Commands.h"
#include "SampleBuffer.h"
#include "SamplerVoice.h"
#include "SpscQueue.h"
#include "Ducker.h"
#include "ChannelEq.h"
#include "MasterChain.h"
#include "Export.h"
#include "LinkClock.h"
#include "MidiClockSync.h"
class LinkSync;
#include "Synth.h"
#include "WaveTap.h"
#include "DrumSynth.h"
#include "Sequencer.h"
#include "MasterFx.h"
#include "LivePerform.h"
#include "Spectrum.h"
#include "Loudness.h"

// Results the worker hands back to the UI (via pollEvent). Non-RT, so a mutex is fine here.
struct WorkerResult {
    int32_t requestId = 0;
    int32_t sampleId = 0;     // 0 = failed
    int64_t frames = 0;
    int32_t sampleRate = 0;
    int32_t channels = 0;
    int32_t error = 0;        // DecodeError when sampleId == 0
    bool truncated = false;   // only the first 10 minutes were kept
    double sourceSeconds = 0; // the file's full length, when known
    AnalysisResult analysis;
};

class AudioEngine : public oboe::AudioStreamDataCallback, public oboe::AudioStreamErrorCallback {
public:
    /**
     * Set by the JNI layer (JNI_OnLoad): attach / detach the decode worker thread to the Java VM.
     * Android's media extractor (MP3, FLAC, OGG, M4A) needs a JVM-attached thread; on a bare
     * std::thread it fails to create the extractor at all. Null on desktop builds (tests).
     */
    static inline void (*sThreadAttach)() = nullptr;
    static inline void (*sThreadDetach)() = nullptr;
public:
    // 8 tracks; each can be a sampler, synth or drum machine. Sampler pads use GLOBAL ids:
    // track * kPadsPerTrack + pad (pad 16 of each track is its chop-preview voice).
    static constexpr int kTracks = seq::kTracks;
    static constexpr int kPadsPerTrack = 17;
    static constexpr int kMaxPads = kTracks * kPadsPerTrack;
    static constexpr int kPreviewPad = 16;      // local index within a track
    static constexpr int kMaxVoices = 48;
    static constexpr int kKeysLow = 24;         // notes from here up on a sampler track play its keys pad

    AudioEngine();
    ~AudioEngine() override;

    // ---- Lifecycle (main thread) ----
    bool start();
    void stop();

    // ---- Real-time control (main thread → audio thread, lock-free) ----
    bool noteOn(int pad, float velocity);
    bool noteOff(int pad);
    bool setPitch(int pad, int semitones, float cents);
    bool setPlayMode(int pad, int mode);
    bool setPadRegion(int pad, int64_t startFrame, int64_t endFrame);
    bool setPadGain(int pad, float linear);
    bool setPadParam(int pad, int param, float value);
    bool getWave(int sampleId, int buckets, float* out, int64_t from = 0, int64_t to = -1);   // [from, to) frames (to < 0: the end)   // [min, max, rms] × buckets; any thread
    // Decoded audio of a loaded sample as interleaved stereo (mono doubled): frames [from, from + n) into out
    // (2n floats). Returns the frames copied (0 past the end, -1 for an unknown sample). Any thread.
    int64_t readStereo(int sampleId, int64_t from, int64_t n, float* out);
    bool stopPads(int track);                         // -1 = all tracks
    // Transient onsets of a loaded sample (frames, ascending, first is 0). Safe from any thread.
    int transients(int sampleId, float sensitivity, int maxSlices, int64_t* out);
    bool setMasterGainDb(float db);
    bool synthNoteOn(int track, int note, float velocity);
    bool synthNoteOff(int track, int note);
    bool synthParam(int track, int id, float value);
    bool synthAllOff(int track);
    bool drumTrigger(int track, int slot, float velocity);
    bool drumParam(int track, int slot, int id, float value);
    // Drum animation telemetry for one track: per-slot level (0..1) and hit counters (wrap).
    void getDrumTelemetry(int track, float* levels8, int32_t* hits8);
    bool setTrackType(int track, int type);
    bool setFocus(int track);
    // Per-strip peaks (held until read): [2k, 2k+1] = strip k L/R, [16, 17] = master,
    // [18 + k] = strip k sidechain gain (1 = no ducking).
    void getMeters(float* out26);
    // DUCK (the mix's sidechain compressor): set a duck::Param; telemetry since the last read:
    // [0] deepest gain reduction dB, [1] reduction right now dB, [2] loudest key (linear), [3] trigger count.
    bool setDuck(int param, float value);
    void getDuck(float* out4);

    // ---- Transport / groove / mixer (main thread → audio thread) ----
    bool setTempo(float bpm);
    bool setSwing(float amount, int gridTicks);
    bool setPlaying(bool on);
    bool setRecording(bool on);
    bool setMetronome(bool on);
    /** SCRATCH (Scratch.h): the UI drives the platter directly; these never block. */
    scratch::Scratch& scratcher() { return mScratch; }
    int64_t liveCursor() const { return mTape.cursor(); }
    bool liveCopy(int64_t end, int count, int rate, int32_t* dst) {
        std::lock_guard<std::mutex> lock(mStreamMtx);
        return mStream && sampleRate() == rate && mTape.copy(end, count, dst);
    }
    int32_t sampleRate() const { return mDeviceRate.load(std::memory_order_relaxed); }
    bool setClick(int param, float value);              // ClickParam: sound, level 0..1, accent 0/1
    bool setCountIn(float ticks);                       // clicks before bar 1 on the next PLAY
    float countIn() const { return mTelPreroll.load(std::memory_order_relaxed); }   // ticks still to go

    // ---- MIDI out (the app's MIDI thread reads what the audio thread writes) ----
    bool setMidiOut(int track, int channel);            // -1 = off
    bool setMidiMap(int track, int note, int midiNote); // pads / drum slots → MIDI notes
    bool setMidiClock(bool on);
    // Pops up to max messages: out[3*i] = frame, out[3*i+1] = byte count, out[3*i+2] = bytes (b0 | b1<<8 | b2<<16).
    // The MIDI thread is this queue's only consumer.
    int pollMidi(int64_t* out, int max);
    // When frame [0] of the engine's frame counter will play, as System.nanoTime: out = {frame, nanos, sampleRate}.
    void midiAnchor(int64_t* out3);
    // Pick the output device (AudioDeviceInfo id, 0 = the system's choice); reopens the stream.
    bool setOutputDevice(int deviceId);
    int outputDevice() const { return mOutputDeviceId; }
    bool setPattern(int track, seq::Pattern* owned);   // takes ownership (deleted on failure)
    // Scenes (pattern changes on the beat): stage each track's next pattern (owned; nullptr = empty),
    // then commit: they all swap in on the next multiple of loopTicks from the current scene's start.
    bool queuePattern(int track, seq::Pattern* owned);
    bool commitScene(int loopTicks, int tag);
    // ---- LIVE (LivePerform.h). [line]: > 0 the next multiple of that many ticks, 0 now, -1 the running BUILD's drop ----
    /** The staged patterns take over on [line], entering as [mode] says, without the tracks in [cut]. */
    bool launchScene(int line, int tag, int mode, float fromBars, uint32_t cut);
    bool stageLevel(int strip, float volDb, float pan);
    /** Every track's mute / solo (and the staged levels) on [line]; -2 cancels what's waiting. */
    bool queueMix(int line, uint32_t mutes, uint32_t solos, bool levels);
    /** DROP: cut these tracks (0 = back in). Up to [grace] ticks after the line still counts as on it. */
    bool liveDrop(uint32_t cut, int line, int grace);
    bool liveBuild(int bars, int parts);                // bars 0 = cancel
    bool liveBuildHand(float amount, int parts);
    bool liveRoll(int ticks);
    bool liveFill(bool on, uint32_t drums, int track, int note);
    static constexpr int kLiveTel = 16;
    void getLive(double* out16);                        // see NativeEngine.Live
    bool repeatOn(int track, int note, int rateTicks, float velocity);
    // The chord performer (Sequencer.h): how chords play, then hold / let go of one
    bool performConfig(int mode, int rateTicks, float spreadMs);
    bool performOn(int track, const int* notes, int n, int bass, float velocity);
    bool performOff(int track);
    bool repeatOff(int track, int note);
    bool repeatVelocity(float v);
    bool setChannel(int strip, int param, float value);  // strips 0..7 = tracks, 8 = master
    bool fxOn(int id, float x, float y);
    bool fxMove(int id, float x, float y);
    bool fxOff(int id);
    bool fxAllOff();
    /** Route effect [id] to [track]'s channel (post EQ, pre fader) instead of the whole mix (-1). Main thread:
     *  the track's own chain is made here the first time it's needed. */
    bool fxTarget(int id, int track);
    /** ALL SOUND OFF, like pressing STOP twice on an MPC: every voice, every effect tail, now (a 5–20 ms fade, no click). */
    bool soundOff();
    // Recorded live hits (main thread). Returns 0 none, 1 note-on, 2 note-off; out = {track, note, vel, tick}.
    int pollRecord(double* out4);
    void getTransport(double* out25);   // [21..24]: sync (peers, tempo, waiting, source); callers pass ≥ 25

    // ---- Ableton Link (app thread) ----
    /** Turn Link on or off (the session object is made on first use). */
    void linkEnable(bool on);
    /** Share start / stop with the session. */
    void linkStartStop(bool on);
    /** Other apps in the session (-1: Link is off). */
    int linkPeers() const;
    /** Re-read the output latency, so the beat we hear is the session's beat (call every second or so). */
    void linkRefreshLatency();
    // ---- load ----
    /** The audio callback's share of its time budget: [0] smoothed, [1] the peak since the last call. */
    void getLoad(float* out2);
    /** LOAD TEST: seconds of a heavy 8-track scene rendered offline in a temporary engine; the share of one
     *  core it took (0.25 = a quarter), or -1. Any thread but the audio one; takes ~seconds × that share. */
    static float benchHeavy(float seconds, int sampleRate, float* peakOut = nullptr);

    // ---- SYNC IN: follow an outside MIDI clock (app thread; events in arrival order with their timestamps) ----
    bool midiSyncEnable(bool on);
    /** Pitch bend on a synth track (semitones, from a controller's wheel). */
    bool synthBend(int track, float semis);
    bool midiSyncPulse(int64_t ns);
    /** 1 START, 2 CONTINUE, 3 STOP. */
    bool midiSyncTransport(int kind);
    bool midiSyncSongPosition(int sixteenths);
    /** Tests: drive the engine with a scripted session instead of the network. Before rendering. */
    void setLinkClockForTest(linkc::Clock* c) { mLink.store(c, std::memory_order_release); }
    /** Tests: SYNC IN reads this simulated clock (microseconds). Before rendering. */
    void setSyncNowForTest(int64_t (*now)()) { mMidiFollow.setNowForTest(now); }   // [12] = active punch-in FX bitmask, [15]/[19] echo/reverb tails, [16..17] drum meters, [18] drum activity mask
    // Visualizer (main thread): FFT of the latest master output. energy3 = bass, mid, treble (0..1).
    // energy: [0..2] bass/mid/high; when nEnergy ≥ 5 also [3] dominant frequency (Hz, 0 = none), [4] its level (dBFS)
    void getVisual(float* bands, int nBands, float* wave, int nWave, float* energy, int nEnergy = 3);
    // Master loudness: [0] momentary, [1] short-term, [2] integrated (LUFS), [3]/[4] peak L/R since reset (dBFS), [5] seconds measured
    void getLoudness(float* out6) const;
    // Master GLUE / LIMIT gain reduction since the last call (dB, positive): out = {glue, limit}.
    void getMasterGr(float* out2) { out2[0] = mGlueGr.exchange(0.f, std::memory_order_relaxed); out2[1] = mLimGr.exchange(0.f, std::memory_order_relaxed); }
    void resetLoudness() { mLoud.reset(); }
    // EQ analyzer (main thread): which strip to listen to (-1 none, kStrips = master), then its spectrum
    // before and after the EQ (nBands, 0..1, log 20 Hz–20 kHz) and each band's live dynamic gain (dB).
    void setEqTap(int strip) { mEqTap.store(strip >= -1 && strip <= kStrips ? strip : -1, std::memory_order_relaxed); }
    void getEqSpectrum(float* pre, float* post, int nBands, float* dyn8);
    // The last n master samples as mid (L+R)/2 and side (L−R)/2, oldest first (n ≤ kScope)
    int getStereo(float* mid, float* side, int n) const;

    // ---- Sample management (main thread) ----
    void loadSampleAsync(int fd, int requestId);      // takes ownership of fd
    /** The load in progress: [requestId, stage (0 idle · 1 decoding · 2 analysing), fraction 0..1 or -1]. */
    void loadProgress(float* out3) const {
        out3[0] = (float)mProgReq.load(std::memory_order_relaxed);
        out3[1] = (float)mProgStage.load(std::memory_order_relaxed);
        out3[2] = mProgFrac.load(std::memory_order_relaxed);
    }
    /** Stop decoding [requestId] (it then fails with kErrCancelled). */
    void cancelLoad(int requestId) { mCancelReq.store(requestId, std::memory_order_relaxed); }
    // Renders a time-stretched / pitch-shifted copy of a loaded sample on the worker. The result
    // arrives through pollEvent like a load (new sample id); the source stays loaded. algo is a stretch::Algo.
    // A new whole-sample render replaces an unfinished one of the same sample, which then fails with kErrCancelled.
    void stretchSampleAsync(int sampleId, double tempo, double semitones, int requestId, int64_t cropStart = 0, int64_t cropEnd = 0,
                            int algo = 0, float formant = 0.f);
    bool setKeysPad(int track, int pad);                  // KEYS: see CmdType::SetKeysPad
    bool samplerKey(int track, int note, float velocity); // velocity 0 = note off
    // The most seamless loop in [start, end) → out[0..1] (frames). Returns 0..1, or -1 for none. Any thread but the audio thread.
    float findLoop(int sampleId, int64_t start, int64_t end, int64_t* out);
    bool assignSample(int pad, int sampleId);         // sampleId 0 clears the pad
    void unloadSample(int sampleId);

    // ---- Polling (main thread, once per UI frame) ----
    // Returns 0 (nothing), 1 (sample loaded) or 2 (load failed). Fills out[0..10].
    int pollEvent(double* out);
    bool getPeaks(int sampleId, int buckets, float* outMinMax);
    // Per region [starts[i], ends[i]) of a loaded sample: peak dBFS and loudness (the loudest 50 ms RMS window, dBFS).
    // Main-thread call; reads the buffer outside the registry lock. Returns false for an unknown sample.
    bool regionLevels(int sampleId, const int64_t* starts, const int64_t* ends, int n, float* outPeakDb, float* outLoudDb);
    float playhead() const { return mPlayhead.load(std::memory_order_relaxed); }
    float peakLevel() { return mPeak.exchange(0.f, std::memory_order_relaxed); }
    void getStats(double* out);                       // see NativeEngine.Stats for layout
    static constexpr int kSynthTel = 20;              // layout: NativeEngine.synthTelemetry
    void getSynthTelemetry(float* out20, int64_t* notes2);
    int getScope(float* out, int n);                  // latest n synth samples, oldest first
    // The synth display (WaveTap.h). Off costs nothing: the tap only runs while the display is up.
    void setWaveTap(bool on) { mWaveOn.store(on, std::memory_order_relaxed); }
    // The focused synth's newest note as whole cycles; null when there is nothing to show. Main thread.
    const wavetap::Picture* getWave(bool follow) { return mWaveTap.read(mWavePic, (float)mDeviceRate.load(std::memory_order_relaxed), follow) ? &mWavePic : nullptr; }

    // ---- Oboe callbacks (audio thread) ----
    // ---- EXPORT: offline (faster than real time) bounce, driven from the main thread ----
    // exportBegin parks the live callback (it outputs silence) and makes the caller the audio thread;
    // exportRender then renders `frames` at `sampleRate`, writing the mix (post master, no click) and
    // any routed stems (per track, post fader/pan/duck/master gain, pre master FX) to the open writers.
    // Commands sent meanwhile are applied between render calls. Main thread only.
    static constexpr int kExportSlots = kTracks + 2;
    static constexpr int kExportMaxFrames = 8192;
    bool exportBegin(int sampleRate);
    bool exportOpen(int slot, int fd, int format, int bits);   // takes ownership of fd
    void exportRoute(int mixSlot, const int* stemSlots);       // kStrips entries, -1 = not written
    float exportRender(int frames, float* stemPeaks = nullptr); // peak of what was rendered (mix + routed stems)
    int64_t exportClose(int slot);                             // frames written, -1 = write error
    void exportEnd();
    bool exporting() const { return mOffline.load(std::memory_order_relaxed); }

    oboe::DataCallbackResult onAudioReady(oboe::AudioStream* stream, void* audioData, int32_t numFrames) override;
    void onErrorAfterClose(oboe::AudioStream* stream, oboe::Result error) override;

private:
    LiveTape<> mTape;
    struct PadState {
        const SampleBuffer* buf = nullptr;
        float pitchRatio = 1.f;
        PlayMode mode = PlayMode::OneShot;
        int64_t start = 0, end = -1;          // slice region in frames (-1 = to the end)
        float gain = 1.f;
        VoiceOpts opts;
        int muteGroup = 0, muteA = -1, muteB = -1;
        bool poly = false;
        float velSens = 1.f;
        bool chokeAll = false;                // cuts every other pad on the track
        bool latch = false;                   // a hit starts it, the next one stops it
        bool touched = false;                 // its loop or slice changed in this block
    };
    struct RegistryEntry {
        std::shared_ptr<SampleBuffer> buf;
        int audioRefs = 0;        // pads on the audio thread pointing at this buffer
        bool pendingDelete = false;
    };
    // srcSample > 0 = stretch job; [cropStart, cropEnd) frames of the source (cropEnd 0 = to the end).
    struct Job { int fd; int requestId; int srcSample = 0; double tempo = 1.0, semis = 0.0; int64_t cropStart = 0, cropEnd = 0; int algo = 0; float formant = 0.f; };

    bool openStream();
    void handleCommand(const Command& c);
    void startPad(int pad, float vel, float sr, bool fromSeq = false);
    void releasePad(int pad, float sr);
    void applyFire(const seq::Fire& f, double tickAtChunk, double tps, float sr);
    void renderSegment(int a, int b, float sr, uint32_t& scopeW);
    void mixChunk(float* out, int n, float sr, double tick, double tps);
    void recordEvent(AudioEventType t, int track, int note, float vel, double tick);
    SamplerVoice* allocVoice(float sr);
    void fadeTail(SamplerVoice& v, float ms, float sr);
    void chokeOthers(int pad, bool key, float sr);
    void startKey(int track, int note, float vel, float sr);
    void releaseKey(int track, int note, float sr);
    void touchLoop(int pad) { mPads[(size_t)pad].touched = true; mLoopTouched = true; }
    void updateVoices(int numFrames, float sr);
    void workerLoop();
    void releaseRef(int sampleId);

    // Audio-thread-only state
    std::array<PadState, kMaxPads> mPads{};
    std::array<SamplerVoice, kMaxVoices> mVoices{};
    uint64_t mVoiceStamp = 0;
    std::array<int8_t, kTracks> mKeysPad = [] { std::array<int8_t, kTracks> a{}; a.fill(-1); return a; }();   // local pad, -1 = off
    bool mLoopTouched = false;
    bool mHqVoices = true;                       // few enough voices for the long read kernels
    static constexpr int kHqVoices = 24;
    static constexpr int kTailFrames = 512;      // power of two: 10 ms at 48 kHz
    struct Tail { std::array<float, 2 * kTailFrames> lr{}; int pos = 0, left = 0; };
    std::array<Tail, kTracks> mTails{};          // fade-outs of voices whose slot or sample was taken
    std::array<synth::Synth, kTracks> mSynths{};
    std::array<drums::DrumSynth, kTracks> mDrums{};
    std::array<TrackType, kTracks> mTrackType{TrackType::Sampler, TrackType::Synth, TrackType::Drums};
    int mFocusSynth = 1, mFocusSampler = 0;
    seq::Sequencer mSeq;
    fx::MasterFx mFx;
    std::array<std::unique_ptr<fx::MasterFx>, kTracks> mTrackFxOwned{};   // main thread: made on first use, kept
    std::array<fx::MasterFx*, kTracks> mTrackFx{};                         // audio thread's view of them
    std::array<int, fx::kCount> mFxTarget = [] { std::array<int, fx::kCount> a{}; a.fill(-1); return a; }();   // audio thread: -1 = the mix
    fx::MasterFx& fxFor(int id) { const int t = mFxTarget[id]; return (t >= 0 && t < kTracks && mTrackFx[t]) ? *mTrackFx[t] : mFx; }                  // punch-in effects on the master bus (ring allocated here, main thread)
    bool mRecording = false;

    // Rendering happens in chunks of kChunk frames, split at each sequencer event for sample accuracy.
    static constexpr int kChunk = 256;
    static constexpr int kI16ScratchFrames = 2048;
    static constexpr int kStrips = kTracks;
    std::array<seq::Fire, 512> mFires{};
    std::array<std::array<float, 2 * kChunk>, kStrips> mBus{};   // per-track stereo buses
    std::array<float, 2 * kChunk> mClickBus{};                   // metronome (bypasses the mixer)
    std::array<float, kChunk> mSynthScratch{};                   // mono synth output for the scope
    struct Strip {
        float volDb = 0.f, pan = 0.f;   // (mute and solo: mGates)
        float gL = 1.f, gR = 1.f;       // smoothed gains
        float peakL = 0.f, peakR = 0.f; // block peaks (post-fader)
        int scSrc = -1; float scAmount = 0.f, scReleaseMs = 150.f;   // sidechain
        float scEnv = 0.f, scGainMin = 1.f;
        eq::ChannelEq eq;               // HP / LP / low shelf / mid bell / high shelf, pre-fader
    };
    live::Gates mGates;                 // mutes, solos, song-part masks and DROP, on exact ticks
    live::Moves mMoves;                 // BUILD and ROLL on the whole mix
    double liveLine(int line, double grace = 0.0) const;
    void play(bool on);                 // the transport, and what LIVE holds with it
    std::array<std::atomic<double>, kLiveTel> mTelLive{};
    duck::Ducker mDuck;
    std::array<float, kChunk> mDuckKey{}, mDuckGain{};
    std::atomic<float> mDuckGrMax{0.f}, mDuckGrNow{0.f}, mDuckKeyPk{0.f};
    std::atomic<uint32_t> mDuckTrig{0};   // per-strip key envelope (pre-fader), shared by all ducked strips
    std::array<Strip, kStrips> mStrips{};
    scratch::Scratch mScratch;
    int mSoundOff = 0;               // ALL SOUND OFF: 1 = fading this block, 2 = kill at the next block's start   // one track on the platter (FX deck → SCRATCH)
    float mMasterPeakL = 0.f, mMasterPeakR = 0.f;
    float mClickPhase = 0.f, mClickPhase2 = 0.f, mClickEnv = 0.f, mClickFreq = 1500.f, mClickAmp = 0.25f, mClickDecay = 0.012f;
    float mClickHp = 0.f; uint32_t mClickNoise = 0x2545F491u;
    int mClickSound = 0; float mClickLevel = 0.5f; bool mClickAccent = true;
    float mMasterGain = 0.8f;
    float mMasterGainTarget = 0.8f;
    // the master bus: EQ → GLUE → (fader) → LIMIT
    eq::ChannelEq mMasterEq;
    master::Glue mGlue;
    master::Limiter mLimiter;
    std::atomic<float> mGlueGr{0.f}, mLimGr{0.f};

    // Cross-thread
    // (a project load sends ~400 commands per sampler track; on the heap, so an engine stays small enough for a test's stack)
    std::unique_ptr<SpscQueue<Command, 4096>> mCmdsOwned = std::make_unique<SpscQueue<Command, 4096>>();
    SpscQueue<Command, 4096>& mCmds = *mCmdsOwned;
    SpscQueue<AudioEvent, 256> mAudioEvents;
    // MIDI out: the audio thread writes, the app's MIDI thread reads.
    SpscQueue<MidiMsg, 2048> mMidiOut;
    std::array<int8_t, kTracks> mMidiCh{};
    std::array<std::array<uint8_t, 16>, kTracks> mMidiMap{};
    bool mMidiClock = false;
    double mClockToNext = 0.0;                 // ticks until the next MIDI clock
    int64_t mFrames = 0;                       // frames rendered live (the MIDI timeline)
    int64_t mChunkFrame = 0;                   // mFrames at the start of the chunk being rendered
    std::atomic<int64_t> mAnchorFrame{0}, mAnchorNanos{0};
    struct MidiOff { int64_t frame; uint8_t ch, note; };
    std::array<MidiOff, 64> mMidiOffs{};
    int mMidiOffCount = 0;
    int mOutputDeviceId = 0;
    void midiPush(int64_t frame, uint8_t b0, uint8_t b1, uint8_t b2, uint8_t len = 3);
    void midiNote(int track, int note, bool on, float vel, int64_t frame);
    void midiChunk(int len, double tps);
    std::atomic<float> mPlayhead{-1.f};
    std::atomic<float> mPeak{0.f};
    std::atomic<int32_t> mDeviceRate{48000};

    // Synth telemetry for the UI animations. Relaxed atomics: each value is independently
    // fresh; a frame mixing two blocks is invisible at 120 Hz.
    static constexpr int kTel = kSynthTel;
    std::array<std::atomic<float>, kTel> mTel{};
    std::array<std::atomic<uint64_t>, 2> mTelNotes{};
    static constexpr uint32_t kScope = 2048;          // power of two
    std::array<std::atomic<float>, kScope> mScope{};
    std::atomic<uint32_t> mScopeWrite{0};
    std::atomic<bool> mWaveOn{false};
    wavetap::WaveTap mWaveTap;                        // audio thread writes, main thread reads
    wavetap::Picture mWavePic;                        // main thread only
    // Master output tap for the visualizer (mono, post-fader), and the main-thread analyzer.
    std::array<std::atomic<float>, kScope> mMasterTap{};
    std::atomic<uint32_t> mMasterTapWrite{0};
    std::array<std::atomic<float>, kScope> mMasterSide{};   // (L−R)/2, written alongside mMasterTap (mid)
    meter::Loudness mLoud;                                  // R128 loudness of the master (audio thread writes, UI reads atomics)
    viz::Spectrum mSpectrum;                   // main-thread only
    std::atomic<int> mEqTap{-1};
    std::array<std::atomic<float>, kScope> mEqPre{}, mEqPost{};
    std::atomic<uint32_t> mEqTapWrite{0};
    viz::Spectrum mEqSpectrum;                 // main-thread only
    std::array<float, viz::kFft> mEqIn{};      // main-thread only
    void eqTapWrite(const float* lr, int n, bool post);
    std::array<float, viz::kFft> mVizIn{};     // main-thread only

    // Transport + meters for the UI. Meters are peak-hold until read (exchange to 0).
    std::atomic<double> mTelTick{0.0};
    std::atomic<int32_t> mTelFlags{0};       // bit0 playing, bit1 recording, bit2 metronome
    std::atomic<uint32_t> mTelFx{0};
    std::atomic<float> mTelEchoTail{0.f}, mTelRevTail{0.f};
    std::atomic<double> mTelOrigin{0.0}, mTelQueueAt{-1.0};
    std::atomic<int> mTelScene{0}, mTelQueueTag{-1};
    void freeRetired();
    std::atomic<uint32_t> mTelPads{0};       // bitmask of pads with a sounding voice
    std::atomic<int32_t> mTelPlayPad{-1};    // pad of the newest voice (for the chop playhead)
    std::atomic<float> mTelBpm{90.f}, mTelSwing{0.5f}, mTelPreroll{0.f};
    std::array<std::atomic<float>, 2 * kStrips + 2> mMeters{};   // strips L/R, then master L/R
    std::array<std::atomic<float>, kStrips> mScGain{};
    std::array<std::atomic<float>, kTracks * drums::kSlots> mDrumLevel{};
    std::array<std::atomic<int32_t>, kTracks * drums::kSlots> mDrumHits{};
    std::atomic<uint32_t> mTelDrums{0};
    bool mMetroOn = false;

    // Main-thread-only staging for recorded notes (filled while draining mAudioEvents).
    struct Rec { int type; int track; int note; float vel; double tick; };
    std::deque<Rec> mRecQueue;

    // Stream (guarded for open/close/stats; never touched by the callback's hot path)
    std::mutex mStreamMtx;
    std::shared_ptr<oboe::AudioStream> mStream;
    // Output format actually granted (Float, or I16 on devices whose fast/MMAP path wants 16-bit).
    bool mOutI16 = false;
    std::vector<float> mI16Scratch;                       // float render target when the device wants I16
    std::unique_ptr<oboe::LatencyTuner> mTuner;           // grows the buffer one burst at a time on underruns
    void renderFloat(float sr, float* out, int32_t numFrames);
    // ---- Link (audio thread) ----
    void linkBlock(float sr, int32_t n);
    void linkLocalPlay(bool p);
    std::unique_ptr<LinkSync> mLinkSession;                 // the real session (app thread owns it)
    std::atomic<linkc::Clock*> mLink{nullptr};              // what the audio thread talks to
    midisync::Follower mMidiFollow;                         // SYNC IN (audio thread; fed by MidiSync commands)
    linkc::Clock* mSyncSrc = nullptr;                       // the source that drove the last block (MIDI clock or Link)
    std::atomic<int> mTelSyncSrc{0};
    std::atomic<float> mLoadAvg{0.f}, mLoadPeak{0.f};                        // 0 none, 1 Link, 2 MIDI clock
    std::atomic<int64_t> mLinkLatencyUs{0};
    bool mLinkOn = false, mLinkStartPending = false, mLinkSessionPlaying = false;
    int mLinkPeersRT = 0;
    double mLinkTempo = 0.0;
    std::atomic<int> mTelLinkPeers{-1};
    std::atomic<float> mTelLinkTempo{0.f};
    std::atomic<bool> mTelLinkWait{false};
    // EXPORT state (main thread while mOffline; the callback only reads the two flags)
    std::atomic<bool> mOffline{false}, mInRender{false};
    std::array<std::unique_ptr<exportfile::Writer>, kExportSlots> mExpW{};
    int mExpMixSlot = -1;
    std::array<int, kStrips> mExpStemSlot{};
    bool mCapturing = false;
    int mCapOff = 0;
    float mExpRate = 48000.f;
    std::vector<float> mCapMix, mExpOut;
    std::array<std::vector<float>, kStrips> mCapStem{};
    std::array<float, kChunk> mGainScratch{};
    bool mWantRunning = false;

    // Registry (main + worker threads)
    std::mutex mRegMtx;
    std::unordered_map<int, RegistryEntry> mRegistry;
    int mNextSampleId = 1;

    // Worker
    std::thread mWorker;
    std::atomic<int> mProgReq{0}, mProgStage{0}, mCancelReq{0};
    std::atomic<float> mProgFrac{-1.f};
    std::mutex mJobMtx;
    std::condition_variable mJobCv;
    std::deque<Job> mJobs;
    bool mQuit = false;
    int mStretchWhole = 0;                    // sample the worker is rendering all of, 0 = none (under mJobMtx)
    std::atomic<bool> mStretchStop{false};    // tells that render to give up: a newer one replaces it, or we're closing
    std::mutex mResultMtx;
    std::deque<WorkerResult> mResults;
};
