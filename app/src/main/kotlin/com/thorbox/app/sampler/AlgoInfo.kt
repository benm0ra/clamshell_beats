// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.sampler

import com.thorbox.model.StretchAlgo
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** The pitch / time methods as the app shows them: a name, one plain line, and a small dot picture. */
object AlgoInfo {
    /** The ones to offer. CLASSIC only shows on a track that already has it (an older project). */
    fun choices(current: StretchAlgo): List<StretchAlgo> =
        StretchAlgo.entries.filter { it != StretchAlgo.CLASSIC || current == StretchAlgo.CLASSIC }

    fun line(a: StretchAlgo): String = when (a) {
        StretchAlgo.CLASSIC -> "How this project was made. Keep it and nothing changes."
        StretchAlgo.AUTO -> "Listens to the sample and picks for you."
        StretchAlgo.BEATS -> "Drums and loops: every hit stays sharp."
        StretchAlgo.TONES -> "Chords, pads and whole songs: smooth."
        StretchAlgo.VOCAL -> "Voices: new pitch, same singer."
        StretchAlgo.TEXTURE -> "Smears anything into a grainy wash."
    }

    /** Columns × rows of [picture]. */
    const val COLS = 11
    const val ROWS = 7

    /** The method's picture: how tall each of [COLS] dot columns stands, 0 … [ROWS]. */
    fun picture(a: StretchAlgo): IntArray = IntArray(COLS) { i ->
        val x = i / (COLS - 1f)
        val h = when (a) {
            StretchAlgo.CLASSIC -> 0.55f                                                        // one size for all
            StretchAlgo.AUTO -> if (i % 5 == 0) 1f else 0.3f + 0.4f * abs(sin(2 * PI * x)).toFloat()   // a bit of each
            StretchAlgo.BEATS -> when (i % 4) { 0 -> 1f; 1 -> 0.45f; 2 -> 0.2f; else -> 0f }          // hits, then air
            StretchAlgo.TONES -> 0.5f + 0.45f * sin(2 * PI * x).toFloat()                        // one long wave
            StretchAlgo.VOCAL -> if (i in 2..3) 1f else if (i in 6..7) 0.75f else 0.3f           // the bumps of a voice
            StretchAlgo.TEXTURE -> 0.25f + 0.7f * ((i * 7 + 3) % 11) / 10f                       // grains
        }
        (h * ROWS + 0.5f).toInt().coerceIn(0, ROWS)
    }

    /** What to say after picking [a] when nothing on the track is being rendered with it yet. */
    const val IDLE = "You'll hear it with KEY MATCH, STRETCH, KEEP LENGTH or FORMANT."
}
