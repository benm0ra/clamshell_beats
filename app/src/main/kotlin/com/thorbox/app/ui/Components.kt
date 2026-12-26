// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import com.thorbox.app.ui.dots.dotKeyFace
import com.thorbox.app.input.navClickable

import com.thorbox.app.input.navAdjustable

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.getValue

/** Flat, finger-sized button. Fires on tap, with no long-press delays or ripples to wait for. */
@Composable
fun HwButton(
    text: String,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    enabled: Boolean = true,
    accent: Color = Tb.Key,
    minHeight: Dp = Heights.touch,
    fontSize: Int = 14,
    hPad: Dp = 12.dp,
    /** Narrow layouts (8 mixer strips) may go under the usual 44 dp, rather than overflow and get clipped. */
    minWidth: Dp = 44.dp,
    /** What it says instead when [text] doesn't fit whole. */
    short: String? = null,
    onClick: () -> Unit,
) {
    val ph = Tb.palette.phosphor
    if (ph) {
        // one look: a dot key (DESIGN.md, "Dot key"). Active is "selected"; a warning-accented active key
        // (record, delete) is "record". Labels never go under 12 sp.
        val record = active && (accent == Tb.Warn || accent == com.thorbox.app.ui.phosphor.Ph.Record)
        Box(
            modifier.heightIn(min = minHeight).widthIn(min = minWidth)
                .dotKeyFace(selected = active && !record, record = record, enabled = enabled)
                .navClickable(enabled = enabled, label = GLYPH_NAMES[text] ?: text, corner = 8f, selected = active) { Info.show(text); onClick() }
                .padding(horizontal = hPad),
            contentAlignment = Alignment.Center,
        ) {
            FitText(text, com.thorbox.app.ui.dots.Dot.name(com.thorbox.app.ui.dots.keyInk(active && !record, false, record, enabled),
                (fontSize - 1).coerceIn(12, 16).sp), minSize = 12f, short = short)
        }
        return
    }
    Box(
        modifier
            .heightIn(min = minHeight)
            .widthIn(min = minWidth)
            .graffFrame(Radius.control, active = active)
            .clip(RoundedCornerShape(Radius.control))
            .background(if (ph) (if (active) com.thorbox.app.ui.phosphor.Ph.S3 else com.thorbox.app.ui.phosphor.Ph.S2) else if (active) accent else Tb.Raised)
            // PHOSPHOR: an active key isn't flooded with colour; it lifts a shade and its LED lights (red for
            // record / warnings, orange otherwise)
            .then(if (ph && active) Modifier.drawBehind {
                val led = if (accent == Tb.Warn) com.thorbox.app.ui.phosphor.Ph.Record else com.thorbox.app.ui.phosphor.Ph.Accent
                val ctr = androidx.compose.ui.geometry.Offset(size.width - 7.dp.toPx(), 7.dp.toPx())
                drawCircle(led.copy(alpha = 0.3f), 4.5f.dp.toPx(), ctr); drawCircle(led, 2.2f.dp.toPx(), ctr)
            } else Modifier)
            // NAV cursor: reachable with the D-pad on either screen; A presses it (and landing explains it).
            .navClickable(enabled = enabled, label = GLYPH_NAMES[text] ?: text, corner = Radius.control.value) { Info.show(text); onClick() }
            .padding(horizontal = hPad),
        contentAlignment = Alignment.Center,
    ) {
        // shrinks to fit rather than being cut off ("DRUMS" not "DRU") on narrow screens
        FitText(text, TextStyle(color = when { !enabled -> Tb.Dim; ph -> if (active) com.thorbox.app.ui.phosphor.Ph.TextHigh else com.thorbox.app.ui.phosphor.Ph.TextMid; active -> Tb.on(accent); else -> Tb.Text },
            fontFamily = Tb.Display, fontWeight = if (ph) FontWeight.Medium else if (Tb.palette.monoUi) FontWeight.Black else FontWeight.Normal,
            // PHOSPHOR: button labels are the label role (mono caps, 11–13 sp), whatever size was asked for
            fontSize = (if (ph) (fontSize - 1).coerceIn(11, 13) else fontSize + 1).sp, letterSpacing = 0.5.sp, lineHeight = 1.15.em, lineHeightStyle = Tb.DisplayLines), minSize = (fontSize * 0.6f).coerceAtLeast(7f), short = short)
    }
}

/** What a symbol-only button is called (for the NAV status line). */
private val GLYPH_NAMES = mapOf(
    "✕" to "CLOSE", "‹" to "PREVIOUS", "›" to "NEXT", "↶" to "UNDO", "■" to "STOP", "▶" to "PLAY", "●" to "REC",
    "−" to "DOWN", "+" to "UP", "×2" to "DOUBLE", "÷2" to "HALVE", "½×" to "HALF-TIME",
)

/** Segmented control. Every option is visible and one tap away. */
@Composable
fun <T> Segmented(options: List<T>, selected: T, label: (T) -> String, accent: Color, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.height(44.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEach { o ->
            HwButton(label(o), Modifier.weight(1f).fillMaxHeight(), active = o == selected, accent = accent) { onSelect(o) }
        }
    }
}

/** A value you set by dragging sideways (or up), TE-style, with no popups. Double-tap to reset. */
@Composable
fun DragValue(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
    pxPerUnit: Float = 300f,
    onDelta: (Float) -> Unit,
    onReset: (() -> Unit)? = null,
    /** One line ("FEEL 100%") for short strips where the two-line version would be clipped. */
    compact: Boolean = false,
    /** NAV: how much one fine D-pad step changes the value (default: about 1/100 of a full drag). */
    navFine: Float? = null,
) {
    val delta by androidx.compose.runtime.rememberUpdatedState(onDelta)
    val reset by androidx.compose.runtime.rememberUpdatedState(onReset)
    val sweepPx = with(androidx.compose.ui.platform.LocalDensity.current) { 160.dp.toPx() }
    val navScale = navFine?.let { it / com.thorbox.app.input.Nav.FINE } ?: (sweepPx / pxPerUnit)
    if (Tb.palette.phosphor) {
        // one look: a dot key with the label in mid grey and the value in white, on one line or two
        val D = com.thorbox.app.ui.dots.Dot
        val m = modifier.heightIn(min = 44.dp).dotKeyFace()
            .androidxPointer(pxPerUnit, { Info.show(label); delta(it) }, { reset?.invoke() })
            .navAdjustable(label, onReset = { reset?.invoke() }, corner = 8f, state = value) { d -> delta(d * navScale) }
        // squeezed under 40 dp (a crowded sheet), two lines would cut the value off: it goes on one line instead
        androidx.compose.foundation.layout.BoxWithConstraints(m, propagateMinConstraints = true) {
            if (compact || maxHeight < 40.dp) {
                // the value is what you came for: when both don't fit, the label loses a word, then letters, then goes
                val tm = androidx.compose.ui.text.rememberTextMeasurer(cacheSize = 16)
                val used = with(androidx.compose.ui.platform.LocalDensity.current) { 22.dp.toPx() }
                val room = constraints.maxWidth - used
                val shown = androidx.compose.runtime.remember(label, value, room) {
                    fun wide(t: String, st: TextStyle) = tm.measure(t, st, maxLines = 1, softWrap = false).size.width
                    val left = room - wide(value, D.name(size = 12.sp))
                    (listOf(label, label.substringBefore(' ')) + (label.length - 1 downTo 3).map { label.take(it).trimEnd() })
                        .firstOrNull { wide(it, D.label()) <= left } ?: ""
                }
                Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (shown.isNotEmpty()) FitText(shown, D.label(), minSize = 12f)
                    FitText(value, D.name(), minSize = 12f)
                }
            } else androidx.compose.foundation.layout.Column(Modifier.padding(horizontal = 10.dp, vertical = 3.dp), verticalArrangement = Arrangement.Center) {
                FitText(label, D.label(), minSize = 12f); FitText(value, D.name(), minSize = 12f)
            }
        }
        return
    }
    if (compact) {
        Row(
            modifier
                .graffFrame(Radius.control)
                .clip(RoundedCornerShape(Radius.control))
                .background(Tb.Raised)
                .androidxPointer(pxPerUnit, { Info.show(label); delta(it) }, { reset?.invoke() })
                .navAdjustable(label, onReset = { reset?.invoke() }, corner = 6f, state = value) { d -> delta(d * navScale) }
                .padding(horizontal = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            FitText(label, Tb.Label.copy(color = accent), minSize = 7f)
            FitText(value, Type.value, minSize = 8f)
        }
        return
    }
    androidx.compose.foundation.layout.Column(
        modifier
            .heightIn(min = 44.dp)
            .graffFrame(6.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(Tb.Raised)
            .androidxPointer(pxPerUnit, { Info.show(label); delta(it) }, { reset?.invoke() })
            .navAdjustable(label, onReset = { reset?.invoke() }, corner = 6f, state = value) { d -> delta(d * navScale) }
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        FitText(label, Tb.Label.copy(color = accent), minSize = 7f)
        FitText(value, Type.valueLg, minSize = 9f)
    }
}

private fun Modifier.androidxPointer(pxPerUnit: Float, onDelta: (Float) -> Unit, onDoubleTap: () -> Unit): Modifier =
    this.then(Modifier.pointerInput(Unit) {
        detectDragGestures { change, drag ->
            change.consume(); onDelta((drag.x - drag.y) / pxPerUnit)
        }
    }).then(Modifier.pointerInput(Unit) {
        detectTapGestures(onDoubleTap = { onDoubleTap() })
    })

/** Momentary button: active only while touched (fires on touch-down, with no tap delay). */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun HoldButton(text: String, held: Boolean, accent: Color, modifier: Modifier = Modifier, onHold: (Boolean) -> Unit) {
    val cb by androidx.compose.runtime.rememberUpdatedState(onHold)
    if (Tb.palette.phosphor) {
        // one look: a dot key that's live (in the screen's colour) while it's held
        com.thorbox.app.ui.dots.DotHoldKey(text, held, modifier, hue = com.thorbox.app.ui.dots.LocalHue.current) { if (it) Info.show(text); cb(it) }
        return
    }
    Box(
        modifier.heightIn(min = 44.dp).graffFrame(6.dp, active = held, pressed = held).clip(RoundedCornerShape(6.dp))
            .background(if (held) (if (Tb.palette.phosphor) com.thorbox.app.ui.phosphor.Ph.S3 else accent) else Tb.Raised)
            .pointerInteropFilter { ev ->
                when (ev.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> { Info.show(text); cb(true) }
                    android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> cb(false)
                }
                true
            }
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (held) (if (Tb.palette.phosphor) com.thorbox.app.ui.phosphor.Ph.Accent else Tb.on(accent)) else Tb.Text, fontFamily = Tb.Display, fontWeight = if (Tb.palette.monoUi) FontWeight.Black else FontWeight.Normal, fontSize = 14.sp, maxLines = 1,
            lineHeight = 1.15.em, style = androidx.compose.ui.text.TextStyle(lineHeightStyle = Tb.DisplayLines))
    }
}

/** SETTINGS: a drawn gear (same on every theme and firmware, no icon font). Lights up while the sheet is open. */
@Composable
fun GearButton(active: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.height(36.dp).graffFrame(6.dp, active = active).clip(RoundedCornerShape(6.dp)).background(if (active) (if (Tb.palette.phosphor) com.thorbox.app.ui.phosphor.Ph.S3 else Tb.Key) else Tb.Raised)
            .navClickable(label = "SETTINGS") { Info.show("SETTINGS"); onClick() },
        contentAlignment = Alignment.Center,
    ) {
        val ink = if (active) Tb.on(Tb.Key) else Tb.Text
        androidx.compose.foundation.Canvas(Modifier.size(22.dp)) {
            val c = center; val r = size.minDimension / 2f
            val teeth = 8
            for (i in 0 until teeth) {
                rotate(i * 360f / teeth, c) {
                    drawRoundRect(ink, androidx.compose.ui.geometry.Offset(c.x - r * 0.17f, c.y - r), androidx.compose.ui.geometry.Size(r * 0.34f, r * 0.45f),
                        androidx.compose.ui.geometry.CornerRadius(r * 0.06f))
                }
            }
            drawCircle(ink, r * 0.72f, c)
            drawCircle(if (active) Tb.Key else Tb.Raised, r * 0.3f, c)
        }
    }
}
