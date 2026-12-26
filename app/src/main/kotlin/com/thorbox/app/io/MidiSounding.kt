// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.io

/** What the gear on MIDI OUT was last told, so it can be left silent and stopped when its port closes. */
internal class MidiSounding {
    private val on = BooleanArray(16 * 128)
    private var running = false

    /** A message went out ([b1] and [b2] are 0 where it has none). */
    fun sent(b0: Int, b1: Int, b2: Int) {
        val ch = b0 and 0x0F
        when (b0) {
            0xFA, 0xFB -> { running = true; return }
            0xFC -> { running = false; return }
        }
        when (b0 and 0xF0) {
            0x90 -> on[ch * 128 + (b1 and 0x7F)] = b2 > 0
            0x80 -> on[ch * 128 + (b1 and 0x7F)] = false
            0xB0 -> if (b1 == 123 || b1 == 120) on.fill(false, ch * 128, ch * 128 + 128)
        }
    }

    /** A note-off for every note still on, and STOP if it was running: [send] gets the bytes and how many. Returns how many messages. */
    fun letGo(send: (Int, Int, Int, Int) -> Unit): Int {
        var n = 0
        for (i in on.indices) if (on[i]) { on[i] = false; send(0x80 or (i / 128), i % 128, 0, 3); n++ }
        if (running) { running = false; send(0xFC, 0, 0, 1); n++ }
        return n
    }
}
