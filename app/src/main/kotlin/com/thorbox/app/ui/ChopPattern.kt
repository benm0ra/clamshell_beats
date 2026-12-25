// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import com.thorbox.app.groove.Steps
import com.thorbox.app.input.NavGrid
import com.thorbox.app.input.navTarget
import com.thorbox.app.sampler.KeyNotes
import com.thorbox.app.ui.dots.Dot
import com.thorbox.app.ui.dots.DotDial
import com.thorbox.app.ui.dots.DotGlyph
import com.thorbox.app.ui.dots.DotIconKey
import com.thorbox.app.ui.dots.DotKey
import com.thorbox.app.ui.dots.Hue
import kotlin.math.roundToInt

// Steps the chop lane shows at once: one bar, so each step is a finger wide (~37 dp on the Thor); longer patterns page with BarNav.
internal const val CHOP_PAGE = 16

/**
 * The chop's pattern, right under the waveform: one cell per 1/16 step of this sampler track's
 * pattern, each showing the pad(s) that play there in their colours and numbers (the selected pad's
 * hits outlined). Tap a step: the selected pad goes there (tap again: gone), and you hear it.
 * Long-press a step: clear it. SEQ CHOPS writes the chops in their original order and timing (the
 * loop rebuilt as pad hits) to rearrange from; REC records your playing live. Notes the KEYS pad plays (24 and up) show how far
 * they are from the pad's own pitch ("+3"); while the KEYS deck plays this track, a tap writes the last keys you played.
 */
@Composable
internal fun ChopPattern(state: AppState, modifier: Modifier, compact: Boolean = false) {
    val g = state.groove
    val sm = state.sampler
    val track = state.samplerTrack.intValue
    val clip = g.clips.value[track]
    val steps = Steps.count(clip.lengthTicks)
    val per = minOf(steps, CHOP_PAGE)                 // one bar on screen; BarNav turns the page
    fun first() = g.pageStart(track, CHOP_PAGE)
    val tm = rememberTextMeasurer(cacheSize = 96)
    val num = remember { Dot.label(Dot.Black).copy(letterSpacing = 0.sp) }
    val keyNum = remember { Dot.label(Dot.White).copy(letterSpacing = 0.sp) }
    val tel = state.telemetry
    val cellCount = remember { IntArray(CHOP_PAGE) }                  // reused every frame (no allocation while drawing)
    val padsAt = remember { Array(CHOP_PAGE) { IntArray(3) } }
    // This lane shows every pad, so a tap works on what you see: a lit step is erased (whichever pads are on
    // it, one undo), an empty one gets the selected pad. (It used to toggle only the selected pad, so a step
    // holding another pad couldn't be erased: tapping added a second hit.) Reads the clip live, not the one
    // captured when the lane was composed, so the controller's A sees the latest edit.
    fun tapStep(step: Int) {
        val pad = sm.selected.intValue
        val c = g.clips.value[track]
        val lit = c.notes.any { Steps.stepOf(it, c.lengthTicks) == step }
        val keys = if (state.sampleKeys.track.intValue == track) state.sampleKeys.lastPlayed else IntArray(0)
        if (lit) g.clearStep(track, step)
        else if (keys.isNotEmpty()) for (n in keys) g.cellToggle(track, n, step, on = true)
        else { g.stepTap(track, step); sm.padDown(pad, 0.8f); sm.padUp(pad) }          // hear what you placed
    }
    @Composable fun RowScope.writeChops() {
        DotKey("SEQ CHOPS", Modifier.fillMaxHeight(), enabled = sm.regions.value.isNotEmpty(), size = 12.sp, hPad = 6.dp) {
            val (t, d) = sm.sequenceChops(); Info.toast(t, d)
        }
    }
    @Composable fun RowScope.lane() {
        val navGrid = NavGrid(per, 1,
            get = { (g.cursor.intValue - first()).coerceIn(0, per - 1) }, set = { c -> g.cursor.intValue = first() + c },
            down = { c -> if (first() + c < steps) tapStep(first() + c) }, describe = { c -> "STEP ${first() + c + 1}" }, verb = "place pad ${sm.selected.intValue + 1}", tag = "choppattern",
            says = { c ->
                val s = first() + c; val now = g.clips.value[track]
                val pads = now.notes.filter { Steps.stepOf(it, now.lengthTicks) == s }.map { if (it.note < 16) "pad ${it.note + 1}" else "keys" }.distinct()
                "step ${s + 1}, " + pads.joinToString().ifEmpty { "empty" }
            })
        Canvas(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(6.dp)).background(Dot.Black)
            .navTarget("PATTERN", grid = navGrid, corner = 6f)
            .pointerInput(steps, track, clip) {
                detectTapGestures(
                    onTap = { p -> tapStep((first() + (p.x / size.width * per).toInt()).coerceIn(0, steps - 1)) },
                    onLongPress = { p -> g.clearStep(track, (first() + (p.x / size.width * per).toInt()).coerceIn(0, steps - 1)) },
                )
            }) {
            tel.frame.longValue
            val f0 = first(); val shown = minOf(per, steps - f0)
            val cw = size.width / per; val h = size.height
            val gap = if (cw > 10.dp.toPx()) 1.5f.dp.toPx() else 0.75f.dp.toPx()
            val r = CornerRadius(3.dp.toPx())
            val sel = sm.selected.intValue
            val play = g.stepPosition(track)
            // which pads sound on each step on screen (up to 3 shown); cells are page-relative
            val count = cellCount; java.util.Arrays.fill(count, 0)
            for (e in clip.notes) {
                val s = Steps.stepOf(e, clip.lengthTicks) - f0
                if (s !in 0 until shown || count[s] >= 3) continue
                padsAt[s][count[s]++] = e.note
            }
            // empty steps as a column of dots, like the DRUMS and STEPS grids: brighter on the beat,
            // brightest on the bar, so the grid reads on black without grey blocks
            val pitch = 5.dp.toPx(); val rad = 1.2f.dp.toPx()
            val rows = ((h - 2 * gap) / pitch).toInt().coerceAtLeast(1)
            val y0 = (h - (rows - 1) * pitch) / 2f
            for (s in 0 until shown) {
                if (count[s] > 0) continue
                val c = when { (f0 + s) % 16 == 0 -> Dot.Mid; (f0 + s) % 4 == 0 -> Dot.Low
                    else -> Dot.Dim }
                val cx = s * cw + cw / 2f
                for (k in 0 until rows) drawCircle(c, if ((f0 + s) % 4 == 0) rad * 1.2f else rad, Offset(cx, y0 + k * pitch))
            }
            for (s in 0 until shown) {
                val n = count[s]; if (n == 0) continue
                val x = s * cw + gap; val w = cw - 2 * gap
                val sh = (h - 2 * gap) / n
                for (k in 0 until n) {
                    val pad = padsAt[s][k]
                    val at = Offset(x, gap + k * sh); val cell = Size(w, sh - if (k < n - 1) 1f else 0f)
                    // a KEYS note is an outlined cell, a pad hit a filled one
                    if (KeyNotes.isKey(pad)) { drawRoundRect(Hue.AURORA.at(0.85f).copy(alpha = 0.22f), at, cell, r); drawRoundRect(Hue.AURORA.at(0.85f), at, cell, r, style = Stroke(1.dp.toPx())); continue }
                    drawRoundRect(sampleTint(sm.sliceOf(pad)), at, cell, r)
                    if (pad == sel) drawRoundRect(Dot.White, Offset(x, gap + k * sh), Size(w, sh), r, style = Stroke(1.5f.dp.toPx()))
                }
                if (n == 1 && cw >= 14.dp.toPx()) {
                    val note = padsAt[s][0]
                    val t = if (KeyNotes.isKey(note)) tm.measure(KeyNotes.label(note), keyNum) else tm.measure("${note + 1}", num)
                    if (t.size.width <= w) drawText(t, topLeft = Offset(x + (w - t.size.width) / 2f, (h - t.size.height) / 2f))
                }
            }
            if (play - f0 in 0 until shown) drawRoundRect(Dot.White.copy(alpha = 0.35f), Offset((play - f0) * cw + gap, gap), Size(cw - 2 * gap, h - 2 * gap), r)
            com.thorbox.app.input.Nav.entered.intValue
            if (com.thorbox.app.input.Nav.enteredTag() == "choppattern") {
                val c = (g.cursor.intValue - f0).coerceIn(0, per - 1)
                drawRoundRect(Dot.White, Offset(c * cw + 1f, 1f), Size(cw - 2f, h - 2f), r, style = Stroke(2.dp.toPx()))
            }
        }
    }
    @Composable fun RowScope.actions() {
        DotIconKey(DotGlyph.REC, "REC", record = g.recording.value) { g.toggleRecord() }
        DotKey("CLEAR", Modifier.fillMaxHeight(), size = 12.sp, hPad = 6.dp, enabled = clip.notes.isNotEmpty()) { g.clear(track) }
        // swing lives here now (the groove row made way for the waveform): drag it, double-tap = 50 %
        val sw = g.groove.value.swing
        DotDial("SWING", "${(sw * 100).roundToInt()}%", Modifier.width(62.dp).fillMaxHeight(), at = (sw - 0.5f) / 0.25f,
            onDelta = { g.setSwing(g.groove.value.swing + it * 0.25f) }, onReset = { g.setSwing(0.5f) })
    }
    if (compact) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(modifier) { lane() }
            Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                writeChops()
                Box(Modifier.weight(1f))
                actions()
            }
        }
    } else {
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            writeChops()
            lane()
            actions()
        }
    }
}
