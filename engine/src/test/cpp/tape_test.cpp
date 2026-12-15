// SPDX-License-Identifier: GPL-3.0-or-later
#include "LiveTape.h"
#include <cassert>
int main() {
    LiveTape<4> tape;
    tape.reset();
    float block[] = {1,-1, 0,0, -2,2};
    int32_t out[5];
    tape.push(block, 3);
    auto end = tape.cursor();
    assert(!tape.copy(end, 4, out));
    assert(tape.copy(end, 3, out));
    assert(uint32_t(out[0]) == 0x80017fffu && out[1] == 0 && uint32_t(out[2]) == 0x7fff8001u);
    tape.push(block, 3);
    assert(!tape.copy(end, 3, out));
    assert(tape.copy(tape.cursor(), 4, out) && out[0] == out[3] && out[2] == 0);
    assert(!tape.copy(tape.cursor(), 5, out));
    assert(!tape.copy(tape.cursor()+1, 1, out));
    tape.reset();
    assert(!tape.copy(end, 1, out));
}
