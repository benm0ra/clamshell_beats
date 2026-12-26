// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import androidx.compose.foundation.horizontalScroll
import com.thorbox.app.input.navTarget
import com.thorbox.app.input.NavGrid
import android.view.MotionEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import com.thorbox.app.groove.FX_INFO
import com.thorbox.app.groove.RepeatRate
import com.thorbox.app.groove.fxReadout
import com.thorbox.engine.NativeEngine.Fx
import kotlin.math.sin

/**
 * Layout: one row per job, each with one accent colour, like the function groups on a pocket
 * synth's panel. TONE (shape the sound) · TIME (cut it up) · SPACE (put it in a room) · MEDIA (play it off something).
 */
internal val FX_ROWS = listOf(
    "TONE" to listOf(Fx.FILTER, Fx.ISOLATOR, Fx.LOFI),
    "TIME" to listOf(Fx.LOOPER, Fx.SCATTER, Fx.SLICER),
    "SPACE" to listOf(Fx.ECHO, Fx.REVERB, Fx.RESONATOR),
    "MEDIA" to listOf(Fx.VINYL, Fx.CASSETTE, Fx.TAPE_STOP),
)
internal val FX_GRID = FX_ROWS.flatMap { it.second }
private fun rowAccent(row: Int): Color = when (row) { 0 -> Tb.EncOrange; 1 -> Tb.EncBlue; 2 -> Tb.EncGreen; else -> Tb.Key }

/**
 * Deck 4: punch-in master FX (the sampler-workstation set, played from XY pads). Hold a pad to engage,
 * release to snap back dry. Where your finger sits on the pad is the effect's XY: slide to sweep.
 * Several fingers = stacked effects. LATCH, then tap, keeps one on hands-free. ALL DRY kills everything.
 *
 * Look: black tiles, hairline outlines, and in each a small machine that behaves like the effect
 * (ui/scenes/FxScenes.kt): dim and still while it's off, alive and in tempo while it's on. Engaged, a tile
 * shows the crosshair under the finger, over the scene, and a live readout of what the effect is doing
 * (1/16 · REV ×0.7, LP 820, D#3 …).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun FxDeck(state: AppState, modifier: Modifier = Modifier) {
    val g = state.groove
    if (g.scratchMode.value) { ScratchDeck(state, modifier) { g.scratchMode.value = false }; return }
    val latchMode = remember { mutableStateOf(false) }
    val toHeld = remember { mutableStateOf(false) }          // TO held: tapping an effect picks its track
    val xyMode = g.fxXyMode
    val latchedNow = g.fxLatched.intValue
    if (latchedNow == 0 && xyMode.value) xyMode.value = false            // nothing latched: back to the pads
    val dims = remember { IntArray(2) }
    val fingers = remember { HashMap<Int, Int>() }        // pointerId → fx id
    val tm = rememberTextMeasurer(cacheSize = 64)
    val idxStyle = remember(Tb.palette) { TextStyle(color = Tb.Muted, fontSize = 9.sp, fontFamily = Tb.Mono) }
    val nameStyle = remember(Tb.palette) { TextStyle(color = Tb.Text, fontSize = 12.sp, fontFamily = Tb.Mono, fontWeight = FontWeight.Bold, letterSpacing = 1.sp) }
    val readStyle = remember(Tb.palette) { TextStyle(color = Tb.Text, fontSize = 10.sp, fontFamily = Tb.Mono, fontWeight = FontWeight.Bold) }
    val axisStyle = remember(Tb.palette) { TextStyle(color = Tb.Muted, fontSize = 9.sp, fontFamily = Tb.Mono) }
    val nameFit = remember(Tb.palette) { floatArrayOf(-1f, 12f, 1f, 1f) }   // [tile width it was fitted for, font size, is there room for the index, letter spacing]
    val tel = state.telemetry
    val cols = 3; val rows = FX_ROWS.size
    val xy = remember { FloatArray(Fx.COUNT * 2) { 0.5f } }       // last XY per effect (scene + readout)
    val scenes = remember { com.thorbox.app.ui.scenes.FxSceneHost(pitchDp = 1.7f, minRows = 16, maxRows = 26, maxAspect = 3.4f) }   // each tile's little machine

    // The tiles' geometry in px, the same for the touch handling and the drawing, so the marker sits
    // exactly under the finger. A finger keeps steering the tile it pressed, even if it slides off it
    // (past an edge = that edge), so the extremes are easy to hit and never wrap into the next tile.
    val dens = androidx.compose.ui.platform.LocalDensity.current
    fun tiles(w: Float, h: Float) = with(dens) { FxTileGrid(cols, rows, w, h, TILE_GAP.toPx(), TILE_PAD.toPx(), TILE_HEAD.toPx(), TILE_FOOT.toPx()) }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // narrow (SPLIT): six keys share the row by their words, and the status line below says what's on
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().height(40.dp)) {
        val tight = maxWidth < 380.dp
        val pad = if (tight) 0.dp else 12.dp
        fun androidx.compose.foundation.layout.RowScope.key(share: Float) = if (tight) Modifier.weight(share).fillMaxHeight() else Modifier.fillMaxHeight()
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            HwButton("LATCH", key(1.15f), hPad = pad, active = latchMode.value, accent = Tb.Key, minHeight = 40.dp, fontSize = 12) { latchMode.value = !latchMode.value }
            if (state.tilt.available)
                HwButton("TILT", key(1f), hPad = pad, active = state.tilt.enabled.value, accent = Tb.Tempo, minHeight = 40.dp, fontSize = 12) {
                    state.tilt.setEnabled(!state.tilt.enabled.value) }
            // XY: one surface for every latched effect (lights up once something is latched)
            HwButton("XY", key(0.95f), hPad = pad, active = xyMode.value, enabled = latchedNow != 0, accent = Tb.EncBlue, minHeight = 40.dp, fontSize = 12) {
                xyMode.value = !xyMode.value; if (xyMode.value) latchMode.value = false }
            // SCRATCH: a track on a record (ScratchDeck)
            HwButton("SCRATCH", key(1.5f), hPad = pad, minHeight = 40.dp, fontSize = 12) { g.scratchMode.value = true }
            // TO: hold it and tap an effect to send that effect to one track (ALL → SAMPLER → SYNTH → DRUMS → ALL)
            com.thorbox.app.ui.dots.DotHoldKey("TO", toHeld.value, key(0.95f), hue = com.thorbox.app.ui.dots.Hue.NEON, size = 12.sp, hPad = pad, navLabel = "SEND AN EFFECT TO ONE TRACK") { toHeld.value = it }
            if (!tight) FxReadout(state, when {
                    toHeld.value -> "tap an effect: its track"
                    latchMode.value -> "tap to latch"
                    state.tilt.enabled.value -> "lean ±${state.tilt.rangeDeg.intValue}° to steer what you hold"
                    else -> null
                }, Modifier.weight(1f).fillMaxHeight().padding(horizontal = 6.dp))
            HwButton(if (tight) "DRY" else "ALL DRY", key(0.95f), hPad = pad, accent = Tb.Warn, minHeight = 40.dp, fontSize = 12) { g.stopAll() }
        }
        }
        // NAV: A enters the tiles, the D-pad picks one, A held = punch in, X = latch.
        val navGrid = NavGrid(cols, rows,
            get = { state.fxCursor.intValue },
            set = { c -> state.fxCursor.intValue = c; state.fxCursorShown.value = true; g.fxFocus.intValue = FX_GRID[c] },
            down = { c -> val id = FX_GRID[c]; state.fxCursorShown.value = true; g.fxDown(id, g.fxX[id], g.fxY[id]) },
            up = { c -> g.fxUp(FX_GRID[c]) },
            alt = { c -> val id = FX_GRID[c]; g.toggleLatch(id) },
            describe = { c -> FX_INFO[FX_GRID[c]]?.name ?: "" },
            verb = "punch in", says = { c -> fxWords(state, FX_GRID[c]) })
        if (xyMode.value) LatchedXY(state, Modifier.weight(1f).fillMaxWidth())
        else Canvas(
            Modifier.weight(1f).fillMaxWidth()
                .onSizeChanged { dims[0] = it.width; dims[1] = it.height }
                .navTarget("FX PADS", grid = navGrid, corner = 8f)
                .pointerInteropFilter { ev ->
                    val i = ev.actionIndex
                    val tg = tiles(dims[0].toFloat(), dims[1].toFloat())
                    when (ev.actionMasked) {
                        MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                            state.fxCursorShown.value = false
                            val k = tg.cellAt(ev.getX(i), ev.getY(i))
                            val id = FX_GRID[k]
                            val f = tg.field(k)
                            val x = f.valueX(ev.getX(i)); val y = f.valueY(ev.getY(i))
                            if (toHeld.value) g.cycleFxTarget(id)
                            else if (latchMode.value) { xy[2 * id] = x; xy[2 * id + 1] = y; g.toggleLatch(id, x, y) } else {
                                fingers[ev.getPointerId(i)] = id
                                xy[2 * id] = x; xy[2 * id + 1] = y
                                g.fxDown(id, x, y)
                            }
                        }
                        MotionEvent.ACTION_MOVE -> for (p in 0 until ev.pointerCount) {
                            val id = fingers[ev.getPointerId(p)] ?: continue
                            val f = tg.field(FX_GRID.indexOf(id))
                            val x = f.valueX(ev.getX(p)); val y = f.valueY(ev.getY(p))
                            xy[2 * id] = x; xy[2 * id + 1] = y
                            g.fxMove(id, x, y)
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                            val id = fingers.remove(ev.getPointerId(i))
                            if (id != null && id !in fingers.values) g.fxUp(id)
                        }
                        MotionEvent.ACTION_CANCEL -> { fingers.values.toSet().forEach(g::fxUp); fingers.clear() }
                    }
                    true
                }
        ) {
            tel.frame.longValue
            val active = g.fxActiveMask()
            val latched = g.fxLatched.intValue
            val cw = size.width / cols; val ch = size.height / rows
            val tg = tiles(size.width, size.height)
            val gap = tg.gap; val rad = CornerRadius(8.dp.toPx())
            val pad = tg.pad; val hair = 1.dp.toPx()
            scenes.begin(tel.timeSec, g.transport[0] / com.thorbox.model.PPQN, g.groove.value.bpm, g.transport[1] != 0.0)
            for (k in FX_GRID.indices) {
                val id = FX_GRID[k]
                val row = k / cols
                val accent = rowAccent(row)
                val o = Offset((k % cols) * cw + gap, row * ch + gap)
                val s = Size(cw - gap * 2, ch - gap * 2)
                val on = active and (1 shl id) != 0
                val ex = if (on) g.fxEffX(id) else xy[2 * id]
                val ey = if (on) g.fxEffY(id) else xy[2 * id + 1]
                val tail = !on && (id == Fx.ECHO && NativeEngineTails.echo(g) || id == Fx.REVERB && NativeEngineTails.reverb(g))

                // tile: near-black, hairline edge; engaged = accent edge + the scene's own dot grid (the XY pad)
                chromeCell(Tb.Void.copy(alpha = 0.92f), o, s, rad)
                drawRoundRect(if (on) accent else Tb.Line, o, s, rad, style = com.thorbox.app.ui.phosphor.phStroke(if (on) 2f * hair else hair))
                val field = tg.field(k)
                val fieldTop = field.top; val fieldBot = field.bottom
                // the machine, between the name and the readout; the field's marker is drawn over it
                scenes.draw(this, id, androidx.compose.ui.geometry.Rect(field.left, o.y + SCENE_TOP.toPx(), field.right, o.y + s.height - SCENE_FOOT.toPx()),
                    on, tail, ex, ey, ghost = true)
                if (on) {
                    // crosshair at the effect's XY (y up), with a small square marker
                    val px = field.pxX(ex)
                    val py = field.pxY(ey)
                    drawLine(accent.copy(alpha = 0.45f), Offset(px, fieldTop), Offset(px, fieldBot), hair)
                    drawLine(accent.copy(alpha = 0.45f), Offset(field.left, py), Offset(field.right, py), hair)
                    val m = 4.dp.toPx()
                    drawRect(Tb.Void, Offset(px - m - hair, py - m - hair), Size(2 * (m + hair), 2 * (m + hair)))     // its own black, so it reads over any scene
                    drawRect(accent, Offset(px - m, py - m), Size(2 * m, 2 * m), style = com.thorbox.app.ui.phosphor.phStroke(1.5f * hair))
                }

                // header: index + name, and the group dot (filled = engaged, ring = ready, pulsing = tail).
                // One size for every tile: the biggest at which the longest name (RESONATOR, TAPE STOP)
                // still fits between the index and the dot, worked out once per tile width.
                val name = FX_INFO[id]?.name ?: "?"
                val dotRoom = 14.dp.toPx()
                val idxW = 20.dp.toPx()
                if (nameFit[0] != s.width) {
                    nameFit[0] = s.width; nameFit[1] = 8f; nameFit[2] = 0f; nameFit[3] = 0f
                    val room = s.width - 2 * pad - dotRoom
                    // a narrow tile gives up the index before the name gets small or runs into the dot
                    fit@ for (fs in floatArrayOf(12f, 11f, 10f, 9f, 8f)) for (idx in 1 downTo 0) {
                        val ls = if (idx == 1 && fs >= 12f) 1f else 0f
                        val st = nameStyle.copy(fontSize = fs.sp, letterSpacing = ls.sp)
                        if (FX_INFO.values.all { tm.measure(it.name, st).size.width <= room - idx * idxW }) {
                            nameFit[1] = fs; nameFit[2] = idx.toFloat(); nameFit[3] = ls; break@fit
                        }
                    }
                }
                val nx = o.x + pad + nameFit[2] * idxW
                val ns = nameStyle.copy(fontSize = nameFit[1].sp, letterSpacing = nameFit[3].sp)
                if (nameFit[2] > 0f) drawTextSafe(tm, String.format(java.util.Locale.US, "%02d", k + 1), o + Offset(pad, pad - 1f), idxStyle)
                drawTextSafe(tm, name, Offset(nx, o.y + pad - 3f), ns)
                // where it plays: a track's name in its colour (nothing = the whole mix); with TO held, every tile says
                val tgt = g.fxTarget.value[id]
                if (tgt >= 0 || toHeld.value) {
                    val info = state.tracks.value.getOrNull(tgt)
                    val lab = if (tgt < 0) "→ ALL" else "→ " + (info?.name ?: "T${tgt + 1}").uppercase()
                    val col = if (tgt < 0) Tb.Muted else com.thorbox.app.ui.dots.hueOf(info?.kind).at(0.7f)
                    val ls = ns.copy(color = col, fontSize = if (toHeld.value) 13.sp else 12.sp)
                    val lz = tm.measure(lab, ls).size; val ly = o.y + pad + 13.dp.toPx()
                    drawRect(Tb.Void, Offset(nx - 3 * hair, ly), Size(lz.width + 6 * hair, lz.height.toFloat()))                // black behind it, over the scene
                    drawTextSafe(tm, lab, Offset(nx, ly), ls)
                }
                val dot = Offset(o.x + s.width - pad - 4.dp.toPx(), o.y + pad + 6.dp.toPx())
                if (on) drawCircle(accent, 4.dp.toPx(), dot)
                else if (tail) drawCircle(accent.copy(alpha = 0.4f + 0.4f * sin(tel.timeSec * 8f)), 4.dp.toPx(), dot)
                else drawCircle(accent, 4.dp.toPx(), dot, style = com.thorbox.app.ui.phosphor.phStroke(hair * 1.2f))

                // footer: live readout while on, the two axes when idle
                val (rx, ry) = fxReadout(id, ex, ey)
                val info = FX_INFO[id]
                val fy = o.y + s.height - pad - 10.dp.toPx()
                if (on) {
                    var rs = readStyle; var tx = rx; var ty = ry
                    val space = s.width - 2 * pad - 6.dp.toPx()
                    // a small tile: smaller words first, then only the numbers (the name of each axis is on the idle tile)
                    if (tm.measure(rx, rs).size.width + tm.measure(ry, rs).size.width > space) rs = readStyle.copy(fontSize = 9.sp)
                    if (tm.measure(rx, rs).size.width + tm.measure(ry, rs).size.width > space) { tx = rx.substringAfterLast(' '); ty = ry.substringAfterLast(' ') }
                    drawTextSafe(tm, tx, Offset(o.x + pad, fy), rs.copy(color = accent))
                    val w = tm.measure(ty, rs).size.width
                    drawTextSafe(tm, ty, Offset(o.x + s.width - pad - w, fy), rs)
                } else if (info != null) {
                    var a = "↔ ${info.xLabel}"; var b = "↕ ${info.yLabel}"
                    val room = s.width - 2 * pad - 6.dp.toPx()
                    if (tm.measure(a, axisStyle).size.width + tm.measure(b, axisStyle).size.width > room) { a = info.xLabel; b = info.yLabel }
                    drawTextSafe(tm, a, Offset(o.x + pad, fy), axisStyle)
                    val w = tm.measure(b, axisStyle).size.width
                    drawTextSafe(tm, b, Offset(o.x + s.width - pad - w, fy), axisStyle)
                }

                // the buttons' cursor (D-pad picks a tile): a bright outline just inside the edge
                if (state.fxCursorShown.value && k == state.fxCursor.intValue)
                    drawRoundRect(Tb.Text, o + Offset(3f, 3f), Size(s.width - 6f, s.height - 6f), CornerRadius(6.dp.toPx()), style = com.thorbox.app.ui.phosphor.phStroke(2.5f * hair))

                // latched: corner brackets
                if (latched and (1 shl id) != 0) {
                    val L = 10.dp.toPx(); val sw = 2.5f * hair; val c = Tb.Text
                    val x0 = o.x + 2f; val y0 = o.y + 2f; val x1 = o.x + s.width - 2f; val y1 = o.y + s.height - 2f
                    drawLine(c, Offset(x0, y0), Offset(x0 + L, y0), sw); drawLine(c, Offset(x0, y0), Offset(x0, y0 + L), sw)
                    drawLine(c, Offset(x1, y0), Offset(x1 - L, y0), sw); drawLine(c, Offset(x1, y0), Offset(x1, y0 + L), sw)
                    drawLine(c, Offset(x0, y1), Offset(x0 + L, y1), sw); drawLine(c, Offset(x0, y1), Offset(x0, y1 - L), sw)
                    drawLine(c, Offset(x1, y1), Offset(x1 - L, y1), sw); drawLine(c, Offset(x1, y1), Offset(x1, y1 - L), sw)
                }
            }
        }
    }
}

/**
 * The XY surface for latched effects: the whole deck becomes one pad. Touch and slide: every latched
 * effect takes the same X/Y (each shown with its own marker and live readout, in its row colour).
 * Lift: they stay latched where you left them. Tap a name chip to unlatch that one.
 * Behind the markers each latched effect's scene plays large: one fills the pad, several share it in equal parts.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun LatchedXY(state: AppState, modifier: Modifier) {
    val g = state.groove
    val tel = state.telemetry
    val tm = rememberTextMeasurer(cacheSize = 64)
    val dims = remember { IntArray(2) }
    val touch = remember { FloatArray(3) { -1f } }                 // x, y, down (1/0)
    val chipStyle = remember(Tb.palette) { TextStyle(color = Tb.Text, fontSize = 11.sp, fontFamily = Tb.Mono, fontWeight = FontWeight.Bold) }
    val readStyle = remember(Tb.palette) { TextStyle(color = Tb.Muted, fontSize = 10.sp, fontFamily = Tb.Mono) }
    val chipH = remember { FloatArray(1) }
    val scenes = remember { com.thorbox.app.ui.scenes.FxSceneHost(pitchDp = 3.2f, minRows = 16, maxRows = 60, maxAspect = 4f) }
    val chipRects = remember { ArrayList<Pair<Int, android.graphics.RectF>>() }
    val padPx = with(androidx.compose.ui.platform.LocalDensity.current) { 10.dp.toPx() }

    Canvas(modifier
        .onSizeChanged { dims[0] = it.width; dims[1] = it.height }
        .xyTalk(state)
        .pointerInteropFilter { ev ->
            // the same field the drawing uses (under the chips, inset by the padding): the marker sits under the finger
            val field = XyField(padPx, chipH[0], dims[0] - padPx, dims[1] - padPx)
            fun send(px: Float, py: Float) {
                val x = field.valueX(px)
                val y = field.valueY(py)
                touch[0] = x; touch[1] = y; touch[2] = 1f
                g.fxMoveLatched(x, y)
            }
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val hit = chipRects.firstOrNull { it.second.contains(ev.x, ev.y) }
                    if (hit != null) { g.toggleLatch(hit.first); touch[2] = 0f } else send(ev.x, ev.y)
                }
                MotionEvent.ACTION_MOVE -> if (touch[2] == 1f) send(ev.x, ev.y)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> touch[2] = 0f
            }
            true
        }) {
        tel.frame.longValue
        val hair = 1.dp.toPx(); val pad = padPx
        val latched = g.fxLatched.intValue
        drawRoundRect(Tb.Void.copy(alpha = 0.92f), Offset.Zero, size, CornerRadius(10.dp.toPx()))
        drawRoundRect(Tb.EncBlue, Offset.Zero, size, CornerRadius(10.dp.toPx()), style = com.thorbox.app.ui.phosphor.phStroke(1.5f * hair))

        // chips: every latched effect, name + what it's doing; tap to unlatch
        chipRects.clear()
        var cx = pad; var cy = pad
        val ch = 34.dp.toPx()
        val ids = (0 until Fx.COUNT).filter { latched and (1 shl it) != 0 }
        for (id in ids) {
            val row = FX_ROWS.indexOfFirst { id in it.second }
            val acc = rowAccent(row)
            val name = FX_INFO[id]?.name ?: "?"
            val (rx, ry) = fxReadout(id, g.fxEffX(id), g.fxEffY(id))
            val w = maxOf(tm.measure(name, chipStyle).size.width, tm.measure("$rx · $ry", readStyle).size.width) + 2 * pad
            if (cx + w > size.width - pad) { cx = pad; cy += ch + 6.dp.toPx() }
            drawRoundRect(acc, Offset(cx, cy), Size(w, ch), CornerRadius(6.dp.toPx()), style = com.thorbox.app.ui.phosphor.phStroke(1.5f * hair))
            drawTextSafe(tm, name, Offset(cx + pad, cy + 3.dp.toPx()), chipStyle.copy(color = acc))
            drawTextSafe(tm, "$rx · $ry", Offset(cx + pad, cy + 18.dp.toPx()), readStyle)
            chipRects += id to android.graphics.RectF(cx, cy, cx + w, cy + ch)
            cx += w + 6.dp.toPx()
        }
        val top = cy + ch + 10.dp.toPx()
        chipH[0] = top

        // the field: the scenes, each effect's marker, the finger's crosshair
        val field = XyField(pad, top, size.width - pad, size.height - pad)
        val fh = field.height; val fw = field.width
        val rs = tm.measure("0", readStyle).size.height + 4.dp.toPx()           // the hint's line stays clear
        scenes.begin(tel.timeSec, g.transport[0] / com.thorbox.model.PPQN, g.groove.value.bpm, g.transport[1] != 0.0)
        if (ids.isNotEmpty()) {
            val sc = if (ids.size <= 3) 1 else if (ids.size <= 8) 2 else 3; val sr = (ids.size + sc - 1) / sc
            val gapS = 6.dp.toPx(); val sw = (fw - gapS * (sc - 1)) / sc; val sh = (fh - rs - gapS * (sr - 1)) / sr
            for ((i, id) in ids.withIndex()) {
                val sx = field.left + (i % sc) * (sw + gapS); val sy = top + (i / sc) * (sh + gapS)
                scenes.draw(this, id, androidx.compose.ui.geometry.Rect(sx, sy, sx + sw, sy + sh), on = true, tail = false,
                    x = g.fxEffX(id), y = g.fxEffY(id), alpha = 0.85f)
            }
        }
        for (id in ids) {
            val acc = rowAccent(FX_ROWS.indexOfFirst { id in it.second })
            val px = field.pxX(g.fxEffX(id)); val py = field.pxY(g.fxEffY(id))
            drawCircle(Tb.Void, 9.dp.toPx(), Offset(px, py))                                          // its own black, so it reads over the scenes
            drawCircle(acc, 6.dp.toPx(), Offset(px, py), style = com.thorbox.app.ui.phosphor.phStroke(2f * hair))
        }
        if (touch[2] == 1f) {
            val px = field.pxX(touch[0]); val py = field.pxY(touch[1])
            drawLine(Tb.Text.copy(alpha = 0.5f), Offset(px, top), Offset(px, top + fh), hair)
            drawLine(Tb.Text.copy(alpha = 0.5f), Offset(pad, py), Offset(pad + fw, py), hair)
            drawRect(Tb.Text, Offset(px - 6.dp.toPx(), py - 6.dp.toPx()), Size(12.dp.toPx(), 12.dp.toPx()), style = com.thorbox.app.ui.phosphor.phStroke(1.5f * hair))
        } else {
            var hint = "touch + slide: all ${ids.size} move together · tap a name to unlatch"
            if (tm.measure(hint, readStyle).size.width > size.width - 2 * pad) hint = "slide: all ${ids.size} move · tap a name to unlatch"
            if (tm.measure(hint, readStyle).size.width > size.width - 2 * pad) hint = "slide to steer all ${ids.size}"
            val m = tm.measure(hint, readStyle)
            drawTextSafe(tm, hint, Offset((size.width - m.size.width) / 2f, size.height - pad - m.size.height), readStyle)
        }
    }
}

/** Tails (echo repeats / reverb wash after release) for the pad dot; read from the engine telemetry. */
private object NativeEngineTails {
    fun echo(g: com.thorbox.app.groove.GrooveController) = g.transport[15] > 1e-3
    fun reverb(g: com.thorbox.app.groove.GrooveController) = g.transport[19] > 1e-3
}

/**
 * 16 LEVELS (MPC-style): spread the selected sound over all 16 pads, graded by VEL or TUNE (and on
 * the drum deck also DECAY or TONE). Pad 1 lowest, pad 16 highest. OFF puts the pads back.
 */
@Composable
fun LevelsStrip(state: AppState, drums: Boolean, modifier: Modifier = Modifier, dots: Boolean = com.thorbox.app.ui.phosphor.phosphorOn) {
    val lm = state.levelMode.value
    val src = state.levelSrc.intValue
    if (dots) {
        // DOTTED OUT: the label (or the sound being spread, in white) then one dot key per mode
        val on = lm != com.thorbox.app.levels.LevelMode.OFF
        val src0 = if (drums) state.drums.kit.value.voices.getOrNull(src)?.name?.uppercase() ?: "" else "PAD ${src + 1}"
        Row(modifier.height(44.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(if (on) src0 else "16 LEVELS", style = com.thorbox.app.ui.dots.Dot.label(if (on) com.thorbox.app.ui.dots.Dot.White else com.thorbox.app.ui.dots.Dot.Mid),
                maxLines = 1, softWrap = false, modifier = Modifier.padding(horizontal = 4.dp))
            com.thorbox.app.levels.LevelMode.entries.filter { drums || !it.drumsOnly }.forEach { m ->
                com.thorbox.app.ui.dots.DotKey(m.label, Modifier.weight(m.label.length.coerceAtLeast(3).toFloat()).fillMaxHeight(), selected = lm == m && m != com.thorbox.app.levels.LevelMode.OFF,
                    size = 12.sp, hPad = 2.dp) { state.setLevels(m) }
            }
        }
        return
    }
    Row(modifier.height(36.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        // the label names the sound being spread while it's on (no extra text crammed at the end)
        val on = lm != com.thorbox.app.levels.LevelMode.OFF
        val src0 = if (drums) state.drums.kit.value.voices.getOrNull(src)?.name ?: "" else "PAD ${src + 1}"
        Text(if (on) src0 else "16 LEVELS", color = if (on) Tb.Key else Tb.Muted, fontSize = 11.sp, fontWeight = FontWeight.Black,
            letterSpacing = 1.sp, maxLines = 1, modifier = Modifier.padding(horizontal = 4.dp).widthIn(max = 84.dp))
        com.thorbox.app.levels.LevelMode.entries.filter { drums || !it.drumsOnly }.forEach { m ->
            HwButton(m.label, Modifier.weight(1f).fillMaxHeight(), active = lm == m && m != com.thorbox.app.levels.LevelMode.OFF,
                accent = Tb.Key, minHeight = 32.dp, fontSize = 10, hPad = 1.dp) { state.setLevels(m) }
        }
    }
}

/** Note repeat: tap RPT to latch it on (tap again: off), or hold it while you play; hold L1 on the controller. */
@Composable
fun RepeatStrip(state: AppState, modifier: Modifier = Modifier, dots: Boolean = com.thorbox.app.ui.phosphor.phosphorOn) {
    val g = state.groove
    val rate = g.groove.value.repeatRate
    if (dots) {
        // DOTTED OUT: RPT is live while held, selected while latched; the rate is a row of dot keys
        // keys share the width by their label's length, so 1/16T fits as whole as 1/8
        androidx.compose.foundation.layout.BoxWithConstraints(modifier.height(44.dp)) {
        val tight = maxWidth < 330.dp                      // SPLIT: a narrower RPT, so no rate touches its outline
        val slide = maxWidth < 270.dp                      // a small phone's SPLIT: the rates keep their words whole and slide
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(if (tight) 3.dp else 4.dp)) {
            val downAt = androidx.compose.runtime.remember { longArrayOf(0L) }
            val wasLatched = androidx.compose.runtime.remember { booleanArrayOf(false) }
            com.thorbox.app.ui.dots.DotHoldKey("RPT", g.repeatHeld.value, Modifier.width(if (tight) 44.dp else 64.dp).fillMaxHeight(), selected = g.repeatLatched.value, hPad = if (tight) 4.dp else 12.dp, navLabel = "NOTE REPEAT") { down ->
                val now = android.os.SystemClock.uptimeMillis()
                if (down) { Info.show("RPT"); downAt[0] = now; wasLatched[0] = g.repeatLatched.value; g.setRepeatHeld(true) }
                else { g.setRepeatHeld(false); if (now - downAt[0] < 250) g.setRepeatLatched(!wasLatched[0]) }
            }
            if (slide) Row(Modifier.weight(1f).fillMaxHeight().horizontalScroll(androidx.compose.foundation.rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                RepeatRate.entries.forEach { r ->
                    com.thorbox.app.ui.dots.DotKey(r.label, Modifier.fillMaxHeight(), selected = r == rate, size = 12.sp, hPad = 5.dp) { g.setRepeatRate(r) }
                }
            } else RepeatRate.entries.forEach { r ->
                com.thorbox.app.ui.dots.DotKey(r.label, Modifier.weight(r.label.length.toFloat()).fillMaxHeight(), selected = r == rate, size = 12.sp, hPad = 0.dp) { g.setRepeatRate(r) }
            }
        }
        }
        return
    }
    Row(modifier.height(44.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        val downAt = androidx.compose.runtime.remember { longArrayOf(0L) }
        val wasLatched = androidx.compose.runtime.remember { booleanArrayOf(false) }
        HoldButton(if (g.repeatLatched.value) "RPT ●" else "RPT", g.repeatHeld.value, Tb.EncOrange, Modifier.width(64.dp).fillMaxHeight()) { down ->
            val now = android.os.SystemClock.uptimeMillis()
            if (down) { downAt[0] = now; wasLatched[0] = g.repeatLatched.value; g.setRepeatHeld(true) }
            else {
                g.setRepeatHeld(false)
                if (now - downAt[0] < 250) g.setRepeatLatched(!wasLatched[0])   // a tap latches / unlatches; a hold was momentary
            }
        }
        RepeatRate.entries.forEach { r ->
            HwButton(r.label, Modifier.weight(1f).fillMaxHeight(), active = r == rate, accent = Tb.EncWhite, fontSize = 11, hPad = 1.dp) { g.setRepeatRate(r) }
        }
    }
}

// FX tile layout (dp): the gap between tiles, the side padding, the name row above the XY field and the readout below it.
private val TILE_GAP = 3.dp
private val TILE_PAD = 9.dp
private val TILE_HEAD = 30.dp
private val TILE_FOOT = 20.dp
// The scene's window in a tile: from just under the name to just above the readout (a little taller than the XY field).
private val SCENE_TOP = 23.dp
private val SCENE_FOOT = 21.dp

/** One effect's values in words: "LP 820 · RES 40%", plus where it plays when it's sent to one track. [detail]: the tempo-synced ones add their length in ms. */
internal fun fxValues(state: AppState, id: Int, live: Boolean, detail: Boolean = false): String {
    val g = state.groove
    val (a, b) = fxReadout(id, if (live) g.fxEffX(id) else g.fxX[id], if (live) g.fxEffY(id) else g.fxY[id], bpm = if (detail) g.groove.value.bpm else 0f)
    val t = g.fxTarget.value.getOrNull(id) ?: -1
    val to = if (t >= 0) state.tracks.value.getOrNull(t)?.name?.let { "  → ${it.uppercase()}" } ?: "" else ""
    return listOf(a, b).filter { it.isNotEmpty() }.joinToString(" · ") + to
}

/** The deck's status line on FX: every effect that's on, with its values (or ALL DRY). */
internal fun fxStatusLine(state: AppState): String {
    val active = state.groove.fxActiveMask()
    if (active == 0) return "all dry"
    return FX_GRID.filter { active and (1 shl it) != 0 }.joinToString("   ") { id -> "${FX_INFO[id]?.name ?: ""} ${fxValues(state, id, live = true)}" }
}

/**
 * The FX deck's readout (top row, between TO and ALL DRY): what the effect you're on is doing.
 * Playing: its name and values, live as you slide (and "+ 2 more" when several are on). Not playing:
 * the last one you touched or the cursor's, with what each axis does. Nothing yet: how to play.
 * [hint] (TO held, LATCH, TILT) takes the second line.
 */
private data class FxRead(val title: String, val values: String, val line2: String, val on: Boolean)

private fun fxRead(state: AppState): FxRead {
    val g = state.groove
    val active = g.fxActiveMask()
    val focus = g.fxFocus.intValue
    val id = when {
        focus >= 0 && active and (1 shl focus) != 0 -> focus
        active != 0 -> FX_GRID.first { active and (1 shl it) != 0 }
        else -> focus
    }
    val on = id >= 0 && active and (1 shl id) != 0
    val info = if (id >= 0) FX_INFO[id] else null
    val others = Integer.bitCount(active) - (if (on) 1 else 0)
    return FxRead(
        title = info?.name ?: "FX",
        values = if (id >= 0) fxValues(state, id, live = on, detail = true) else "hold a tile to punch in",
        line2 = when {
            info == null -> "slide to sweep · LATCH keeps it on"
            others > 0 -> "+ $others more on"
            on -> "◀▶ ${info.xLabel}   ▲▼ ${info.yLabel}"
            else -> "◀▶ ${info.xLabel}   ▲▼ ${info.yLabel} · hold to play"
        },
        on = on,
    )
}

/**
 * The FX deck's readout (top row, between TO and ALL DRY): what the effect you're on is doing.
 * Playing: its name and values, live as you slide (and "+ 2 more" when several are on). Not playing:
 * the last one you touched or the cursor's, with what each axis does. Nothing yet: how to play.
 * [hint] (TO held, LATCH, TILT) takes the second line.
 */
@Composable
private fun FxReadout(state: AppState, hint: String?, modifier: Modifier) {
    // worked out every frame, redrawn only when the words change
    val r by remember { androidx.compose.runtime.derivedStateOf { state.telemetry.frame.longValue.let { fxRead(state) } } }
    Column(modifier, verticalArrangement = Arrangement.Center) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(r.title, color = if (r.on) Tb.Key else Tb.Text, fontSize = 12.sp, fontFamily = Tb.Mono, fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp, maxLines = 1, softWrap = false)
            // both values, or the first, or none (the lit tile shows them too): never half a number
            FirstFit(listOf(r.values, r.values.substringBefore(" · ")), TextStyle(color = if (r.on) Tb.Text else Tb.Muted, fontSize = 12.sp, fontFamily = Tb.Mono, fontWeight = FontWeight.Bold),
                Modifier.weight(1f).padding(start = 12.dp), align = androidx.compose.ui.text.style.TextAlign.Start)
        }
        val under = hint ?: r.line2
        FirstFit(listOf(under, under.substringBefore(" · ")), TextStyle(color = Tb.Muted, fontSize = 10.sp, fontFamily = Tb.Mono),
            Modifier.fillMaxWidth(), align = androidx.compose.ui.text.style.TextAlign.Start)
    }
}
