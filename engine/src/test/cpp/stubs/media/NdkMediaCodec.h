// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
#include "NdkMediaFormat.h"
struct AMediaCodec;
struct AMediaCodecBufferInfo { int32_t offset, size; int64_t presentationTimeUs; uint32_t flags; };
enum { AMEDIACODEC_BUFFER_FLAG_END_OF_STREAM = 4 };
enum { AMEDIACODEC_INFO_OUTPUT_BUFFERS_CHANGED = -3, AMEDIACODEC_INFO_OUTPUT_FORMAT_CHANGED = -2, AMEDIACODEC_INFO_TRY_AGAIN_LATER = -1 };
AMediaCodec* AMediaCodec_createDecoderByType(const char* mime);
media_status_t AMediaCodec_delete(AMediaCodec*);
media_status_t AMediaCodec_configure(AMediaCodec*, const AMediaFormat*, void* surface, void* crypto, uint32_t flags);
media_status_t AMediaCodec_start(AMediaCodec*);
media_status_t AMediaCodec_stop(AMediaCodec*);
AMediaFormat* AMediaCodec_getOutputFormat(AMediaCodec*);
ssize_t AMediaCodec_dequeueInputBuffer(AMediaCodec*, int64_t timeoutUs);
uint8_t* AMediaCodec_getInputBuffer(AMediaCodec*, size_t i, size_t* cap);
media_status_t AMediaCodec_queueInputBuffer(AMediaCodec*, size_t i, off_t offset, size_t size, uint64_t time, uint32_t flags);
ssize_t AMediaCodec_dequeueOutputBuffer(AMediaCodec*, AMediaCodecBufferInfo*, int64_t timeoutUs);
uint8_t* AMediaCodec_getOutputBuffer(AMediaCodec*, size_t i, size_t* size);
media_status_t AMediaCodec_releaseOutputBuffer(AMediaCodec*, size_t i, bool render);
