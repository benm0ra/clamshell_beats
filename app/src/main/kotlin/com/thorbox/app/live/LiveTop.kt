// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.live

import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import com.thorbox.app.input.talkAsk
import com.thorbox.app.ui.ControllerHud
import com.thorbox.app.ui.InfoLine
import com.thorbox.app.ui.NavBadge
import com.thorbox.app.ui.stageWords
import com.thorbox.app.ui.dots.Dot
import com.thorbox.app.ui.dots.Hue
import com.thorbox.app.ui.dots.Landscape
import com.thorbox.app.ui.phosphor.DotField
import com.thorbox.app.ui.phosphor.DotFont
import com.thorbox.app.ui.phosphor.DotPaints
import com.thorbox.app.ui.phosphor.levelUnit
import com.thorbox.model.PPQN
import com.thorbox.model.TRACK_COUNT
import com.thorbox.model.TrackKind
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.pow

/**
 * LIVE's top screen: the stage view, read from two metres. The pattern playing, as big as it goes; what's coming
 * and the beats until it lands; what's thrown at the mix; and every track, lit or out. The landscape rolls
 * behind the tracks.
 *
 * Its one big moment is the DROP. While the mix is held out (or a BUILD climbs), a ring of dots closes in from
 * the edges and reaches the middle exactly on the line it lands on, so the room can see the one coming; then it
 * bursts back out. With the system's Remove animations on, the count alone tells it.
 */
@Composable
fun LiveTop(state: AppState) {
    val stage = state.stage
    val g = state.groove
    val tel = state.telemetry
    val tm = rememberTextMeasurer(cacheSize = 96)
    val paints = remember { DotPaints(0.66f) }
    val holder = remember { arrayOfNulls<DotField>(1) }
    val dist = remember { arrayOf(FloatArray(0)) }
    val mem = remember { FloatArray(3).also { it[1] = -10f } }        // [last frame, when it last slammed, how open the landscape is]
    val seen = remember { intArrayOf(stage.slams) }
    val record = remember(state) { StageRecord(state) }               // SCRATCH open: the record, between the numbers
    val context = LocalContext.current
    val still = remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // held out, there's no music to draw: the landscape sinks away with it
        if (!still) Landscape(state, Hue.NEON, Modifier.fillMaxWidth().fillMaxHeight(0.62f).align(Alignment.BottomCenter).graphicsLayer { alpha = mem[2]; tel.frame.longValue })
        Canvas(Modifier.fillMaxSize().talkAsk("Stage display") { stageWords(state) }) {
            tel.frame.longValue
            val now = tel.timeSec
            val dt = (now - mem[0]).coerceIn(0f, 0.1f); mem[0] = now
            mem[2] += ((if (stage.dropped.value) 0f else 1f) - mem[2]) * minOf(1f, dt * 14f)
            // at least 96 dots across, so two numbers and a count fit a narrow pane too
            val pitch = minOf(7.dp.toPx(), size.width / 96f)
            val cols = (size.width / pitch).toInt().coerceAtLeast(60)
            val rows = (size.height / pitch).toInt().coerceAtLeast(40)
            val f = holder[0]?.takeIf { it.cols == cols && it.rows == rows } ?: DotField(cols, rows, tauMs = 60f).also {
                it.colors[4] = Hue.AURORA.at(0.72f); it.colors[5] = Hue.ICE.at(0.72f); it.colors[6] = Hue.FIRE.at(0.62f); it.colors[7] = Hue.NEON.at(0.6f)
                holder[0] = it
                dist[0] = FloatArray(cols * rows) { i -> hypot(((i % cols) - cols / 2f) / (cols / 2f), ((i / cols) - rows * 0.42f) / (rows * 0.58f)) }
            }
            f.clear()
            val ink = ArrayList<() -> Unit>()                        // the words go on last, so the ring passes behind them
            val ox = (size.width - cols * pitch) / 2f; val oy = (size.height - rows * pitch) / 2f
            fun x(c: Int) = ox + c * pitch
            fun y(r: Int) = oy + r * pitch

            val playing = g.playing.value
            val cur = g.patternIdx.intValue
            val queued = g.queuedPattern.intValue
            val len = g.patternTicks(cur)
            val at = if (playing) g.loopTick else 0.0
            val out = stage.dropped.value
            val toLaunch = stage.toLaunch(); val toDrop = stage.toDrop()

            // ---- the moment: the ring closing on the one, and the burst when it lands ----
            if (seen[0] != stage.slams) { seen[0] = stage.slams; if (now - mem[1] > 0.5f) mem[1] = now }
            if (!still) {
                val closing = when {
                    out -> ((at % (4.0 * PPQN)) / (4.0 * PPQN)).toFloat()
                    stage.building.value && toDrop >= 0 -> stage.buildAmount
                    else -> -1f
                }
                if (closing >= 0f) {
                    val r = 1.25f * (1f - closing.pow(1.6f))
                    val lift = if (out && !stage.dropHeld.value) 0.85f else if (out) 0.6f else 0.2f + 0.4f * closing
                    ring(f, dist[0], r, 0.16f, lift, 7, outside = 0.1f)
                }
                val since = now - mem[1]
                if (since < 0.6f) { val t = since / 0.6f; ring(f, dist[0], 1.5f * (1f - (1f - t) * (1f - t)), 0.3f, 1f - 0.7f * t, if (t < 0.4f) 1 else 7, outside = 0f) }
            }

            // ---- now → next, and the count ----
            val k = record.scale(cols, minOf((rows * 0.44f / DotFont.H).toInt(), (cols / 2 - 4) / 11).coerceAtLeast(2))
            val top = 3
            val foot = top + DotFont.H * k
            val name = Dot.name(Color.White, 24.sp); val quiet = Dot.name(Dot.Mid, 20.sp)
            val number = "${cur + 1}"
            big(f, number, 2, top, k, if (out) 0.3f else 1f, if (playing && !out) 7 else 0)
            ink += { words(tm, if (out) "OUT" else g.patternNames.value.getOrNull(cur).orEmpty().ifBlank { if (playing) "PLAYING" else "READY" }.uppercase(), name, x(2), y(foot) + 4.dp.toPx(), size.width * 0.42f) }

            val count: Int; val says: String
            val back = if (out) { if (stage.dropHeld.value) (4.0 * PPQN - at % (4.0 * PPQN)) else stage.toReturn() } else -1.0
            when {
                !playing -> { count = -1; says = "PLAY STARTS IT" }
                out -> { count = beatsLeft(back); says = if (stage.dropHeld.value) "LET GO FOR THE ONE" else "TO THE ONE" }
                toDrop >= 0 -> { count = beatsLeft(toDrop); says = "TO THE DROP" }
                queued >= 0 && toLaunch >= 0 -> { count = beatsLeft(toLaunch); says = "TO " + g.patternName(queued).uppercase() }
                else -> { count = -1; says = if (len > 4 * PPQN) "BAR ${(at % len / (4.0 * PPQN)).toInt() + 1} OF ${len / (4 * PPQN)}" else "BEAT" }
            }
            val middle = record.slot(cols, k, count)
            if (middle != null && middle.nextScale > 0)
                big(f, "${queued + 1}", middle.nextAt, top + (k - middle.nextScale) * DotFont.H / 2, middle.nextScale, 0.35f + 0.4f * pulse(state), 1)
            if (count >= 0) {
                val far = count > 16
                val digits = if (far) "${(count + 3) / 4}" else "$count"
                big(f, digits, cols - 2 - DotFont.width(digits) * k, top, k, 1f, 1)
                ink += { right(tm, (if (out && stage.dropHeld.value) "" else if (far) "BARS " else if (count == 1) "BEAT " else "BEATS ") + says, name, x(cols - 2), y(foot) + 4.dp.toPx(), size.width * 0.5f) }
                // the next pattern's number between them, when something's waiting
                if (queued >= 0 && middle == null) {
                    val kn = (if (cols >= 115) k - 1 else k - 2).coerceAtLeast(1)
                    val from = 2 + DotFont.width(number) * k + 3; val to = cols - 2 - DotFont.width(digits) * k - 3
                    val t = "${queued + 1}"; val w = DotFont.width(t) * kn
                    if (to - from >= w) big(f, t, from + (to - from - w) / 2, top + (k - kn) * DotFont.H / 2, kn, 0.35f + 0.4f * pulse(state), 1)
                }
            } else {
                val beat = if (playing) beatOf(at) + 1 else 0
                if (playing) big(f, "$beat", cols - 2 - 5 * k, top, k, 0.22f + 0.2f * pulse(state), 0)
                ink += { right(tm, says, quiet, x(cols - 2), y(foot) + 4.dp.toPx(), size.width * 0.5f) }
            }

            // ---- where we are in the pattern: a dot per beat, or the BUILD climbing ----
            val line = foot + (34.dp.toPx() / pitch).toInt() + 1
            if (stage.building.value) {
                val lit = (stage.buildAmount * (cols - 4)).toInt()
                for (c in 0 until cols - 4) for (d in 0..1) f.lift(2 + c, line + d, if (c < lit) 1f else 0.1f, if (c < lit) 7 else 0)
            } else {
                val beats = (len / PPQN).coerceIn(4, 64)
                val on = if (playing) floor((at % len) / PPQN).toInt() * beats / (len / PPQN).coerceAtLeast(1) else -1
                val span = (cols - 4f) / beats
                for (b in 0 until beats) {
                    val c = 2 + (b * span).toInt()
                    val v = if (b == on) 1f else if (b < on) 0.45f else if (b % 4 == 0) 0.3f else 0.13f
                    for (e in 0 until if (span >= 3f) 2 else 1) for (d in 0..1) f.lift(c + e, line + d, v, if (b == on) 1 else 0)
                }
            }

            // ---- the tracks ----
            val list = (0 until TRACK_COUNT).filter { state.trackKind(it) != TrackKind.EMPTY }
            val nameRows = (30.dp.toPx() / pitch).toInt() + 1
            val base = rows - nameRows - 1                                          // the meters stand on this row
            val moves = line + 3
            val head = moves + (32.dp.toPx() / pitch).toInt()
            val tall = base - head
            if (list.isNotEmpty() && tall >= 4) {
                val w = (cols - 2f) / list.size
                val m = g.meters
                val want = stage.want.value
                list.forEachIndexed { i, t ->
                    val c0 = 1 + (i * w).toInt(); val wide = (w - 2f).toInt().coerceAtLeast(3)
                    // its own black, so the landscape shows between the tracks and never under one
                    drawRect(Color.Black.copy(alpha = 0.82f), Offset(x(c0), y(head)), Size(wide * pitch, (rows - head) * pitch))
                    val heard = stage.audible and (1 shl t) != 0
                    val will = want.audible(t)
                    val slot = when (state.trackKind(t)) { TrackKind.SAMPLER -> 4; TrackKind.SYNTH -> 5; TrackKind.DRUMS -> 6; else -> 7 }
                    val lit = if (heard) (levelUnit(maxOf(m[2 * t], m[2 * t + 1])) * tall).toInt() else 0
                    for (r in 0 until lit) for (c in 0 until wide) f.lift(c0 + c, base - 1 - r, 0.45f + 0.55f * (r + 1f) / tall, slot)
                    val waits = heard != will && stage.mixWaiting.value
                    val floorAt = if (waits) 0.25f + 0.75f * pulse(state) else if (heard) 0.7f else 0.12f
                    for (c in 0 until wide) f.lift(c0 + c, base, floorAt, if (waits) 1 else if (heard) slot else 0)
                    val label = (state.tracks.value[t].name.ifBlank { "T${t + 1}" }).uppercase()
                    ink += { words(tm, label, Dot.name(if (waits || heard) Color.White else Dot.Low, 20.sp), x(c0), y(base + 1) + 3.dp.toPx(), wide * pitch + 6.dp.toPx(), name = true) }
                    if (!heard && !waits) ink += { words(tm, if (out && will) "CUT" else "OUT", Dot.label(Dot.Low), x(c0), y(base) - 18.dp.toPx(), wide * pitch) }
                }
            }
            f.step(dt * 1000f)
            f.draw(this, Offset(ox, oy), pitch, paints, ghost = false)
            if (middle != null) record.draw(this, x(middle.from), y(top), x(middle.to), y(foot), pitch, now, still)
            ink.forEach { it() }

            // ---- what's thrown at the mix, over everything else ----
            val thrown = buildList {
                if (stage.rolling.intValue > 0) add("ROLL " + rollLabel(stage.rolling.intValue))
                if (stage.fillHeld.value) add("FILL")
                if (stage.page.value == LivePage.SCRATCH) add(record.words())
                addAll(heldFx(state))
            }
            if (thrown.isNotEmpty()) words(tm, thrown.joinToString("   "), Dot.name(Hue.NEON.at(0.75f), 24.sp), x(2), y(moves) + 2.dp.toPx(), size.width * if (state.live.jam.value) 0.72f else 0.95f)
            if (state.live.jam.value) right(tm, "REC " + com.thorbox.app.clock(state.live.seconds.intValue.toDouble()), Dot.name(Dot.Record, 20.sp), x(cols - 2), y(moves) + 4.dp.toPx(), size.width * 0.25f)
        }
        // one display: the deck has no room to say what just happened, so the stage does, over the meters (never the tracks' names or the count)
        if (!state.twoScreens.value) InfoLine(androidx.compose.ui.BiasAlignment(0f, 0.5f))
        ControllerHud(state)
        NavBadge(state, 0)
    }
}

/** [text] in the 5 × 7 font with every dot [k] × [k] dots big. */
private fun big(f: DotField, text: String, c0: Int, r0: Int, k: Int, v: Float, slot: Int) {
    var x = c0
    for (ch in text) {
        val gl = DotFont.glyph(ch)
        for (r in gl.indices) for (c in gl[r].indices) if (gl[r][c] == '1')
            for (dy in 0 until k) for (dx in 0 until k) f.lift(x + c * k + dx, r0 + r * k + dy, v, slot)
        x += (gl[0].length + 1) * k
    }
}

/** A ring at radius [r] (1 = the edge), [width] wide, over the whole field; [outside] of its light stays beyond it. */
private fun ring(f: DotField, dist: FloatArray, r: Float, width: Float, v: Float, slot: Int, outside: Float) {
    for (i in dist.indices) {
        val d = dist[i] - r
        val a = when { d < 0f -> 0f; d < width -> 1f - d / width * (1f - outside); else -> outside }
        if (a > 0.02f) f.lift(i % f.cols, i / f.cols, v * a, slot)
    }
}

/** One line on black, shrunk to [room] (never under 12 sp, then shortened: a track's [name] as the track bar does it, BREAK → BREK). */
private fun fit(tm: TextMeasurer, text: String, style: TextStyle, room: Float, name: Boolean = false): TextLayoutResult {
    var s = style.fontSize.value
    var l = tm.measure(text, style, maxLines = 1, softWrap = false)
    while (l.size.width > room && s > 12f) { s = (s - 2f).coerceAtLeast(12f); l = tm.measure(text, style.copy(fontSize = s.sp), maxLines = 1, softWrap = false) }
    var t = text
    while (l.size.width > room && t.length > 3) { t = if (name) com.thorbox.app.Flow.shortName(text, t.length - 1) else t.dropLast(1); l = tm.measure(t, style.copy(fontSize = s.sp), maxLines = 1, softWrap = false) }
    return l
}
private fun DrawScope.words(tm: TextMeasurer, text: String, style: TextStyle, x: Float, y: Float, room: Float, name: Boolean = false) {
    val l = fit(tm, text, style, room, name)
    drawRect(Color.Black.copy(alpha = 0.8f), Offset(x - 2.dp.toPx(), y), Size(l.size.width + 4.dp.toPx(), l.size.height.toFloat()))
    drawText(l, topLeft = Offset(x, y))
}
private fun DrawScope.right(tm: TextMeasurer, text: String, style: TextStyle, x: Float, y: Float, room: Float) {
    val l = fit(tm, text, style, room)
    words(tm, text, style, x - l.size.width, y, room)
}
