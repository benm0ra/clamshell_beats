// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.io

/** Route releases back to the track that received the press, even after a focus change. */
internal class MidiRoutes {
    private val notes = IntArray(16 * 128) { -1 }
    private val pedals = IntArray(16) { -1 }

    fun note(channel: Int, pitch: Int, track: Int, down: Boolean, send: (Int, Boolean) -> Unit) {
        val index = channel * 128 + pitch
        val previous = notes[index]
        notes[index] = if (down) track else -1
        if (previous >= 0 && (!down || previous != track) &&
            (0 until 16).none { notes[it * 128 + pitch] == previous }) {
            send(previous, false)
        }
        if (down) send(track, true)
    }

    fun pedal(channel: Int, track: Int, down: Boolean, send: (Int, Boolean) -> Unit) {
        val previous = pedals[channel]
        if (down) {
            if (previous < 0) { pedals[channel] = track; send(track, true) }
        } else if (previous >= 0) {
            pedals[channel] = -1
            if (previous !in pedals) send(previous, false)
        }
    }

    fun clear() { notes.fill(-1); pedals.fill(-1) }
}
