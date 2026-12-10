// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.phosphor

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Big Dawg, direction C (locked on the PHOSPHOR 2 canvas, "BIG DAWG and the TOP SCREEN"): drawn on a finer
 * [DAWG_W] × [DAWG_H] stage in the same window. A shaded bulldog in his cap (scowl, rose ears, jowls, an
 * underbite with two fangs, the gold chain) behind a kit drawn in dots, which rests as deep-fire embers and
 * flashes hot on each hit. The kick's front head carries his paw print.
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

/** A piece at rest is a dim ember; struck, it lights fire, as bright as the hit. */
private fun KitLight.tone(pc: Piece, rest: Float = 0.36f): Pair<Float, Int> {
    val l = lit[pc.ordinal]
    return if (l > 0.12f) (0.45f + 0.55f * l) to FIRE else (rest * 1.25f).coerceAtMost(1f) to EMBER
}

private fun DotField.stand(x: Float, y0: Float, y1: Float, v: Float = 0.28f) {
    var y = y0
    while (y <= y1) { p(x, y, v * 1.25f, EMBER); p(x + 1, y + 1, v * 0.75f, EMBER); y += 2f }
}

private fun DotField.drum(k: KitLight, pc: Piece, cx: Float, top: Float, rx: Float, depth: Float) {
    val (v, s) = k.tone(pc); val hit = s == FIRE
    val ry = rx * 0.28f
    ell(cx, top, rx, ry, v, s, fill = if (hit) 0.5f else 0.05f)
    var y = top + 1
    while (y < top + depth) {
        p(cx - rx, y, v * 0.85f, s); p(cx + rx, y, v * 0.85f, s)
        if ((y - top).toInt() % 3 == 0) { var x = cx - rx + 2; while (x < cx + rx - 1) { p(x, y, v * 0.35f, s); x += 3f } }
        y += 1f
    }
    ell(cx, top + depth, rx, ry * 0.8f, v * 0.55f, s)
}

private fun DotField.cymbal(k: KitLight, pc: Piece, cx: Float, y: Float, rx: Float, standTo: Float) {
    val (v, s) = k.tone(pc); val hit = s == FIRE
    ell(cx, y, rx, 1.6f, v, s, fill = if (hit) 0.6f else 0.15f)
    p(cx, y - 2, (v + 0.3f).coerceAtMost(1f), s)
    if (hit) for ((dx, dy) in listOf(-rx * 0.6f to -3f, rx * 0.6f to -3f, 0f to -4f, -rx - 2f to 0f, rx + 2f to 0f)) p(cx + dx, y + dy, 1f, FIRE)
    stand(cx, y + 2, standTo)
}

/** The kit, back to front. Toms and the kick grow when they're tuned down ([KitLight.grow]). */
internal fun DotField.dawgKit(k: KitLight, hatOpen: Boolean) {
    for (x in 0 until DAWG_W step 2) p(x.toFloat(), 59f, 0.13f, EMBER)                        // the floor
    if (k.present[Piece.RIDE.ordinal]) cymbal(k, Piece.RIDE, 13f, 20f, 9f, 40f)
    if (k.present[Piece.CRASH.ordinal]) cymbal(k, Piece.CRASH, 83f, 16f, 9.5f, 26f)
    if (k.present[Piece.FLOOR.ordinal]) { drum(k, Piece.FLOOR, 15f, 41f, 8.5f + k.grow[Piece.FLOOR.ordinal], 8f); stand(9f, 51f, 58f); stand(20f, 51f, 58f) }
    if (k.present[Piece.RACK.ordinal]) drum(k, Piece.RACK, 35f, 34f, 5.8f + 0.9f * k.grow[Piece.RACK.ordinal], 4.5f)
    if (k.present[Piece.KICK.ordinal]) {
        val (v, s) = k.tone(Piece.KICK); val hit = s == FIRE
        val g = 1.5f * k.grow[Piece.KICK.ordinal]
        ell(48f, 47f, 11f + g, 9.6f + g * 0.9f, v, s, fill = if (hit) 0.5f else 0.05f)
        ell(48f, 47f, 8.6f + g, 7.4f + g * 0.9f, v * 0.5f, s)
        // his paw print on the front head: gold at rest, fire when it's struck
        for ((j, row) in PAW.withIndex()) for ((i, ch) in row.withIndex())
            if (ch == '*') p(45f + i, 42f + j, if (hit) 1f else 0.8f, if (hit) FIRE else GOLD)
        p(39f, 57f, 0.3f, EMBER); p(57f, 57f, 0.3f, EMBER)
    }
    if (k.present[Piece.SNARE.ordinal]) { drum(k, Piece.SNARE, 68f, 38f, 6.8f, 4.5f); stand(68f, 44f, 58f) }
    if (k.present[Piece.BELL.ordinal]) { val (v, s) = k.tone(Piece.BELL); rectO(58, 30, 4, 3, v, s) }
    if (k.present[Piece.HAT.ordinal]) {
        val (v, s) = k.tone(Piece.HAT); val op = if (hatOpen) 3f else 1f
        ell(84f, 31f, 7f, 1.2f, v, s); ell(84f, 31f + op, 7f, 1.2f, v, s); stand(84f, 33f + op, 58f)
    }
    if (k.present[Piece.ZAP.ordinal]) { val (v, s) = k.tone(Piece.ZAP); rectO(89, 22, 6, 4, v, s) }
    if (k.present[Piece.SHAKE.ordinal]) { val l = k.lit[Piece.SHAKE.ordinal]; rectO(76 + (if (l > 0.3f) 1 else 0), 22, 4, 3, if (l > 0.12f) 0.45f + 0.55f * l else 0.45f, if (l > 0.12f) FIRE else EMBER) }
    if (k.present[Piece.CLAP.ordinal]) {
        val l = k.lit[Piece.CLAP.ordinal]
        if (l > 0.05f) for (i in 0 until 8) { val a = i * Math.PI.toFloat() / 4f; p(72f + 6f * kotlin.math.cos(a), 22f + 4.5f * kotlin.math.sin(a), 0.4f + 0.6f * l, FIRE) }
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
    seg(cx - 17, y0 + 10, cx + 17, y0 + 10, 1f); seg(cx - 15, y0 + 11, cx + 15, y0 + 11, 0.55f)        // the brim and its shadow
    for ((dx, dy) in listOf(0 to 4, -1 to 5, 1 to 5, 0 to 6, -1 to 3, 1 to 3)) p(cx + dx, y0 + dy, 1f, GOLD)  // cap badge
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
    Piece.SNARE -> 67f to 37f; Piece.HAT -> 84f to 30f; Piece.RACK -> 35f to 33f; Piece.FLOOR -> 18f to 40f
    Piece.CRASH -> 83f to 15f; Piece.RIDE -> 14f to 19f; Piece.BELL -> 60f to 30f; Piece.CLAP -> 72f to 22f
    Piece.ZAP -> 91f to 22f; Piece.SHAKE -> 78f to 22f; Piece.KICK -> restX to restY
}
