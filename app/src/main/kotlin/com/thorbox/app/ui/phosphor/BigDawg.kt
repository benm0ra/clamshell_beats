// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.phosphor

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Big Dawg, direction C (locked on the PHOSPHOR 2 canvas, "BIG DAWG and the TOP SCREEN"): drawn on a finer
 * [DAWG_W] × [DAWG_H] stage in the same window. A shaded bulldog in his cap (scowl, rose ears, jowls, an
 * underbite with two fangs, the gold chain) behind a clean kit (solid shaded shells, edge-on cymbals, tripod stands)
 * that rests in embers and flashes hot on each hit. The kick's front head carries his paw print.
 *
 * Colour slots on this stage: 0 white (him), 1 gold (chain, badge, paw), 2 ember (the kit at rest),
 * 3 fire (a hit, his eyes when he's hyped).
 */
const val DAWG_W = 96
const val DAWG_H = 60

internal const val WHITE = 0
internal const val GOLD = 1
internal const val EMBER = 2
internal const val FIRE = 3

/** The art's levels are drawn as 0..1 "ink"; on screen a faint fill still needs to read, so it lifts. */
private fun ink(v: Float) = if (v <= 0f) 0f else 0.18f + 0.82f * v.coerceAtMost(1f)

private fun DotField.p(x: Float, y: Float, v: Float, s: Int = WHITE) = lift(x.roundToInt(), y.roundToInt(), ink(v), s)
private fun DotField.off(x: Float, y: Float) {
    val c = x.roundToInt(); val r = y.roundToInt()
    if (c in 0 until cols && r in 0 until rows) target[r * cols + c] = 0f
}
private fun DotField.seg(x0: Float, y0: Float, x1: Float, y1: Float, v: Float, s: Int = WHITE) {
    val n = max(abs(x1 - x0), abs(y1 - y0)).toInt() + 1
    for (k in 0..n) { val t = k / n.toFloat(); p(x0 + (x1 - x0) * t, y0 + (y1 - y0) * t, v, s) }
}
private fun inEll(x: Float, y: Float, cx: Float, cy: Float, rx: Float, ry: Float) =
    ((x - cx) / rx).let { it * it } + ((y - cy) / ry).let { it * it } <= 1f
/** An ellipse ring (≈1 dot thick), optionally filled at [fill] in [fillSlot]. */
private fun DotField.ell(cx: Float, cy: Float, rx: Float, ry: Float, v: Float, s: Int, fill: Float = 0f, fillSlot: Int = s) {
    if (rx <= 0f || ry <= 0f) return
    for (y in (cy - ry - 1).toInt()..(cy + ry + 1).toInt()) for (x in (cx - rx - 1).toInt()..(cx + rx + 1).toInt()) {
        val d = ((x - cx) / rx).let { it * it } + ((y - cy) / ry).let { it * it }
        val edge = abs(sqrt(d) - 1f) * minOf(rx, ry)
        if (edge < 0.55f) p(x.toFloat(), y.toFloat(), v, s) else if (fill > 0f && d < 1f) p(x.toFloat(), y.toFloat(), fill, fillSlot)
    }
}
private fun DotField.rectO(x: Int, y: Int, w: Int, h: Int, v: Float, s: Int) {
    for (j in 0 until h) for (i in 0 until w) if (i == 0 || i == w - 1 || j == 0 || j == h - 1) p((x + i).toFloat(), (y + j).toFloat(), v, s)
}

/** Each kit piece's light: 0 at rest, up to 1 on a hit; and whether the kit has it. */
internal class KitLight(val present: BooleanArray, val lit: FloatArray, val grow: FloatArray)

internal enum class Piece { KICK, SNARE, HAT, RACK, FLOOR, CRASH, RIDE, BELL, CLAP, ZAP, SHAKE }

/** Raw level, no lift: the kit's shading needs its low values to stay low. */
private fun DotField.q(x: Float, y: Float, v: Float, s: Int) = lift(x.roundToInt(), y.roundToInt(), v.coerceIn(0f, 1f), s)

/** A piece's colour and level: resting in embers, struck in fire as bright as the hit. */
private class Tone(val slot: Int, val l: Float, val hit: Boolean)
private fun KitLight.tone(pc: Piece): Tone {
    val lit = lit[pc.ordinal]
    return if (lit > 0.12f) Tone(FIRE, 0.7f + 0.3f * lit, true) else Tone(EMBER, 0.5f, false)
}

/** A stand with tripod feet, in a quiet steel grey so the kit's pieces carry the colour. */
private fun DotField.stand(x: Float, y0: Float, y1: Float, lv: Float = 0.22f) {
    var y = y0; while (y <= y1) { q(x, y, lv, WHITE); y += 1f }
    for (dx in intArrayOf(-3, -2, -1, 1, 2, 3)) q(x + dx, y1 + if (abs(dx) > 1) 1f else 0f, lv * 0.9f, WHITE)
}

/** A drum, side on: a solid shell darkening toward the floor, a bright batter head, lugs. */
private fun DotField.drum(k: KitLight, pc: Piece, cx: Float, top: Float, rx: Float, depth: Float, lugs: Int = 3) {
    val t0 = k.tone(pc); val c = t0.slot; val l = t0.l; val hit = t0.hit
    val ry = max(1.2f, rx * 0.26f)
    for (y in top.toInt()..(top + depth).toInt()) {
        val t = (y - top) / max(depth, 1f)
        for (x in (cx - rx).toInt()..(cx + rx).toInt()) {
            val edge = abs(x - cx) >= rx - 0.6f
            q(x.toFloat(), y.toFloat(), if (edge) l * 0.9f else if (hit) l * (0.55f - 0.3f * t) else l * (0.32f - 0.18f * t), c)
        }
    }
    ell(cx, top, rx, ry, minOf(1f, l + 0.25f), c, fill = if (hit) l * 0.7f else l * 0.45f)
    ell(cx, top + depth, rx, ry * 0.7f, l * 0.75f, c)
    for (i in 0 until lugs) q(cx - rx * 0.6f + i * (1.2f * rx / max(lugs - 1, 1)), top + depth * 0.45f, minOf(1f, l + 0.35f), c)
}

/** A cymbal edge on, slightly tilted, with its bell; a hit throws sparks. */
private fun DotField.cymbal(k: KitLight, pc: Piece, cx: Float, y: Float, rx: Float, standTo: Float, tilt: Float) {
    val t0 = k.tone(pc); val c = t0.slot; val l = t0.l
    for (x in (cx - rx).toInt()..(cx + rx).toInt()) {
        val f = 1f - ((x - cx) / rx).let { it * it }
        val yy = y + tilt * (x - cx)
        q(x.toFloat(), yy, (if (t0.hit) l + 0.2f else l) * (0.55f + 0.45f * f), c)
        if (f > 0.35f) q(x.toFloat(), yy + 1, l * 0.55f * f, c)
    }
    q(cx, y - 1, l + 0.45f, c); q(cx - 1, y - 1, l + 0.2f, c); q(cx + 1, y - 1, l + 0.2f, c)
    if (t0.hit) for (i in 0 until 7) {
        val a = -Math.PI.toFloat() * 0.15f - i * Math.PI.toFloat() * 0.12f
        q(cx + kotlin.math.cos(a) * (rx + 2), y + kotlin.math.sin(a) * 3.5f, 1f, FIRE)
    }
    stand(cx, y + 2, standTo)
}

/** The kit, back to front (the clean kit, resting in embers). Toms and the kick grow when tuned down ([KitLight.grow]). */
internal fun DotField.dawgKit(k: KitLight, hatOpen: Boolean) {
    for (x in 0 until DAWG_W step 2) q(x.toFloat(), 59f, 0.12f, WHITE)                          // the floor
    if (k.present[Piece.RIDE.ordinal]) cymbal(k, Piece.RIDE, 13f, 19f, 10f, 57f, 0.06f)
    if (k.present[Piece.CRASH.ordinal]) cymbal(k, Piece.CRASH, 84f, 15f, 9f, 57f, -0.07f)
    if (k.present[Piece.FLOOR.ordinal]) {
        drum(k, Piece.FLOOR, 15f, 42f, 8f + k.grow[Piece.FLOOR.ordinal], 9f)
        for (x in intArrayOf(9, 21)) for (y in 52..57) q(x.toFloat(), y.toFloat(), 0.22f, WHITE)
    }
    if (k.present[Piece.RACK.ordinal]) drum(k, Piece.RACK, 36f, 33f, 5.5f + 0.9f * k.grow[Piece.RACK.ordinal], 4.5f, lugs = 2)
    if (k.present[Piece.KICK.ordinal]) {
        // front on: a shaded head, a bright hoop, his paw print
        val t0 = k.tone(Piece.KICK); val c = t0.slot; val l = t0.l; val hit = t0.hit
        val g = 1.5f * k.grow[Piece.KICK.ordinal]
        val rx = 11.5f + g; val ry = 10f + g * 0.9f
        for (y in (47f - ry).toInt()..(47f + ry).toInt()) for (x in (48f - rx).toInt()..(48f + rx).toInt()) {
            val d2 = ((x - 48f) / rx).let { it * it } + ((y - 47f) / ry).let { it * it }
            if (d2 > 1f) continue
            val d = sqrt(d2)
            q(x.toFloat(), y.toFloat(), if (hit) l * (0.75f - 0.4f * d) else l * (0.35f - 0.2f * d), c)
        }
        ell(48f, 47f, rx, ry, minOf(1f, l + 0.35f), c); ell(48f, 47f, rx - 1.2f, ry - 1.1f, l * 0.5f, c)
        for ((j, row) in PAW.withIndex()) for ((i, ch) in row.withIndex())
            if (ch == '*') q(45f + i, 42f + j, if (hit) 1f else 0.85f, if (hit) FIRE else GOLD)
        seg(38f, 57f, 35f, 59f, l * 0.8f, c); seg(58f, 57f, 61f, 59f, l * 0.8f, c)              // spurs
    }
    if (k.present[Piece.SNARE.ordinal]) { drum(k, Piece.SNARE, 67f, 37f, 6.5f, 5f); stand(67f, 43f, 57f) }
    if (k.present[Piece.BELL.ordinal]) { val t0 = k.tone(Piece.BELL); rectO(58, 30, 4, 3, t0.l, t0.slot) }
    if (k.present[Piece.HAT.ordinal]) {
        val t0 = k.tone(Piece.HAT); val op = if (hatOpen) 2.5f else 1f
        val lv = if (t0.hit) t0.l + 0.2f else t0.l
        for (x in 77..91) {
            val f = 1f - ((x - 84.5f) / 7.5f).let { it * it }
            q(x.toFloat(), 30f, lv * (0.6f + 0.4f * f), t0.slot); q(x.toFloat(), 30f + op, lv * (0.6f + 0.4f * f), t0.slot)
        }
        stand(84f, 32f + op, 57f)
    }
    if (k.present[Piece.ZAP.ordinal]) { val t0 = k.tone(Piece.ZAP); rectO(89, 22, 6, 4, t0.l, t0.slot) }
    if (k.present[Piece.SHAKE.ordinal]) { val l = k.lit[Piece.SHAKE.ordinal]; rectO(76 + (if (l > 0.3f) 1 else 0), 22, 4, 3, if (l > 0.12f) 0.7f + 0.3f * l else 0.5f, if (l > 0.12f) FIRE else EMBER) }
    if (k.present[Piece.CLAP.ordinal]) {
        val l = k.lit[Piece.CLAP.ordinal]
        if (l > 0.05f) for (i in 0 until 8) { val a = i * Math.PI.toFloat() / 4f; q(72f + 6f * kotlin.math.cos(a), 22f + 4.5f * kotlin.math.sin(a), 0.4f + 0.6f * l, FIRE) }
    }
}

private val PAW = arrayOf(".*..*.", "*.**.*", "......", "..**..", ".****.", "******", ".****.")

/** His shoulders, behind the kit. */
internal fun DotField.dawgBody(y0: Float) {
    val cx = 48f; val cy = y0 + 46f
    for (y in (y0 + 30).toInt() until DAWG_H) for (x in 24..72) {
        val xf = x.toFloat(); val yf = y.toFloat()
        if (!inEll(xf, yf, cx, cy, 23f, 15f)) continue
        val edge = !(inEll(xf - 1, yf, cx, cy, 23f, 15f) && inEll(xf + 1, yf, cx, cy, 23f, 15f) && inEll(xf, yf - 1, cx, cy, 23f, 15f))
        p(xf, yf, if (edge) 0.5f else 0.05f)
    }
}

/**
 * His head, top at [y0]: [eyes] is the eyes' slot (WHITE, or FIRE when he's hyped), [blink] shuts them,
 * [mouth] opens his jaw (the kick).
 */
internal fun DotField.dawgHead(y0: Float, eyes: Int, blink: Boolean, mouth: Boolean) {
    val cx = 48f
    fun hd(x: Float, y: Float) = inEll(x, y, cx, y0 + 18f, 15.5f, 12.2f) || inEll(x, y, cx, y0 + 24.5f, 18.5f, 7f)
    fun cp(x: Float, y: Float) = inEll(x, y, cx, y0 + 11f, 14.2f, 9.4f) && y <= y0 + 10f
    for (y in 0 until 45) for (x in 20 until 76) {
        val xf = x.toFloat(); val yf = y.toFloat()
        if (cp(xf, yf)) {
            val e = !(cp(xf - 1, yf) && cp(xf + 1, yf) && cp(xf, yf - 1))
            val seam = abs(xf - cx) < 1f && yf > y0 + 2f
            p(xf, yf, if (e) 0.92f else if (seam) 0.5f else 0.3f + 0.2f * ((cx - xf) / 14f))
        } else if (hd(xf, yf)) {
            val e = !(hd(xf - 1, yf) && hd(xf + 1, yf) && hd(xf, yf + 1) && hd(xf, yf - 1))
            val light = max(0f, ((cx - 5f) - xf) / 20f + (y0 + 13f - yf) / 20f)
            p(xf, yf, if (e) 0.85f else 0.06f + 0.26f * light)
        }
    }
    seg(cx - 17, y0 + 10, cx + 17, y0 + 10, 1f, FIRE); seg(cx - 15, y0 + 11, cx + 15, y0 + 11, 0.55f)        // the brim and its shadow
    // Three-point crown stitched onto the cap.
    seg(cx - 3, y0 + 8, cx + 3, y0 + 8, 1f, GOLD)
    for (dx in -3..3) {
        p(cx + dx, y0 + 6f, 1f, GOLD)
        if (dx == 0 || abs(dx) == 3) p(cx + dx, y0 + 5f, 1f, GOLD)
    }
    p(cx, y0 + 4f, 1f, GOLD)
    for (s in intArrayOf(-1, 1)) {
        for ((ex, ey) in listOf(16 to 12, 17 to 13, 18 to 14, 17 to 14, 16 to 13, 18 to 15)) p(cx + s * ex, y0 + ey, 0.75f)  // rose ears
        seg(cx + s * 11, y0 + 13.5f, cx + s * 4, y0 + 15.5f, 1f)                                       // the scowl
        seg(cx + s * 10, y0 + 14.5f, cx + s * 5, y0 + 16f, 0.4f)
        for (dx in 6..8) off(cx + s * dx, y0 + 16.5f)
        if (blink) { for (dx in 5..8) p(cx + s * dx, y0 + 17.5f, 0.45f) }
        else { p(cx + s * 7, y0 + 17, 1f, eyes); p(cx + s * 6, y0 + 17, 1f, eyes); p(cx + s * 7, y0 + 18, 0.6f, eyes) }
        seg(cx + s * 2, y0 + 12.5f, cx + s * 3, y0 + 14, 0.35f)                                          // a forehead wrinkle
    }
    for ((y, w) in listOf(19 to 2, 20 to 4, 21 to 4, 22 to 3)) for (x in -w..w) p(cx + x, y0 + y, 1f)     // the nose
    off(cx - 2, y0 + 22); off(cx + 2, y0 + 22)                                                               // nostrils
    seg(cx, y0 + 23, cx, y0 + 25, 0.7f)
    for (s in intArrayOf(-1, 1)) {                                                                           // jowls
        seg(cx, y0 + 25, cx + s * 4, y0 + 26.5f, 0.9f); seg(cx + s * 4, y0 + 26.5f, cx + s * 9, y0 + 25.5f, 0.9f)
        seg(cx + s * 9, y0 + 25.5f, cx + s * 11, y0 + 27.5f, 0.6f)
        for (x in 1..8) p(cx + s * x, y0 + 26 - (if (x < 4) 0f else 0.5f), 0.2f)
    }
    val jaw = y0 + 29.5f + (if (mouth) 1f else 0f)
    if (mouth) {
        for (x in -5..5) { var y = y0 + 27; while (y < jaw) { off(cx + x, y); y += 1f } }
        for (x in -4..4) p(cx + x, y0 + 28, 0.5f, EMBER)
    }
    seg(cx - 6, jaw, cx + 6, jaw, 0.95f); seg(cx - 7, jaw - 1, cx - 6, jaw, 0.7f); seg(cx + 7, jaw - 1, cx + 6, jaw, 0.7f)  // the underbite
    for (s in intArrayOf(-1, 1)) { p(cx + s * 4, jaw - 1, 1f); p(cx + s * 4, jaw - 2, 1f) }                   // two fangs
    for ((i, x) in (-12..12).withIndex()) {                                                                  // the chain and its medallion
        val y = y0 + 32 + (if (abs(x) < 8) 1 else 0) + (if (abs(x) < 4) 1 else 0)
        p(cx + x, y, if (i % 2 == 1) 1f else 0.55f, GOLD)
    }
    for ((dx, dy) in listOf(0 to 35, -1 to 36, 1 to 36, 0 to 37)) p(cx + dx, y0 + dy, 1f, GOLD)
}

/** A forearm from his shoulder to a paw at (x, y), with the stick past it. */
internal fun DotField.dawgArm(left: Boolean, y0: Float, x: Float, y: Float) {
    val sx = if (left) 28f else 68f; val sy = 38f + y0; val tx = if (left) -5f else 5f
    seg(sx, sy, x, y, 0.5f); seg(sx, sy + 1, x, y + 1, 0.3f)
    rectO(x.roundToInt() - 2, y.roundToInt() - 1, 4, 3, 0.95f, WHITE)
    seg(x, y - 1, x + tx, y - 6, 0.85f)
}

/** Where a paw goes to strike each piece on this stage. */
internal fun pieceAt(pc: Piece, restX: Float, restY: Float): Pair<Float, Float> = when (pc) {
    Piece.SNARE -> 66f to 36f; Piece.HAT -> 84f to 29f; Piece.RACK -> 35f to 33f; Piece.FLOOR -> 18f to 40f
    Piece.CRASH -> 83f to 15f; Piece.RIDE -> 14f to 19f; Piece.BELL -> 60f to 30f; Piece.CLAP -> 72f to 22f
    Piece.ZAP -> 91f to 22f; Piece.SHAKE -> 78f to 22f; Piece.KICK -> restX to restY
}
