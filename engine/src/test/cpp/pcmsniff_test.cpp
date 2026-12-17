// SPDX-License-Identifier: GPL-3.0-or-later
#include "PcmSniff.h"
#include <cstdio>
#include <cstdlib>
using namespace pcmsniff;

static int fails = 0;
static void check(bool ok, const char* what) { std::printf("%s %s\n", ok ? "PASS" : "FAIL", what); if (!ok) ++fails; }

int main() {
    // 100 ms of 44.1 kHz stereo
    const double us = 100000.0; const int sr = 44100, ch = 2;
    const double frames = sr * us * 1e-6;
    check(settle(kPcmFloat, frames * ch * 2, us, sr, ch) == kPcm16, "says float, delivers 16-bit (the FLAC bug) -> 16-bit");
    check(settle(kPcmFloat, frames * ch * 4, us, sr, ch) == kPcmFloat, "says float, delivers float -> float");
    check(settle(kPcm16, frames * ch * 2, us, sr, ch) == kPcm16, "16-bit as said -> 16-bit");
    check(settle(kPcm16, frames * ch * 4, us, sr, ch) == kPcmFloat, "says 16-bit, delivers 4 bytes -> float");
    check(settle(kPcm32, frames * ch * 4, us, sr, ch) == kPcm32, "32-bit int as said -> 32-bit int");
    check(settle(kPcmFloat, frames * 1 * 2, us, sr, 1) == kPcm16, "mono: says float, delivers 16-bit -> 16-bit");
    check(settle(kPcmFloat, frames * ch * 3, us, sr, ch) == kPcm24Packed, "3 bytes a sample -> 24-bit packed");
    check(settle(kPcmFloat, frames * ch * 4 * 1.1, us, sr, ch) == kPcmFloat, "a little jitter in the timestamps keeps the report");
    check(settle(kPcmFloat, 1000, 1000, sr, ch) == kPcmFloat, "too short a span to judge -> as reported");
    check(settle(kPcmFloat, frames * ch * 7, us, sr, ch) == kPcmFloat, "nonsense width -> as reported");
    check(settle(99, frames * ch * 2, us, sr, ch) == 99, "unknown encoding left alone");
    if (fails) { std::printf("%d failed\n", fails); return 1; }
    std::printf("pcmsniff: all passed\n");
    return 0;
}
