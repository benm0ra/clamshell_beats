// SPDX-License-Identifier: GPL-3.0-or-later
// LOAD TEST: the heavy 8-track scene renders (under ASan + UBSan, so slowly) and reports a sane share of a core.
#include "AudioEngine.h"
#include "Decoder.h"
#include <cmath>
#include <cstdio>

std::unique_ptr<SampleBuffer> decodeAudioFd(int, const char** err, DecodeProgress*) { if (err) *err = "stub"; return nullptr; }

int main() {
    float peak = 0.f;
    const float share = AudioEngine::benchHeavy(1.0f, 48000, &peak);
    const bool ok = std::isfinite(share) && share > 0.f && peak > 0.05f && std::isfinite(peak);   // it really plays
    std::printf("LOAD TEST: heavy 8-track scene, 1 s at 48 kHz: %.1f%% of a core, peak %.2f  %s\n", share * 100.f, peak, ok ? "PASS" : "FAIL");
    return ok ? 0 : 1;
}
