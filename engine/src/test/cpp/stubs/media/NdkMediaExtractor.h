// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
#include "NdkMediaFormat.h"
struct AMediaExtractor;
AMediaExtractor* AMediaExtractor_new();
media_status_t AMediaExtractor_delete(AMediaExtractor*);
media_status_t AMediaExtractor_setDataSourceFd(AMediaExtractor*, int fd, off_t offset, off_t length);
size_t AMediaExtractor_getTrackCount(AMediaExtractor*);
AMediaFormat* AMediaExtractor_getTrackFormat(AMediaExtractor*, size_t i);
media_status_t AMediaExtractor_selectTrack(AMediaExtractor*, size_t i);
ssize_t AMediaExtractor_readSampleData(AMediaExtractor*, uint8_t* buf, size_t cap);
int64_t AMediaExtractor_getSampleTime(AMediaExtractor*);
bool AMediaExtractor_advance(AMediaExtractor*);
