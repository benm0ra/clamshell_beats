// SPDX-License-Identifier: GPL-3.0-or-later
// Thin JNI layer. Every function here is called from the Android main thread only
// (the single producer for the command queue).
//
// SECURITY BOUNDARY: this file is the trust boundary between managed code and the RT engine.
// Every value is validated here (finite floats, integer ranges, array sizes) before it can reach
// DSP code. This file is deliberately compiled WITHOUT -ffast-math (see CMakeLists.txt) so the
// std::isfinite checks can't be optimized away.
#include <jni.h>
#include <algorithm>
#include <cmath>
#include <memory>
#include <new>
#include <unistd.h>
#include "AudioEngine.h"
#include "WavePreview.h"

static std::unique_ptr<AudioEngine> gEngine;
static JavaVM* gVm = nullptr;

// The decode worker runs Android's media extractor, which needs its thread attached to the VM.
extern "C" JNIEXPORT jint JNI_OnLoad(JavaVM* vm, void*) {
    gVm = vm;
    AudioEngine::sThreadAttach = [] { JNIEnv* env = nullptr; if (gVm) gVm->AttachCurrentThread(&env, nullptr); };
    AudioEngine::sThreadDetach = [] { if (gVm) gVm->DetachCurrentThread(); };
    return JNI_VERSION_1_6;
}

static AudioEngine& engine() {
    if (!gEngine) gEngine = std::make_unique<AudioEngine>();
    return *gEngine;
}
static inline bool finite(float v) { return std::isfinite(v); }

#define JNI_FN(name) Java_com_thorbox_engine_NativeEngine_##name

extern "C" {

JNIEXPORT jboolean JNICALL JNI_FN(nativeStart)(JNIEnv*, jobject) { return engine().start(); }
JNIEXPORT void JNICALL JNI_FN(nativeStop)(JNIEnv*, jobject) { if (gEngine) gEngine->stop(); }

JNIEXPORT jboolean JNICALL JNI_FN(nativeNoteOn)(JNIEnv*, jobject, jint pad, jfloat vel) {
    return gEngine && finite(vel) && gEngine->noteOn(pad, vel);
}
JNIEXPORT jboolean JNICALL JNI_FN(nativeNoteOff)(JNIEnv*, jobject, jint pad) {
    return gEngine && gEngine->noteOff(pad);
}
JNIEXPORT jboolean JNICALL JNI_FN(nativeSetPitch)(JNIEnv*, jobject, jint pad, jint semis, jfloat cents) {
    if (!gEngine || !finite(cents) || semis < -48 || semis > 48 || cents < -100.f || cents > 100.f) return JNI_FALSE;
    return gEngine->setPitch(pad, semis, cents);
}
JNIEXPORT jboolean JNICALL JNI_FN(nativeSetPlayMode)(JNIEnv*, jobject, jint pad, jint mode) {
    return gEngine && gEngine->setPlayMode(pad, mode);
}
JNIEXPORT jboolean JNICALL JNI_FN(nativeSetMasterGainDb)(JNIEnv*, jobject, jfloat db) {
    if (!gEngine || !finite(db) || db < -60.f || db > 12.f) return JNI_FALSE;
    return gEngine->setMasterGainDb(db);
}

JNIEXPORT jboolean JNICALL JNI_FN(nativeSynthNoteOn)(JNIEnv*, jobject, jint track, jint note, jfloat vel) {
    return gEngine && finite(vel) && gEngine->synthNoteOn(track, note, vel);
}
JNIEXPORT jboolean JNICALL JNI_FN(nativeSynthNoteOff)(JNIEnv*, jobject, jint track, jint note) {
    return gEngine && gEngine->synthNoteOff(track, note);
}
JNIEXPORT jboolean JNICALL JNI_FN(nativeSynthParam)(JNIEnv*, jobject, jint track, jint id, jfloat value) {
    if (!gEngine || !finite(value) || id < 0 || id >= synth::kParamCount) return JNI_FALSE;
    const auto r = synth::kRanges[id];
    if (value < r.lo || value > r.hi) return JNI_FALSE;      // reject rather than silently clamp: surfaces UI bugs
    return gEngine->synthParam(track, id, value);
}
JNIEXPORT jboolean JNICALL JNI_FN(nativeSynthAllOff)(JNIEnv*, jobject, jint track) {
    return gEngine && gEngine->synthAllOff(track);
}
JNIEXPORT jboolean JNICALL JNI_FN(nativeSetTrackType)(JNIEnv*, jobject, jint track, jint type) {
    return gEngine && gEngine->setTrackType(track, type);
}
JNIEXPORT jboolean JNICALL JNI_FN(nativeSetFocus)(JNIEnv*, jobject, jint track) {
    return gEngine && gEngine->setFocus(track);
}
JNIEXPORT void JNICALL JNI_FN(nativeGetMeters)(JNIEnv* env, jobject, jfloatArray out) {
    constexpr int n = 2 * AudioEngine::kTracks + 2 + AudioEngine::kTracks;
    if (!gEngine || !out || env->GetArrayLength(out) < n) return;
    float tmp[n];
    gEngine->getMeters(tmp);
    env->SetFloatArrayRegion(out, 0, n, tmp);
}

JNIEXPORT void JNICALL JNI_FN(nativeLoadSampleFd)(JNIEnv*, jobject, jint fd, jint requestId) {
    if (fd < 0) return;
    engine().loadSampleAsync(fd, requestId);   // takes ownership of fd
}
JNIEXPORT jboolean JNICALL JNI_FN(nativeSetPadRegion)(JNIEnv*, jobject, jint pad, jint start, jint end) {
    return gEngine && start >= 0 && end >= -1 && gEngine->setPadRegion(pad, start, end);
}
JNIEXPORT jboolean JNICALL JNI_FN(nativeSetPadGain)(JNIEnv*, jobject, jint pad, jfloat g) {
    return gEngine && finite(g) && g >= 0.f && g <= 16.f && gEngine->setPadGain(pad, g);   // up to +24 dB (NORMALIZE on quiet chops)
}
// A stretch of the sample, for the zoomed waveform: [from, to) frames into out.length / 3 buckets.
JNIEXPORT jboolean JNICALL JNI_FN(nativeGetWaveRange)(JNIEnv* env, jobject, jint sampleId, jlong from, jlong to, jfloatArray out) {
    if (!gEngine || !out || from < 0 || to <= from) return JNI_FALSE;
    const jsize n = env->GetArrayLength(out);
    if (n < 3 || n % 3 != 0 || n > 3 * 16384) return JNI_FALSE;
    std::unique_ptr<float[]> tmp(new (std::nothrow) float[(size_t)n]);
    if (!tmp || !gEngine->getWave(sampleId, n / 3, tmp.get(), from, to)) return JNI_FALSE;
    env->SetFloatArrayRegion(out, 0, n, tmp.get());
    return JNI_TRUE;
}
// STEMS: the decoded audio, interleaved stereo, frames [from, from + out.length / 2). Returns frames copied.
JNIEXPORT jlong JNICALL JNI_FN(nativeReadStereo)(JNIEnv* env, jobject, jint sampleId, jlong from, jfloatArray out) {
    if (!gEngine || !out || from < 0) return -1;
    const jsize len = env->GetArrayLength(out);
    if (len < 2 || len % 2 != 0 || len > 2 * 1048576) return -1;
    std::unique_ptr<float[]> tmp(new (std::nothrow) float[(size_t)len]);
    if (!tmp) return -1;
    const int64_t got = gEngine->readStereo(sampleId, from, len / 2, tmp.get());
    if (got > 0) env->SetFloatArrayRegion(out, 0, (jsize)(2 * got), tmp.get());
    return (jlong)got;
}
JNIEXPORT jboolean JNICALL JNI_FN(nativeGetWave)(JNIEnv* env, jobject, jint sampleId, jfloatArray out) {
    if (!gEngine || !out) return JNI_FALSE;
    const jsize len = env->GetArrayLength(out);
    if (len < 3 || len > 3 * 16384 || len % 3 != 0) return JNI_FALSE;
    jfloat* p = env->GetFloatArrayElements(out, nullptr);
    if (!p) return JNI_FALSE;
    const bool ok = gEngine->getWave(sampleId, len / 3, p);
    env->ReleaseFloatArrayElements(out, p, ok ? 0 : JNI_ABORT);
    return ok;
}
JNIEXPORT jboolean JNICALL JNI_FN(nativeSetPadParam)(JNIEnv*, jobject, jint pad, jint param, jfloat v) {
    return gEngine && finite(v) && gEngine->setPadParam(pad, param, v);
}
JNIEXPORT jboolean JNICALL JNI_FN(nativeStopPads)(JNIEnv*, jobject, jint track) {
    return gEngine && gEngine->stopPads(track);
}
JNIEXPORT jboolean JNICALL JNI_FN(nativeSetDuck)(JNIEnv*, jobject, jint param, jfloat v) {
    return gEngine && finite(v) && gEngine->setDuck(param, v);
}
JNIEXPORT void JNICALL JNI_FN(nativeGetDuck)(JNIEnv* env, jobject, jfloatArray out) {
    if (!gEngine || !out || env->GetArrayLength(out) < 4) return;
    float tmp[4];
    gEngine->getDuck(tmp);
    env->SetFloatArrayRegion(out, 0, 4, tmp);
}
// EXPORT (main thread only; see AudioEngine.h)
JNIEXPORT jboolean JNICALL JNI_FN(nativeExportBegin)(JNIEnv*, jobject, jint sr) { return engine().exportBegin(sr); }
JNIEXPORT jboolean JNICALL JNI_FN(nativeExportOpen)(JNIEnv*, jobject, jint slot, jint fd, jint format, jint bits) {
    if (!gEngine) { if (fd >= 0) ::close(fd); return JNI_FALSE; }
    return gEngine->exportOpen(slot, fd, format, bits);
}
JNIEXPORT void JNICALL JNI_FN(nativeExportRoute)(JNIEnv* env, jobject, jint mix, jintArray stems) {
    if (!gEngine) return;
    int s[AudioEngine::kTracks]; for (int& v : s) v = -1;
    if (stems) { const jsize n = std::min<jsize>(env->GetArrayLength(stems), AudioEngine::kTracks); env->GetIntArrayRegion(stems, 0, n, reinterpret_cast<jint*>(s)); }
    gEngine->exportRoute(mix, s);
}
JNIEXPORT jfloat JNICALL JNI_FN(nativeExportRender)(JNIEnv* env, jobject, jint frames, jfloatArray stemPeaks) {
    if (!gEngine) return -1.f;
    float p[AudioEngine::kTracks] = {};
    const float peak = gEngine->exportRender(frames, p);
    if (stemPeaks && env->GetArrayLength(stemPeaks) >= AudioEngine::kTracks) env->SetFloatArrayRegion(stemPeaks, 0, AudioEngine::kTracks, p);
    return peak;
}
JNIEXPORT jlong JNICALL JNI_FN(nativeExportClose)(JNIEnv*, jobject, jint slot) { return gEngine ? gEngine->exportClose(slot) : -1; }
JNIEXPORT void JNICALL JNI_FN(nativeExportEnd)(JNIEnv*, jobject) { if (gEngine) gEngine->exportEnd(); }
// Safe from any thread (reads an immutable buffer).
JNIEXPORT jint JNICALL JNI_FN(nativeGetTransients)(JNIEnv* env, jobject, jint sampleId, jfloat sens, jint maxSlices, jlongArray out) {
    if (!gEngine || !out || !finite(sens) || maxSlices < 1 || maxSlices > 64) return 0;
    const jsize len = env->GetArrayLength(out);
    if (len < maxSlices) return 0;
    int64_t tmp[64];
    const int n = gEngine->transients(sampleId, std::clamp(sens, 0.f, 1.f), maxSlices, tmp);
    jlong j[64]; for (int i = 0; i < n; ++i) j[i] = (jlong)tmp[i];
    env->SetLongArrayRegion(out, 0, n, j);
    return n;
}
JNIEXPORT void JNICALL JNI_FN(nativeStretchSample)(JNIEnv*, jobject, jint sampleId, jdouble tempo, jdouble semis, jint requestId, jlong cropStart, jlong cropEnd, jint algo, jfloat formant) {
    if (!gEngine || sampleId <= 0 || !std::isfinite(tempo) || !std::isfinite(semis) || tempo < 0.25 || tempo > 4.0 || semis < -24 || semis > 24) return;
    if (cropStart < 0 || cropEnd < 0 || (cropEnd != 0 && cropEnd <= cropStart)) return;   // the worker also checks against the buffer
    if (algo < 0 || algo > 5 || !finite(formant)) return;
    gEngine->stretchSampleAsync(sampleId, tempo, semis, requestId, (int64_t)cropStart, (int64_t)cropEnd, algo, formant);
}
JNIEXPORT jboolean JNICALL JNI_FN(nativeSetKeysPad)(JNIEnv*, jobject, jint track, jint pad) {
    return gEngine && gEngine->setKeysPad(track, pad);
}
JNIEXPORT jboolean JNICALL JNI_FN(nativeSamplerKey)(JNIEnv*, jobject, jint track, jint note, jfloat velocity) {
    return gEngine && finite(velocity) && gEngine->samplerKey(track, note, velocity);
}
JNIEXPORT jfloat JNICALL JNI_FN(nativeFindLoop)(JNIEnv* env, jobject, jint sampleId, jlong start, jlong end, jlongArray out) {
    if (!gEngine || !out || env->GetArrayLength(out) < 2) return -1.f;
    int64_t pts[2] = {0, 0};
    const float score = gEngine->findLoop(sampleId, (int64_t)start, (int64_t)end, pts);
    if (score >= 0.f) { const jlong v[2] = {(jlong)pts[0], (jlong)pts[1]}; env->SetLongArrayRegion(out, 0, 2, v); }
    return score;
}
JNIEXPORT jboolean JNICALL JNI_FN(nativeAssignSample)(JNIEnv*, jobject, jint pad, jint sampleId) {
    return gEngine && sampleId >= 0 && gEngine->assignSample(pad, sampleId);
}
JNIEXPORT void JNICALL JNI_FN(nativeUnloadSample)(JNIEnv*, jobject, jint sampleId) {
    if (gEngine && sampleId > 0) gEngine->unloadSample(sampleId);
}
JNIEXPORT jint JNICALL JNI_FN(nativePollEvent)(JNIEnv* env, jobject, jdoubleArray out) {
    if (!gEngine || !out || env->GetArrayLength(out) < 12) return 0;
    double tmp[12] = {0};
    const int type = gEngine->pollEvent(tmp);
    if (type) env->SetDoubleArrayRegion(out, 0, 12, tmp);
    return type;
}
JNIEXPORT void JNICALL JNI_FN(nativeLoadProgress)(JNIEnv* env, jobject, jfloatArray out) {
    if (!gEngine || !out || env->GetArrayLength(out) < 3) return;
    float tmp[3];
    gEngine->loadProgress(tmp);
    env->SetFloatArrayRegion(out, 0, 3, tmp);
}
JNIEXPORT void JNICALL JNI_FN(nativeCancelLoad)(JNIEnv*, jobject, jint requestId) {
    if (gEngine && requestId > 0) gEngine->cancelLoad(requestId);
}
JNIEXPORT jboolean JNICALL JNI_FN(nativeGetPeaks)(JNIEnv* env, jobject, jint sampleId, jfloatArray out) {
    if (!gEngine || !out) return JNI_FALSE;
    const jsize len = env->GetArrayLength(out);
    if (len < 2 || len > 2 * 16384) return JNI_FALSE;      // bounded work on the caller's thread
    jfloat* p = env->GetFloatArrayElements(out, nullptr);
    if (!p) return JNI_FALSE;
    const bool ok = gEngine->getPeaks(sampleId, len / 2, p);
    env->ReleaseFloatArrayElements(out, p, ok ? 0 : JNI_ABORT);
    return ok;
}
JNIEXPORT jboolean JNICALL JNI_FN(nativeRegionLevels)(JNIEnv* env, jobject, jint sampleId, jlongArray regions, jfloatArray out) {
    if (!gEngine || !regions || !out) return JNI_FALSE;
    const jsize rl = env->GetArrayLength(regions), ol = env->GetArrayLength(out);
    const int n = rl / 2;
    if (n < 1 || n > 64 || ol < 2 * n) return JNI_FALSE;
    jlong r[128]; env->GetLongArrayRegion(regions, 0, 2 * n, r);
    int64_t a[64], e[64]; float pk[64], ld[64];
    for (int i = 0; i < n; ++i) { a[i] = (int64_t)r[2 * i]; e[i] = (int64_t)r[2 * i + 1]; }
    if (!gEngine->regionLevels(sampleId, a, e, n, pk, ld)) return JNI_FALSE;
    jfloat o[128]; for (int i = 0; i < n; ++i) { o[2 * i] = pk[i]; o[2 * i + 1] = ld[i]; }
    env->SetFloatArrayRegion(out, 0, 2 * n, o);
    return JNI_TRUE;
}
JNIEXPORT jfloat JNICALL JNI_FN(nativePlayhead)(JNIEnv*, jobject) { return gEngine ? gEngine->playhead() : -1.f; }
JNIEXPORT jfloat JNICALL JNI_FN(nativePeakLevel)(JNIEnv*, jobject) { return gEngine ? gEngine->peakLevel() : 0.f; }
JNIEXPORT void JNICALL JNI_FN(nativeGetStats)(JNIEnv* env, jobject, jdoubleArray out) {
    if (!gEngine || !out || env->GetArrayLength(out) < 8) return;
    double tmp[8];
    gEngine->getStats(tmp);
    env->SetDoubleArrayRegion(out, 0, 8, tmp);
}

// Per-frame UI telemetry. Region copies only: no pinning, no allocation.
JNIEXPORT void JNICALL JNI_FN(nativeGetSynthTelemetry)(JNIEnv* env, jobject, jfloatArray out, jlongArray notes) {
    if (!gEngine || !out || !notes || env->GetArrayLength(out) < AudioEngine::kSynthTel || env->GetArrayLength(notes) < 2) return;
    float t[AudioEngine::kSynthTel]; int64_t n[2];
    gEngine->getSynthTelemetry(t, n);
    env->SetFloatArrayRegion(out, 0, AudioEngine::kSynthTel, t);
    jlong jn[2] = {(jlong)n[0], (jlong)n[1]};
    env->SetLongArrayRegion(notes, 0, 2, jn);
}
JNIEXPORT jint JNICALL JNI_FN(nativeGetScope)(JNIEnv* env, jobject, jfloatArray out) {
    if (!gEngine || !out) return 0;
    const jsize len = std::min<jsize>(env->GetArrayLength(out), 2048);
    float tmp[2048];
    const int n = gEngine->getScope(tmp, len);
    env->SetFloatArrayRegion(out, 0, n, tmp);
    return n;
}

// The synth display. info (8): [0] pitch Hz, [1] cycles in the window, [2] peak before the filter, [3] peak out,
// and for a preview [4] cutoff Hz at that moment, [5] seconds the rows cover.
JNIEXPORT void JNICALL JNI_FN(nativeSetWaveTap)(JNIEnv*, jobject, jboolean on) { if (gEngine) gEngine->setWaveTap(on); }
JNIEXPORT jboolean JNICALL JNI_FN(nativeGetSynthWave)(JNIEnv* env, jobject, jfloatArray pre, jfloatArray post, jfloatArray info, jboolean follow) {
    if (!gEngine || !pre || !post || !info || env->GetArrayLength(pre) < wavetap::kPoints || env->GetArrayLength(post) < wavetap::kPoints
        || env->GetArrayLength(info) < 4) return false;
    const wavetap::Picture* p = gEngine->getWave(follow);
    if (!p) return false;
    env->SetFloatArrayRegion(pre, 0, wavetap::kPoints, p->pre);
    env->SetFloatArrayRegion(post, 0, wavetap::kPoints, p->post);
    const float t[4] = {p->hz, p->cycles, p->peakPre, p->peakPost};
    env->SetFloatArrayRegion(info, 0, 4, t);
    return true;
}
// A note of a patch rendered off to the side (WavePreview.h). One worker thread; doesn't touch the engine.
JNIEXPORT jboolean JNICALL JNI_FN(nativePreviewWave)(JNIEnv* env, jobject, jfloatArray params, jint note, jfloat vel, jfloatArray pre, jfloatArray post, jfloatArray rows, jfloatArray info) {
    using P = wavetap::Preview;
    constexpr int kR = P::kRows * P::kRowPoints;
    constexpr int kPatch = synth::ModWheel;       // what a patch sets (Kotlin's SynthId.COUNT); the wheel after it stays at rest
    static_assert(kPatch == synth::kParamCount - 1, "only the wheel isn't part of a patch");
    if (!params || !pre || !post || !rows || !info || env->GetArrayLength(params) < kPatch || env->GetArrayLength(pre) < wavetap::kPoints
        || env->GetArrayLength(post) < wavetap::kPoints || env->GetArrayLength(rows) < kR || env->GetArrayLength(info) < 6) return false;
    struct Work { P p; float in[kPatch], a[wavetap::kPoints], b[wavetap::kPoints], r[kR]; };
    static const std::unique_ptr<Work> w = std::make_unique<Work>();
    env->GetFloatArrayRegion(params, 0, kPatch, w->in);
    P::Info i;
    const bool ok = w->p.render(w->in, kPatch, note, finite(vel) ? vel : 0.8f, w->a, w->b, w->r, i);
    env->SetFloatArrayRegion(pre, 0, wavetap::kPoints, w->a);
    env->SetFloatArrayRegion(post, 0, wavetap::kPoints, w->b);
    env->SetFloatArrayRegion(rows, 0, kR, w->r);
    const float t[6] = {i.hz, i.cycles, i.peakPre, i.peakPost, i.cutoffHz, i.seconds};
    env->SetFloatArrayRegion(info, 0, 6, t);
    return ok;
}

// ---------------- transport / groove / mixer ----------------

JNIEXPORT jboolean JNICALL JNI_FN(nativeSetTempo)(JNIEnv*, jobject, jfloat bpm) {
    return gEngine && finite(bpm) && bpm >= 30.f && bpm <= 300.f && gEngine->setTempo(bpm);
}
JNIEXPORT jboolean JNICALL JNI_FN(nativeSetSwing)(JNIEnv*, jobject, jfloat amount, jint grid) {
    return gEngine && finite(amount) && amount >= 0.5f && amount <= 0.75f && (grid == 240 || grid == 480) && gEngine->setSwing(amount, grid);
}
JNIEXPORT jboolean JNICALL JNI_FN(nativeSetPlaying)(JNIEnv*, jobject, jboolean on) { return gEngine && gEngine->setPlaying(on); }
JNIEXPORT jboolean JNICALL JNI_FN(nativeSetRecording)(JNIEnv*, jobject, jboolean on) { return gEngine && gEngine->setRecording(on); }
JNIEXPORT jboolean JNICALL JNI_FN(nativeSetMetronome)(JNIEnv*, jobject, jboolean on) { return gEngine && gEngine->setMetronome(on); }
// Ableton Link
JNIEXPORT void JNICALL JNI_FN(nativeLinkEnable)(JNIEnv*, jobject, jboolean on) { if (gEngine) gEngine->linkEnable(on); }
JNIEXPORT void JNICALL JNI_FN(nativeLinkStartStop)(JNIEnv*, jobject, jboolean on) { if (gEngine) gEngine->linkStartStop(on); }
JNIEXPORT jint JNICALL JNI_FN(nativeLinkPeers)(JNIEnv*, jobject) { return gEngine ? gEngine->linkPeers() : -1; }
JNIEXPORT void JNICALL JNI_FN(nativeLinkRefreshLatency)(JNIEnv*, jobject) { if (gEngine) gEngine->linkRefreshLatency(); }
JNIEXPORT void JNICALL JNI_FN(nativeLoad)(JNIEnv* env, jobject, jfloatArray out) {
    if (!gEngine || !out || env->GetArrayLength(out) < 2) return;
    float l[2] = {0.f, 0.f}; gEngine->getLoad(l);
    env->SetFloatArrayRegion(out, 0, 2, l);
}
JNIEXPORT jfloat JNICALL JNI_FN(nativeBenchHeavy)(JNIEnv*, jobject, jfloat seconds, jint sr) {
    return AudioEngine::benchHeavy(std::clamp((float)seconds, 0.5f, 20.f), std::clamp((int)sr, 22050, 96000));
}
JNIEXPORT jboolean JNICALL JNI_FN(nativeSynthBend)(JNIEnv*, jobject, jint t, jfloat s) { return gEngine && gEngine->synthBend(t, s); }
// SYNC IN (outside MIDI clock)
JNIEXPORT jboolean JNICALL JNI_FN(nativeMidiSyncEnable)(JNIEnv*, jobject, jboolean on) { return gEngine && gEngine->midiSyncEnable(on); }
JNIEXPORT jboolean JNICALL JNI_FN(nativeMidiSyncPulse)(JNIEnv*, jobject, jlong ns) { return gEngine && gEngine->midiSyncPulse((int64_t)ns); }
JNIEXPORT jboolean JNICALL JNI_FN(nativeMidiSyncTransport)(JNIEnv*, jobject, jint kind) { return gEngine && gEngine->midiSyncTransport(kind); }
JNIEXPORT jboolean JNICALL JNI_FN(nativeMidiSyncSongPosition)(JNIEnv*, jobject, jint s) { return gEngine && gEngine->midiSyncSongPosition(s); }
JNIEXPORT void JNICALL JNI_FN(nativeScratchTrack)(JNIEnv*, jobject, jint t) { if (gEngine) gEngine->scratcher().setTrack(t); }
JNIEXPORT void JNICALL JNI_FN(nativeScratchTouch)(JNIEnv*, jobject, jboolean d) { if (gEngine) gEngine->scratcher().touch(d); }
JNIEXPORT void JNICALL JNI_FN(nativeScratchPosition)(JNIEnv*, jobject, jdouble s) { if (gEngine) gEngine->scratcher().position(s); }
JNIEXPORT void JNICALL JNI_FN(nativeScratchTouchAt)(JNIEnv*, jobject, jboolean d, jdouble t) { if (gEngine) gEngine->scratcher().touchAt(d, t); }
JNIEXPORT void JNICALL JNI_FN(nativeScratchPositionAt)(JNIEnv*, jobject, jdouble s, jdouble t) { if (gEngine) gEngine->scratcher().positionAt(s, t); }
JNIEXPORT void JNICALL JNI_FN(nativeScratchFaderAt)(JNIEnv*, jobject, jfloat lv, jdouble t) { if (gEngine) gEngine->scratcher().faderAt(lv, t); }
JNIEXPORT void JNICALL JNI_FN(nativeScratchMotor)(JNIEnv*, jobject, jboolean on) { if (gEngine) gEngine->scratcher().motor(on); }
JNIEXPORT void JNICALL JNI_FN(nativeScratchTorque)(JNIEnv*, jobject, jfloat start, jfloat stop) { if (gEngine) gEngine->scratcher().torque(start, stop); }
JNIEXPORT void JNICALL JNI_FN(nativeScratchCut)(JNIEnv*, jobject, jboolean c) { if (gEngine) gEngine->scratcher().cut(c); }
JNIEXPORT jfloat JNICALL JNI_FN(nativeScratchMix)(JNIEnv*, jobject) { return gEngine ? gEngine->scratcher().mix() : 0.f; }
JNIEXPORT void JNICALL JNI_FN(nativeScratchHold)(JNIEnv*, jobject, jboolean on) { if (gEngine) gEngine->scratcher().hold(on); }
JNIEXPORT void JNICALL JNI_FN(nativeScratchCue)(JNIEnv*, jobject, jint m) { if (gEngine) gEngine->scratcher().cue(m); }
JNIEXPORT void JNICALL JNI_FN(nativeScratchSource)(JNIEnv*, jobject, jint src) { if (gEngine) gEngine->scratcher().source(src); }
JNIEXPORT void JNICALL JNI_FN(nativeScratchFader)(JNIEnv*, jobject, jfloat lv) { if (gEngine) gEngine->scratcher().fader(lv); }
JNIEXPORT jint JNICALL JNI_FN(nativeScratchHistory)(JNIEnv* env, jobject, jfloatArray pos, jfloatArray gain, jfloatArray on) {
    if (!gEngine || !pos || !gain || !on) return 0;
    float p[1024], g[1024], o[1024];
    const int n = std::min<int>({ (int)env->GetArrayLength(pos), (int)env->GetArrayLength(gain), (int)env->GetArrayLength(on), 1024 });
    const int m = gEngine->scratcher().history(p, g, o, n);
    env->SetFloatArrayRegion(pos, 0, m, p); env->SetFloatArrayRegion(gain, 0, m, g); env->SetFloatArrayRegion(on, 0, m, o);
    return m;
}
JNIEXPORT void JNICALL JNI_FN(nativeScratchAuto)(JNIEnv*, jobject, jint div) { if (gEngine) gEngine->scratcher().autoCut(div); }
JNIEXPORT jfloat JNICALL JNI_FN(nativeScratchRate)(JNIEnv*, jobject) { return gEngine ? gEngine->scratcher().rate() : 1.f; }
JNIEXPORT jfloat JNICALL JNI_FN(nativeScratchPeaks)(JNIEnv* env, jobject, jfloatArray out, jfloat seconds) {
    if (!gEngine || !out) return -1.f;
    const jsize n = env->GetArrayLength(out);
    float buf[512];
    const int m = std::min<int>(n, 512);
    const float needle = gEngine->scratcher().peaks(buf, m, seconds, (float)gEngine->sampleRate());
    env->SetFloatArrayRegion(out, 0, m, buf);
    return needle;
}
JNIEXPORT jboolean JNICALL JNI_FN(nativeSetClick)(JNIEnv*, jobject, jint param, jfloat v) { return gEngine && finite(v) && gEngine->setClick(param, v); }
JNIEXPORT jboolean JNICALL JNI_FN(nativeSetCountIn)(JNIEnv*, jobject, jfloat ticks) { return gEngine && finite(ticks) && gEngine->setCountIn(ticks); }
// ---------------- MIDI out + audio device ----------------
JNIEXPORT jboolean JNICALL JNI_FN(nativeSetMidiOut)(JNIEnv*, jobject, jint track, jint ch) { return gEngine && gEngine->setMidiOut(track, ch); }
JNIEXPORT jboolean JNICALL JNI_FN(nativeSetMidiMap)(JNIEnv*, jobject, jint track, jint note, jint midi) { return gEngine && gEngine->setMidiMap(track, note, midi); }
JNIEXPORT jboolean JNICALL JNI_FN(nativeSetMidiClock)(JNIEnv*, jobject, jboolean on) { return gEngine && gEngine->setMidiClock(on); }
// MIDI thread: the queue's only consumer. out holds 3 longs per message.
JNIEXPORT jint JNICALL JNI_FN(nativePollMidi)(JNIEnv* env, jobject, jlongArray out) {
    if (!gEngine || !out) return 0;
    const int max = std::min<int>(env->GetArrayLength(out) / 3, 256);
    int64_t tmp[3 * 256];
    const int n = gEngine->pollMidi(tmp, max);
    if (n > 0) env->SetLongArrayRegion(out, 0, 3 * n, reinterpret_cast<const jlong*>(tmp));
    return n;
}
JNIEXPORT void JNICALL JNI_FN(nativeMidiAnchor)(JNIEnv* env, jobject, jlongArray out) {
    if (!gEngine || !out || env->GetArrayLength(out) < 3) return;
    int64_t tmp[3]; gEngine->midiAnchor(tmp);
    env->SetLongArrayRegion(out, 0, 3, reinterpret_cast<const jlong*>(tmp));
}
JNIEXPORT jboolean JNICALL JNI_FN(nativeSetOutputDevice)(JNIEnv*, jobject, jint id) { return gEngine && gEngine->setOutputDevice(id); }

// Builds an immutable pattern from parallel arrays, fully validated, then hands it to the engine.
// jFlags[i] = ratchet | condEvery << 4 | condPhase << 8. jLockIds / jLockVals: 2 per event (-1 = none).
static seq::Pattern* buildPattern(JNIEnv* env, jint track, jint lengthTicks,
        jintArray jTicks, jintArray jLens, jintArray jNotes, jfloatArray jVels, jfloatArray jProbs,
        jintArray jFlags, jintArray jLockIds, jfloatArray jLockVals) {
    if (track < 0 || track >= seq::kTracks) return nullptr;
    if (lengthTicks < 240 || lengthTicks > seq::kMaxBars * 4 * seq::kPpqn) return nullptr;   // 1 step … 64 bars
    if (!jTicks || !jLens || !jNotes || !jVels || !jProbs || !jFlags || !jLockIds || !jLockVals) return nullptr;
    const jsize n = env->GetArrayLength(jTicks);
    if (n < 0 || n > seq::kMaxEvents || env->GetArrayLength(jLens) != n || env->GetArrayLength(jNotes) != n ||
        env->GetArrayLength(jVels) != n || env->GetArrayLength(jProbs) != n || env->GetArrayLength(jFlags) != n ||
        env->GetArrayLength(jLockIds) != 2 * n || env->GetArrayLength(jLockVals) != 2 * n) return nullptr;
    auto* p = new (std::nothrow) seq::Pattern();
    if (!p) return nullptr;
    std::unique_ptr<jint[]> t(new (std::nothrow) jint[n + 1]), l(new (std::nothrow) jint[n + 1]), no(new (std::nothrow) jint[n + 1]);
    std::unique_ptr<jfloat[]> v(new (std::nothrow) jfloat[n + 1]), pr(new (std::nothrow) jfloat[n + 1]);
    std::unique_ptr<jint[]> fl(new (std::nothrow) jint[n + 1]), li(new (std::nothrow) jint[2 * n + 1]);
    std::unique_ptr<jfloat[]> lv(new (std::nothrow) jfloat[2 * n + 1]);
    if (!t || !l || !no || !v || !pr || !fl || !li || !lv) { delete p; return nullptr; }
    env->GetIntArrayRegion(jFlags, 0, n, fl.get()); env->GetIntArrayRegion(jLockIds, 0, 2 * n, li.get());
    env->GetFloatArrayRegion(jLockVals, 0, 2 * n, lv.get());
    env->GetIntArrayRegion(jTicks, 0, n, t.get()); env->GetIntArrayRegion(jLens, 0, n, l.get());
    env->GetIntArrayRegion(jNotes, 0, n, no.get());
    env->GetFloatArrayRegion(jVels, 0, n, v.get()); env->GetFloatArrayRegion(jProbs, 0, n, pr.get());
    p->lengthTicks = lengthTicks;
    int c = 0;
    for (jsize i = 0; i < n; ++i) {
        const int maxNote = 127;                          // (sampler pads are 0…15; the engine ignores the rest)
        if (t[i] < 0 || t[i] >= lengthTicks || l[i] < 1 || l[i] > lengthTicks) continue;   // drop invalid events
        if (no[i] < 0 || no[i] > maxNote || !finite(v[i]) || !finite(pr[i])) continue;
        seq::Event e{t[i], l[i], (int16_t)no[i], std::clamp(v[i], 0.f, 1.f), std::clamp(pr[i], 0.f, 1.f)};
        e.ratchet = (int8_t)std::clamp(fl[i] & 0xF, 1, 4);
        e.condEvery = (int8_t)std::clamp((fl[i] >> 4) & 0xF, 1, 8);
        // condEvery 1: the phase says ALWAYS (0), FILL only (1) or NOT in a fill (2)
        e.condPhase = (int8_t)std::clamp((fl[i] >> 8) & 0xF, 0, e.condEvery > 1 ? e.condEvery - 1 : seq::kNotInFill);
        if (e.condEvery == 1 && e.condPhase == seq::kOnlyInFill) p->fills = true;
        for (int k = 0; k < seq::kLocks; ++k) {
            const int id = li[2 * i + k]; const float val = lv[2 * i + k];
            // Locks: a known synth param id and an in-range finite value (applied on synth tracks only).
            if (id >= 0 && id < synth::kParamCount && finite(val) && val >= synth::kRanges[id].lo && val <= synth::kRanges[id].hi) {
                e.lockId[k] = (int8_t)id; e.lockVal[k] = val;
            }
        }
        p->events[c++] = e;
    }
    p->count = c;
    // sorted by tick, so the audio thread only looks at the events near the playhead (see seq::Pattern)
    std::stable_sort(p->events, p->events + c, [](const seq::Event& x, const seq::Event& y) { return x.tick < y.tick; });
    int32_t reach = 0;
    for (int i = 0; i < c; ++i) if (p->events[i].ratchet > 1) reach = std::max(reach, p->events[i].length);
    p->reach = reach + 2 * 480 / 4 + 1;      // + the most swing can delay a note (0.25 · 2 · an 1/8 = 240 ticks)
    p->sorted = true;
    return p;
}

JNIEXPORT jboolean JNICALL JNI_FN(nativeSetPattern)(JNIEnv* env, jobject, jint track, jint lengthTicks,
        jintArray jTicks, jintArray jLens, jintArray jNotes, jfloatArray jVels, jfloatArray jProbs,
        jintArray jFlags, jintArray jLockIds, jfloatArray jLockVals) {
    if (!gEngine) return JNI_FALSE;
    seq::Pattern* p = buildPattern(env, track, lengthTicks, jTicks, jLens, jNotes, jVels, jProbs, jFlags, jLockIds, jLockVals);
    return p && gEngine->setPattern(track, p);      // takes ownership
}
// The same pattern, staged for the next scene change (an empty pattern is sent as no events).
JNIEXPORT jboolean JNICALL JNI_FN(nativeQueuePattern)(JNIEnv* env, jobject, jint track, jint lengthTicks,
        jintArray jTicks, jintArray jLens, jintArray jNotes, jfloatArray jVels, jfloatArray jProbs,
        jintArray jFlags, jintArray jLockIds, jfloatArray jLockVals) {
    if (!gEngine) return JNI_FALSE;
    seq::Pattern* p = buildPattern(env, track, lengthTicks, jTicks, jLens, jNotes, jVels, jProbs, jFlags, jLockIds, jLockVals);
    return p && gEngine->queuePattern(track, p);
}
JNIEXPORT jboolean JNICALL JNI_FN(nativeCommitScene)(JNIEnv*, jobject, jint loopTicks, jint tag) {
    return gEngine && gEngine->commitScene(loopTicks, tag);
}

// ---------------- LIVE ----------------
JNIEXPORT jboolean JNICALL JNI_FN(nativeLaunchScene)(JNIEnv*, jobject, jint line, jint tag, jint mode, jfloat fromBars, jint cut) {
    return gEngine && finite(fromBars) && gEngine->launchScene(line, tag, mode, fromBars, (uint32_t)cut);
}
JNIEXPORT jboolean JNICALL JNI_FN(nativeStageLevel)(JNIEnv*, jobject, jint strip, jfloat volDb, jfloat pan) {
    return gEngine && gEngine->stageLevel(strip, volDb, pan);
}
JNIEXPORT jboolean JNICALL JNI_FN(nativeQueueMix)(JNIEnv*, jobject, jint line, jint mutes, jint solos, jboolean levels) {
    return gEngine && gEngine->queueMix(line, (uint32_t)mutes, (uint32_t)solos, levels);
}
JNIEXPORT jboolean JNICALL JNI_FN(nativeLiveDrop)(JNIEnv*, jobject, jint cut, jint line, jint grace) {
    return gEngine && gEngine->liveDrop((uint32_t)cut, line, grace);
}
JNIEXPORT jboolean JNICALL JNI_FN(nativeLiveBuild)(JNIEnv*, jobject, jint bars, jint parts) { return gEngine && gEngine->liveBuild(bars, parts); }
JNIEXPORT jboolean JNICALL JNI_FN(nativeLiveBuildHand)(JNIEnv*, jobject, jfloat amount, jint parts) { return gEngine && gEngine->liveBuildHand(amount, parts); }
JNIEXPORT jboolean JNICALL JNI_FN(nativeLiveRoll)(JNIEnv*, jobject, jint ticks) { return gEngine && gEngine->liveRoll(ticks); }
JNIEXPORT jboolean JNICALL JNI_FN(nativeLiveFill)(JNIEnv*, jobject, jboolean on, jint drums, jint track, jint note) {
    return gEngine && gEngine->liveFill(on, (uint32_t)drums, track, note);
}
JNIEXPORT void JNICALL JNI_FN(nativeGetLive)(JNIEnv* env, jobject, jdoubleArray out) {
    if (!gEngine || !out || env->GetArrayLength(out) < AudioEngine::kLiveTel) return;
    double tmp[AudioEngine::kLiveTel]; gEngine->getLive(tmp);
    env->SetDoubleArrayRegion(out, 0, AudioEngine::kLiveTel, tmp);
}

JNIEXPORT jboolean JNICALL JNI_FN(nativeRepeatOn)(JNIEnv*, jobject, jint track, jint note, jint rate, jfloat vel) {
    return gEngine && finite(vel) && rate >= 40 && rate <= 1920 && gEngine->repeatOn(track, note, rate, vel);
}
JNIEXPORT jboolean JNICALL JNI_FN(nativePerformConfig)(JNIEnv*, jobject, jint mode, jint rate, jfloat spreadMs) {
    return gEngine && gEngine->performConfig(mode, rate, spreadMs);
}
JNIEXPORT jboolean JNICALL JNI_FN(nativePerformOn)(JNIEnv* env, jobject, jint track, jintArray jNotes, jint bass, jfloat vel) {
    if (!gEngine || !jNotes) return false;
    const jsize n = env->GetArrayLength(jNotes);
    if (n < 0 || n > seq::kPerfNotes) return false;
    jint buf[seq::kPerfNotes];
    env->GetIntArrayRegion(jNotes, 0, n, buf);
    int notes[seq::kPerfNotes];
    for (int i = 0; i < n; ++i) notes[i] = buf[i];
    return gEngine->performOn(track, notes, n, bass, vel);
}
JNIEXPORT jboolean JNICALL JNI_FN(nativePerformOff)(JNIEnv*, jobject, jint track) { return gEngine && gEngine->performOff(track); }
JNIEXPORT jboolean JNICALL JNI_FN(nativeRepeatOff)(JNIEnv*, jobject, jint track, jint note) {
    return gEngine && track >= 0 && track < seq::kTracks && gEngine->repeatOff(track, note);
}
JNIEXPORT jboolean JNICALL JNI_FN(nativeRepeatVelocity)(JNIEnv*, jobject, jfloat v) {
    return gEngine && finite(v) && gEngine->repeatVelocity(v);
}
JNIEXPORT jboolean JNICALL JNI_FN(nativeSetChannel)(JNIEnv*, jobject, jint strip, jint param, jfloat value) {
    if (!gEngine || !finite(value)) return JNI_FALSE;
    if (param == 0 && (value < -60.f || value > 6.f)) return JNI_FALSE;
    if (param == 1 && (value < -1.f || value > 1.f)) return JNI_FALSE;
    if (param == 4 && (value < -1.f || value >= (float)AudioEngine::kTracks)) return JNI_FALSE;
    if (param == 5 && (value < 0.f || value > 1.f)) return JNI_FALSE;
    if (param == 6 && (value < 20.f || value > 1000.f)) return JNI_FALSE;
    // EQ params (16+) are range-checked by AudioEngine::setChannel via eq::set
    return gEngine->setChannel(strip, param, value);
}
static inline bool unit(float v) { return finite(v) && v >= 0.f && v <= 1.f; }
JNIEXPORT jboolean JNICALL JNI_FN(nativeFxOn)(JNIEnv*, jobject, jint id, jfloat x, jfloat y) {
    return gEngine && unit(x) && unit(y) && gEngine->fxOn(id, x, y);
}
JNIEXPORT jboolean JNICALL JNI_FN(nativeFxMove)(JNIEnv*, jobject, jint id, jfloat x, jfloat y) {
    return gEngine && unit(x) && unit(y) && gEngine->fxMove(id, x, y);
}
JNIEXPORT jboolean JNICALL JNI_FN(nativeFxOff)(JNIEnv*, jobject, jint id) { return gEngine && gEngine->fxOff(id); }
JNIEXPORT jboolean JNICALL JNI_FN(nativeFxAllOff)(JNIEnv*, jobject) { return gEngine && gEngine->fxAllOff(); }
JNIEXPORT jboolean JNICALL JNI_FN(nativeFxTarget)(JNIEnv*, jobject, jint id, jint track) { return gEngine && gEngine->fxTarget(id, track); }
JNIEXPORT jboolean JNICALL JNI_FN(nativeSoundOff)(JNIEnv*, jobject) { return gEngine && gEngine->soundOff(); }

// Visualizer: bands (≤64), waveform (≤1024), energy (3). Region copies only.
JNIEXPORT void JNICALL JNI_FN(nativeGetVisual)(JNIEnv* env, jobject, jfloatArray jBands, jfloatArray jWave, jfloatArray jEnergy) {
    if (!gEngine || !jBands || !jWave || !jEnergy || env->GetArrayLength(jEnergy) < 3) return;
    const int nb = std::min<jsize>(env->GetArrayLength(jBands), viz::kMaxBands);
    const int nw = std::min<jsize>(env->GetArrayLength(jWave), viz::kFft);
    const int ne = env->GetArrayLength(jEnergy) >= 5 ? 5 : 3;
    float b[viz::kMaxBands], w[viz::kFft], e[5] = {};
    if (nb < 1) return;
    gEngine->getVisual(b, nb, w, nw, e, ne);
    env->SetFloatArrayRegion(jBands, 0, nb, b);
    env->SetFloatArrayRegion(jWave, 0, nw, w);
    env->SetFloatArrayRegion(jEnergy, 0, ne, e);
}
JNIEXPORT void JNICALL JNI_FN(nativeGetLoudness)(JNIEnv* env, jobject, jfloatArray out) {
    if (!gEngine || !out || env->GetArrayLength(out) < 6) return;
    float o[6]; gEngine->getLoudness(o);
    env->SetFloatArrayRegion(out, 0, 6, o);
}
JNIEXPORT void JNICALL JNI_FN(nativeGetMasterGr)(JNIEnv* env, jobject, jfloatArray out) {
    if (!gEngine || !out || env->GetArrayLength(out) < 2) return;
    float o[2]; gEngine->getMasterGr(o);
    env->SetFloatArrayRegion(out, 0, 2, o);
}
JNIEXPORT void JNICALL JNI_FN(nativeSetEqTap)(JNIEnv*, jobject, jint strip) { if (gEngine) gEngine->setEqTap(strip); }
// EQ analyzer: pre / post bands (same length, ≤ viz::kMaxBands) and the 8 bands' dynamic gain.
JNIEXPORT void JNICALL JNI_FN(nativeGetEqSpectrum)(JNIEnv* env, jobject, jfloatArray jPre, jfloatArray jPost, jfloatArray jDyn) {
    if (!gEngine || !jPre || !jPost || !jDyn || env->GetArrayLength(jDyn) < eq::kBands) return;
    const int nb = std::min<jsize>(std::min(env->GetArrayLength(jPre), env->GetArrayLength(jPost)), viz::kMaxBands);
    if (nb < 1) return;
    float a[viz::kMaxBands], b[viz::kMaxBands], d[eq::kBands];
    gEngine->getEqSpectrum(a, b, nb, d);
    env->SetFloatArrayRegion(jPre, 0, nb, a);
    env->SetFloatArrayRegion(jPost, 0, nb, b);
    env->SetFloatArrayRegion(jDyn, 0, eq::kBands, d);
}
JNIEXPORT void JNICALL JNI_FN(nativeResetLoudness)(JNIEnv*, jobject) { if (gEngine) gEngine->resetLoudness(); }
JNIEXPORT jint JNICALL JNI_FN(nativeGetStereo)(JNIEnv* env, jobject, jfloatArray jMid, jfloatArray jSide) {
    if (!gEngine || !jMid || !jSide) return 0;
    const int n = std::min<jsize>(std::min(env->GetArrayLength(jMid), env->GetArrayLength(jSide)), (jsize)2048);   // = AudioEngine::kScope
    float m[2048], sd[2048];
    const int got = gEngine->getStereo(m, sd, n);
    env->SetFloatArrayRegion(jMid, 0, got, m);
    env->SetFloatArrayRegion(jSide, 0, got, sd);
    return got;
}

JNIEXPORT jint JNICALL JNI_FN(nativePollRecord)(JNIEnv* env, jobject, jdoubleArray out) {
    if (!gEngine || !out || env->GetArrayLength(out) < 4) return 0;
    double tmp[4];
    const int type = gEngine->pollRecord(tmp);
    if (type) env->SetDoubleArrayRegion(out, 0, 4, tmp);
    return type;
}
JNIEXPORT void JNICALL JNI_FN(nativeGetTransport)(JNIEnv* env, jobject, jdoubleArray out) {
    if (!gEngine || !out || env->GetArrayLength(out) < 21) return;
    double tmp[32] = {};
    gEngine->getTransport(tmp);
    // [21..24] (Link / SYNC IN) for callers with room for them; older 21-slot callers still get the rest
    env->SetDoubleArrayRegion(out, 0, std::min<jsize>(25, env->GetArrayLength(out)), tmp);
}

// ---------------- drum synth ----------------
JNIEXPORT jboolean JNICALL JNI_FN(nativeDrumTrigger)(JNIEnv*, jobject, jint track, jint slot, jfloat vel) {
    return gEngine && slot >= 0 && slot < drums::kSlots && finite(vel) && gEngine->drumTrigger(track, slot, std::clamp(vel, 0.f, 1.f));
}
JNIEXPORT jboolean JNICALL JNI_FN(nativeDrumParam)(JNIEnv*, jobject, jint track, jint slot, jint id, jfloat v) {
    if (!gEngine || !finite(v)) return JNI_FALSE;
    if (slot == drums::kBusSlot) {                       // kit-wide character bus, all 0..1
        if (id < 0 || id >= drums::kBusParamCount) return JNI_FALSE;
        return gEngine->drumParam(track, slot, id, std::clamp(v, 0.f, 1.f));
    }
    if (slot < 0 || slot >= drums::kSlots || id < 0 || id >= drums::kParamCount) return JNI_FALSE;
    return gEngine->drumParam(track, slot, id, std::clamp(v, drums::kRanges[id].lo, drums::kRanges[id].hi));
}
JNIEXPORT void JNICALL JNI_FN(nativeGetDrumTelemetry)(JNIEnv* env, jobject, jint track, jfloatArray jLevels, jintArray jHits) {
    if (!gEngine || !jLevels || !jHits || env->GetArrayLength(jLevels) < drums::kSlots || env->GetArrayLength(jHits) < drums::kSlots) return;
    float lv[drums::kSlots]; int32_t h[drums::kSlots];
    gEngine->getDrumTelemetry(track, lv, h);
    env->SetFloatArrayRegion(jLevels, 0, drums::kSlots, lv);
    env->SetIntArrayRegion(jHits, 0, drums::kSlots, reinterpret_cast<jint*>(h));
}

} // extern "C"

extern "C" JNIEXPORT jlong JNICALL JNI_FN(liveCursor)(JNIEnv*, jobject) {
    return gEngine ? gEngine->liveCursor() : 0;
}

extern "C" JNIEXPORT jboolean JNICALL JNI_FN(liveCopy)(JNIEnv* env, jobject, jlong end, jint rate, jobject buffer) {
    if (!gEngine || !buffer || rate < 8000 || rate > 384000 || end < 0) return false;
    const jlong bytes = env->GetDirectBufferCapacity(buffer);
    if (bytes <= 0 || bytes > (1 << 23) || bytes % 4) return false;
    auto* dst = static_cast<int32_t*>(env->GetDirectBufferAddress(buffer));
    return dst && uintptr_t(dst) % alignof(int32_t) == 0 && gEngine->liveCopy(end, int(bytes / 4), rate, dst);
}
