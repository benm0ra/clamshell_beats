// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import android.view.MotionEvent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import com.thorbox.app.input.NavGrid
import com.thorbox.app.input.navTarget
import com.thorbox.app.sampler.LoopMath
import com.thorbox.app.sampler.PadSlot
import com.thorbox.app.sampler.Region
import com.thorbox.app.sampler.WaveMath
import com.thorbox.app.sampler.WaveView
import com.thorbox.app.ui.dots.Dot
import com.thorbox.app.ui.dots.DotKey
import com.thorbox.app.ui.dots.Hue
import com.thorbox.engine.NativeEngine
import com.thorbox.model.LoopDir
import com.thorbox.model.PlayMode
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

// What a finger on the waveform has hold of: a slice's flag (its number), or one of the loop's handles.
private const val NOTHING = -1
private const val LOOP_IN = 1000
private const val LOOP_OUT = 1001

/**
 * The sample's waveform, the screen's lead. SAMPLE scope: the whole sample in its slices, each in its pad's colour,
 * with numbered flags to drag. PAD scope ([pad]): the selected pad's slice fills it, whichever pad you hit, with its START
 * and END, and its loop (drag IN and OUT). On the LOOP tab the crossfade joins it, as two crossing ramps; SHAPE shows the envelope instead.
 * Pinch to zoom, one finger scrolls when zoomed, tap to hear.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun SampleWave(state: AppState, pad: Boolean, tab: PadTab?, modifier: Modifier) {
    val peaks by state.peaks.collectAsState()
    val info by state.sample.collectAsState()
    val sm = state.sampler
    val regions = sm.regions.value
    val selected = sm.selected.intValue
    // only what changes the picture: a loop handle being dragged must not redraw the whole wave
    val slice by remember(sm) { derivedStateOf { sm.sliceOf(sm.selected.intValue) } }
    val looping by remember(sm) { derivedStateOf { sm.pads.value[sm.selected.intValue].mode == PlayMode.LOOP } }
    val loops = looping && tab != PadTab.SHAPE
    val region = regions.getOrNull(slice)
    val frames = sm.originalFrames
    val sid = info?.engineId
    val rate = (info?.sampleRate ?: 44100).coerceAtLeast(1)
    val tel = state.telemetry
    val tm = rememberTextMeasurer(cacheSize = 96)
    val dens = LocalDensity.current
    val grabPx = with(dens) { 22.dp.toPx() }
    val flagH = with(dens) { 20.dp.toPx() }
    val laneH = with(dens) { 22.dp.toPx() }
    val rulerH = with(dens) { 18.dp.toPx() }
    val slop = LocalViewConfiguration.current.touchSlop

    val dims = remember { IntArray(2) }
    val grabbed = remember { mutableIntStateOf(NOTHING) }
    val moved = remember { booleanArrayOf(false) }
    val fromFrame = remember { LongArray(1) }
    val navCell = remember { mutableIntStateOf(0) }

    // ---- the window on screen ----
    val home = if (pad && region != null) WaveMath.window(region.start, region.end, frames) else WaveMath.WHOLE
    var view by remember(sid, frames) { mutableStateOf(home) }
    val wasPad = remember { booleanArrayOf(pad) }
    var zooming by remember { mutableStateOf(false) }
    LaunchedEffect(pad, if (pad) selected else -1, if (pad) region else null, sid, frames) {
        if (grabbed.intValue != NOTHING) return@LaunchedEffect               // a flag in your hand: the view holds still
        val zoom = wasPad[0] != pad && android.animation.ValueAnimator.areAnimatorsEnabled()
        wasPad[0] = pad
        if (!zoom) { view = home; return@LaunchedEffect }                    // from pad to pad it cuts: you're playing
        // SAMPLE ↔ PAD: the wave zooms, so you see where in the sample the pad's slice is
        val a = view; val b = home
        zooming = true
        try { Animatable(0f).animateTo(1f, tween(260, easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f))) {
            val t = value.toDouble()
            val span = Math.exp(Math.log(a.span) + (Math.log(b.span) - Math.log(a.span)) * t)
            val mid = (a.start + a.span / 2) + ((b.start + b.span / 2) - (a.start + a.span / 2)) * (if (a.span == b.span) t else (a.span - span) / (a.span - b.span))
            view = WaveView((mid - span / 2).coerceIn(0.0, (1.0 - span).coerceAtLeast(0.0)), span)
        } } finally { zooming = false }
        view = home
    }
    val minSpan = if (frames > 0) (160.0 / frames).coerceIn(1e-7, 1.0) else 1.0      // ~160 samples across at most
    // zoomed in: the engine measures just the stretch on screen (a bit either side), so it stays sharp
    var detail by remember(sid, frames) { mutableStateOf<WaveDetail?>(null) }
    LaunchedEffect(view, sid, frames) {
        if (view.span > 0.97 || sid == null || frames <= 0) { detail = null; return@LaunchedEffect }
        if (detail?.covers(view, frames) == true) return@LaunchedEffect
        kotlinx.coroutines.delay(40)                                       // let a pinch settle
        val a = ((view.start - view.span * 0.5).coerceAtLeast(0.0) * frames).toLong()
        val b = ((view.start + view.span * 1.5).coerceAtMost(1.0) * frames).toLong().coerceAtLeast(a + 1)
        val cols = dims[0].coerceIn(256, 2048) * 2
        val arr = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { NativeEngine.waveRange(sid, a, b, cols) }
        if (arr != null) detail = WaveDetail(a, b, arr)
    }

    // ---- touch ----
    fun xToFrame(x: Float) = ((view.start + x / dims[0].coerceAtLeast(1) * view.span) * frames).toLong().coerceIn(0L, (frames - 1).coerceAtLeast(0L))
    fun frameToX(f: Long) = ((f.toDouble() / frames - view.start) / view.span * dims[0]).toFloat()
    /** Where a loop handle is, in frames of the sample. */
    fun loopFrame(r: Region, slot: PadSlot, which: Int) = r.start + ((if (which == LOOP_IN) slot.loopStart else slot.loopEnd).toDouble() * r.length).toLong()
    fun startOf(what: Int): Long = when (what) {
        LOOP_IN, LOOP_OUT -> region?.let { loopFrame(it, sm.pads.value[selected], what) } ?: 0L
        else -> regions.getOrNull(what)?.start ?: 0L
    }
    fun moveTo(what: Int, frame: Long) {
        if (what != LOOP_IN && what != LOOP_OUT) { sm.moveMarker(what, frame.coerceIn(0L, (frames - 1).coerceAtLeast(0L))); return }
        val r = region ?: return
        val f = ((frame - r.start).toDouble() / r.length.coerceAtLeast(1L)).toFloat()
        val gap = LoopMath.minGap(r.length)
        sm.updatePad(selected) { if (what == LOOP_IN) it.copy(loopStart = LoopMath.dragStart(it.loopEnd, f, gap)) else it.copy(loopEnd = LoopMath.dragEnd(it.loopStart, f, gap)) }
    }
    /** What's under a touch. Flags live along the top, loop handles along the bottom; in between, the nearest line of either. */
    fun grab(x: Float, y: Float): Int {
        var best = NOTHING; var bd = grabPx
        fun offer(what: Int) { val d = abs(frameToX(startOf(what)) - x); if (d < bd) { bd = d; best = what } }
        val waveH = dims[1] - rulerH
        if (pad) {
            if (region == null) return NOTHING
            val top = y <= flagH + grabPx * 0.5f
            if (loops && !top) { offer(LOOP_IN); offer(LOOP_OUT); if (best != NOTHING || y > waveH - laneH - grabPx * 0.5f) return best }
            offer(slice); if (slice + 1 < regions.size) offer(slice + 1)
            return best
        }
        for (i in regions.indices) { val mx = frameToX(regions[i].start); if (mx > -2f && mx < dims[0] + 2f) offer(i) }
        return best
    }
    fun letGo() {
        val what = grabbed.intValue
        grabbed.intValue = NOTHING
        if (moved[0] && (what == LOOP_IN || what == LOOP_OUT)) sm.snapLoop(selected, what == LOOP_IN)
    }
    // [0] downX · [1] view start at down · [2] pinch spread · [3] span · [4] focus · [5] 0 none, 1 pinch, 2 scroll · [6] last tap
    val touch = remember { DoubleArray(7) }

    // NAV: A enters; the D-pad picks a flag or a loop handle, ▲▼ move it, A plays
    val cells = if (pad) (if (loops) listOf(LOOP_IN, LOOP_OUT, slice, slice + 1) else listOf(slice, slice + 1)).filter { it >= LOOP_IN || it < regions.size }
        else regions.indices.toList()
    fun cellName(c: Int) = when (val w = cells.getOrNull(c)) { null -> ""; LOOP_IN -> "LOOP IN"; LOOP_OUT -> "LOOP OUT"
        else -> if (!pad) "SLICE ${w + 1}" else if (w == slice) "START" else "END" }
    val nav = if (cells.isEmpty()) null else NavGrid(cells.size, 1,
        get = { (if (pad) navCell.intValue else slice).coerceIn(0, cells.size - 1) },
        set = { c -> if (pad) { navCell.intValue = c } else { sm.padFor(c)?.let { sm.selected.intValue = it } } },
        down = { c -> (if (pad) selected else sm.padFor(cells[c]))?.let { tapPad(state, it) } },
        describe = ::cellName, verb = "hear", tag = "samplewave",
        says = { c -> cells.getOrNull(c)?.let { cellName(c) + String.format(java.util.Locale.US, ", at %.2f seconds", startOf(it) / (sm.info?.sampleRate ?: 48000).toFloat()) }.orEmpty() },
        vertical = { c, d -> cells.getOrNull(c)?.let { moveTo(it, startOf(it) + (d * view.span * frames / 200.0).toLong().let { s -> if (s == 0L) d.toLong() else s }) } })

    Box(
        modifier.clip(RoundedCornerShape(8.dp)).background(Dot.Black)
            .onSizeChanged { dims[0] = it.width; dims[1] = it.height }
            .semantics { contentDescription = if (region == null) "Waveform, empty" else if (pad) "Waveform of pad ${selected + 1}" else "Waveform, ${regions.size} slices" }
            .then(if (nav != null) Modifier.navTarget("WAVEFORM", grid = nav, corner = 8f) else Modifier)
            .pointerInteropFilter { ev ->
                if (frames <= 0) return@pointerInteropFilter false              // empty: the FOLDER / MIC keys have the touch
                val w = dims[0].coerceAtLeast(1).toDouble()
                fun spread() = if (ev.pointerCount >= 2) kotlin.math.hypot((ev.getX(0) - ev.getX(1)).toDouble(), (ev.getY(0) - ev.getY(1)).toDouble()) else 1.0
                fun focusX() = if (ev.pointerCount >= 2) (ev.getX(0) + ev.getX(1)) / 2.0 else ev.x.toDouble()
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        touch[0] = ev.x.toDouble(); touch[1] = view.start; touch[5] = 0.0; moved[0] = false
                        val what = grab(ev.x, ev.y)
                        if (what != NOTHING) fromFrame[0] = startOf(what)
                        grabbed.intValue = what
                    }
                    MotionEvent.ACTION_POINTER_DOWN -> if (ev.pointerCount == 2) {
                        letGo(); touch[5] = 1.0                                 // two fingers: zoom around the point between them
                        touch[2] = spread().coerceAtLeast(1.0); touch[3] = view.span
                        touch[4] = view.start + focusX() / w * view.span
                    }
                    MotionEvent.ACTION_MOVE -> when {
                        touch[5] == 1.0 && ev.pointerCount >= 2 -> {
                            val span = (touch[3] * touch[2] / spread().coerceAtLeast(1.0)).coerceIn(minSpan, 1.0)
                            view = WaveView((touch[4] - focusX() / w * span).coerceIn(0.0, 1.0 - span), span)
                        }
                        touch[5] == 1.0 -> Unit                                 // a finger left: wait for the other
                        // what you grabbed moves WITH the finger (by how far it has gone, so it never jumps), past the touch slop
                        grabbed.intValue != NOTHING -> if (moved[0] || abs(ev.x - touch[0]) > slop) {
                            moved[0] = true
                            moveTo(grabbed.intValue, fromFrame[0] + ((ev.x - touch[0]) * view.span * frames / w).toLong())
                        }
                        view.span < 1.0 && (touch[5] == 2.0 || abs(ev.x - touch[0]) > slop) -> {    // zoomed: one finger scrolls
                            touch[5] = 2.0
                            view = WaveView((touch[1] - (ev.x - touch[0]) / w * view.span).coerceIn(0.0, 1.0 - view.span), view.span)
                        }
                    }
                    MotionEvent.ACTION_UP -> {
                        val now = android.os.SystemClock.uptimeMillis().toDouble()
                        if (touch[5] == 0.0 && !moved[0]) {
                            if (now - touch[6] < 300 && view != home) view = home       // double-tap: back to the whole pad / sample
                            else {
                                val f = xToFrame(ev.x)
                                val s = regions.indexOfFirst { f >= it.start && f < it.end }
                                if (pad && s == slice) tapPad(state, selected)
                                else if (s >= 0) { val p = sm.padFor(s); if (p != null) tapPad(state, p) else Info.toast("SLICE ${s + 1}", "It isn't on a pad now. COPY took its place; UNDO brings it back.") }
                            }
                            touch[6] = now
                        }
                        letGo(); touch[5] = 0.0
                    }
                    MotionEvent.ACTION_CANCEL -> { letGo(); touch[5] = 0.0 }
                }
                true
            }
            .drawWithCache {
                // Everything but the loop and the playhead is built here, once per (peaks, slices, selection, window, size).
                val w = size.width
                val wh = size.height - rulerH
                val mid = wh / 2f; val amp = wh * 0.42f
                val p = peaks
                val nReg = regions.size
                val v = view
                val vf0 = v.start * frames; val vfPer = v.span * frames / w              // frame at x = vf0 + x * vfPer
                fun xOf(f: Long) = ((f - vf0) / vfPer).toFloat()
                // the sharpest data that covers the window: the engine's close-up, else the whole-sample peaks
                val det = detail?.takeIf { it.covers(v, frames) }
                val src: FloatArray? = det?.data ?: p
                val s0 = det?.from ?: 0L; val s1 = det?.to ?: frames
                // dot columns on a fixed grid: small dots out to the peak, bigger ones for the body (RMS: what you hear as
                // loudness), a path of each per slice; index nReg is audio outside every slice
                val outer = Array(nReg + 1) { Path() }; val inner = Array(nReg + 1) { Path() }
                val clip = Path()
                var peakAbs = 0f
                val pitch = 4.dp.toPx()
                if (src != null && src.size >= 3 && frames > 0) {
                    val buckets = src.size / 3
                    val bPerFrame = buckets.toDouble() / (s1 - s0).coerceAtLeast(1L)
                    var ri = 0
                    for (col in 0 until (w / pitch).toInt()) {
                        val x = col * pitch
                        val fa = vf0 + x * vfPer; val fb = fa + vfPer * pitch
                        val b0 = ((fa - s0) * bPerFrame).toInt().coerceIn(0, buckets - 1)
                        val b1 = ((fb - s0) * bPerFrame).toInt().coerceIn(b0 + 1, buckets)
                        var mn = 0f; var mx = 0f; var sq = 0f
                        for (bk in b0 until b1) { mn = minOf(mn, src[3 * bk]); mx = maxOf(mx, src[3 * bk + 1]); sq += src[3 * bk + 2] * src[3 * bk + 2] }
                        val rms = sqrt(sq / (b1 - b0))
                        val f = (fa + vfPer * pitch * 0.5).toLong()
                        while (ri < nReg - 1 && f >= regions[ri + 1].start) ri++
                        val idx = if (nReg == 0 || f < regions[ri].start || f >= regions[ri].end) nReg else ri
                        val cx = x + pitch / 2
                        fun dots(path: Path, top: Float, bot: Float, r: Float) {
                            val k0 = kotlin.math.ceil((top - mid) / pitch - 0.5f).toInt(); val k1 = kotlin.math.floor((bot - mid) / pitch + 0.5f).toInt()
                            for (k in k0..k1) path.addOval(Rect(Offset(cx, mid + k * pitch), r))
                        }
                        dots(outer[idx], mid - mx * amp, mid - mn * amp, pitch * 0.2f)
                        if (rms * amp > pitch * 0.3f) dots(inner[idx], mid - rms * amp, mid + rms * amp, pitch * 0.34f)
                        if (mx >= 0.989f || mn <= -0.989f) clip.addOval(Rect(Offset(cx, flagH + 3.dp.toPx()), pitch * 0.4f))
                        peakAbs = maxOf(peakAbs, mx, -mn)
                    }
                }
                // the selected slice climbs to its hot colour with loudness; the others stay flat and dim
                val hot = Brush.verticalGradient(0f to Hue.AURORA.at(1f), 0.5f to sampleTint(slice), 1f to Hue.AURORA.at(1f), startY = mid - amp, endY = mid + amp)

                // ---- the ruler: bars while a whole sample with a tempo is on screen, else time ----
                val secs = frames.toDouble() / rate
                val vs0 = v.start * secs; val vSecs = v.span * secs
                val bpm = info?.bpm
                val beatFrames = if (bpm != null && bpm > 0f) 60.0 / bpm * rate else 0.0
                val beatPx = if (beatFrames > 0 && frames > 0) (beatFrames / vfPer).toFloat() else 0f
                val inBars = !pad && beatPx * 4 >= 7.dp.toPx() && beatPx < w / 3
                val marks = ArrayList<Pair<Float, TextLayoutResult>>()
                val rulerStyle = Dot.label(Dot.Mid)
                if (inBars) {
                    val every = generateSequence(1) { it * 2 }.first { beatPx * 4 * it >= 44.dp.toPx() || it >= 64 }
                    var bar = kotlin.math.ceil(vf0 / (beatFrames * 4)).toLong()
                    while (marks.size < 200) {
                        val x = ((bar * 4 * beatFrames - vf0) / vfPer).toFloat(); if (x > w) break
                        if (bar % every == 0L) marks += x to tm.measure("BAR ${bar + 1}".takeIf { bar == 0L } ?: "${bar + 1}", rulerStyle)
                        bar++
                    }
                } else if (vSecs > 0) {
                    val step = doubleArrayOf(0.001, 0.002, 0.005, 0.01, 0.02, 0.05, 0.1, 0.25, 0.5, 1.0, 2.0, 5.0, 10.0, 15.0, 30.0, 60.0, 120.0, 300.0)
                        .firstOrNull { it / vSecs * w >= 72.dp.toPx() } ?: 300.0
                    var k = kotlin.math.ceil(vs0 / step).toLong()
                    while (k * step <= vs0 + vSecs && marks.size < 64) { marks += ((k * step - vs0) / vSecs * w).toFloat() to tm.measure(fmtTime(k * step, step), rulerStyle); k++ }
                }
                // ---- the flags: numbers on the slices (as many as fit, the selected one always) ----
                val held = grabbed.intValue
                val flagW = 24.dp.toPx(); val flagR = CornerRadius(4.dp.toPx())
                val xs = regions.map { r -> xOf(r.start).takeIf { it > -2f && it < w + 2f } }
                val shown = if (pad) BooleanArray(nReg) else WaveMath.flags(xs, flagW + 2.dp.toPx(), slice)
                val names = List(nReg) { tm.measure("${it + 1}", Dot.label(if (it == slice || it == held) Dot.Black else Dot.White)) }
                val startName = tm.measure("START", Dot.label(Dot.Black)); val endName = tm.measure("END", Dot.label(Dot.Black))
                // zoomed far out the two would sit on each other: START alone, then
                val bothFit = !pad || region == null || xOf(region.end) - xOf(region.start) > startName.size.width + endName.size.width + 24.dp.toPx()
                val facts = if (!pad && w > 400.dp.toPx() && wh > 120.dp.toPx() && frames > 0) tm.measure(buildString {
                    append(fmtTime(secs, 0.01)).append(String.format(Locale.US, " · %.1f kHz", rate / 1000f)).append(if ((info?.channels ?: 1) > 1) " stereo" else " mono")
                    if (peakAbs > 0f) append(String.format(Locale.US, " · peak %.1f dB", 20f * kotlin.math.log10(peakAbs)))
                }, Dot.label()) else null
                onDrawBehind {
                    if (frames <= 0) return@onDrawBehind
                    // the bars and beats, behind everything
                    if (beatPx * 4 >= 7.dp.toPx()) {
                        var k = kotlin.math.ceil(vf0 / beatFrames).toLong(); var x = ((k * beatFrames - vf0) / vfPer).toFloat(); var n = 0
                        while (x <= w && n++ < 4000) {
                            if (k % 4 == 0L || beatPx >= 14.dp.toPx()) drawLine(Dot.White.copy(alpha = if (k % 4 == 0L) 0.16f else 0.06f), Offset(x, flagH), Offset(x, wh), 1f)
                            k++; x = ((k * beatFrames - vf0) / vfPer).toFloat()
                        }
                    }
                    for (i in 0..nReg) {
                        val on = i == slice
                        val c = if (i == nReg) Dot.Dim else sampleTint(i)
                        if (on) { drawPath(outer[i], Dot.White.copy(alpha = 0.55f)); drawPath(inner[i], hot) }
                        else { drawPath(outer[i], c.copy(alpha = if (pad) 0.14f else 0.3f)); drawPath(inner[i], c.copy(alpha = if (pad) 0.22f else 0.6f)) }
                    }
                    drawPath(clip, Dot.Record)                                          // clipping: red dots along the top
                    // where one slice ends and the next begins
                    for (i in regions.indices) {
                        val x = xs[i] ?: continue
                        val mine = i == slice || (pad && i == slice + 1)
                        dottedLine(if (mine || i == held) Dot.White else sampleTint(i).copy(alpha = 0.7f), x, if (pad && !mine) flagH else 0f, wh)
                        val name = when { pad && i == slice -> startName; pad && i == slice + 1 -> endName.takeIf { bothFit }; pad || !shown[i] -> null; else -> names[i] } ?: continue
                        val fw = maxOf(flagW, name.size.width + 8.dp.toPx())
                        // END's flag sits on its own side of the line, and every flag stays on screen
                        val fx = (if (name === endName) x - fw else x).coerceIn(0f, (w - fw).coerceAtLeast(0f))
                        if (mine || i == held) drawRoundRect(Dot.White, Offset(fx, 0f), Size(fw, flagH), flagR)
                        else drawRoundRect(Color.Black, Offset(fx, 0f), Size(fw, flagH), flagR)
                        drawText(name, topLeft = Offset(fx + (fw - name.size.width) / 2f, (flagH - name.size.height) / 2f))
                    }
                    // ruler
                    for ((x, lay) in marks) {
                        drawCircle(Dot.Dim, 1.2.dp.toPx(), Offset(x, wh + 3.dp.toPx()))
                        val lx = (x + 4.dp.toPx()).coerceAtMost(w - lay.size.width - 2f)
                        if (lx >= 0f) drawText(lay, topLeft = Offset(lx, wh + (rulerH - lay.size.height) / 2f))
                    }
                    // zoomed past the scope's own window: where this is in the whole sample
                    if (v.span < 0.999) {
                        drawLine(Dot.Off, Offset(0f, size.height - 1.dp.toPx()), Offset(w, size.height - 1.dp.toPx()), 2.dp.toPx())
                        drawLine(Dot.Mid, Offset((v.start * w).toFloat(), size.height - 1.dp.toPx()), Offset(((v.start + v.span) * w).toFloat().coerceAtLeast((v.start * w).toFloat() + 4f), size.height - 1.dp.toPx()), 2.dp.toPx())
                    }
                    facts?.let { t ->
                        val o = Offset(w - t.size.width - 8.dp.toPx(), wh - t.size.height - 4.dp.toPx())
                        drawRect(Color.Black, o - Offset(4f, 0f), Size(t.size.width + 8f, t.size.height.toFloat()))
                        drawText(t, topLeft = o)
                    }
                }
            }
    ) {
        // ---- over the wave, redrawn as things move: the loop, the envelope, the playhead ----
        if (frames > 0) Canvas(Modifier.fillMaxSize()) {
            tel.frame.longValue
            val w = size.width; val wh = size.height - rulerH
            val v = view
            fun xOf(f: Double) = ((f / frames - v.start) / v.span * w).toFloat()
            val slot = sm.pads.value[sm.selected.intValue]
            // the playhead: a pad with a render of its own reports its place in that, so put it back in the slice it was made from
            val ph = state.playhead.floatValue
            val playing = state.groove.transport[14].toInt()
            val at: Double = when {
                ph < 0f -> -1.0
                playing in 0..15 && sm.playsRender(playing) -> sm.regionOf(playing)?.let { it.start + ph.toDouble() * it.length } ?: -1.0
                else -> ph.toDouble() * frames
            }
            val headX = if (at >= 0) xOf(at) else -1f
            if (pad && region != null) {
                if (loops) drawLoop(tm, slot, region, ::xOf, wh, flagH, laneH, headX, grabbed.intValue, ramps = tab == PadTab.LOOP)
                if (tab == PadTab.SHAPE) drawEnvelope(slot, region, ::xOf, wh, flagH, rate)
            }
            if (headX in 0f..w && at >= 0) {
                drawLine(Dot.White.copy(alpha = 0.18f), Offset(headX, flagH), Offset(headX, wh), 9.dp.toPx())
                drawLine(Dot.White, Offset(headX, flagH), Offset(headX, wh), 2.dp.toPx())
            }
            // NAV inside the waveform: the flag or handle the D-pad is on
            com.thorbox.app.input.Nav.entered.intValue
            if (com.thorbox.app.input.Nav.enteredTag() == "samplewave") cells.getOrNull(if (pad) navCell.intValue else slice)?.let { what ->
                val x = xOf(startOf(what).toDouble()).coerceIn(4f, w - 4f)
                drawCircle(Dot.White, 5.dp.toPx(), Offset(x, mid(wh)))
            }
        }
        // ---- what's going on, in words ----
        val rendering = sm.rendering.value || (if (pad) selected in sm.padRenders.value else sm.padRenders.value.isNotEmpty())
        val finding = sm.findingLoop.intValue >= 0
        if (rendering || finding) Working(state, if (finding) "FINDING A LOOP" else "RENDERING", Modifier.align(Alignment.Center))
        if (frames > 0 && view != home && !zooming && !(pad && grabbed.intValue != NOTHING))
            DotKey("FIT", Modifier.align(Alignment.TopEnd).padding(top = 24.dp, end = 4.dp), hPad = 8.dp, navLabel = "FIT THE VIEW") { view = home }
        if (frames > 0 && pad && region == null) EmptyPad(state, selected, Modifier.align(Alignment.Center))
        if (frames <= 0 && state.loadingName.collectAsState().value == null) NoSample(state, Modifier.align(Alignment.Center))
    }
}

private fun mid(wh: Float) = wh / 2f

/** Hear pad [p] from the top screen: a tap. NOTE ON and LOOP pads are held for a moment, or a tap would be too short to hear. */
internal fun tapPad(state: AppState, p: Int) {
    val slot = state.sampler.pads.value[p]
    state.padDown(p, 0.85f)
    if (slot.mode == PlayMode.ONE_SHOT || slot.latch) state.padUp(p)
    else android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ state.padUp(p) }, 900L)
}

/** A line of dots straight down. */
private fun DrawScope.dottedLine(c: Color, x: Float, y0: Float, y1: Float) =
    drawLine(c, Offset(x, y0), Offset(x, y1), 2.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round,
        pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(0f, 4.dp.toPx()), 0f))

/**
 * The loop: IN and OUT with their handles in a lane along the bottom, the lane's arrows running the way it plays, the
 * crossfade as the end's fading ramp crossed by the one that comes in under it, and what never sounds after OUT darkened
 * (unless TAIL plays it when you let go). The playhead runs round the lane as a bright dot.
 */
private fun DrawScope.drawLoop(tm: androidx.compose.ui.text.TextMeasurer, s: PadSlot, r: Region, xOf: (Double) -> Float, wh: Float, top: Float, lane: Float, headX: Float, held: Int, ramps: Boolean) {
    val len = r.length.toDouble()
    val x0 = xOf(r.start + s.loopStart * len); val x1 = xOf(r.start + s.loopEnd * len)
    val sliceEnd = xOf(r.end.toDouble())
    val live = Hue.AURORA.at(0.85f)
    val laneY = wh - lane / 2f
    if (!s.loopTail && sliceEnd > x1) drawRect(Color.Black.copy(alpha = 0.6f), Offset(x1, top), Size(sliceEnd - x1, wh - top))
    drawRect(Color.Black, Offset(maxOf(0f, x0), wh - lane), Size((minOf(size.width, x1) - maxOf(0f, x0)).coerceAtLeast(0f), lane))
    // the crossfade: two ramps over the loop's last stretch, and the sound before IN that comes in under it
    val xf = xOf(r.start + (s.loopEnd - LoopMath.xfadeSpan(s.loopStart, s.loopEnd, s.loopXfade)) * len)
    if (ramps && x1 - xf > 3f) {
        drawRect(live.copy(alpha = 0.07f), Offset(xf, top), Size(x1 - xf, wh - lane - top))
        val y0 = top + 4.dp.toPx(); val y1 = wh - lane - 4.dp.toPx()
        val n = ((x1 - xf) / 5.dp.toPx()).toInt().coerceIn(6, 60)
        for (k in 0..n) {
            val t = k / n.toFloat(); val x = xf + (x1 - xf) * t
            val a = sin90(1f - t); val b = sin90(t)                              // equal power: one leaves as the other arrives
            drawCircle(Dot.White, 1.5.dp.toPx(), Offset(x, y1 + (y0 - y1) * a))
            drawCircle(live, 1.5.dp.toPx(), Offset(x, y1 + (y0 - y1) * b))
            val gx = x - (x1 - x0)
            if (gx > 0f) drawCircle(live.copy(alpha = 0.35f), 1.2.dp.toPx(), Offset(gx, y1 + (y0 - y1) * b))
        }
    }
    dottedLine(Dot.White, x0, top, wh); dottedLine(Dot.White, x1, top, wh)
    // the lane: arrows the way it plays
    val step = 14.dp.toPx(); val a = 3.dp.toPx()
    var x = x0 + step; var i = 0
    while (x < x1 - step / 2 && i < 400) {
        val back = when (s.loopDir) { LoopDir.FORWARD -> false; LoopDir.REVERSE -> true; LoopDir.PINGPONG -> i % 2 == 1 }
        val tip = if (back) -a else a
        if (x in 0f..size.width) for (d in -1..1) drawCircle(live.copy(alpha = 0.55f), 1.2.dp.toPx(), Offset(x + if (d == 0) tip else 0f, laneY + d * a))
        x += step; i++
    }
    if (headX in x0..x1) { drawCircle(live.copy(alpha = 0.35f), 9.dp.toPx(), Offset(headX, laneY)); drawCircle(Dot.White, 4.dp.toPx(), Offset(headX, laneY)) }
    // the handles: side by side with their lines, inside the loop when there's room
    fun handle(word: String, line: Float, right: Boolean, inHand: Boolean) {
        val t = tm.measure(word, Dot.label(Dot.Black))
        val w = maxOf(30.dp.toPx(), t.size.width + 10.dp.toPx()); val h = lane - 2.dp.toPx()
        val at = (if (right) line else line - w).coerceIn(0f, (size.width - w).coerceAtLeast(0f))
        drawRoundRect(if (inHand) live else Dot.White, Offset(at, wh - lane + 1.dp.toPx()), Size(w, h), CornerRadius(4.dp.toPx()))
        drawText(t, topLeft = Offset(at + (w - t.size.width) / 2f, wh - lane + (lane - t.size.height) / 2f))
    }
    val room = x1 - x0 > 90.dp.toPx()
    handle("IN", x0, right = room, inHand = held == LOOP_IN)
    handle("OUT", x1, right = !room, inHand = held == LOOP_OUT)
}

private fun sin90(t: Float) = kotlin.math.sin(t.coerceIn(0f, 1f) * (Math.PI / 2)).toFloat()

/** SHAPE: the pad's envelope drawn over its slice in real time: up over ATTACK, then held or fading over DECAY, then RELEASE. */
private fun DrawScope.drawEnvelope(s: PadSlot, r: Region, xOf: (Double) -> Float, wh: Float, top: Float, rate: Int) {
    val a = r.start + maxOf(1f, s.attackMs) / 1000.0 * rate
    val end = r.end.toDouble()
    val y0 = wh - 4.dp.toPx(); val y1 = top + 6.dp.toPx()
    val pts = ArrayList<Offset>(5)
    pts += Offset(xOf(r.start.toDouble()), y0); pts += Offset(xOf(a), y1)
    if (s.decayMs > 0f) pts += Offset(xOf(a + s.decayMs / 1000.0 * rate), y0)
    else {
        // where letting go would fade it: drawn ending with the slice
        val rel = if (s.mode == PlayMode.ONE_SHOT) 0.0 else minOf(s.releaseMs / 1000.0 * rate, r.length * 0.9)
        pts += Offset(xOf(maxOf(a, end - rel)), y1); pts += Offset(xOf(end), if (rel > 0) y0 else y1)
    }
    val p = 5.dp.toPx()
    for (k in 1 until pts.size) {
        val from = pts[k - 1]; val to = pts[k]
        val n = ((to - from).getDistance() / p).toInt().coerceIn(1, 600)
        for (i in 0..n) { val o = from + (to - from) * (i / n.toFloat()); if (o.x in 0f..size.width) drawCircle(Dot.White, 1.6.dp.toPx(), o) }
    }
}

/** Something is being made: what, and five dots running, over a wave that still plays the old sound. */
@Composable
private fun Working(state: AppState, what: String, modifier: Modifier) {
    Row(modifier.clip(RoundedCornerShape(8.dp)).background(Dot.Black).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(what, style = Dot.name(size = 14.sp), maxLines = 1, softWrap = false)
        Canvas(Modifier.width(40.dp).height(8.dp)) {
            state.telemetry.frame.longValue
            val head = (state.telemetry.timeSec * 7f) % 5f
            for (i in 0 until 5) { val d = ((head - i + 5f) % 5f) / 5f; drawCircle(Hue.AURORA.at(1f - d * 0.6f).copy(alpha = 1f - d * 0.8f), 2.5.dp.toPx(), Offset((i + 0.5f) * size.width / 5f, size.height / 2f)) }
        }
    }
}

/** A pad with nothing on it: how to put something there. */
@Composable
private fun EmptyPad(state: AppState, p: Int, modifier: Modifier) {
    Column(modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Pad ${p + 1} is empty", style = Dot.name(), maxLines = 1)
        Text("Chop into 16, or COPY another pad onto it.", style = Dot.label(), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        DotKey("CHOP INTO 16") { state.sampler.setEqualCount(16) }
    }
}

/** Nothing loaded: the big dark box is where your first sample goes, so the ways to get one live here. */
@Composable
private fun NoSample(state: AppState, modifier: Modifier) {
    Column(modifier.padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("No sample yet", style = Dot.value(), maxLines = 1)
        Text("Pick one and it lands on the 16 pads, already chopped.", style = Dot.label(), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DotKey("FOLDER", Modifier.weight(6f, fill = false), hPad = 8.dp) { state.requestFolder() }
            DotKey("MIC", hPad = 8.dp) { state.openMic() }
            DotKey("DEMO", hPad = 8.dp) { state.loadDemo() }
            DotKey("VOX", hPad = 8.dp) { state.loadVox(com.thorbox.app.sampler.VoxKits.all.first()) }
        }
    }
}

/** A close-up of frames [from, to) from the engine ([min, max, rms] per bucket). */
private class WaveDetail(val from: Long, val to: Long, val data: FloatArray) {
    fun covers(v: WaveView, frames: Long) = from <= (v.start * frames).toLong() && to >= ((v.start + v.span) * frames).toLong() &&
        data.size / 3 >= 1 && (to - from) / (data.size / 3).toDouble() <= v.span * frames / 600.0      // fine enough for the window
}

/** m:ss.s for the ruler; [resolution] picks the decimals (0.01 → 2, 0.1 → 1, ≥ 1 → none). */
private fun fmtTime(t: Double, resolution: Double): String {
    val m = (t / 60).toInt(); val sec = t - m * 60
    val dec = when { resolution < 0.01 -> 3; resolution < 0.1 -> 2; resolution < 1.0 -> 1; else -> 0 }
    if (m == 0 && dec > 0) return String.format(Locale.US, "%.${dec}fs", sec)
    return if (dec == 0) String.format(Locale.US, "%d:%02d", m, sec.roundToInt()) else String.format(Locale.US, "%d:%0${dec + 3}.${dec}f", m, sec)
}
