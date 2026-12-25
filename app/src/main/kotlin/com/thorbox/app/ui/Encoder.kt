// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import com.thorbox.app.input.navAdjustable

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import androidx.compose.runtime.getValue

/**
 * A big, flat, colour-capped encoder. Drag up or right to increase; a 160 dp drag covers the
 * full range. Double-tap resets it. The cap colour matches the graphic it controls on the page above.
 */
@Composable
fun Encoder(
    label: String,
    display: String,
    value: Float,
    color: Color,
    active: Boolean,
    onDragStart: () -> Unit,
    onDelta: (Float) -> Unit,
    onDragEnd: () -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
    dots: com.thorbox.app.ui.dots.Hue? = null,
    /** A two-sided knob: the ring lights from the middle towards the value. */
    mid: Boolean = false,
    /** Where the control really is right now, 0..1 (modulation, a macro): read every frame, a white dot on the ring. */
    live: (() -> Float)? = null,
    /** While a modulation source is armed: how far it moves this knob (-1..1), dotted outside the ring. Null = it can't. */
    span: Float? = null,
    /** This knob has recorded moves: a dot in the ring's gap. */
    moves: Boolean = false,
) {
    // one look: every knob is a dot knob, in the screen's colour unless it was given its own
    @Suppress("NAME_SHADOWING") val dots = dots ?: com.thorbox.app.ui.dots.LocalHue.current
    val rangePx = with(LocalDensity.current) { 160.dp.toPx() }
    val delta by rememberUpdatedState(onDelta)
    val start by rememberUpdatedState(onDragStart)
    val end by rememberUpdatedState(onDragEnd)
    val reset by rememberUpdatedState(onReset)

    // NAV cursor: focus the knob, then the right stick (or A + D-pad) turns it.
    Column(modifier.semantics { stateDescription = display }.navAdjustable(label, onReset = { reset() }, corner = com.thorbox.app.input.NavTarget.ROUND) { d -> start(); delta(d); end() }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Canvas(
            // The dial takes whatever height the label + value leave, square and centred, so it can never
            // push them off the bottom of a short row (the 1080p top screen clipped them before).
            Modifier.weight(1f, fill = false).aspectRatio(1f, matchHeightConstraintsFirst = true)
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { Info.show(label); start() },
                        onDragEnd = { end() },
                        onDragCancel = { end() },
                    ) { change, drag ->
                        change.consume()
                        delta((drag.x - drag.y) / rangePx)
                    }
                }
                .pointerInput(Unit) { detectTapGestures(onDoubleTap = { reset() }) }
        ) {
            val r = min(size.width, size.height) / 2f
            val c = Offset(size.width / 2f, size.height / 2f)
            if (dots != null) {
                // DOTTED OUT: a ring of dots, lit up to the value in the instrument's colour (deep → hot along
                // the arc), round a black cap with a white pointer dot; turning it makes the lit end glow
                val D = com.thorbox.app.ui.dots.Dot
                val n = 25
                val v = value.coerceIn(0f, 1f)
                val ringR = r * 0.86f
                val dotR = r * 0.06f
                val upTo = Math.round(v * (n - 1))
                val half = (n - 1) / 2
                for (i in 0 until n) {
                    val a = Math.toRadians(135.0 + 270.0 * i / (n - 1)).toFloat()
                    val ctr = c + Offset(cos(a), sin(a)) * ringR
                    if (if (mid) i in minOf(half, upTo)..maxOf(half, upTo) else i <= upTo) {
                        val col = dots.at(if (mid) 0.35f + 0.6f * kotlin.math.abs(i - half) / half else 0.15f + 0.8f * i / (n - 1))
                        if (i == upTo || active) drawCircle(col.copy(alpha = if (active) 0.35f else 0.2f), dotR * 2.6f, ctr)
                        drawCircle(col, if (i == upTo) dotR * 1.3f else dotR, ctr)
                    } else drawCircle(D.Off, dotR, ctr)
                }
                val capR = r * 0.58f
                drawCircle(D.Black, capR, c)
                drawCircle(D.Dim, capR, c, style = Stroke(1.5f.dp.toPx(), cap = StrokeCap.Round,
                    pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(0f, 4.dp.toPx()), 0f)))
                val a = Math.toRadians(135.0 + 270.0 * v).toFloat()
                drawCircle(D.White, r * 0.075f, c + Offset(cos(a), sin(a)) * (capR * 0.66f))
                if (moves) drawCircle(dots.live, dotR * 1.1f, c + Offset(0f, ringR))
                // how far the armed source moves it, outside the ring
                if (span != null) {
                    val steps = (kotlin.math.abs(span) * 24f).toInt()
                    for (k in 0..steps) {
                        val at = v + (if (span < 0f) -k else k) / 24f
                        if (at < 0f || at > 1f) break
                        val b = Math.toRadians(135.0 + 270.0 * at).toFloat()
                        drawCircle(D.White, dotR * 0.7f, c + Offset(cos(b), sin(b)) * (r * 0.97f))
                    }
                }
                // where it really is: a white dot riding the ring
                val now = live?.invoke()?.coerceIn(0f, 1f)
                if (now != null) {
                    val b = Math.toRadians(135.0 + 270.0 * now).toFloat()
                    val at = c + Offset(cos(b), sin(b)) * ringR
                    drawCircle(D.Black, dotR * 2.4f, at)
                    drawCircle(D.White, dotR * 1.7f, at)
                }
                return@Canvas
            }
            if (com.thorbox.app.ui.phosphor.phosphorOn) {
                // PHOSPHOR: a ring of dots over the 270° travel, lit up to the value (the value dot orange while
                // you turn it), round a plain dark cap with one notch dot
                val P = com.thorbox.app.ui.phosphor.Ph
                val n = 25
                val v = value.coerceIn(0f, 1f)
                val ringR = r * 0.86f
                val dotR = r * 0.055f
                val upTo = (v * (n - 1)).let { Math.round(it) }
                for (i in 0 until n) {
                    val a = Math.toRadians(135.0 + 270.0 * i / (n - 1)).toFloat()
                    val ctr = c + Offset(cos(a), sin(a)) * ringR
                    when {
                        i == upTo -> { if (active) drawCircle(P.Accent.copy(alpha = 0.3f), dotR * 2.4f, ctr); drawCircle(if (active) P.Accent else P.DotOn, dotR * 1.25f, ctr) }
                        i < upTo -> drawCircle(P.DotOn.copy(alpha = 0.75f), dotR, ctr)
                        else -> drawCircle(P.DotOff, dotR, ctr)
                    }
                }
                val capR = r * 0.58f
                drawCircle(P.S2, capR, c)
                drawCircle(P.Hairline, capR, c, style = Stroke(1.dp.toPx()))
                val a = Math.toRadians(135.0 + 270.0 * v).toFloat()
                drawCircle(if (active) P.Accent else P.TextHigh, r * 0.07f, c + Offset(cos(a), sin(a)) * (capR * 0.68f))
                return@Canvas
            }
            val track = r * 0.12f
            val arcR = r - track / 2f
            val tl = Offset(c.x - arcR, c.y - arcR)
            val sz = Size(arcR * 2, arcR * 2)
            // 270° travel from 7:30 to 4:30
            // NIGHT LINE '79: the track is keylined, the cap is a keylined disc with one hard shadow, a block and a shine
            val kl = 1.5.dp.toPx()
            drawArc(Tb.Keyline, 135f, 270f, false, tl, sz, style = Stroke(track + kl * 2f, cap = StrokeCap.Round))
            drawArc(Tb.Raised, 135f, 270f, false, tl, sz, style = Stroke(track, cap = StrokeCap.Round))
            drawArc(color, 135f, 270f * value.coerceIn(0f, 1f), false, tl, sz, style = Stroke(track, cap = StrokeCap.Round))
            // Cap
            val capR = r * (if (active) 0.66f else 0.6f)
            val bd = 3.dp.toPx()
            drawCircle(Tb.BlockShadow, capR, c + Offset(bd, bd))
            // one hard shadow: the shadow disc, then the lit disc nudged up-left and just small enough to stay inside it
            drawCircle(androidx.compose.ui.graphics.lerp(color, Color.Black, 0.28f), capR, c)
            drawCircle(color, capR * 0.84f, c - Offset(capR * 0.12f, capR * 0.1f))
            drawCircle(Tb.Keyline, capR, c, style = Stroke(kl))
            drawLine(Color.White.copy(alpha = 0.9f), c + Offset(-capR * 0.55f, -capR * 0.12f), c + Offset(-capR * 0.42f, -capR * 0.45f), kl * 1.6f, cap = StrokeCap.Round)
            // Notch
            val a = Math.toRadians((135.0 + 270.0 * value.coerceIn(0f, 1f))).toFloat()
            val dir = Offset(cos(a), sin(a))
            drawLine(Tb.Black, c + dir * (capR * 0.25f), c + dir * (capR * 0.9f), strokeWidth = r * 0.1f, cap = StrokeCap.Round)
        }
        if (dots != null) {
            FitText(label, com.thorbox.app.ui.dots.Dot.label(if (active) dots.live else com.thorbox.app.ui.dots.Dot.Mid), minSize = 12f)
            FitText(display, com.thorbox.app.ui.dots.Dot.name(), minSize = 12f)
        } else {
            Text(label, style = Tb.Label, color = if (active) color else Tb.Muted, maxLines = 1)
            Text(display, fontFamily = Tb.Mono, fontWeight = FontWeight.Black, fontSize = 15.sp, color = Tb.Text, maxLines = 1)
        }
    }
}
