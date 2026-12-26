// SPDX-License-Identifier: GPL-3.0-or-later
// The few NDK media calls Decoder.cpp makes, for the desktop tests. decoder_test.cpp plays the platform.
#pragma once
#include <cstdint>
#include <sys/types.h>
struct AMediaFormat;
enum media_status_t { AMEDIA_OK = 0, AMEDIA_ERROR_UNKNOWN = -10000 };
inline const char* AMEDIAFORMAT_KEY_MIME = "mime";
inline const char* AMEDIAFORMAT_KEY_SAMPLE_RATE = "sample-rate";
inline const char* AMEDIAFORMAT_KEY_CHANNEL_COUNT = "channel-count";
inline const char* AMEDIAFORMAT_KEY_DURATION = "durationUs";
inline const char* AMEDIAFORMAT_KEY_PCM_ENCODING = "pcm-encoding";
media_status_t AMediaFormat_delete(AMediaFormat*);
bool AMediaFormat_getString(AMediaFormat*, const char* key, const char** out);
bool AMediaFormat_getInt32(AMediaFormat*, const char* key, int32_t* out);
bool AMediaFormat_getInt64(AMediaFormat*, const char* key, int64_t* out);
void AMediaFormat_setInt32(AMediaFormat*, const char* key, int32_t v);
