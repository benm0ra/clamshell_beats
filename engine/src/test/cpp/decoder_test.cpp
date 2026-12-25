// SPDX-License-Identifier: GPL-3.0-or-later
// Decoder.cpp's loop against a pretend platform decoder: 16-bit stereo "MP3" packets go in, the same come out, and
// the decoder can fail, hang or never flag its end. A load must always finish: one that doesn't blocks every later one.
#include "Decoder.h"
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>
#include <unistd.h>
#include <media/NdkMediaCodec.h>
#include <media/NdkMediaExtractor.h>

static int fails = 0;
static void check(bool ok, const char* what) { std::printf("%s %s\n", ok ? "PASS" : "FAIL", what); if (!ok) ++fails; }

constexpr int kPackets = 50, kFrames = 441, kNever = 1 << 30;      // 50 packets of 10 ms at 44.1 kHz
constexpr int kLimit = 200000;                                     // more calls than any load may need: it's stuck

struct Plan {
    int inErrorAt = kNever, outErrorAt = kNever;                   // an error for good from this packet on
    int stallAt = kNever;                                          // takes nothing and gives nothing from here on
    bool flagsEnd = true, changesFormat = true;
};
static struct State {
    Plan plan;
    int read = 0, in = 0, out = 0, calls = 0, pendingSize = 0, open = 0;
    bool eosIn = false, eosOut = false, formatSaid = false;
    int16_t buf[2 * kFrames] = {};
} S;

struct AMediaFormat { int32_t enc = 2; };
struct AMediaExtractor { int dummy = 0; };
struct AMediaCodec { int dummy = 0; };

static void tick() { if (++S.calls > kLimit) { std::printf("FAIL the load never ends\n"); std::fflush(stdout); std::_Exit(1); } }

static AMediaFormat* newFormat() { ++S.open; return new AMediaFormat; }
media_status_t AMediaFormat_delete(AMediaFormat* f) { --S.open; delete f; return AMEDIA_OK; }
bool AMediaFormat_getString(AMediaFormat*, const char*, const char** out) { *out = "audio/mpeg"; return true; }
bool AMediaFormat_getInt32(AMediaFormat* f, const char* key, int32_t* out) {
    if (!std::strcmp(key, "sample-rate")) *out = 44100; else if (!std::strcmp(key, "channel-count")) *out = 2; else *out = f->enc;
    return true;
}
bool AMediaFormat_getInt64(AMediaFormat*, const char*, int64_t* out) { *out = kPackets * 10000; return true; }
void AMediaFormat_setInt32(AMediaFormat*, const char*, int32_t) {}

AMediaExtractor* AMediaExtractor_new() { ++S.open; return new AMediaExtractor; }
media_status_t AMediaExtractor_delete(AMediaExtractor* e) { --S.open; delete e; return AMEDIA_OK; }
media_status_t AMediaExtractor_setDataSourceFd(AMediaExtractor*, int, off_t, off_t) { return AMEDIA_OK; }
size_t AMediaExtractor_getTrackCount(AMediaExtractor*) { return 1; }
AMediaFormat* AMediaExtractor_getTrackFormat(AMediaExtractor*, size_t) { return newFormat(); }
media_status_t AMediaExtractor_selectTrack(AMediaExtractor*, size_t) { return AMEDIA_OK; }
ssize_t AMediaExtractor_readSampleData(AMediaExtractor*, uint8_t*, size_t) { return S.read < kPackets ? 100 : -1; }
int64_t AMediaExtractor_getSampleTime(AMediaExtractor*) { return S.read < kPackets ? S.read * 10000 : -1; }
bool AMediaExtractor_advance(AMediaExtractor*) { ++S.read; return S.read < kPackets; }

AMediaCodec* AMediaCodec_createDecoderByType(const char*) { ++S.open; return new AMediaCodec; }
media_status_t AMediaCodec_delete(AMediaCodec* c) { --S.open; delete c; return AMEDIA_OK; }
media_status_t AMediaCodec_configure(AMediaCodec*, const AMediaFormat*, void*, void*, uint32_t) { return AMEDIA_OK; }
media_status_t AMediaCodec_start(AMediaCodec*) { return AMEDIA_OK; }
media_status_t AMediaCodec_stop(AMediaCodec*) { return AMEDIA_OK; }
AMediaFormat* AMediaCodec_getOutputFormat(AMediaCodec*) { return newFormat(); }
ssize_t AMediaCodec_dequeueInputBuffer(AMediaCodec*, int64_t) {
    tick();
    if (S.in >= S.plan.inErrorAt) return AMEDIA_ERROR_UNKNOWN;
    if (S.in >= S.plan.stallAt || S.in - S.out >= 4) return AMEDIACODEC_INFO_TRY_AGAIN_LATER;
    return 0;
}
uint8_t* AMediaCodec_getInputBuffer(AMediaCodec*, size_t, size_t* cap) { static uint8_t b[256]; *cap = sizeof b; return b; }
media_status_t AMediaCodec_queueInputBuffer(AMediaCodec*, size_t, off_t, size_t, uint64_t, uint32_t flags) {
    if (flags & AMEDIACODEC_BUFFER_FLAG_END_OF_STREAM) S.eosIn = true; else ++S.in;
    return AMEDIA_OK;
}
ssize_t AMediaCodec_dequeueOutputBuffer(AMediaCodec*, AMediaCodecBufferInfo* info, int64_t) {
    tick();
    if (S.out >= S.plan.outErrorAt) return AMEDIA_ERROR_UNKNOWN;
    if (S.out >= S.plan.stallAt) return AMEDIACODEC_INFO_TRY_AGAIN_LATER;
    if (S.plan.changesFormat && !S.formatSaid) { S.formatSaid = true; return AMEDIACODEC_INFO_OUTPUT_FORMAT_CHANGED; }
    if (S.out < S.in) {
        for (auto& x : S.buf) x = (int16_t)(1000 + S.out);
        *info = {0, (int32_t)sizeof S.buf, S.out * 10000, 0};
        ++S.out;
        return 0;
    }
    if (S.eosIn && S.plan.flagsEnd && !S.eosOut) { S.eosOut = true; *info = {0, 0, 0, AMEDIACODEC_BUFFER_FLAG_END_OF_STREAM}; return 0; }
    return AMEDIACODEC_INFO_TRY_AGAIN_LATER;
}
uint8_t* AMediaCodec_getOutputBuffer(AMediaCodec*, size_t, size_t* size) { *size = sizeof S.buf; return reinterpret_cast<uint8_t*>(S.buf); }
media_status_t AMediaCodec_releaseOutputBuffer(AMediaCodec*, size_t, bool) { return AMEDIA_OK; }

static const char* why = nullptr;
static std::unique_ptr<SampleBuffer> load(const Plan& p, DecodeProgress* prog = nullptr) {
    S = State{}; S.plan = p; why = nullptr;
    char path[] = "/tmp/decoder_test_XXXXXX";
    const int fd = mkstemp(path);
    if (fd < 0) { std::printf("FAIL no temp file\n"); std::exit(1); }
    unlink(path);
    const char junk[64] = "not a WAV";
    if (write(fd, junk, sizeof junk) != (ssize_t)sizeof junk) std::exit(1);
    return decodeAudioFd(fd, &why, prog);
}
static bool said(const char* s) { return why && std::string(why).find(s) != std::string::npos; }

int main() {
    const int64_t all = (int64_t)kPackets * kFrames;
    { auto b = load({}); check(b && b->frames == all && b->channels == 2 && b->sampleRate == 44100, "a good file decodes whole");
      check(b && b->data.back() == (1000 + kPackets - 1) / 32768.f, "and in order"); }
    { Plan p; p.flagsEnd = false; auto b = load(p); check(b && b->frames == all, "a decoder that never flags its end: the whole file, and it ends"); }
    { Plan p; p.outErrorAt = 10; check(!load(p) && said("failed"), "an error on the output side ends the load"); }
    { Plan p; p.outErrorAt = 0; check(!load(p) && said("failed"), "an error before any sound ends the load"); }
    { Plan p; p.inErrorAt = 10; check(!load(p) && said("failed"), "an error on the input side ends the load"); }
    check(decodeErrorCode(why) == kErrFormat, "told to the player as a format problem");
    { Plan p; p.stallAt = 10; check(!load(p) && said("stopped answering"), "a decoder that hangs before the end is given up on"); }
    { // CANCEL while the decoder hangs: at the next pass, not after the wait
      Plan p; p.stallAt = 10; int calls = 0; DecodeProgress prog; prog.report = [&](float) { return ++calls < 40; };
      check(!load(p, &prog) && said("cancelled") && decodeErrorCode(why) == kErrCancelled, "CANCEL is heard while the decoder hangs");
      check(calls == 40, "on the very next pass"); }
    { DecodeProgress prog; float last = 0.f; bool back = false; prog.report = [&](float f) { if (f < last) back = true; last = f; return true; };
      auto b = load({}, &prog); check(b && !back && last > 0.f, "the progress never runs backwards"); }
    check(S.open == 0, "nothing left open");
    { Plan p; p.outErrorAt = 5; load(p); check(S.open == 0, "nor after a failure"); }
    if (fails) { std::printf("%d failed\n", fails); return 1; }
    std::printf("decoder: all passed\n");
    return 0;
}
