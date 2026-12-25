// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import com.thorbox.app.input.navClickable
import com.thorbox.app.groove.EqBand
import com.thorbox.app.groove.EqShape
import com.thorbox.app.groove.TrackEq
import com.thorbox.engine.NativeEngine
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

private const val F_LO = 20f
private const val F_HI = 20000f
private const val SPAN = 3f                      // decades on screen (20 Hz .. 20 kHz)
private val RANGES = listOf(6f, 12f, 18f, 30f)   // ± dB shown
private const val NB = 160                       // analyzer bands across the span

/** Each slot's colour (the handle, its chip, its fill). */
fun eqBandColor(i: Int): Color = when (i % 8) {
    0 -> Tb.EncBlue; 1 -> Tb.EncGreen; 2 -> Tb.Key; 3 -> Tb.EncOrange
    4 -> Tb.Tempo; 5 -> Tb.Good; 6 -> Tb.Warn; else -> Tb.EncWhite
}

fun eqHz(f: Float): String = when {
    f >= 9950f -> String.format(Locale.US, "%.0fk", f / 1000f)
    f >= 1000f -> String.format(Locale.US, "%.1fk", f / 1000f)
    else -> String.format(Locale.US, "%.0f", f)
}
/** A value readout: "70 Hz", "9.0 kHz". */
private fun hzVal(f: Float) = if (f >= 1000f) eqHz(f).dropLast(1) + " kHz" else eqHz(f) + " Hz"
private fun eqDb(d: Float) = if (abs(d) < 0.05f) "0 dB" else String.format(Locale.US, "%+.1f", d)
private fun qVal(q: Float) = String.format(Locale.US, if (q < 10f) "%.2f" else "%.1f", q)
/** Multiply [f] by the drag: one unit = the whole 20 Hz – 20 kHz span. */
private fun glideHz(f: Float, units: Float) = (f * exp(units * SPAN * ln(10f))).coerceIn(F_LO, F_HI)

private fun bell(hz: Float, db: Float, q: Float = 1f, dyn: Float = 0f, thr: Float = -24f) = EqBand(true, shape = EqShape.BELL, hz = hz, db = db, q = q, dynDb = dyn, threshDb = thr)

/** Starting points for a quick mix: each sets the whole EQ (still adjustable, and undoable). */
private val STARTS: List<Pair<String, TrackEq>> = listOf(
    "FLAT" to TrackEq(),
    "CLEAN" to TrackEq.classic(hpHz = 35f, hp24 = true),
    "ROOM" to TrackEq.classic(hpHz = 160f, lowDb = -2f, lowHz = 250f, midDb = -2f, midHz = 400f, midQ = 1f),
    "KICK" to TrackEq.classic(hpHz = 30f, lowDb = 3f, lowHz = 60f, midDb = -4f, midHz = 350f, midQ = 1.4f, highDb = 2f, highHz = 5000f),
    "BASS" to TrackEq.classic(hpHz = 30f, midDb = -3f, midHz = 250f, midQ = 1f, lpHz = 6000f),
    "HATS" to TrackEq.classic(hpHz = 400f, hp24 = true, highDb = 2f, highHz = 9000f),
    "WARM" to TrackEq.classic(lowDb = 2f, lowHz = 150f, highDb = -3f, highHz = 7000f),
    "AIR" to TrackEq.classic(highDb = 3f, highHz = 11000f),
    "LO-FI" to TrackEq.classic(hpHz = 250f, hp24 = true, midDb = 3f, midHz = 1500f, midQ = 0.8f, lpHz = 4000f, lp24 = true),
    // dynamic: only steps in when that part gets loud
    "DEHARSH" to TrackEq.classic(hpHz = 30f).band(4) { bell(3200f, 0f, 2f, -6f, -30f) }.band(5) { bell(7000f, 0f, 3f, -5f, -34f) },
    "UN-BOOM" to TrackEq.classic(hpHz = 25f).band(1) { EqBand(true, shape = EqShape.LOW_SHELF, hz = 140f, dynDb = -6f, threshDb = -18f) },
)

/**
 * A track's EQ, opened from its strip on the MIXER. ‹ › steps through the tracks so a whole mix can
 * be done from here.
 */
@Composable
fun EqSheet(state: AppState, track: Int, onTrack: (Int) -> Unit, onDone: () -> Unit, modifier: Modifier = Modifier) {
    val g = state.groove
    val tracks = state.tracks.value
    val tr = tracks[track]
    val eq = g.channels.value[track].eq
    val color = kindColor(tr.kind)
    val set: ((TrackEq) -> TrackEq) -> Unit = { f -> g.setEq(track) { f(it) } }
    val order = tracks.indices.filter { tracks[it].kind != com.thorbox.model.TrackKind.EMPTY }

    Column(modifier.sheet(onClose = onDone).fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // ---- header: which track, step to the others, ON / bypass, close ----
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("EQ", style = Type.title)
            HwButton("‹", Modifier.width(44.dp), minHeight = 36.dp, fontSize = 16, enabled = order.size > 1) {
                onTrack(order[(order.indexOf(track) - 1 + order.size) % order.size])
            }
            Box(Modifier.size(12.dp).clip(CircleShape).background(color))
            FitText(tr.name, TextStyle(color = color, fontFamily = Tb.Display, fontSize = 16.sp, letterSpacing = 1.sp), Modifier.width(150.dp))
            HwButton("›", Modifier.width(44.dp), minHeight = 36.dp, fontSize = 16, enabled = order.size > 1) {
                onTrack(order[(order.indexOf(track) + 1) % order.size])
            }
            Box(Modifier.weight(1f))
            HwButton(if (eq.on) "EQ ON" else "BYPASSED", minHeight = 36.dp, fontSize = 12, active = eq.on, accent = color) { set { it.copy(on = !it.on) } }
            HwButton("✕", Modifier.width(44.dp), minHeight = 36.dp, fontSize = 14, onClick = onDone)
        }
        EqEditor(eq, color, set, Modifier.weight(1f).fillMaxWidth(), strip = track)
    }
}

/** Where a new band goes when added from a button: the middle of the widest gap between the bands there are. */
private fun freeSpot(eq: TrackEq): Float {
    val fs = (listOf(F_LO) + eq.bands.filter { it.used }.map { it.hz } + listOf(F_HI)).map { log10(it) }.sorted()
    var best = 0; var gap = -1f
    for (i in 0 until fs.size - 1) if (fs[i + 1] - fs[i] > gap) { gap = fs[i + 1] - fs[i]; best = i }
    return 10f.pow((fs[best] + fs[best + 1]) / 2f)
}

/** A new band at [hz] / [db], shaped by where it is: the far left is a low cut, the far right a high cut. */
private fun newBand(hz: Float, db: Float) = when {
    hz < 40f -> EqBand(true, shape = EqShape.LOW_CUT, hz = hz.coerceAtLeast(F_LO), slope = 24)
    hz > 14000f -> EqBand(true, shape = EqShape.HIGH_CUT, hz = hz.coerceAtMost(F_HI), slope = 24)
    else -> EqBand(true, shape = EqShape.BELL, hz = hz, db = if (abs(db) < 1f) 0f else db, q = 1f)
}

/**
 * The EQ itself, in the style of a modern "draw on the curve" EQ: up to eight bands on a live analyzer
 * of the strip (before the EQ in grey dots, after it in colour). On the curve: double-tap or drag on an
 * empty spot to add a band, drag a band (sideways = frequency, up / down = gain, or Q on a band with no
 * gain), pinch for its width, hold it to hear it alone, double-tap it to zero its gain. Underneath:
 * the picked band's shape, slope, exact values, dynamics, bypass and SOLO.
 * Used by a track's EQ page ([strip] = its index) and the MASTER page ([strip] = the master).
 */
@Composable
fun EqEditor(eq: TrackEq, color: Color, set: ((TrackEq) -> TrackEq) -> Unit, modifier: Modifier = Modifier,
             starts: Boolean = true, strip: Int = NativeEngine.STRIP_MASTER) {
    var sel by remember(strip) { mutableIntStateOf(eq.used.firstOrNull() ?: -1) }
    var range by remember { mutableFloatStateOf(18f) }
    var analyzer by remember { mutableIntStateOf(2) }          // 0 off, 1 after the EQ, 2 before + after
    var solo by remember(strip) { mutableIntStateOf(-1) }
    val now by rememberUpdatedState(eq)
    if (sel >= 0 && !eq.bands[sel].used) sel = eq.used.firstOrNull() ?: -1

    // the analyzer: the engine taps this strip while the editor is open
    val pre = remember { FloatArray(NB) }; val post = remember { FloatArray(NB) }; val dyn = remember { FloatArray(TrackEq.BANDS) }
    var frame by remember { mutableIntStateOf(0) }
    DisposableEffect(strip) {
        NativeEngine.eqTap(strip)
        onDispose { NativeEngine.eqTap(-1); NativeEngine.setChannel(strip, TrackEq.SOLO_ID, -1f) }
    }
    LaunchedEffect(strip) {
        val a = FloatArray(NB); val b = FloatArray(NB)
        var last = 0L; var vsyncs = 0; var resting = false
        while (true) {
            val t = withFrameNanos { it }
            vsyncs++
            if (t - last < 12_000_000L) continue            // above 60 Hz: every other vsync
            // OFF, with no dynamic band to follow: nothing here moves, so clear it once and leave the curve as drawn
            val still = analyzer == 0 && now.bands.none { it.live && it.dynamic }
            if (!still) {
                NativeEngine.eqSpectrum(a, b, dyn)
                // up at once, down slowly (about 30 dB a second), like a meter
                val fall = 0.007f * vsyncs
                for (i in 0 until NB) { pre[i] = max(a[i], pre[i] - fall); post[i] = max(b[i], post[i] - fall) }
                frame++
            } else if (!resting) { pre.fill(0f); post.fill(0f); dyn.fill(0f); frame++ }
            resting = still; last = t; vsyncs = 0
        }
    }
    fun soloBand(b: Int) { solo = b; NativeEngine.setChannel(strip, TrackEq.SOLO_ID, b.toFloat()) }
    fun setBand(i: Int, f: (EqBand) -> EqBand) = set { it.band(i, f) }
    fun add(hz: Float, db: Float): Int {
        val slot = now.freeSlot()
        if (slot < 0) { Info.show("ALL 8 BANDS IN USE"); return -1 }
        set { it.band(slot) { newBand(hz, db) } }
        sel = slot
        return slot
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // ---- the curve ----
        EqCurve(eq, color, sel, range, analyzer, pre, post, dyn, { frame }, solo,
            onSelect = { sel = it }, set = set, onAdd = ::add, onSolo = ::soloBand,
            modifier = Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Tb.Void))

        // ---- the bands, the view, the output ----
        Row(Modifier.fillMaxWidth().height(34.dp), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            for (i in eq.used) {
                val b = eq.bands[i]; val c = eqBandColor(i)
                Row(Modifier.fillMaxHeight().width(62.dp).clip(RoundedCornerShape(7.dp))
                    .background(if (sel == i) c.copy(alpha = 0.3f) else Tb.Raised)
                    .navClickable(label = "BAND ${i + 1} ${b.shape.title}", selected = sel == i, state = "${hzVal(b.hz)}, ${eqDb(b.db)}" + if (b.on) "" else ", off") { sel = i }.padding(horizontal = 5.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(Modifier.size(16.dp).clip(CircleShape).background(if (b.on) c else c.copy(alpha = 0.3f)), contentAlignment = Alignment.Center) {
                        Text("${i + 1}", style = TextStyle(color = Tb.Black, fontSize = 10.sp, fontFamily = Tb.Mono, fontWeight = FontWeight.Black))
                    }
                    FitText(if (b.dynamic) b.shape.tag + "~" else b.shape.tag, Tb.Label.copy(color = if (b.on) Tb.Text else Tb.Dim), minSize = 7f)
                }
            }
            if (eq.freeSlot() >= 0) HwButton("+ BAND", minHeight = 34.dp, fontSize = 11, hPad = 8.dp, accent = color) { add(freeSpot(now), 0f) }
            Box(Modifier.weight(1f))
            HwButton(when (analyzer) { 0 -> "ANALYZER OFF"; 1 -> "ANALYZER POST"; else -> "PRE + POST" }, minHeight = 34.dp, fontSize = 11, hPad = 8.dp,
                active = analyzer > 0, accent = color) { analyzer = (analyzer + 2) % 3 }
            HwButton("±${range.roundToInt()} dB", minHeight = 34.dp, fontSize = 11, hPad = 8.dp) { range = RANGES[(RANGES.indexOf(range) + 1) % RANGES.size] }
            DragValue("OUT", eqDb(eq.outDb), color, Modifier.width(104.dp).fillMaxHeight(), pxPerUnit = 300f, compact = true,
                onReset = { set { it.copy(outDb = 0f) } }, onDelta = { d -> set { it.copy(outDb = it.outDb + d * 12f) } })
        }

        // ---- the picked band ----
        val b = eq.bands.getOrNull(sel)?.takeIf { it.used }
        if (b == null) {
            Box(Modifier.fillMaxWidth().height(74.dp), contentAlignment = Alignment.Center) {
                Text("Double-tap or drag on the curve to add a band · pinch a band to change its width · hold one to hear it on its own",
                    style = Type.label, maxLines = 2)
            }
        } else {
            val c = eqBandColor(sel)
            Row(Modifier.fillMaxWidth().height(34.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                EqShape.entries.forEach { sh ->
                    ShapeKey(sh, b.shape == sh, c, Modifier.weight(1f).fillMaxHeight()) {
                        setBand(sel) { o ->
                            // a cut starts at 24 dB/oct; anything leaving a cut gets a musical width back
                            if (sh == o.shape) o
                            else o.copy(shape = sh, slope = if (sh.isCut && !o.shape.isCut) 24 else o.slope,
                                q = if (o.shape.isCut && !sh.isCut) 1f else if (sh.isCut) EqBand.Q_DEFAULT else o.q)
                        }
                    }
                }
                Box(Modifier.width(4.dp))
                HwButton(if (b.on) "ON" else "BYPASS", Modifier.width(76.dp), minHeight = 34.dp, fontSize = 11, hPad = 4.dp, active = b.on, accent = c) {
                    setBand(sel) { it.copy(on = !it.on) }
                }
                HwButton("SOLO", Modifier.width(62.dp), minHeight = 34.dp, fontSize = 11, hPad = 4.dp, active = solo == sel, accent = Tb.Warn) {
                    soloBand(if (solo == sel) -1 else sel)
                }
                HwButton("✕", Modifier.width(44.dp), minHeight = 34.dp, fontSize = 13, hPad = 4.dp) {
                    if (solo == sel) soloBand(-1)
                    val gone = sel
                    setBand(gone) { EqBand() }
                    sel = now.used.firstOrNull { it != gone } ?: -1
                }
            }
            Row(Modifier.fillMaxWidth().height(34.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                val cell = Modifier.weight(1f).fillMaxHeight()
                DragValue("FREQ", hzVal(b.hz), c, cell, pxPerUnit = 700f, compact = true,
                    onReset = { setBand(sel) { it.copy(hz = 1000f) } }, onDelta = { d -> setBand(sel) { it.copy(hz = glideHz(it.hz, d)) } })
                if (b.shape.hasGain) DragValue("GAIN", eqDb(b.db), c, cell, pxPerUnit = 300f, compact = true,
                    onReset = { setBand(sel) { it.copy(db = 0f) } }, onDelta = { d -> setBand(sel) { it.copy(db = it.db + d * 12f) } })
                DragValue(if (b.shape.isCut) "RESO" else "Q", qVal(b.q), c, cell, pxPerUnit = 400f, compact = true,
                    onReset = { setBand(sel) { it.copy(q = if (it.shape.isCut) EqBand.Q_DEFAULT else 1f) } },
                    onDelta = { d -> setBand(sel) { it.copy(q = it.q * exp(d * 2.5f)) } })
                if (b.shape.isCut) HwButton("${b.slope} dB/OCT", cell, minHeight = 34.dp, fontSize = 11, hPad = 4.dp, accent = c) {
                    setBand(sel) { o -> o.copy(slope = EqBand.SLOPES[(EqBand.SLOPES.indexOf(o.slope) + 1) % EqBand.SLOPES.size]) }
                }
                if (b.shape.canDynamic) {
                    DragValue("DYN", if (b.dynDb == 0f) "OFF" else eqDb(b.dynDb), c, cell, pxPerUnit = 300f, compact = true,
                        onReset = { setBand(sel) { it.copy(dynDb = 0f) } },
                        onDelta = { d -> setBand(sel) { val v = it.dynDb + d * 12f; it.copy(dynDb = if (abs(v) < 0.25f) 0f else v) } })
                    if (b.dynamic) DragValue("THRESH", String.format(Locale.US, "%.0f dB", b.threshDb), c, cell, pxPerUnit = 300f, compact = true,
                        onReset = { setBand(sel) { it.copy(threshDb = -24f) } }, onDelta = { d -> setBand(sel) { it.copy(threshDb = it.threshDb + d * 30f) } })
                }
            }
        }

        // ---- starting points ----
        if (starts) Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("START", style = Type.label)
            STARTS.forEach { (name, preset) ->
                HwButton(name, Modifier.weight(1f), minHeight = 30.dp, fontSize = 10, hPad = 2.dp, minWidth = 30.dp,
                    active = eq.copy(on = true) == preset, accent = color) {
                    soloBand(-1); set { preset.copy(on = true) }; sel = preset.used.firstOrNull() ?: -1
                }
            }
        }
    }
}

/** A shape button: a little drawing of the shape, lit when it's the band's. */
@Composable
private fun ShapeKey(shape: EqShape, active: Boolean, color: Color, modifier: Modifier, onClick: () -> Unit) {
    Canvas(modifier.clip(RoundedCornerShape(7.dp)).background(if (active) color.copy(alpha = 0.3f) else Tb.Raised)
        .navClickable(label = shape.title, selected = active) { onClick() }) {
        val w = size.width; val h = size.height; val m = 6.dp.toPx()
        val ink = if (active) Tb.Text else Tb.Muted
        val p = Path()
        val n = 24
        for (i in 0..n) {
            val t = i / n.toFloat()
            val f = F_LO * 10f.pow(SPAN * t)
            val demo = when (shape) {
                EqShape.BELL -> EqBand(true, shape = shape, hz = 630f, db = 12f, q = 1.4f)
                EqShape.LOW_SHELF -> EqBand(true, shape = shape, hz = 300f, db = 12f)
                EqShape.HIGH_SHELF -> EqBand(true, shape = shape, hz = 1500f, db = 12f)
                EqShape.LOW_CUT -> EqBand(true, shape = shape, hz = 250f, slope = 24)
                EqShape.HIGH_CUT -> EqBand(true, shape = shape, hz = 1600f, slope = 24)
                EqShape.NOTCH -> EqBand(true, shape = shape, hz = 630f, q = 1.5f)
                EqShape.BAND_PASS -> EqBand(true, shape = shape, hz = 630f, q = 1.2f)
                EqShape.TILT -> EqBand(true, shape = shape, hz = 630f, db = 18f)
            }
            val y = h / 2f - demo.responseDb(f).coerceIn(-18f, 18f) / 18f * (h / 2f - m)
            val x = m + (w - 2 * m) * t
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        drawPath(p, ink, style = com.thorbox.app.ui.phosphor.phStroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** A tile with one dot in it: the analyzer fills its area with this, so it reads as the dot matrix. */
private fun dotTile(pitch: Int, r: Float): ImageBitmap {
    val img = ImageBitmap(pitch, pitch)
    val c = androidx.compose.ui.graphics.Canvas(img)
    c.drawCircle(Offset(pitch / 2f, pitch / 2f), r, Paint().apply { color = Color.White; isAntiAlias = true })
    return img
}

@Composable
private fun EqCurve(
    eq: TrackEq, color: Color, selected: Int, range: Float, analyzer: Int,
    pre: FloatArray, post: FloatArray, dyn: FloatArray, frame: () -> Int, solo: Int,
    onSelect: (Int) -> Unit, set: ((TrackEq) -> TrackEq) -> Unit, onAdd: (Float, Float) -> Int, onSolo: (Int) -> Unit,
    modifier: Modifier,
) {
    val now by rememberUpdatedState(eq)
    val view by rememberUpdatedState(range)
    val select by rememberUpdatedState(onSelect)
    val add by rememberUpdatedState(onAdd)
    val soloCb by rememberUpdatedState(onSolo)
    val setNow by rememberUpdatedState(set)
    val picked by rememberUpdatedState(selected)
    val tm = rememberTextMeasurer(cacheSize = 32)
    val axis = remember(Tb.palette) { TextStyle(color = Tb.Muted, fontSize = 9.sp, fontFamily = Tb.Mono, fontWeight = FontWeight.Bold) }
    val tagStyle = remember(Tb.palette) { TextStyle(color = Tb.Black, fontSize = 10.sp, fontFamily = Tb.Mono, fontWeight = FontWeight.Black) }
    val readStyle = remember(Tb.palette) { TextStyle(color = Tb.Text, fontSize = 11.sp, fontFamily = Tb.Mono, fontWeight = FontWeight.Bold) }
    val density = LocalDensity.current
    val dots = remember(density) {
        val pitch = with(density) { 4.dp.toPx() }.roundToInt().coerceAtLeast(4)
        ShaderBrush(ImageShader(dotTile(pitch, pitch * 0.3f), TileMode.Repeated, TileMode.Repeated))
    }

    Canvas(modifier.semantics { contentDescription = "EQ curve, ${now.used.size} bands. The keys under it pick a band and set it" }.pointerInput(Unit) {
        val pad = 14.dp.toPx()
        fun hzAt(x: Float) = (F_LO * 10f.pow(x / size.width * SPAN)).coerceIn(F_LO, F_HI)
        fun dbAt(y: Float) = ((size.height / 2f - y) / (size.height / 2f - pad) * view).coerceIn(-view, view)
        fun nodeAt(p: Offset): Int {
            var best = -1; var bd = Float.MAX_VALUE
            for (i in now.used) {
                val q = nodePos(now.bands[i], size.width.toFloat(), size.height.toFloat(), pad, view)
                val d = (q - p).getDistance()
                if (d < bd) { bd = d; best = i }
            }
            return if (bd < 36.dp.toPx()) best else -1
        }
        var lastTap = 0L; var lastTapAt = Offset.Zero
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val start = down.position
            val t0 = System.currentTimeMillis()
            var target = nodeAt(start)
            var moved = false; var held = false; var pinched = false
            var span = 0f
            var work = now
            if (target >= 0) select(target)
            while (true) {
                val waitMs = if (target >= 0 && !moved && !held && !pinched) (450L - (System.currentTimeMillis() - t0)).coerceAtLeast(1L) else Long.MAX_VALUE
                val ev = withTimeoutOrNull(waitMs) { awaitPointerEvent() }
                if (ev == null) { held = true; soloCb(target); Info.show("SOLO BAND ${target + 1}"); continue }   // held still: hear it alone
                val pressed = ev.changes.filter { it.pressed }
                if (pressed.isEmpty()) break
                if (pressed.size >= 2) {
                    // pinch: the band's width (spread = wider = lower Q)
                    val s = (pressed[0].position - pressed[1].position).getDistance()
                    val b = if (target >= 0) target else picked
                    if (span > 0f && b >= 0 && now.bands[b].used) {
                        work = now.band(b) { it.copy(q = (it.q * span / s).coerceIn(EqBand.MIN_Q, EqBand.MAX_Q)) }
                        val w = work; setNow { w }
                    }
                    span = s; pinched = true
                    ev.changes.forEach { it.consume() }
                    continue
                }
                span = 0f
                val c = pressed.first()
                if (!moved && !pinched && (c.position - start).getDistance() > viewConfiguration.touchSlop) {
                    moved = true
                    if (target < 0) target = add(hzAt(start.x), dbAt(start.y))    // drag on an empty spot: a new band, already in hand
                    work = now
                }
                if (moved && target >= 0 && !pinched) {
                    val d = c.position - c.previousPosition
                    val fu = d.x / size.width
                    val du = -d.y / (size.height / 2f - pad) * view
                    work = work.band(target) { b ->
                        if (b.shape.hasGain) b.copy(hz = glideHz(b.hz, fu), db = (b.db + du).coerceIn(-EqBand.MAX_DB, EqBand.MAX_DB))
                        else b.copy(hz = glideHz(b.hz, fu), q = (b.q * exp(du / view * 1.5f)).coerceIn(EqBand.MIN_Q, EqBand.MAX_Q))
                    }
                    val w = work; setNow { w }
                    c.consume()
                }
            }
            if (held) soloCb(-1)
            if (!moved && !pinched && !held) {
                val t = System.currentTimeMillis()
                if (t - lastTap < 320 && (start - lastTapAt).getDistance() < 40.dp.toPx()) {
                    lastTap = 0L
                    if (target >= 0) setNow { it.band(target) { b -> b.copy(db = 0f) } }   // double-tap a band: zero its gain
                    else add(hzAt(start.x), dbAt(start.y))                                 // double-tap empty: a new band
                } else { lastTap = t; lastTapAt = start }
            }
        }
    }) {
        if (frame() == Int.MIN_VALUE) return@Canvas    // reads the frame count: redraws with every analyzer frame
        val w = size.width; val h = size.height; val pad = 14.dp.toPx()
        val y0 = yOf(0f, h, pad, range)

        // ---- the analyzer, as dots: before the EQ in grey, after it in the track's colour ----
        if (analyzer > 0) {
            fun spectrumPath(v: FloatArray): Path {
                val p = Path(); p.moveTo(0f, h)
                for (i in 0 until NB) {
                    val x = w * (i + 0.5f) / NB
                    p.lineTo(x, h - v[i] * (h - pad) * 0.78f)
                }
                p.lineTo(w, h); p.close()
                return p
            }
            if (analyzer == 2) drawPath(spectrumPath(pre), dots, alpha = 0.32f, colorFilter = ColorFilter.tint(Tb.Muted, BlendMode.SrcIn))
            drawPath(spectrumPath(post), dots, alpha = 0.5f, colorFilter = ColorFilter.tint(if (eq.on) color else Tb.Muted, BlendMode.SrcIn))
        }

        // ---- grid ----
        for (dec in 0..3) for (m in 1..9) {
            val f = 10f.pow(dec + 1) * m
            if (f < F_LO || f > F_HI) continue
            val x = xOf(f, w)
            drawLine(if (m == 1) Tb.Line else Tb.Line.copy(alpha = 0.3f), Offset(x, 0f), Offset(x, h), 1.dp.toPx())
        }
        val stepDb = range / 3f
        for (k in -3..3) {
            val db = k * stepDb
            val y = yOf(db, h, pad, range)
            drawLine(if (k == 0) Tb.Muted.copy(alpha = 0.6f) else Tb.Line.copy(alpha = 0.55f), Offset(0f, y), Offset(w, y), 1.dp.toPx())
            if (k != 0) {
                val t = tm.measure(String.format(Locale.US, "%+.0f", db), axis)
                drawText(t, topLeft = Offset(4.dp.toPx(), y - t.size.height - 1f))
            }
        }
        for (f in listOf(50f, 100f, 200f, 500f, 1000f, 2000f, 5000f, 10000f)) {
            val t = tm.measure(eqHz(f), axis)
            drawText(t, topLeft = Offset(xOf(f, w) - t.size.width / 2f, h - t.size.height - 2.dp.toPx()))
        }

        val n = (w / 3f).toInt().coerceIn(64, 500)
        fun curve(resp: (Float) -> Float): Path {
            val p = Path()
            for (i in 0..n) {
                val f = F_LO * 10f.pow(SPAN * i / n)
                val y = yOf(resp(f).coerceIn(-60f, 40f), h, pad, range).coerceIn(-4f, h + 4f)
                if (i == 0) p.moveTo(w * i / n, y) else p.lineTo(w * i / n, y)
            }
            return p
        }

        // ---- the picked band on its own, filled from 0 dB ----
        val sb = eq.bands.getOrNull(selected)
        if (sb != null && sb.live && eq.on) {
            val p = curve { f -> sb.responseDb(f, extraDb = dyn[selected]) }
            p.lineTo(w, y0); p.lineTo(0f, y0); p.close()
            drawPath(p, eqBandColor(selected).copy(alpha = 0.14f))
        }

        // ---- the whole curve; with dynamic bands, the still curve faint and the moving one bold ----
        val ink = if (eq.on) color else Tb.Dim
        val anyDyn = eq.on && eq.bands.any { it.live && it.dynamic }
        if (anyDyn) drawPath(curve { f -> eq.responseDb(f) }, Tb.Muted.copy(alpha = 0.6f),
            style = com.thorbox.app.ui.phosphor.phStroke(1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        val live = curve { f -> eq.responseDb(f, dyn = dyn) }
        drawPath(live, Tb.Keyline, style = com.thorbox.app.ui.phosphor.phStroke(4.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawPath(live, ink, style = com.thorbox.app.ui.phosphor.phStroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))

        // ---- handles ----
        for (i in eq.used) {
            val b = eq.bands[i]
            val c = nodePos(b, w, h, pad, range)
            val col = eqBandColor(i)
            if (b.dynamic && b.on) {
                // the dynamic range as a bar from the set gain, and where it is right now
                val yEnd = yOf((b.db + b.dynDb).coerceIn(-range, range), h, pad, range)
                drawLine(col.copy(alpha = 0.45f), Offset(c.x, c.y), Offset(c.x, yEnd), 5.dp.toPx(), cap = StrokeCap.Round)
                val yNow = yOf((b.db + dyn[i]).coerceIn(-range, range), h, pad, range)
                drawLine(col, Offset(c.x - 9.dp.toPx(), yNow), Offset(c.x + 9.dp.toPx(), yNow), 3.dp.toPx(), cap = StrokeCap.Round)
            }
            handleDot(c, col, b.on && eq.on, i == selected, i == solo)
            val t = tm.measure("${i + 1}", tagStyle)
            drawText(t, topLeft = Offset(c.x - t.size.width / 2f, c.y - t.size.height / 2f))
        }

        // ---- the picked band's values, top left ----
        if (sb != null && sb.used) {
            val parts = buildList {
                add("${selected + 1} ${sb.shape.title}")
                add(hzVal(sb.hz))
                if (sb.shape.hasGain) add(eqDb(sb.db) + if (abs(sb.db) >= 0.05f) " dB" else "")
                add(if (sb.shape.isCut) "${sb.slope} dB/oct" else "Q ${qVal(sb.q)}")
                if (sb.dynamic) add("DYN ${eqDb(sb.dynDb)} @ ${sb.threshDb.roundToInt()} dB")
                if (!sb.on) add("BYPASSED")
                if (solo == selected) add("SOLO")
            }
            val t = tm.measure(parts.joinToString("  ·  "), readStyle)
            drawRoundRect(Tb.Void.copy(alpha = 0.75f), Offset(28.dp.toPx(), 4.dp.toPx()),
                Size(t.size.width + 12.dp.toPx(), t.size.height + 4.dp.toPx()), CornerRadius(4.dp.toPx()))
            drawText(t, topLeft = Offset(34.dp.toPx(), 6.dp.toPx()))
        }
    }
}

/** Where a band's handle sits: gain bands at their gain, the rest on the 0 dB line at their frequency. */
private fun nodePos(b: EqBand, w: Float, h: Float, pad: Float, range: Float) = Offset(
    xOf(b.hz.coerceIn(F_LO, F_HI), w).coerceIn(12f, w - 12f),
    yOf(if (b.shape.hasGain) b.db.coerceIn(-range, range) else 0f, h, pad, range),
)

private fun xOf(f: Float, w: Float) = w * (log10(f / F_LO) / SPAN)
private fun yOf(db: Float, h: Float, pad: Float, range: Float) = h / 2f - db / range * (h / 2f - pad)

private fun DrawScope.handleDot(c: Offset, col: Color, lit: Boolean, selected: Boolean, soloing: Boolean) {
    val r = 11.dp.toPx()
    if (soloing) drawCircle(Tb.Warn.copy(alpha = 0.45f), r * 2.1f, c)
    if (selected) drawCircle(col.copy(alpha = 0.35f), r * 1.75f, c)
    drawCircle(Tb.Keyline, r + 1.5.dp.toPx(), c)
    if (lit) {
        drawCircle(col, r, c)
        drawCircle(Color.White.copy(alpha = 0.5f), r * 0.28f, Offset(c.x - r * 0.4f, c.y - r * 0.42f))    // the house shine
    } else {
        drawCircle(Tb.Void, r, c)
        drawCircle(col.copy(alpha = 0.7f), r - 1.dp.toPx(), c, style = Stroke(2.dp.toPx()))
    }
}

/** The strip's EQ button: a small picture of its curve (a flat line when untouched). */
@Composable
fun EqThumb(eq: TrackEq, color: Color, label: String, modifier: Modifier, tag: String = "EQ", onOpen: () -> Unit) {
    val tm = rememberTextMeasurer(cacheSize = 4)
    val style = remember(Tb.palette) { TextStyle(color = Tb.Muted, fontSize = 12.sp, fontFamily = Tb.Mono, fontWeight = FontWeight.Black) }
    Canvas(modifier.clip(RoundedCornerShape(8.dp)).background(Tb.Raised).navClickable(label = "$label $tag") { Info.show(if (tag == "EQ") "TRACK EQ" else "MASTER BUS"); onOpen() }) {
        val w = size.width; val h = size.height
        val pad = 4.dp.toPx()
        val ink = if (!eq.on) Tb.Dim else if (eq.shaped) color else Tb.Muted
        val path = Path()
        val n = 40
        for (i in 0..n) {
            val f = F_LO * 10f.pow(SPAN * i / n)
            val x = w * i / n
            val y = (h / 2f - eq.responseDb(f).coerceIn(-18f, 18f) / 18f * (h / 2f - pad))
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, ink, style = com.thorbox.app.ui.phosphor.phStroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        val t = tm.measure(if (!eq.on) "$tag OFF" else tag, style)
        drawRoundRect(Tb.Raised.copy(alpha = 0.8f), Offset(2.dp.toPx(), 1.dp.toPx()), Size(t.size.width + 4.dp.toPx(), t.size.height.toFloat()), CornerRadius(3.dp.toPx()))
        drawText(t, topLeft = Offset(4.dp.toPx(), 1.dp.toPx()))
    }
}
