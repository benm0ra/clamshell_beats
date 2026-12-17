// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
#include <cmath>
#include <cstdint>

// Which PCM encoding a decoder really hands back, judged from how many bytes it delivers per second of audio.
//
// Asked for float output, some decoders (Android's FLAC one, CI 2026-12-17) still say "float" in their output
// format but deliver 16-bit samples: read as 4-byte floats, every file came back half as long and as noise.
// Bytes per sample per channel = bytes / (seconds × rate × channels) gives the real width.
namespace pcmsniff {
// android.media.AudioFormat encodings
constexpr int32_t kPcm8 = 3, kPcm16 = 2, kPcmFloat = 4, kPcm24Packed = 21, kPcm32 = 22;

inline int bytesPer(int32_t enc) {
    return enc == kPcm8 ? 1 : enc == kPcm16 ? 2 : enc == kPcm24Packed ? 3 : (enc == kPcmFloat || enc == kPcm32) ? 4 : 0;
}

/**
 * [reported]: the encoding the format claims. [bytes]: output bytes that cover [spanUs] microseconds of audio
 * (every buffer from the first up to, not including, the one at the end of the span). Returns [reported] when
 * the bytes agree with it (within 15 %) or there's too little to judge; otherwise the width the bytes show
 * (4 bytes keeps a 32-bit integer report, else float).
 */
inline int32_t settle(int32_t reported, double bytes, double spanUs, int rate, int channels) {
    const int rep = bytesPer(reported);
    if (rep == 0 || spanUs < 5000.0 || rate <= 0 || channels <= 0 || bytes <= 0) return reported;
    const double per = bytes / (spanUs * 1e-6 * rate * channels);
    if (std::fabs(per - rep) <= 0.15 * rep) return reported;
    if (std::fabs(per - 2.0) <= 0.4) return kPcm16;
    if (std::fabs(per - 3.0) <= 0.4) return kPcm24Packed;
    if (std::fabs(per - 4.0) <= 0.6) return reported == kPcm32 ? kPcm32 : kPcmFloat;
    if (std::fabs(per - 1.0) <= 0.25) return kPcm8;
    return reported;
}
} // namespace pcmsniff
