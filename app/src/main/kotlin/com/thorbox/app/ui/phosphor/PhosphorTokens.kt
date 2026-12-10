// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.phosphor

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.thorbox.app.R

/**
 * PHOSPHOR: the dot-matrix look (docs/PHOSPHOR.md). Near-black surfaces, one signal-orange accent, and
 * everything that moves drawn as lit dots on a fixed grid. These are its raw tokens; the rest of the app
 * reads them through the PHOSPHOR palette in Theme.kt.
 */
object Ph {
    val Void = Color(0xFF000000)
    val S1 = Color(0xFF000000)          // panels, top bar, dock: black, like everything (one look)
    val S2 = Color(0xFF14171C)          // cells, pads, chips at rest
    val S3 = Color(0xFF1D2128)          // pressed
    val Hairline = Color(0xFF262B33)
    val TextHigh = Color(0xFFEDEFF2)
    val TextMid = Color(0xFF9AA3AE)
    val TextLow = Color(0xFF6B7480)
    val DotOff = Color(0xFF1A1E24)      // the unlit "ghost grid"
    val DotOn = Color(0xFFE8ECF1)
    // one look: the old orange accent is white (selection, focus, playheads); an instrument's displays use
    // its own hue (ui.dots.Hue), and recording is red
    val Accent = Color(0xFFE8ECF1)
    val AccentTrail = Color(0xFF56606C)
    val Caution = Color(0xFFFFD23F)     // −6..−1 dBFS, CPU strain, unsaved
    val Record = Color(0xFFFF2D3A)      // record, clip

    /** Track identity: low-chroma tints for clip bodies and markers (lit dots stay [DotOn]). */
    val Tints = listOf(
        Color(0xFF7E8A99), Color(0xFF8FA58A), Color(0xFFB8A47E), Color(0xFFB98A6A),
        Color(0xFFB3838F), Color(0xFF9A8DB5), Color(0xFF7FA0AE), Color(0xFF8E9A6B),
    )

    /** One look: every word is Doto (DESIGN.md, "Type"). The names stay so the screens keep compiling. */
    val Inter: FontFamily get() = com.thorbox.app.ui.dots.Dot.Face
    /** Labels: short lowercase legends, like printing on a faceplate. */
    val Mono: FontFamily get() = com.thorbox.app.ui.dots.Dot.Face
}
