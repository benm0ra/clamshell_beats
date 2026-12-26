// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.live

import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.inset
import com.thorbox.app.AppState
import com.thorbox.app.ui.ScratchPicture
import com.thorbox.app.ui.dots.hueOf
import com.thorbox.app.ui.phosphor.DotFont
import com.thorbox.app.ui.scratchNotation
import com.thorbox.app.ui.scratchWave
import com.thorbox.app.ui.scratchedName
import com.thorbox.app.ui.scratchedTrack

/**
 * The record on LIVE's stage, while its SCRATCH page is open and VIEW is lit: the waveform under the needle over the
 * scratch's notation, between the two big numbers. The numbers, the count, the clock and the tracks keep their places.
 * The drawing is ScratchTop's (ui/ScratchPicture.kt), in the stage's bigger dots. All of it is read and drawn in LiveTop's draw phase.
 */
internal class StageRecord(private val state: AppState) {
    private val picture = ScratchPicture()
    private var readAt = -1f
    private var countWide = 0

    val on: Boolean get() = state.stage.page.value == LivePage.SCRATCH && state.groove.scratchOnTop.value

    /** The numbers' size: [k] unless the record needs some of their room. */
    fun scale(cols: Int, k: Int): Int = if (on) StageMiddle.scale(cols, k, DotFont.width("${state.groove.patternIdx.intValue + 1}")) else k

    /** Its place beside the numbers drawn at [k], or null: VIEW is off, or there's no room. [count]: the beats left, -1 when nothing's coming. */
    fun slot(cols: Int, k: Int, count: Int): StageMiddle.Slot? {
        val g = state.groove
        // a countdown keeps the width it started with, so the record doesn't jump when 10 becomes 9
        countWide = if (count < 0) 0 else maxOf(countWide, DotFont.width(if (count > 9) "10" else "1"))
        if (!on) return null
        val right = if (count >= 0) countWide else if (g.playing.value) DotFont.width("1") else 0
        val next = if (count >= 0 && g.queuedPattern.intValue >= 0) DotFont.width("${g.queuedPattern.intValue + 1}") else 0
        return StageMiddle.slot(cols, k, DotFont.width("${g.patternIdx.intValue + 1}"), right, next)
    }

    /** Between ([x0], [y0]) and ([x1], [y1]). [pitch]: the stage's dots. [still]: Remove animations is on, so it changes six times a second instead of rolling. */
    fun draw(scope: DrawScope, x0: Float, y0: Float, x1: Float, y1: Float, pitch: Float, now: Float, still: Boolean) {
        if (!still || readAt < 0f || now - readAt !in 0f..STILL_S) { readAt = now; picture.readWave(state); picture.readHand() }
        val hue = hueOf(state.tracks.value.getOrNull(scratchedTrack(state))?.kind)
        val p = pitch * 0.75f; val h = y1 - y0
        scope.inset(x0, y0, scope.size.width - x1, scope.size.height - (y0 + h * 0.42f)) { scratchWave(picture, hue, p, p * 0.33f, (size.width / p).toInt()) }
        scope.inset(x0, y0 + h * 0.46f, scope.size.width - x1, scope.size.height - y1) { scratchNotation(picture, hue, p, p * 0.3f) }
    }

    /** What the stage says you're throwing at the mix: the record by name, and what's holding or cutting it. */
    fun words(): String = buildList {
        add("SCRATCH " + scratchedName(state))
        if (state.groove.scratchHold.value) add("HOLDING")
        if (state.groove.scratchAuto.intValue > 0) add("AUTO 1/${state.groove.scratchAuto.intValue}")
    }.joinToString("   ").trim()

    private companion object { const val STILL_S = 1f / 6f }
}
