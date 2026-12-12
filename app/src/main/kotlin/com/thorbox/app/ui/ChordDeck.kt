// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import android.view.MotionEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import com.thorbox.app.groove.ChordExt
import com.thorbox.app.groove.ChordRole
import com.thorbox.app.groove.ChordType
import com.thorbox.app.groove.Chords
import com.thorbox.app.groove.PlayStyle
import com.thorbox.app.groove.RepeatRate
import com.thorbox.app.input.navTarget
import com.thorbox.app.ui.dots.Dot
import com.thorbox.app.ui.dots.Hue
import com.thorbox.app.ui.dots.dottedOutline

private val ARP_RATES = listOf(RepeatRate.EIGHTH, RepeatRate.SIXTEENTH, RepeatRate.SIXTEENTH_T, RepeatRate.THIRTYSECOND)
private val WHITE = intArrayOf(0, 2, 4, 5, 7, 9, 11)
private val BLACK = intArrayOf(1, 3, 6, 8, 10)
private val BLACK_AFTER = intArrayOf(0, 1, 3, 4, 5)       // the white key each black key sits after

/** The colour of a chord's job in the key (used here and on the top screen). */
fun roleColor(r: ChordRole?): Color = when (r) {
    ChordRole.HOME -> Hue.ICE.at(0.75f)
    ChordRole.AWAY -> Hue.AURORA.at(0.7f)
    ChordRole.TENSION -> Hue.FIRE.at(0.55f)
    ChordRole.COLOUR -> Hue.NEON.at(0.6f)
    null -> Dot.Mid
}

/** The KEYS deck's layout switch: the 4×4 scale pads or the chord layout. */
@Composable
fun KeysLayoutSwitch(state: AppState) {
    val chords = state.chords.layoutChords.value
    HwButton("PADS", minHeight = 40.dp, fontSize = 11, hPad = 8.dp, active = !chords, accent = Ice.green) {
        if (chords) { state.releaseAllKeys(); state.chords.layoutChords.value = false }
    }
    HwButton("CHORDS", minHeight = 40.dp, fontSize = 11, hPad = 8.dp, active = chords, accent = Ice.green) {
        if (!chords) { state.releaseAllKeys(); state.chords.layoutChords.value = true }
    }
}

/**
 * The CHORDS layout of the KEYS deck, in the spirit of a chord synth like the Orchid: chord types
 * and colours under the left thumb (hold one, or tap to latch it), a one-octave keyboard under the
 * right (one finger = one whole chord). KEY mode labels each key with its roman numeral and plays the
 * key's own chord on it; after a chord, the keys that usually come next glow.
 */
@Composable
fun ChordDeck(state: AppState, modifier: Modifier = Modifier) {
    val c = state.chords
    val key = state.lockKey()
    DisposableEffect(Unit) { onDispose { c.stop() } }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().height(40.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            KeysLayoutSwitch(state)
            Box(Modifier.width(2.dp))
            HwButton(if (c.keyMode.value) "KEY ${key.label().uppercase()}" else "FREE", minHeight = 40.dp, fontSize = 11, hPad = 8.dp,
                active = c.keyMode.value, accent = Tb.Key) { c.setKeyMode(!c.keyMode.value) }
            HwButton("BASS", minHeight = 40.dp, fontSize = 11, hPad = 8.dp, active = c.bass.value, accent = Ice.orange) { c.setBass(!c.bass.value) }
            Box(Modifier.weight(1f))
            HwButton("‹", Modifier.width(36.dp), minHeight = 40.dp, fontSize = 14, hPad = 2.dp, minWidth = 30.dp) { c.setOctave(c.octave.intValue - 1) }
            Column(Modifier.width(34.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("OCT", color = Tb.Muted, fontSize = 8.sp, fontWeight = FontWeight.Black, lineHeight = 9.sp)
                Text(String.format(java.util.Locale.US, "%+d", c.octave.intValue), color = Tb.Text, fontFamily = Tb.Mono, fontWeight = FontWeight.Black, fontSize = 15.sp, lineHeight = 16.sp)
            }
            HwButton("›", Modifier.width(36.dp), minHeight = 40.dp, fontSize = 14, hPad = 2.dp, minWidth = 30.dp) { c.setOctave(c.octave.intValue + 1) }
        }

        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // ---- left hand: chord types, colours, voicing, how it plays ----
            Column(Modifier.weight(0.44f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    ChordType.entries.forEach { t ->
                        HoldKey(t.label, t in c.types.value, Hue.ICE.at(0.8f), Modifier.weight(1f).fillMaxHeight(),
                            on = { c.setTypes(c.types.value - t + t) }, off = { c.setTypes(c.types.value - t) })
                    }
                }
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    ChordExt.entries.forEach { e ->
                        HoldKey(e.label, e in c.exts.value, Hue.AURORA.at(0.75f), Modifier.weight(1f).fillMaxHeight(),
                            on = { c.setExts(c.exts.value + e) }, off = { c.setExts(c.exts.value - e) })
                    }
                }
                Row(Modifier.height(36.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    HwButton("‹", Modifier.width(34.dp), minHeight = 36.dp, fontSize = 13, hPad = 2.dp, minWidth = 30.dp) { c.setVoicing(c.voicing.intValue - 1) }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("VOICING", color = Tb.Muted, fontSize = 8.sp, fontWeight = FontWeight.Black, lineHeight = 9.sp)
                        Text(if (c.voicing.intValue == 0) "0" else String.format(java.util.Locale.US, "%+d", c.voicing.intValue),
                            color = Tb.Text, fontFamily = Tb.Mono, fontWeight = FontWeight.Black, fontSize = 14.sp, lineHeight = 15.sp)
                    }
                    HwButton("›", Modifier.width(34.dp), minHeight = 36.dp, fontSize = 13, hPad = 2.dp, minWidth = 30.dp) { c.setVoicing(c.voicing.intValue + 1) }
                }
                Row(Modifier.height(36.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    val st = c.style.value
                    HwButton(st.label, Modifier.weight(1f), minHeight = 36.dp, fontSize = 11, hPad = 4.dp, active = st != PlayStyle.CHORD, accent = Ice.green) {
                        c.setStyle(PlayStyle.entries[(st.ordinal + 1) % PlayStyle.entries.size]); Info.show("${c.style.value.label}: ${c.style.value.hint}")
                    }
                    if (st == PlayStyle.ARP || st == PlayStyle.ARP2) HwButton(c.arpRate.value.label, Modifier.width(56.dp), minHeight = 36.dp, fontSize = 11, hPad = 2.dp, minWidth = 40.dp) {
                        c.setArpRate(ARP_RATES[(ARP_RATES.indexOf(c.arpRate.value) + 1) % ARP_RATES.size])
                    }
                }
            }
            // ---- right hand: one octave ----
            ChordKeyboard(state, Modifier.weight(0.56f).fillMaxHeight())
        }
    }
}

/**
 * A chord button: hold it while you play (it lets go with your thumb), or tap it to latch it on
 * (tap again to let go). The controller's NAV cursor taps it.
 */
@Composable
private fun HoldKey(label: String, active: Boolean, lit: Color, modifier: Modifier, on: () -> Unit, off: () -> Unit) {
    val isOn by rememberUpdatedState(active)
    val press by rememberUpdatedState(on)
    val letGo by rememberUpdatedState(off)
    Box(modifier
        .navTarget(label, action = { if (isOn) off() else on() }, corner = 9f)
        .clip(RoundedCornerShape(9.dp))
        .drawBehind {
            drawRoundRect(if (isOn) lit.copy(alpha = 0.28f) else Color.Black, cornerRadius = CornerRadius(9.dp.toPx()))
            dottedOutline(if (isOn) lit else Dot.Dim, 9.dp)
        }
        .pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                val was = isOn
                val t0 = System.currentTimeMillis()
                if (!was) press()
                waitForUpOrCancellation()
                val tap = System.currentTimeMillis() - t0 < 260
                // a quick tap latches (or un-latches); a hold lets go when you do
                if (tap) { if (was) letGo() } else letGo()
            }
        },
        contentAlignment = Alignment.Center) {
        Text(label, color = if (isOn) Tb.Text else Dot.Mid, fontFamily = Tb.Mono, fontWeight = FontWeight.Black, fontSize = 15.sp, maxLines = 1)
    }
}

/** One octave, C to B. Multi-touch: each finger holds its key; sliding moves the chord to the next key. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun ChordKeyboard(state: AppState, modifier: Modifier) {
    val c = state.chords
    val key = state.lockKey()
    val size = remember { IntArray(2) }
    val fingers = remember { HashMap<Int, Int>() }
    val tm = rememberTextMeasurer(cacheSize = 48)
    val romanStyle = TextStyle(color = Tb.Text, fontFamily = Tb.Mono, fontWeight = FontWeight.Black, fontSize = 13.sp)
    val nameStyle = TextStyle(color = Dot.Mid, fontFamily = Tb.Mono, fontWeight = FontWeight.Bold, fontSize = 10.sp)
    // what every key plays right now (the labels), and what usually comes next (the glow)
    val previews = (0..11).map { c.preview(it) }
    val current = c.current.value
    val nextRoots = if (current != null && c.keyMode.value && current.roman != null) Chords.next(key, current.root).map { it.root }.toSet() else emptySet()
    val held = c.heldKey.intValue

    fun whiteRect(i: Int): Rect { val w = size[0] / 7f; return Rect(i * w, 0f, (i + 1) * w, size[1].toFloat()) }
    fun blackRect(j: Int): Rect {
        val w = size[0] / 7f; val bw = w * 0.62f; val cx = (BLACK_AFTER[j] + 1) * w
        return Rect(cx - bw / 2f, 0f, cx + bw / 2f, size[1] * 0.58f)
    }
    fun keyAt(x: Float, y: Float): Int {
        for (j in BLACK.indices) if (blackRect(j).contains(Offset(x, y))) return BLACK[j]
        val i = (x / (size[0] / 7f)).toInt().coerceIn(0, 6)
        return WHITE[i]
    }
    fun vel(y: Float) = (0.55f + 0.45f * (y / size[1].coerceAtLeast(1))).coerceIn(0.3f, 1f)

    Box(modifier
        .onSizeChanged { s: IntSize -> size[0] = s.width; size[1] = s.height }
        .pointerInteropFilter { ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                    val i = ev.actionIndex
                    val k = keyAt(ev.getX(i), ev.getY(i))
                    fingers[ev.getPointerId(i)] = k
                    c.press(k, vel(ev.getY(i)))
                }
                MotionEvent.ACTION_MOVE -> for (i in 0 until ev.pointerCount) {
                    val id = ev.getPointerId(i)
                    val cur = fingers[id] ?: continue
                    val k = keyAt(ev.getX(i), ev.getY(i))
                    if (k != cur) { fingers[id] = k; c.press(k, vel(ev.getY(i))); c.release(cur) }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> fingers.remove(ev.getPointerId(ev.actionIndex))?.let { c.release(it) }
                MotionEvent.ACTION_CANCEL -> { fingers.clear(); c.stop() }
            }
            true
        }) {
        // NAV targets: one per key, so the controller can play chords too (A holds the key)
        Row(Modifier.fillMaxSize()) {
            WHITE.forEach { k ->
                Box(Modifier.weight(1f).fillMaxHeight().navTarget(Chords.noteName(k), action = { c.press(k, 0.85f) }, release = { c.release(k) }, corner = 8f))
            }
        }
        Canvas(Modifier.fillMaxSize()) {
            val r = 8.dp.toPx()
            fun face(rect: Rect, k: Int, black: Boolean) {
                val p = previews[k]
                val inKey = !c.keyMode.value || Chords.degree(key, k) >= 0
                val lit = held == k
                val glow = k in nextRoots && !lit
                val hue = roleColor(p?.role)
                drawRoundRect(if (lit) hue.copy(alpha = 0.45f) else if (black) Color(0xFF0B0D10) else Color.Black,
                    topLeft = rect.topLeft, size = rect.size, cornerRadius = CornerRadius(r))
                if (glow) drawRoundRect(hue.copy(alpha = 0.16f), topLeft = rect.topLeft, size = rect.size, cornerRadius = CornerRadius(r))
                translate(rect.left, rect.top) {
                    outline(Size(rect.width, rect.height), when {
                        lit -> hue
                        glow -> hue.copy(alpha = 0.9f)
                        inKey -> Dot.Mid
                        else -> Dot.Off.copy(alpha = 1f)
                    })
                }
                // labels: the roman numeral (KEY mode) over the chord's name
                val label = p?.roman?.takeIf { c.keyMode.value && inKey } ?: Chords.noteName(k)
                val sub = p?.name ?: Chords.noteName(k)
                val t1 = tm.measure(label, romanStyle.copy(color = if (inKey) (if (lit || glow) hue else Tb.Text) else Dot.Low,
                    fontSize = if (black) 11.sp else 13.sp))
                val t2 = tm.measure(sub, nameStyle.copy(color = if (inKey) Dot.Mid else Dot.Low, fontSize = if (black) 8.sp else 10.sp))
                val bottom = rect.bottom - 6.dp.toPx()
                drawText(t2, topLeft = Offset(rect.center.x - t2.size.width / 2f, bottom - t2.size.height))
                drawText(t1, topLeft = Offset(rect.center.x - t1.size.width / 2f, bottom - t2.size.height - t1.size.height))
            }
            val gap = 3.dp.toPx()
            WHITE.forEachIndexed { i, k -> val rc = whiteRect(i); face(Rect(rc.left + gap / 2, rc.top, rc.right - gap / 2, rc.bottom), k, false) }
            BLACK.forEachIndexed { j, k -> face(blackRect(j), k, true) }
        }
    }
}

private fun DrawScope.outline(size: Size, color: Color) {
    val w = 2.dp.toPx(); val pitch = 5.dp.toPx()
    // a dotted edge drawn around [size] at the current translation
    var x = w; while (x < size.width - w) { drawCircle(color, w / 2, Offset(x, w)); drawCircle(color, w / 2, Offset(x, size.height - w)); x += pitch }
    var y = w + pitch; while (y < size.height - w - pitch / 2) { drawCircle(color, w / 2, Offset(w, y)); drawCircle(color, w / 2, Offset(size.width - w, y)); y += pitch }
}

/**
 * The top screen's side of the chord layout (on the SYNTH page): the chord's name, its roman numeral
 * and job in the key, its notes on a keyboard, and the chords that usually come next. Before anything
 * is played, the key's seven chords as a cheat sheet.
 */
@Composable
fun ChordView(state: AppState, modifier: Modifier = Modifier) {
    val c = state.chords
    val key = state.lockKey()
    val info = c.current.value
    val sounding = c.sounding.value
    val big = TextStyle(color = Hue.ICE.at(0.95f), fontFamily = Tb.Display, fontWeight = FontWeight.Black, fontSize = 40.sp, lineHeight = 42.sp)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (info == null) {
            Text("PLAY A KEY", style = big.copy(fontSize = 26.sp, color = Dot.White))
            Text("In ${key.label()} these seven chords all fit. Hold a type button for any other chord.",
                color = Dot.Mid, fontSize = 12.sp, lineHeight = 15.sp)
            KeyChart(state)
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(info.name, style = big, maxLines = 1)
                Column {
                    if (info.roman != null) Text(info.roman, color = roleColor(info.role), fontFamily = Tb.Mono, fontWeight = FontWeight.Black, fontSize = 22.sp, lineHeight = 24.sp)
                    if (info.role != null) Text(info.role.word, color = roleColor(info.role), fontFamily = Tb.Mono, fontWeight = FontWeight.Black, fontSize = 11.sp, letterSpacing = 1.sp)
                }
            }
            if (info.about.isNotEmpty()) Text(info.about, color = Dot.Mid, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1)
            NoteStrip(sounding, Modifier.fillMaxWidth().height(46.dp))
            val names = info.intervals.map { Chords.noteName(info.root + it) }.distinct()
            Text("NOTES  " + names.joinToString("  "), color = Dot.White, fontFamily = Tb.Mono, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
            if (info.roman != null && info.inKey) {
                val next = Chords.next(key, info.root)
                if (next.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("NEXT", color = Dot.Low, fontFamily = Tb.Mono, fontWeight = FontWeight.Black, fontSize = 10.sp)
                    next.forEach { n ->
                        val role = Chords.info(key, n.root, Chords.diatonic(key, n.root, emptySet()) ?: listOf(0, 4, 7)).role
                        Text("${n.roman} ${n.name}", color = roleColor(role), fontFamily = Tb.Mono, fontWeight = FontWeight.Black, fontSize = 12.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** The key's seven chords, roman numeral over name, coloured by their job. */
@Composable
private fun KeyChart(state: AppState) {
    val key = state.lockKey()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (pc in 0..11) {
            val iv = Chords.diatonic(key, pc, emptySet()) ?: continue
            val info = Chords.info(key, pc, iv)
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(info.roman ?: "", color = roleColor(info.role), fontFamily = Tb.Mono, fontWeight = FontWeight.Black, fontSize = 15.sp, maxLines = 1)
                Text(info.name, color = Dot.Mid, fontFamily = Tb.Mono, fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1)
            }
        }
    }
}

/** Five octaves of keys (C2..B6) in dots, the sounding notes lit. */
@Composable
private fun NoteStrip(notes: IntArray, modifier: Modifier) {
    Canvas(modifier) {
        val lo = 36; val octaves = 5
        val whites = octaves * 7
        val w = size.width / whites
        val dotR = (w * 0.18f).coerceAtMost(2.2.dp.toPx())
        val lit = Hue.ICE.at(0.9f)
        for (o in 0 until octaves) for ((i, pc) in WHITE.withIndex()) {
            val n = lo + 12 * o + pc
            val x = (o * 7 + i) * w
            val on = n in notes
            val col = if (on) lit else Dot.Off
            var y = size.height * 0.15f
            while (y < size.height - dotR) { drawCircle(col, dotR, Offset(x + w / 2f, y)); y += dotR * 3f }
        }
        for (o in 0 until octaves) for ((j, pc) in BLACK.withIndex()) {
            val n = lo + 12 * o + pc
            val x = (o * 7 + BLACK_AFTER[j] + 1) * w
            val on = n in notes
            drawRoundRect(if (on) lit else Color(0xFF2A2F37), topLeft = Offset(x - w * 0.3f, 0f), size = Size(w * 0.6f, size.height * 0.55f), cornerRadius = CornerRadius(2.dp.toPx()))
        }
    }
}
