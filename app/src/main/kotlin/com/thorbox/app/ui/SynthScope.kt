// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import android.graphics.Paint
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.SynthTelemetry
import com.thorbox.app.input.navClickable
import com.thorbox.app.synth.WaveMath
import com.thorbox.app.synth.WavePart
import com.thorbox.app.ui.dots.Dot
import com.thorbox.app.ui.dots.Hue
import com.thorbox.app.ui.phosphor.DotField
import com.thorbox.app.ui.phosphor.DotPaints
import com.thorbox.model.SynthPatch
import kotlin.math.max
import kotlin.math.min

/**
 * The synth's hero display: the sound itself, in dots. Three pictures, picked by name, by tapping the picture or by
 * swiping it:
 *  - WAVE: two cycles of the newest note, standing still, over a ghost of the oscillators before the filter and drive;
 *  - SHAPE: the last second of cycles, rolling back to the horizon;
 *  - SPECTRUM: its harmonics under the filter's curve.
 * With nothing playing it shows a preview of the patch, dimmer. The part of the picture a knob changes lights up while it
 * turns. See SynthWave (what it shows) and ScopePaint (how).
 */
@Composable
fun SynthScope(patch: SynthPatch, tel: SynthTelemetry, modifier: Modifier) {
    val wave = tel.wave
    val calm = motionOff()
    DisposableEffect(wave) { wave.open(); onDispose { wave.close() } }
    SideEffect { wave.calm = calm; wave.patch(patch) }
    val art = remember { ScopeArt() }
    val tm = rememberTextMeasurer(cacheSize = 8)
    val tick = remember { Dot.label(Dot.Low) }
    val swipe = remember { FloatArray(1) }
    val view = wave.view.value

    BoxWithConstraints(modifier.clip(RoundedCornerShape(10.dp)).background(Dot.Black)) {
        val dens = LocalDensity.current
        val roomy = maxWidth >= 340.dp * dens.fontScale     // all three names, or just the one showing
        val head = with(dens) { 18.sp.toDp() } + 6.dp       // the words' own strip: the picture never runs under them
        Canvas(
            Modifier.fillMaxSize()
                .semantics { contentDescription = "Synth display: ${view.label.lowercase()} of ${patch.name}"; onClick(label = "show the next view") { wave.step(1); true } }
                .pointerInput(wave) { detectTapGestures { wave.step(1) } }
                .pointerInput(wave) {
                    detectHorizontalDragGestures(onDragStart = { swipe[0] = 0f }) { change, dx ->
                        change.consume()
                        swipe[0] += dx
                        val far = 60.dp.toPx()
                        if (swipe[0] > far || swipe[0] < -far) { wave.step(if (swipe[0] < 0f) 1 else -1); swipe[0] = 0f }
                    }
                }
                .padding(start = 6.dp, end = 6.dp, top = head, bottom = 6.dp),
        ) {
            wave.tick.longValue                             // redraw when there is something new, and only then
            when (wave.view.value) {
                ScopeView.WAVE -> art.field(this, wave, size.height) {
                    paintWave(wave.pre, wave.post, wave.cycles, wave.scale, wave.lift, wave.hot(WavePart.SOURCE),
                        max(wave.hot(WavePart.FILTER), max(wave.hot(WavePart.LEVEL), wave.hot(WavePart.MOTION))), wave.light.glow)
                    for (i in 0 until wave.wake.size) paintWake(wave.wake.wave(i), wave.wake.light(i))
                }
                ScopeView.SHAPE -> art.land(this, wave)
                ScopeView.SPECTRUM -> {
                    val foot = if (size.height > 110.dp.toPx()) 16.dp.toPx() else 0f
                    art.field(this, wave, size.height - foot) {
                        paintSpectrum(wave.harmPre, wave.harmPost, wave.hz, wave.cycles, wave.harmRef, wave.lift, patch.voice.filterType,
                            wave.cutoffHz, patch.resonance, wave.hot(WavePart.SOURCE), wave.hot(WavePart.FILTER))
                    }
                    if (foot > 0f) for (i in TICK_HZ.indices) drawTextSafe(tm, TICK_NAMES[i], Offset(WaveMath.freqX(TICK_HZ[i]) * size.width + 3.dp.toPx(), size.height - 15.dp.toPx()), tick)
                }
            }
        }
        Row(Modifier.align(Alignment.TopStart).padding(start = 4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            if (roomy) for (v in ScopeView.entries) ViewName(v, v == view) { wave.show(v) }
            else ViewName(view, true) { wave.step(1) }
        }
        ScopeCaption(wave, Modifier.align(Alignment.TopEnd).padding(end = 10.dp, top = 3.dp))
    }
}

/** A picture's name: a 48 dp target around a small word. The one showing is white over a row of dots. */
@Composable
private fun ViewName(v: ScopeView, on: Boolean, pick: () -> Unit) {
    val style = remember(on) { Dot.label(if (on) Dot.White else Dot.Mid) }
    Box(Modifier.height(48.dp).widthIn(min = 48.dp)
        .navClickable(label = "${v.label} VIEW", onClick = pick)
        .semantics { role = Role.Tab; selected = on }
        .padding(horizontal = 6.dp), contentAlignment = Alignment.TopCenter) {
        Text(v.label, style = style, maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 4.dp).drawBehind {
            if (!on) return@drawBehind
            val gap = 4.dp.toPx(); var x = 1.dp.toPx()
            while (x < size.width) { drawCircle(Hue.ICE.live, 1.dp.toPx(), Offset(x, size.height + 1.dp.toPx())); x += gap }
        })
    }
}

/** The corner: the knob that just moved and its value, or the note on show. Reads its own state, so only this recomposes. */
@Composable
private fun ScopeCaption(wave: SynthWave, modifier: Modifier) {
    val (what, value) = wave.caption.value
    val quiet = remember { Dot.label() }; val loud = remember { Dot.name() }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(what, style = quiet, maxLines = 1, softWrap = false)
        Text(value, style = loud, maxLines = 1, softWrap = false)
    }
}

private val TICK_HZ = floatArrayOf(100f, 1000f, 10000f)
private val TICK_NAMES = arrayOf("100", "1K", "10K")

/** The system's Remove animations switch (Settings → Accessibility), read when the display opens. */
@Composable
internal fun motionOff(): Boolean {
    val c = LocalContext.current
    return remember(c) { Settings.Global.getFloat(c.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

/** Colours for a synth picture's dots: grey, then seven steps up the ice gradient. */
internal fun DotField.iceColors() { cools = true; for (k in 0..7) { colors[k] = iceColor(k); bloom[k] = false } }
private fun iceColor(slot: Int) = if (slot == IceSlot.GREY) Dot.Dim else Hue.ICE.at(0.12f + 0.88f * (slot - 1) / 6f)

/** Draws the pictures: the dot field for WAVE and SPECTRUM, free-standing dots for SHAPE. Rebuilt only when the size changes. */
private class ScopeArt : DotCloud {
    private var field: DotField? = null
    private val paints = DotPaints(0.8f)
    private var last = 0L

    inline fun field(d: DrawScope, wave: SynthWave, height: Float, paint: DotField.() -> Unit) = with(d) {
        // fine enough for a clean curve, coarse enough to read as dots: about 56 rows, never under 2.4 dp apart
        val pitch = max(2.4f.dp.toPx(), height / 56f)
        val cols = (size.width / pitch).toInt().coerceIn(8, 320); val rows = (height / pitch).toInt().coerceIn(6, 64)
        val f = sized(cols, rows)
        f.clear()
        f.paint()
        f.bloom[IceSlot.HOT] = wave.live                        // only a sounding note glows
        // while a knob turns, the wave it left behind lingers: you see the change, not just the result
        f.tauMs = if (wave.calm) 0f else if (wave.trailing) 260f else 60f
        f.step(elapsedMs())
        f.draw(d, Offset((size.width - cols * pitch) / 2f, (height - rows * pitch) / 2f), pitch, paints)
    }
    fun sized(cols: Int, rows: Int): DotField {
        val f = field
        if (f != null && f.cols == cols && f.rows == rows) return f
        return DotField(cols, rows).also { it.iceColors(); field = it }
    }
    fun elapsedMs(): Float { val now = System.nanoTime(); val ms = if (last == 0L) 0f else min(100f, (now - last) / 1e6f); last = now; return ms }

    // ---- SHAPE ----
    private val land = LandPaint()
    private val pts = Array(LandPaint.SIZES * 8) { FloatArray(256) }      // grow once or twice, then stay
    private val counts = IntArray(LandPaint.SIZES * 8)
    private val brush = Array(LandPaint.SIZES * 8) { Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; style = Paint.Style.STROKE } }
    private var brushW = -1f; private var brushLit = false

    override fun dot(x: Float, y: Float, size: Int, slot: Int) {
        val k = size * 8 + slot; val n = counts[k]
        if (n + 2 > pts[k].size) pts[k] = pts[k].copyOf(pts[k].size * 2)
        pts[k][n] = x; pts[k][n + 1] = y; counts[k] = n + 2
    }

    fun land(d: DrawScope, wave: SynthWave) = with(d) {
        val step = if (size.width < 300.dp.toPx()) 2 else 1
        if (brushW != size.width || brushLit != wave.landLive) {
            brushW = size.width; brushLit = wave.landLive
            for (s in 0 until LandPaint.SIZES) for (c in 0 until 8) brush[s * 8 + c].apply {
                strokeWidth = 2f * LandPaint.radius(s, size.width, step)
                val a = LandPaint.alpha(s) * (if (brushLit) 1f else 0.7f)
                color = (iceColor(c).toArgb() and 0xFFFFFF) or ((a * 255f).toInt() shl 24)
            }
        }
        counts.fill(0)
        land.paint(size.width, size.height, SynthWave.ROWS, wave.landScroll, 1f, step, this@ScopeArt, wave.line)
        drawIntoCanvas { cv -> for (k in counts.indices) if (counts[k] > 0) cv.nativeCanvas.drawPoints(pts[k], 0, counts[k], brush[k]) }
    }
}
