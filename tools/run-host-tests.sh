#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Builds and runs the engine's desktop tests under AddressSanitizer + UndefinedBehaviorSanitizer.
# Usage: tools/run-host-tests.sh   (needs g++ ≥ 11 or clang++ ≥ 14). Exits non-zero on any failure.
set -euo pipefail
cd "$(dirname "$0")/.."
CXX=${CXX:-g++}
SRC=engine/src/main/cpp
T=engine/src/test/cpp
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
FLAGS=(-std=c++20 -fno-exceptions -fno-rtti -O1 -g -Wall -Wextra -Werror -I"$SRC" -fsanitize=address,undefined -fno-sanitize-recover=all -fno-omit-frame-pointer)
# -fno-exceptions/-fno-rtti match the NDK build, so code that only compiles with exceptions fails here too.

run() {   # name, then compiler args
    local name=$1; shift
    echo "== $name"
    "$CXX" "${FLAGS[@]}" "$@" -o "$OUT/$name"
    "$OUT/$name"
}
run tape "$T/tape_test.cpp"
run analysis  "$SRC/Analysis.cpp" "$T/analysis_test.cpp"
run voice     -pthread "$T/voice_test.cpp"
run synth     "$T/synth_test.cpp"
run voiceosc  "$T/voiceosc_test.cpp"
# every factory synth preset through the DSP: the table is generated from FactoryPresets.kt
python3 tools/gen-preset-fixture.py core-model/src/main/kotlin/com/thorbox/model/FactoryPresets.kt "$OUT/factory_presets.inc"
run presets   -I"$OUT" "$T/preset_test.cpp"
# how loud each of them (and each drum kit) is beside its family. It renders over half an hour of audio, so it's built for
# speed: preset_test has already taken every sound through the sanitizers. For the table: run it with --csv.
echo "== preset_level"
"$CXX" -std=c++20 -fno-exceptions -fno-rtti -O2 -Wall -Wextra -Werror -pthread -I"$SRC" -I"$OUT" "$T/preset_level_test.cpp" -o "$OUT/preset_level"
"$OUT/preset_level"
run mod       -I"$OUT" "$T/mod_test.cpp"
run wavetap   -pthread -I"$OUT" "$T/wavetap_test.cpp"
run drums     "$T/drum_test.cpp"
run loudness  "$T/loudness_test.cpp"
run pcm       "$T/pcm_test.cpp"
run pcmsniff  "$T/pcmsniff_test.cpp"
# Decoder.cpp against a stand-in for the platform's codecs (test/cpp/stubs/media): how a load ends when a decoder misbehaves.
run decoder   -Wno-unused-parameter -I"$T/stubs" "$SRC/Decoder.cpp" "$T/decoder_test.cpp"
run sequencer "$T/sequencer_test.cpp"
# The engine test compiles AudioEngine.cpp against tiny Oboe/Android stubs (test/cpp/stubs).
run fx        "$T/fx_test.cpp"
run spectrum  "$T/spectrum_test.cpp"
run stretch   "$T/stretch_test.cpp"
run scratch   "$T/scratch_test.cpp"
run duck      "$T/duck_test.cpp"
run eq        "$T/eq_test.cpp"
run master    "$T/master_test.cpp"
run export    "$T/export_test.cpp"
# Ableton Link's wrapper: built once with exceptions + RTTI (Link needs them; nothing else may), then
# linked into the tests that compile the engine. Needs the submodule (git submodule update --init --recursive).
LINK=third_party/link
echo "== LinkSync.o"
"$CXX" -std=c++20 -fexceptions -frtti -O1 -g -Wall -Wextra -Werror -Wno-unused-parameter -I"$SRC" -isystem "$LINK/include" \
    -isystem "$LINK/modules/asio-standalone/asio/include" -DLINK_PLATFORM_UNIX=1 -DLINK_PLATFORM_LINUX=1 \
    -fsanitize=address,undefined -fno-sanitize-recover=all -fno-omit-frame-pointer -c "$SRC/LinkSync.cpp" -o "$OUT/LinkSync.o"
ENGINE=("$SRC/AudioEngine.cpp" "$SRC/AudioRender.cpp" "$SRC/AudioExport.cpp" "$SRC/Analysis.cpp" "$SRC/Bench.cpp" "$OUT/LinkSync.o")
run link      -pthread -Wno-unused-parameter -I"$T/stubs" "${ENGINE[@]}" "$T/link_test.cpp"
run midisync  -pthread -Wno-unused-parameter -I"$T/stubs" "${ENGINE[@]}" "$T/midisync_test.cpp"
run live      -pthread -Wno-unused-parameter -I"$T/stubs" "${ENGINE[@]}" "$T/live_test.cpp"
run bench     -pthread -Wno-unused-parameter -I"$T/stubs" "${ENGINE[@]}" "$T/bench_test.cpp"
run fuzz      -pthread -Wno-unused-parameter -I"$T/stubs" "${ENGINE[@]}" "$T/fuzz_test.cpp"
run sampler   -pthread -Wno-unused-parameter -I"$T/stubs" "${ENGINE[@]}" "$T/sampler_test.cpp"
run engine    -pthread -Wno-unused-parameter -I"$T/stubs" "${ENGINE[@]}" "$T/engine_test.cpp"
echo "All host tests passed (ASan + UBSan)."
