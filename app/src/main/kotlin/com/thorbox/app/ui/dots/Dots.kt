// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.dots

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerInteropFilter
import com.thorbox.app.AppState
import com.thorbox.app.R
import com.thorbox.app.input.navAdjustable
import com.thorbox.app.input.talkPress
import com.thorbox.app.input.navClickable
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * DOTTED OUT (docs/DESIGN.md): everything is dots. The light, the type, the four control states and the
 * instruments' colours, plus the pieces every screen builds from: dot keys, dot fields and the landscape.
 */
/** The colour of the screen or deck being drawn: knobs and other displays without a colour of their own light in it. */
val LocalHue = androidx.compose.runtime.staticCompositionLocalOf { Hue.NEON }

/** A card's dotted outline (DESIGN.md, "Dot card"): dimmer than a key's, so cards hold keys without competing. */
val CardLine = Color(0xFF2A3038)

object Dot {
    val Black = Color(0xFF000000)
    val Off = Color(0xFF16191E)          // the unlit grid
    val Dim = Color(0xFF56606C)          // idle outlines, beat markers (3.3:1 on black, the 3:1 a control's edge needs)
    val White = Color(0xFFE8ECF1)        // lit chrome, values, selection
    val Mid = Color(0xFF9AA3AE)          // labels
    val Low = Color(0xFF6B7480)          // hints
    val Record = Color(0xFFFF2D3A)

    @OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
    private fun doto(w: Int) = Font(R.font.doto, FontWeight(w),
        variationSettings = FontVariation.Settings(FontVariation.weight(w), FontVariation.Setting("ROND", 100f)))

    /** Doto, with round dots. */
    val Face = FontFamily(doto(600), doto(700), doto(800), doto(900))

    /** The four sizes (sp): labels 12, names and values 16, big values 22, a screen's one headline 32. */
    fun label(color: Color = Mid) = TextStyle(color = color, fontFamily = Face, fontWeight = FontWeight.Black, fontSize = 12.sp, letterSpacing = 1.sp)
    fun name(color: Color = White, size: TextUnit = 16.sp) = TextStyle(color = color, fontFamily = Face, fontWeight = FontWeight.Black, fontSize = size, letterSpacing = 0.5.sp)
    fun value(color: Color = White) = TextStyle(color = color, fontFamily = Face, fontWeight = FontWeight.Black, fontSize = 22.sp)
    fun headline(color: Color = White) = TextStyle(color = color, fontFamily = Face, fontWeight = FontWeight.Black, fontSize = 32.sp)
}

/** Each instrument glows its own colour: a gradient from deep (at rest) to hot (full level). */
enum class Hue(private val stops: List<Color>) {
    FIRE(listOf(Color(0xFFFF2800), Color(0xFFFF6E0A), Color(0xFFFFC814), Color(0xFFFFF078))),
    ICE(listOf(Color(0xFF143CA0), Color(0xFF148CDC), Color(0xFF3CDCE6), Color(0xFFC8FFFA))),
    AURORA(listOf(Color(0xFF1428C8), Color(0xFF1478E6), Color(0xFF1ED278), Color(0xFFA0FF8C))),
    NEON(listOf(Color(0xFF5A14B4), Color(0xFFBE28C8), Color(0xFFFF50AA), Color(0xFFFFBEE6)));

    /** The colour at [t] (0 = deep, 1 = hot). */
    fun at(t: Float): Color {
        val x = t.coerceIn(0f, 1f) * (stops.size - 1)
        val i = min(floor(x).toInt(), stops.size - 2)
        return lerp(stops[i], stops[i + 1], x - i)
    }

    /** "Live" in this instrument: what a sounding pad or the playhead is lit with. */
    val live: Color = at(0.45f)

    private val table = IntArray(128) { at(it / 127f).toArgb() }
    /** [at] from a table, within 1/255 of it per channel: for fields that colour hundreds of dots a frame. */
    fun quick(t: Float): Color {
        val x = t.coerceIn(0f, 1f) * (table.size - 1)
        val i = min(x.toInt(), table.size - 2)
        val a = table[i]; val b = table[i + 1]; val f = x - i
        return Color(mix(a shr 16, b shr 16, f), mix(a shr 8, b shr 8, f), mix(a, b, f))
    }
    private fun mix(a: Int, b: Int, f: Float): Int { val p = a and 0xFF; return (p + ((b and 0xFF) - p) * f + 0.5f).toInt() }
}

/** One width and spacing of dotted line, px. */
private class DotStroke(val width: Float, val pitch: Float) {
    val stroke = Stroke(width, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0f, pitch), 0f))
}
private val dotStrokes = arrayOfNulls<DotStroke>(16)
private var nextStroke = 0

/** A line of round dots [width] px wide, [pitch] px apart. The last few made are kept (a screen uses two or three), so drawing one builds nothing. */
internal fun dotStroke(width: Float, pitch: Float): Stroke {
    for (s in dotStrokes) { if (s == null) break; if (s.width == width && s.pitch == pitch) return s.stroke }
    val made = DotStroke(width, pitch)
    dotStrokes[nextStroke] = made; nextStroke = (nextStroke + 1) % dotStrokes.size
    return made.stroke
}

/** A rounded outline made of dots ([pitch] apart), the outline of every dot key, pad and card. */
fun DrawScope.dottedOutline(color: Color, corner: Dp, dot: Dp = 2.dp, pitch: Dp = 5.dp, inset: Float = 0f) {
    val w = dot.toPx()
    val o = inset + w / 2f
    drawRoundRect(color, Offset(o, o), Size(size.width - 2 * o, size.height - 2 * o), CornerRadius(corner.toPx()),
        style = dotStroke(w, pitch.toPx()))
}

/** A path of dots on a [pitch] grid filling [size] inside a rounded rect (cached by callers; drawing it is one call). */
fun dotGridPath(size: Size, pitch: Float, r: Float, corner: Float = 0f, inset: Float = 0f): Path {
    val p = Path()
    val clip = RoundRect(Rect(inset, inset, size.width - inset, size.height - inset), CornerRadius(corner))
    val cols = ((size.width - 2 * inset) / pitch).toInt().coerceAtLeast(1)
    val rows = ((size.height - 2 * inset) / pitch).toInt().coerceAtLeast(1)
    val x0 = (size.width - (cols - 1) * pitch) / 2f
    val y0 = (size.height - (rows - 1) * pitch) / 2f
    for (j in 0 until rows) for (i in 0 until cols) {
        val c = Offset(x0 + i * pitch, y0 + j * pitch)
        if (corner > 0f && !clip.contains(c)) continue
        p.addOval(Rect(c, r))
    }
    return p
}

/** A field of dots behind the content: idle grey, or lit in [lit] at [level] (0..1) with a soft bloom. */
fun Modifier.dotField(pitch: Dp = 6.dp, radius: Dp = 1.1.dp, corner: Dp = 10.dp, idle: Color = Dot.Off,
                      lit: Color = Dot.White, level: () -> Float = { 0f }): Modifier = drawWithCache {
    val path = dotGridPath(size, pitch.toPx(), radius.toPx(), corner.toPx(), radius.toPx() + 2f)
    onDrawBehind {
        val l = level().coerceIn(0f, 1f)
        drawPath(path, idle)
        if (l > 0.01f) {
            drawRoundRect(lit.copy(alpha = 0.16f * l), cornerRadius = CornerRadius(corner.toPx()))
            drawPath(path, lit.copy(alpha = l))
        }
    }
}

/**
 * The dot key: every button. Idle is a dim dotted outline; [selected] fills with lit dots behind white
 * type; [live] lights in the instrument's colour and glows; [record] the same in red.
 */
@Composable
fun DotKey(label: String, modifier: Modifier = Modifier, selected: Boolean = false, live: Boolean = false, record: Boolean = false,
           hue: Hue = Hue.FIRE, enabled: Boolean = true, size: TextUnit = 13.sp, hPad: Dp = 12.dp, navLabel: String = label,
           onClick: () -> Unit) {
    val style = remember(selected, live, record, enabled, size) { Dot.name(keyInk(selected, live, record, enabled), size) }
    Box(
        modifier.heightIn(min = 44.dp).widthIn(min = 44.dp)
            .dotKeyFace(selected, live, record, hue, enabled)
            .navClickable(enabled = enabled, label = navLabel, selected = selected || live || record, onClick = onClick)
            .padding(horizontal = hPad),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = style, maxLines = 1, softWrap = false) }
}

/** The type colour of a key in a state. */
fun keyInk(selected: Boolean, live: Boolean, record: Boolean, enabled: Boolean = true): Color = when {
    !enabled -> Dot.Low.copy(alpha = 0.5f); live || record || selected -> Color.White; else -> Color(0xFFC4CDD6)
}

/** A dot key's face (outline, and the lit field when selected / live / record), for anything shaped like a key. */
fun Modifier.dotKeyFace(selected: Boolean = false, live: Boolean = false, record: Boolean = false, hue: Hue = Hue.FIRE,
                        enabled: Boolean = true, soft: Boolean = false): Modifier = drawWithCache {
    val field = dotGridPath(this.size, 5.dp.toPx(), 1.dp.toPx(), 8.dp.toPx(), 4.dp.toPx())
    val glow = when { record -> Dot.Record; live -> hue.live; else -> null }
    onDrawBehind {
        // every key keeps a black field inside its outline, so the landscape never runs under its label
        drawRoundRect(if (enabled) Color(0xFF090C10) else Dot.Black, cornerRadius = CornerRadius(8.dp.toPx()))
        if (glow != null) {
            // [soft]: for a key that holds a line of text (a list row), so the words stay readable
            drawRoundRect(glow.copy(alpha = if (soft) 0.1f else 0.22f), cornerRadius = CornerRadius(8.dp.toPx()))
            drawPath(field, glow.copy(alpha = if (soft) 0.22f else 0.55f))
            dottedOutline(glow, 8.dp)
        } else if (selected) {
            drawPath(field, Dot.White.copy(alpha = if (soft) 0.10f else 0.18f))
            dottedOutline(Dot.White, 8.dp)
        } else dottedOutline(if (enabled) Dot.Dim else Dot.Off, 8.dp)
    }
}

/** A dot key that acts while it's held (fires on touch-down, no tap delay): live while [held]. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun DotHoldKey(label: String, held: Boolean, modifier: Modifier = Modifier, selected: Boolean = false, hue: Hue = Hue.FIRE,
               size: TextUnit = 13.sp, hPad: Dp = 12.dp, navLabel: String = label, onHold: (Boolean) -> Unit) {
    val cb by rememberUpdatedState(onHold)
    Box(
        modifier.heightIn(min = 44.dp)
            .dotKeyFace(selected, held, false, hue)
            .talkPress(navLabel, if (selected || held) "on" else "off") { cb(it) }
            .pointerInteropFilter { ev ->
                when (ev.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> cb(true)
                    android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> cb(false)
                }
                true
            }
            .padding(horizontal = hPad),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = Dot.name(keyInk(selected, held, false), size), maxLines = 1, softWrap = false) }
}

/**
 * A value you set by dragging sideways (or up), in a dot key: the label in mid grey, the value in white.
 * Double-tap resets. The gamepad nudges it like any other adjustable.
 */
@Composable
fun DotValue(label: String, value: String, modifier: Modifier = Modifier, pxPerUnit: Float = 300f, navStep: Float = 0.01f,
             onReset: (() -> Unit)? = null, navLabel: String = label, onDelta: (Float) -> Unit) {
    val delta by rememberUpdatedState(onDelta)
    val reset by rememberUpdatedState(onReset)
    Row(
        modifier.heightIn(min = 44.dp)
            .dotKeyFace()
            .pointerInput(Unit) { detectDragGestures { change, drag -> change.consume(); delta((drag.x - drag.y) / pxPerUnit) } }
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { reset?.invoke() }) }
            .navAdjustable(navLabel, onReset = { reset?.invoke() }, state = value) { d -> delta(d * navStep / com.thorbox.app.input.Nav.FINE) }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        if (label.isNotEmpty()) Text(label, style = Dot.label(), maxLines = 1, softWrap = false)
        Text(value, style = Dot.name(), maxLines = 1, softWrap = false)
    }
}

/**
 * The beat visual (DESIGN.md, "The landscape"): a field of dots rising from the floor while a beat plays.
 * Columns are frequency bands (lows left), rows roll back in time, height is loudness and climbs the
 * [hue]'s gradient. It eases in when the transport starts and settles flat when it stops.
 */
@Composable
fun Landscape(state: AppState, hue: Hue, modifier: Modifier = Modifier) {
    val land = remember { LandState() }
    val tel = state.telemetry
    Canvas(modifier.graphicsLayer { }) {
        tel.frame.longValue
        val now = tel.timeSec
        val dt = if (land.last < 0f) 0f else (now - land.last).coerceIn(0f, 0.1f); land.last = now
        val playing = state.groove.playing.value
        land.energy += ((if (playing) 1f else 0f) - land.energy) * min(1f, dt * (if (playing) 2.5f else 1.2f))
        if (land.energy < 0.01f) return@Canvas
        land.push(state.viz.bands, now)
        land.draw(this, hue, now)
    }
}

private class LandState {
    val rows = 24
    val cols = com.thorbox.app.viz.VizData.BANDS
    val hist = Array(rows) { FloatArray(cols) }
    var head = 0
    var last = -1f
    var pushedAt = -1f
    var energy = 0f

    /** A new front row every 60 ms (the field rolls back at a walking pace, whatever the frame rate). */
    fun push(bands: FloatArray, now: Float) {
        if (pushedAt >= 0f && now - pushedAt < 0.06f) return
        pushedAt = now
        head = (head + 1) % rows
        val row = hist[head]
        for (i in 0 until cols) row[i] = bands.getOrElse(i) { 0f }
    }

    fun draw(d: DrawScope, hue: Hue, now: Float) = with(d) {
        val w = size.width; val h = size.height
        val horizon = h * 0.42f
        val px = density
        // far rows first, so near dots sit on top
        for (k in rows - 1 downTo 0) {
            val row = hist[(head - k + rows) % rows]
            val near = 1f - k / (rows - 1f)                    // 1 = the newest row, at the front
            val depth = near.pow(1.7f)
            val baseY = horizon + (h * 1.02f - horizon) * depth
            val spread = w * (0.85f + 0.95f * depth)
            val lift = h * 0.30f * (0.35f + 0.65f * depth)
            val r = (0.7f + 1.9f * depth) * px
            for (i in 0 until cols) {
                // the music, plus a slow swell so a quiet passage is still a landscape, not a floor
                val swell = 0.07f * (sin(now * 0.9f + i * 0.21f + k * 0.37f) + 1f)
                val v = (row[i] + swell).coerceIn(0f, 1.2f)
                val x = w / 2f + (i / (cols - 1f) - 0.5f) * spread
                if (x < -r || x > w + r) continue
                val y = baseY - v * lift
                val a = energy * (0.18f + 0.82f * depth) * (0.45f + 0.55f * min(1f, v * 1.6f))
                val c = hue.quick(0.12f + 0.85f * v)
                if (v > 0.4f) drawCircle(c.copy(alpha = a * 0.22f), r * 2.8f, Offset(x, y))
                drawCircle(c.copy(alpha = a), r, Offset(x, y))
            }
        }
    }
}
