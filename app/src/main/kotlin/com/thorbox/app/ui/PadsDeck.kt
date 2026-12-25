// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import android.view.MotionEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import com.thorbox.app.input.NavGrid
import com.thorbox.app.input.navTarget
import com.thorbox.app.levels.LevelMode
import com.thorbox.app.levels.Levels
import com.thorbox.app.sampler.PadTool
import com.thorbox.app.ui.dots.Dot
import com.thorbox.app.ui.dots.DotKey
import com.thorbox.app.ui.dots.Hue
import com.thorbox.app.ui.dots.dotGridPath
import com.thorbox.model.PlayMode
import java.util.Locale

/**
 * Deck 1: the 16 pads (MPC layout: pad 1 bottom-left). Each pad has its slice's colour, lights from the engine while
 * it sounds, and the selected pad is outlined. Velocity comes from where you hit it within the pad (top = loud). In
 * TAP-CHOP, hitting a pad drops a slice marker instead; with COPY, SWAP, MUTE or CUTS on, the hit is for that ([PadTool]).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun Pad16Deck(state: AppState, modifier: Modifier = Modifier) {
    val sm = state.sampler
    val dims = remember { IntArray(2) }
    val fingers = remember(state) { HashMap<Int, Int>() }
    DisposableEffect(state) { onDispose { fingers.values.forEach { state.padUp(it) }; fingers.clear(); state.padTools.clear() } }
    val tel = state.telemetry
    val tm = rememberTextMeasurer(cacheSize = 96)
    val numStyle = remember { Dot.name(size = 14.sp) }
    val offStyle = remember { Dot.name(Dot.Dim, 14.sp) }
    val wordStyle = remember { Dot.label() }
    val litStyle = remember { Dot.label(Dot.White) }
    val field = remember { PadField() }
    // each pad's slice as 28 bars (peak per bar, 0…1), rebuilt only when the sample, the chops or the pads' slices change
    val peaks by state.peaks.collectAsState()
    val slots = sm.pads.value
    val regions = sm.regions.value
    val slices = remember(slots, regions) { List(16) { k -> sm.sliceOf(k) } }
    val bars = remember(sm, peaks, regions, slices) {
        val pk = peaks; val frames = sm.originalFrames
        Array(16) { k -> sliceBars(pk, regions.getOrNull(slices[k]), frames) }
    }
    val waves = remember(bars) { SliceDotWaves(bars) }
    val rate = sm.info?.sampleRate ?: 48000
    val lengths = remember(rate, regions, slices) {
        slices.map { s -> regions.getOrNull(s)?.let { r ->
            val secs = (r.end - r.start) / rate.coerceAtLeast(1).toFloat()
            String.format(Locale.US, if (secs < 10f) "%.2fs" else "%.0fs", secs)
        } }
    }
    val pitches = remember(slots) { slots.map { if (it.pitch == 0) "" else String.format(Locale.US, "%+d st", it.pitch) } }
    val groups = remember(slots) { slots.map { if (it.muteGroup > 0) "G${it.muteGroup}" else "" } }

    fun cellAt(x: Float, y: Float): Pair<Int, Float> {
        val cw = dims[0].coerceAtLeast(1) / 4f; val ch = dims[1].coerceAtLeast(1) / 4f
        val col = (x / cw).toInt().coerceIn(0, 3); val rowTop = (y / ch).toInt().coerceIn(0, 3)
        val inCell = ((y % ch) / ch).coerceIn(0f, 1f)
        return ((3 - rowTop) * 4 + col) to (0.35f + 0.65f * (1f - inCell))
    }

    // NAV: A enters the pads, the D-pad picks one (MPC layout), A plays it for as long as it's held (or gives it to the tool).
    fun padOf(c: Int) = (3 - c / 4) * 4 + c % 4
    val navGrid = NavGrid(4, 4,
        get = { val p = sm.selected.intValue; (3 - p / 4) * 4 + p % 4 },
        set = { c -> sm.selected.intValue = padOf(c) },
        down = { c -> if (!state.padTools.hit(padOf(c))) state.padDown(padOf(c), 0.85f) },
        up = { c -> state.padUp(padOf(c)) },
        describe = { c -> "PAD ${padOf(c) + 1}" })
    Canvas(
        modifier.onSizeChanged { dims[0] = it.width; dims[1] = it.height }
            .navTarget("PADS", grid = navGrid, corner = 10f)
            .semantics {
                contentDescription = "16 sampler pads, pad 1 bottom left"
                stateDescription = "Pad ${sm.selected.intValue + 1} selected"
            }
            .pointerInteropFilter { ev ->
                val i = ev.actionIndex
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                        val (pad, vel) = cellAt(ev.getX(i), ev.getY(i))
                        com.thorbox.app.io.Haptics.pad()
                        if (!state.padTools.hit(pad)) { fingers[ev.getPointerId(i)] = pad; state.padDown(pad, vel) }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> fingers.remove(ev.getPointerId(i))?.let { state.padUp(it) }
                    MotionEvent.ACTION_CANCEL -> { fingers.values.forEach { state.padUp(it) }; fingers.clear() }
                }
                true
            }
    ) {
        tel.frame.longValue
        val active = state.groove.transport[13].toInt()
        val sel = sm.selected.intValue
        val cw = size.width / 4; val ch = size.height / 4; val gap = 3.dp.toPx(); val r = CornerRadius(10.dp.toPx())
        val s = Size(cw - 2 * gap, ch - 2 * gap)
        fun at(k: Int) = Offset(k % 4 * cw + gap, (3 - k / 4) * ch + gap)
        val inset = 7.dp.toPx()
        val lm = state.levelMode.value
        if (lm != LevelMode.OFF) {
            // 16 LEVELS: every pad is the source pad, shaded low → high, with its level
            val src = state.levelSrc.intValue
            val c = sampleTint(slices[src])
            val on = active and (1 shl src) != 0
            val f = field.of(s, this)
            for (k in 0 until 16) {
                val o = at(k)
                drawRoundRect(Color.Black, o, s, r)
                translate(o.x, o.y) { drawPath(f, c.copy(alpha = 0.12f + 0.6f * k / 15f + if (on) 0.12f else 0f)) }
                drawDottedRect(if (k == 8 && lm == LevelMode.TUNE) Dot.White else Dot.Dim, o, s, r.x)
                drawTextSafe(tm, Levels.label(lm, k), o + Offset(inset, 5.dp.toPx()), numStyle)
                drawTextSafe(tm, "${k + 1}", o + Offset(inset, s.height - 19.dp.toPx()), wordStyle)
            }
            return@Canvas
        }
        val footer = s.height > 58.dp.toPx()
        val tool = state.padTools.tool.value
        val from = state.padTools.from.intValue
        for (k in 0 until 16) {
            val o = at(k)
            val slot = slots[k]
            val c = sampleTint(slices[k])
            val on = active and (1 shl k) != 0
            val empty = slices[k] >= regions.size
            val quiet = slot.mute                                          // muted: the pad is there, unlit
            // DOTTED OUT (DESIGN.md, "Dot pad"): a black pad holding a dot field, dim at rest, lit in the slice's
            // aurora colour while it sounds; the selected pad's outline is white
            drawRoundRect(Color.Black, o, s, r)
            translate(o.x, o.y) { drawPath(field.of(s, this), if (on && !quiet) c.copy(alpha = 0.35f) else if (empty || quiet) Dot.Off else c.copy(alpha = 0.08f)) }
            if (on && !quiet) drawRoundRect(c.copy(alpha = 0.18f), o, s, r)
            drawDottedRect(if (k == sel) Dot.White else if (on && !quiet) c else Dot.Dim, o, s, r.x)
            val number = tm.measure("${k + 1}", if (empty) offStyle else numStyle)
            drawText(number, topLeft = o + Offset(inset, 4.dp.toPx()))
            // what the tool in your hand does with this pad
            val job = when {
                tool == PadTool.NONE -> null
                tool == PadTool.CUTS -> if (k == from) "PAD" else if (slots[from].muteA == k || slots[from].muteB == k) "CUT" else null
                tool == PadTool.MUTE -> if (quiet) "MUTED" else null
                k == from -> tool.name
                else -> null
            }
            val top = 23.dp.toPx()
            if (!empty) {
                val h = s.height - top - (if (footer) 20.dp.toPx() else 5.dp.toPx())
                val w = s.width - 2 * inset
                if (h > 0f && w > 0f) translate(o.x + inset, o.y + top) {
                    drawPath(waves.path(k, w, h), if (quiet) Dot.Dim else if (on) Dot.White else if (k == sel) c else c.copy(alpha = 0.8f))
                }
                // top right: KEYS plays this pad, or how it plays when that isn't the usual one shot
                var right = o.x + s.width - inset
                val word = job ?: if (quiet) "MUTED" else if (sm.keysPad.intValue == k) "KEYS" else null
                if (word != null) {
                    val t = tm.measure(word, litStyle)
                    if (number.size.width + t.size.width + 2.5f * inset <= s.width) { right -= t.size.width; drawText(t, topLeft = Offset(right, o.y + 5.dp.toPx())) }
                } else {
                    if (slot.mode != PlayMode.ONE_SHOT) { val g = 11.dp.toPx(); right -= g; modeGlyph(slot.mode, Offset(right, o.y + 7.dp.toPx()), g, Dot.Mid) }
                    if (groups[k].isNotEmpty()) {
                        val t = tm.measure(groups[k], wordStyle); right -= t.size.width + 5.dp.toPx()
                        if (right > o.x + inset + number.size.width) drawText(t, topLeft = Offset(right, o.y + 5.dp.toPx()))
                    }
                }
            } else if (job != null) tm.measure(job, litStyle).let { drawText(it, topLeft = o + Offset(s.width - inset - it.size.width, 5.dp.toPx())) }
            // COPY / SWAP: every other pad can take it
            if ((tool == PadTool.COPY || tool == PadTool.SWAP) && k != from) drawDottedRect(Hue.AURORA.at(0.75f), o, s, r.x)
            if (empty || !footer) continue
            val pitch = if (pitches[k].isEmpty()) null else tm.measure(pitches[k], litStyle)
            val length = lengths[k]?.let { tm.measure(it, wordStyle) }
            val bottom = s.height - 4.dp.toPx()
            if (pitch != null && pitch.size.width + 2 * inset <= s.width)
                drawText(pitch, topLeft = o + Offset(inset, bottom - pitch.size.height))
            if (length != null && length.size.width + (pitch?.size?.width ?: 0) + 2.5f * inset <= s.width)
                drawText(length, topLeft = o + Offset(s.width - inset - length.size.width, bottom - length.size.height))
        }
        if (sm.lazyRunning.value) drawDottedRect(Dot.Record, Offset(gap, gap), Size(size.width - 2 * gap, size.height - 2 * gap), r.x)
    }
}

/**
 * Under the pads, everything you'd reach for without leaving them: COPY and SWAP a pad, MUTE pads, UNDO; then,
 * set apart, the two other ways to play them: 16 LEVELS (each press: VEL, TUNE, off) and KEYS (this pad on the keyboard).
 */
@Composable
fun PadActionsStrip(state: AppState, modifier: Modifier = Modifier) {
    val tool = state.padTools.tool.value
    val lm = state.levelMode.value
    val sm = state.sampler
    BoxWithConstraints(modifier.height(48.dp)) {
        val tight = maxWidth < 400.dp
        val gap = if (tight) 3.dp else 5.dp
        // big text on a narrow deck: UNDO gives up its place (it's in the top bar and on SELECT + B), so no word is cut
        val undo = maxWidth.value > 26 * 7.5f * androidx.compose.ui.platform.LocalDensity.current.fontScale + 56f
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(gap)) {
            @Composable fun K(name: String, info: String, on: Boolean, live: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) =
                DotKey(name, Modifier.weight(name.length + 1.5f).fillMaxHeight().semantics { selected = on || live }, selected = on, live = live, enabled = enabled, hue = Hue.AURORA,
                    size = 12.sp, hPad = 1.dp, navLabel = info) { Info.show(info); onClick() }
            K("COPY", "PAD COPY", false, live = tool == PadTool.COPY) { state.padTools.toggle(PadTool.COPY) }
            K("SWAP", "PAD SWAP", false, live = tool == PadTool.SWAP) { state.padTools.toggle(PadTool.SWAP) }
            K("MUTE", "PAD MUTE", false, live = tool == PadTool.MUTE) { state.padTools.toggle(PadTool.MUTE) }
            if (undo) K("UNDO", "UNDO", false) { state.undoLast() }
            Spacer(Modifier.width(if (tight) 5.dp else 14.dp))
            K(when (lm) { LevelMode.VELOCITY -> "16 VEL"; LevelMode.TUNE -> "16 TUNE"; else -> "LEVELS" }, "16 LEVELS", lm != LevelMode.OFF) {
                state.padTools.clear()
                state.setLevels(when (lm) { LevelMode.OFF -> LevelMode.VELOCITY; LevelMode.VELOCITY -> LevelMode.TUNE; else -> LevelMode.OFF })
            }
            K("KEYS", "PAD KEYS", sm.keysPad.intValue >= 0) { state.padTools.clear(); state.sampleKeys.openFromPads() }
        }
    }
}

/** A slice's loudness as 28 bars, 0 … 1 of its own peak. */
private fun sliceBars(pk: FloatArray?, reg: com.thorbox.app.sampler.Region?, frames: Long): FloatArray {
    val out = FloatArray(28)
    if (pk == null || pk.size < 3 || reg == null || frames <= 0) return out
    val cols = pk.size / 3
    val c0 = (reg.start.toDouble() / frames * cols).toInt().coerceIn(0, cols - 1)
    val c1 = (reg.end.toDouble() / frames * cols).toInt().coerceIn(c0 + 1, cols)
    var mx = 1e-4f
    for (b in out.indices) {
        val a0 = c0 + (c1 - c0) * b / 28; val a1 = maxOf(a0 + 1, c0 + (c1 - c0) * (b + 1) / 28)
        var m = 0f
        for (c in a0 until minOf(a1, cols)) m = maxOf(m, kotlin.math.abs(pk[3 * c]), kotlin.math.abs(pk[3 * c + 1]))
        out[b] = m; mx = maxOf(mx, m)
    }
    for (b in out.indices) out[b] = (out[b] / mx).coerceIn(0f, 1f)
    return out
}

/** How a pad plays, in a 5 × 5 dot mark: NOTE ON a held bar, LOOP a ring. */
private fun DrawScope.modeGlyph(m: PlayMode, o: Offset, side: Float, c: Color) {
    val p = side / 5f
    for (y in 0 until 5) for (x in 0 until 5) {
        val on = when (m) {
            PlayMode.LOOP -> (x == 0 || x == 4 || y == 0 || y == 4) && !((x == 0 || x == 4) && (y == 0 || y == 4))
            PlayMode.GATE -> y == 2 || (x == 0 || x == 4) && y in 1..3
            PlayMode.ONE_SHOT -> y == 2
        }
        if (on) drawCircle(c, p * 0.4f, o + Offset((x + 0.5f) * p, (y + 0.5f) * p))
    }
}

/** A cached 28-column LED preview per pad. A shared pitch keeps every dot on the grid. */
private class SliceDotWaves(private val bars: Array<FloatArray>) {
    private var width = -1f
    private var height = -1f
    private val paths = Array(16) { Path() }

    fun path(pad: Int, w: Float, h: Float): Path {
        if (width == w && height == h) return paths[pad]
        width = w
        height = h
        val pitch = w / bars[0].size
        val radius = minOf(pitch * 0.38f, h / 2f)
        val rows = ((h / 2f - radius) / pitch).toInt().coerceIn(0, 16)
        for (k in paths.indices) {
            val path = paths[k]
            path.reset()
            for (x in bars[k].indices) {
                val span = (bars[k][x] * rows + 0.5f).toInt()
                for (y in -span..span) path.addOval(Rect(Offset((x + 0.5f) * pitch, h / 2f + y * pitch), radius))
            }
        }
        return paths[pad]
    }
}

/** A slice's colour: a step along SAMPLER's aurora gradient (blue → green), spread so neighbouring pads differ. */
fun sampleTint(k: Int): Color = Hue.AURORA.at(0.3f + 0.65f * ((k * 7) % 16) / 15f)

/** A pad's dot field, rebuilt only when the pad's size changes. */
private class PadField {
    private var w = -1f; private var h = -1f; private var path = Path()
    fun of(s: Size, d: Density): Path {
        if (s.width != w || s.height != h) {
            w = s.width; h = s.height
            path = with(d) { dotGridPath(s, 6.dp.toPx(), 1.2.dp.toPx(), 10.dp.toPx(), 5.dp.toPx()) }
        }
        return path
    }
}

/** A dotted rounded outline at [o] of size [s] (a dot pad's edge). */
internal fun DrawScope.drawDottedRect(c: Color, o: Offset, s: Size, r: Float) =
    drawRoundRect(c, o + Offset(1.dp.toPx(), 1.dp.toPx()), Size(s.width - 2.dp.toPx(), s.height - 2.dp.toPx()), CornerRadius(r),
        style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0f, 5.dp.toPx()), 0f)))
