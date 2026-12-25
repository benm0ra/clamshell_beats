// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import com.thorbox.model.DuckPresets
import com.thorbox.model.DuckSettings
import com.thorbox.model.TrackKind
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * DUCK: the mix's sidechain compressor, on its own page. One KEY (the kick, a whole track, or the
 * beat) makes every TARGET track dip, then swell back in time: the boom-bap pump.
 *
 *   header   DUCK tag · four one-tap presets · ON / OFF
 *   hero     the subway-platform rat (left) · the squash meter + the BOUNCE curve + the key vs WEIGHT (right)
 *   routing  KEY (what makes it duck) · DIPS (what gets ducked; drums usually stay dry)
 *   knobs    WEIGHT · SQUASH · SNAP · BOUNCE · PUMP · LOUD  (threshold · ratio · attack · release · mix · makeup)
 *
 * Everything moving here is drawn from the engine's real gain reduction every frame (60 fps, no
 * recomposition): when the rat sinks 12 dB worth, the targets really are 12 dB down.
 */
@Composable
fun DuckScreen(state: AppState) {
    val g = state.groove
    val d = g.duck.value
    val tracks = state.tracks.value
    val lastKnob = remember { mutableIntStateOf(0) }
    val dragging = remember { mutableIntStateOf(-1) }

    Column(Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // ---- header: tag · presets · on/off ----
        Row(Modifier.fillMaxWidth().height(Heights.header).glass(state, 12.dp).padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (Tb.palette.phosphor) com.thorbox.app.ui.dots.IdDots(com.thorbox.app.ui.dots.Hue.NEON, true)      // the same mark as every other screen's title
            else Box(Modifier.width(4.dp).height(18.dp).clip(RoundedCornerShape(2.dp)).background(Tb.Key))
            Text("DUCK", style = Type.title, maxLines = 1, modifier = Modifier.padding(end = 4.dp))
            if (Tb.palette.phosphor) {
                // one look: four preset names don't fit one row at 12 sp, so it's a stepper: < the preset >
                val all = DuckPresets.all
                val i = all.indexOfFirst { it.name == d.preset }
                fun pick(k: Int) { val p = all[(k + all.size) % all.size]; g.setDuck { it.withPreset(p) }; com.thorbox.app.ui.Info.toast(p.name, p.blurb) }
                HwButton("‹", Modifier.fillMaxHeight(), minHeight = 30.dp, hPad = 4.dp) { pick(if (i < 0) 0 else i - 1) }
                HwButton(if (i < 0) "CUSTOM" else all[i].name, Modifier.weight(1f).fillMaxHeight(), active = i >= 0, minHeight = 30.dp, fontSize = 13, hPad = 6.dp) { pick(i + 1) }
                HwButton("›", Modifier.fillMaxHeight(), minHeight = 30.dp, hPad = 4.dp) { pick(i + 1) }
            } else DuckPresets.all.forEach { p ->
                HwButton(p.name, Modifier.weight(1f).fillMaxHeight(), active = d.preset == p.name, accent = Tb.Key, minHeight = 30.dp, fontSize = 11, hPad = 4.dp) {
                    g.setDuck { it.withPreset(p) }; com.thorbox.app.ui.Info.toast(p.name, p.blurb)
                }
            }
            HwButton(if (d.on) "ON" else "OFF", Modifier.width(64.dp).fillMaxHeight(), active = d.on, accent = Tb.Good, minHeight = 30.dp, fontSize = 12) {
                state.toggleDuck()
            }
        }

        // ---- hero: the rat | the meter ----
        Row(Modifier.weight(1f).fillMaxWidth().bezel()) {
            com.thorbox.app.ui.phosphor.DuckStage(state, Modifier.weight(1f).fillMaxHeight().clipToBounds())
            Box(Modifier.width(1.dp).fillMaxHeight().padding(vertical = 12.dp).background(Tb.Line))
            DuckMeter(state, Modifier.weight(1f).fillMaxHeight().clipToBounds().padding(10.dp))
        }

        // ---- routing: KEY + DIPS ----
        Row(Modifier.fillMaxWidth().height(40.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("KEY", color = Tb.Muted, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp, modifier = Modifier.width(40.dp))
            tracks.forEachIndexed { t, tr ->
                if (tr.kind == TrackKind.EMPTY) return@forEachIndexed
                HwButton(tr.name.take(8), Modifier.weight(1f).fillMaxHeight(), active = d.source == t, accent = kindColor(tr.kind), minHeight = 30.dp, fontSize = 11, hPad = 2.dp) {
                    // a drum key starts on its first voice (the kick); tracks stop ducking themselves
                    g.setDuck { it.copy(source = t, sourceSlot = if (tr.kind == TrackKind.DRUMS) 0 else -1).withTarget(t, false) }
                }
            }
            HwButton("BEAT", Modifier.weight(1f).fillMaxHeight(), active = d.source == DuckSettings.BEAT, accent = Tb.Tempo, minHeight = 30.dp, fontSize = 11, hPad = 2.dp) {
                g.setDuck { it.copy(source = DuckSettings.BEAT) }
            }
            // a drum key: which voice (tap to step through the kit's first eight, or the whole kit)
            if (d.source in tracks.indices && tracks[d.source].kind == TrackKind.DRUMS) {
                val kit = state.drumsFor(d.source).kit.value
                val name = if (d.sourceSlot < 0) "ALL DRUMS" else kit.voices.getOrNull(d.sourceSlot)?.name ?: "PAD ${d.sourceSlot + 1}"
                HwButton("$name ▸", Modifier.weight(1.4f).fillMaxHeight(), active = true, accent = Tb.EncOrange, minHeight = 30.dp, fontSize = 11, hPad = 2.dp) {
                    g.setDuck { it.copy(sourceSlot = if (it.sourceSlot >= 7) -1 else it.sourceSlot + 1) }
                }
            }
        }
        Row(Modifier.fillMaxWidth().height(40.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("DIPS", color = Tb.Muted, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp, modifier = Modifier.width(40.dp))
            tracks.forEachIndexed { t, tr ->
                if (tr.kind == TrackKind.EMPTY) return@forEachIndexed
                val isKey = d.source == t && d.sourceSlot < 0
                HwButton(if (d.isTarget(t)) "${tr.name.take(7)} ✓" else tr.name.take(8), Modifier.weight(1f).fillMaxHeight(), active = d.isTarget(t),
                    enabled = !isKey, accent = kindColor(tr.kind), minHeight = 30.dp, fontSize = 11, hPad = 2.dp) {
                    g.setDuck { it.withTarget(t, !it.isTarget(t)) }
                }
            }
            // every synth at once (new synth tracks join by themselves while another synth dips)
            val synths = tracks.indices.filter { tracks[it].kind == TrackKind.SYNTH && !(d.source == it && d.sourceSlot < 0) }
            if (synths.size >= 2) HwButton("ALL SYNTHS", Modifier.weight(1.3f).fillMaxHeight(), active = synths.all { d.isTarget(it) },
                accent = kindColor(TrackKind.SYNTH), minHeight = 30.dp, fontSize = 11, hPad = 2.dp) { state.duckAllSynths() }
        }

        // ---- the six knobs ----
        Row(Modifier.fillMaxWidth().height(100.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DuckKnob.entries.forEachIndexed { i, k ->
                Encoder(
                    label = k.label, display = k.format(d), value = k.norm(d), color = k.color(), active = dragging.intValue == i,
                    onDragStart = { dragging.intValue = i; lastKnob.intValue = i },
                    onDelta = { dv -> g.setDuck { k.set(it, k.norm(it) + dv).copy(preset = "") } },
                    onDragEnd = { if (dragging.intValue == i) dragging.intValue = -1 },
                    onReset = { g.setDuck { k.set(it, k.norm(DuckSettings().withPreset(DuckPresets.all[0]))).copy(preset = "") } },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }
        }
    }
}

/** The six controls: kid name, the real thing, its range on the knob (log where the ear is). */
enum class DuckKnob(val label: String, val real: String) {
    WEIGHT("WEIGHT", "threshold"), SQUASH("SQUASH", "ratio"), SNAP("SNAP", "attack"),
    BOUNCE("BOUNCE", "release"), PUMP("PUMP", "mix"), LOUD("LOUD", "makeup");

    fun color(): Color = when (this) {
        WEIGHT -> Tb.EncBlue; SQUASH -> Tb.EncGreen; SNAP -> Tb.EncWhite; BOUNCE -> Tb.EncOrange; PUMP -> Tb.Key; LOUD -> Tb.Tempo
    }.let { if (Tb.palette.phosphor) Neon.c else it }
    fun norm(d: DuckSettings): Float = when (this) {
        WEIGHT -> (d.thresholdDb + 60f) / 60f
        SQUASH -> ln(d.ratio) / ln(20f)
        SNAP -> ln(d.attackMs / 0.1f) / ln(500f)
        BOUNCE -> ln(d.releaseMs / 20f) / ln(50f)
        PUMP -> d.mix
        LOUD -> d.makeupDb / 12f
    }.coerceIn(0f, 1f)
    fun set(d: DuckSettings, n0: Float): DuckSettings {
        val n = n0.coerceIn(0f, 1f)
        return when (this) {
            WEIGHT -> d.copy(thresholdDb = (n * 60f - 60f).roundTo(0.5f))
            SQUASH -> d.copy(ratio = exp(n * ln(20f)).roundTo(0.1f))
            SNAP -> d.copy(attackMs = (0.1f * exp(n * ln(500f))).roundTo(0.1f))
            BOUNCE -> d.copy(releaseMs = (20f * exp(n * ln(50f))).roundTo(1f))
            PUMP -> d.copy(mix = n.roundTo(0.01f))
            LOUD -> d.copy(makeupDb = (n * 12f).roundTo(0.1f))
        }
    }
    fun format(d: DuckSettings): String = when (this) {
        WEIGHT -> String.format(Locale.US, "%.0f dB", d.thresholdDb)
        SQUASH -> when {
            d.ratio >= 19.95f -> "∞:1"
            abs(d.ratio - d.ratio.roundToInt()) < 0.05f || d.ratio >= 10f -> "${d.ratio.roundToInt()}:1"
            else -> String.format(Locale.US, "%.1f:1", d.ratio)
        }
        SNAP -> String.format(Locale.US, if (d.attackMs < 10f) "%.1f ms" else "%.0f ms", d.attackMs)
        BOUNCE -> String.format(Locale.US, "%.0f ms", d.releaseMs)
        PUMP -> "${(d.mix * 100).roundToInt()}%"
        LOUD -> String.format(Locale.US, "+%.1f dB", d.makeupDb)
    }
}
private fun Float.roundTo(step: Float) = (this / step).roundToInt() * step

/**
 * The squash meter (right half of the hero): how far the targets are down right now, the last 3 s of
 * it as a curve (the dips are the kicks, the slopes back up are BOUNCE), and the key's level against
 * the WEIGHT line (cross it and the ducking starts).
 */
@Composable
private fun DuckMeter(state: AppState, modifier: Modifier) {
    val g = state.groove
    val tel = state.telemetry
    val tm = rememberTextMeasurer(cacheSize = 48)
    val big = remember(Tb.palette) { TextStyle(color = Tb.Key, fontFamily = Tb.Mono, fontWeight = FontWeight.Black, fontSize = 26.sp) }
    val small = remember(Tb.palette) { com.thorbox.app.ui.dots.Dot.label().copy(letterSpacing = 0.5.sp) }
    val mono = remember(Tb.palette) { com.thorbox.app.ui.dots.Dot.label().copy(letterSpacing = 0.sp) }
    val curve = remember { Path() }
    Canvas(modifier) {
        tel.frame.longValue
        val d = g.duck.value
        val w = size.width; val h = size.height
        val gr = g.duckGrDb
        // headline: the squash right now
        val head = tm.measure(if (!d.on) "OFF" else if (gr < 0.1f) "0.0 dB" else String.format(Locale.US, "−%.1f dB", gr), big)
        // (PHOSPHOR: big numbers are white; orange stays for what's live, the dots below)
        drawText(head, topLeft = Offset(0f, 0f), color = if (!d.on) Tb.Dim else if (Tb.palette.phosphor) com.thorbox.app.ui.phosphor.Ph.TextHigh else Tb.Key)
        // off: say how to start instead of labelling a meter that isn't moving
        val sx = head.size.width + 8.dp.toPx()
        val says = (if (!d.on) listOf("PRESS OFF ↗ TO TURN ON", "PRESS OFF ↗") else listOf("SQUASH NOW", "SQUASH")).map { tm.measure(it, small) }
        drawText(says.firstOrNull { sx + it.size.width <= w } ?: says.last(), topLeft = Offset(sx, head.size.height - 19.dp.toPx()))
        // the bar beside it: fills right → left as the targets go down (0 … 24 dB)
        val barTop = head.size.height + 4.dp.toPx(); val barH = 8.dp.toPx()
        val f = (gr / 24f).coerceIn(0f, 1f)
        val ph = com.thorbox.app.ui.phosphor.phosphorOn
        val P = com.thorbox.app.ui.phosphor.Ph
        val dp6 = 6.dp.toPx()
        if (ph) {
            // PHOSPHOR: a row of dots, lit from the right as far as it ducks
            val n = (w / dp6).toInt(); val lit = (f * n).roundToInt()
            for (i in 0 until n) drawCircle(if (n - 1 - i < lit) Neon.c else P.DotOff, dp6 * 0.32f, Offset((i + 0.5f) * dp6, barTop + barH / 2))
        } else {
            drawRoundRect(Tb.Raised, Offset(0f, barTop), Size(w, barH), CornerRadius(barH / 2))
            if (f > 0f) drawRoundRect(Neon.c, Offset(w * (1f - f), barTop), Size(w * f, barH), CornerRadius(barH / 2))
        }

        // the BOUNCE curve: 0 dB along the top, dips hang down (scale 0 … 30 dB)
        val cTop = barTop + barH + 10.dp.toPx(); val keyH = 22.dp.toPx()
        val cBot = h - keyH - 8.dp.toPx()
        val lblH = 14.dp.toPx()                                   // the BOUNCE label gets its own strip under the plot
        if (cBot - lblH - cTop > 20f) {
            val span = cBot - lblH - cTop
            // the scale has its own strip on the right, and only the numbers that clear the last one
            val cw = w - 28.dp.toPx()
            var below = -Float.MAX_VALUE
            for (db in intArrayOf(0, 12, 24, 6)) {
                val y = cTop + span * db / 30f
                drawLine(Tb.Line, Offset(0f, y), Offset(cw, y), 1f)
                val t = tm.measure(if (db == 0) "0" else "−$db", mono)
                val ty = y - t.size.height / 2f
                if (ty >= below) { drawText(t, topLeft = Offset(w - t.size.width, ty)); below = ty + t.size.height }
            }
            val hist = g.duckHistory; val n = hist.size; val head0 = g.duckHead
            if (ph) {
                // PHOSPHOR: the history as dot columns: the line orange, what it dipped faintly filled
                val cols = (cw / dp6).toInt().coerceAtLeast(2); val rows = (span / dp6).toInt().coerceAtLeast(2)
                for (c in 0 until cols) {
                    val v = hist[(head0 + c * (n - 1) / (cols - 1)) % n]
                    val depth = ((v / 30f).coerceIn(0f, 1f) * rows).roundToInt()
                    for (r in 0 until rows) {
                        val ctr = Offset((c + 0.5f) * dp6, cTop + (r + 0.5f) * dp6)
                        when { r == depth && depth > 0 -> drawCircle(Neon.c, dp6 * 0.3f, ctr); r < depth -> drawCircle(Neon.c.copy(alpha = 0.25f), dp6 * 0.26f, ctr); else -> drawCircle(P.DotOff, dp6 * 0.2f, ctr) }
                    }
                }
                drawText(tm.measure("BOUNCE (last 3 s)", small), topLeft = Offset(0f, cTop + span + 1.dp.toPx()))
            } else {
            curve.reset()
            curve.moveTo(0f, cTop)
            for (i in 0 until n) {
                val v = hist[(head0 + i) % n]
                curve.lineTo(w * i / (n - 1), cTop + span * (v / 30f).coerceIn(0f, 1f))
            }
            curve.lineTo(w, cTop); curve.close()
            drawPath(curve, Neon.c.copy(alpha = 0.28f))
            // the outline on top (same points), so the release slope reads as a line
            var px = 0f; var py = cTop + span * (hist[head0 % n] / 30f).coerceIn(0f, 1f)
            for (i in 1 until n) {
                val x = w * i / (n - 1); val y = cTop + span * (hist[(head0 + i) % n] / 30f).coerceIn(0f, 1f)
                drawLine(Neon.c, Offset(px, py), Offset(x, y), 2.dp.toPx(), cap = StrokeCap.Round)
                px = x; py = y
            }
            drawText(tm.measure("BOUNCE (last 3 s)", small), topLeft = Offset(0f, cTop + span + 1.dp.toPx()))
            }
        }

        // the key against WEIGHT: −60 … 0 dBFS; past the WEIGHT line, it ducks
        val ky = h - keyH
        drawText(tm.measure("KEY", small), topLeft = Offset(0f, ky))
        val kx0 = 32.dp.toPx(); val kw = w - kx0; val kbh = 10.dp.toPx(); val kby = ky + 2.dp.toPx()
        val kf = ((g.duckKeyDb + 60f) / 60f).coerceIn(0f, 1f)
        val over = g.duckKeyDb > d.thresholdDb
        val tx = kx0 + kw * ((d.thresholdDb + 60f) / 60f).coerceIn(0f, 1f)
        if (ph) {
            // PHOSPHOR: dots lit to the key's level (red past WEIGHT), WEIGHT a white dot ring
            val n = (kw / dp6).toInt(); val lit = (kf * n).roundToInt()
            for (i in 0 until n) drawCircle(if (i < lit) (if (over) P.Record else P.DotOn) else P.DotOff, dp6 * 0.32f, Offset(kx0 + (i + 0.5f) * dp6, kby + kbh / 2))
            drawCircle(P.TextHigh, dp6 * 0.55f, Offset(tx, kby + kbh / 2), style = androidx.compose.ui.graphics.drawscope.Stroke(1.5f.dp.toPx()))
        } else {
            drawRoundRect(Tb.Raised, Offset(kx0, kby), Size(kw, kbh), CornerRadius(3f))
            if (kf > 0f) drawRoundRect(if (over) Tb.Warn else Tb.Good, Offset(kx0, kby), Size(kw * kf, kbh), CornerRadius(3f))
            drawLine(Tb.Text, Offset(tx, kby - 3.dp.toPx()), Offset(tx, kby + kbh + 3.dp.toPx()), 2.dp.toPx())
        }
        val wl = tm.measure("WEIGHT", small)
        drawText(wl, topLeft = Offset((tx - wl.size.width / 2f).coerceIn(kx0, w - wl.size.width.toFloat()), kby + kbh + 2.dp.toPx()))
    }
}


/** DUCK's display colour: neon (it's part of the mix) in one look; the key accent in the classic looks. */
private object Neon { val c get() = if (Tb.palette.phosphor) com.thorbox.app.ui.dots.Hue.NEON.at(0.7f) else Tb.Key }
