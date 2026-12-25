// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.phosphor

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * What a dot picture draws on: a grid of cells you light. [DotField] is the real one; tests use a plain array. A picture
 * written against this is a pure function, so it can be checked (and looked at) without a device.
 */
interface DotSink {
    val cols: Int
    val rows: Int
    /** Raise cell (c, r) to at least [v] in colour [colorSlot]. */
    fun lift(c: Int, r: Int, v: Float, colorSlot: Int = 0)
}

/** A vertical run from [ya] to [yb], [thick] dots tall at least; its ends fade by how much of the last dot they cover. */
fun DotSink.vrun(c: Int, ya: Float, yb: Float, thick: Float, v: Float, slot: Int) {
    val lo = min(ya, yb) - thick / 2f; val hi = max(ya, yb) + thick / 2f
    for (r in max(0, floor(lo + 0.5f).toInt())..min(rows - 1, floor(hi + 0.5f).toInt())) {
        val cover = (min(r + 0.5f, hi) - max(r - 0.5f, lo)).coerceIn(0f, 1f)
        if (cover > 0.04f) lift(c, r, v * cover, slot)
    }
}

/** A curve across columns [c0]..[c1]: [y] gives its height (in rows) at a column, [slot] its colour there. */
inline fun DotSink.trace(c0: Int, c1: Int, thick: Float, v: Float, slot: (Int) -> Int, y: (Int) -> Float) {
    var last = y(c0)
    for (c in c0..c1) {
        val now = y(c)
        val mid = (last + now) / 2f                       // each column covers its own half of the step, so a cliff is one line
        vrun(c, if (c == c0) now else mid, now, thick, v, slot(c))
        if (c > c0) vrun(c - 1, last, mid, thick, v, slot(c - 1))
        last = now
    }
}

/** A dotted line: every [every]th cell. */
fun DotSink.dotsAcross(r: Int, c0: Int, c1: Int, v: Float, slot: Int = 0, every: Int = 3) { var c = c0; while (c <= c1) { lift(c, r, v, slot); c += every } }
fun DotSink.dotsDown(c: Int, r0: Int, r1: Int, v: Float, slot: Int = 0, every: Int = 3) { var r = r0; while (r <= r1) { lift(c, r, v, slot); r += every } }

/** A round blob of radius [rad] dots with a soft edge. */
fun DotSink.blob(x: Float, y: Float, rad: Float, v: Float, slot: Int) {
    for (r in floor(y - rad - 1f).toInt()..floor(y + rad + 2f).toInt()) for (c in floor(x - rad - 1f).toInt()..floor(x + rad + 2f).toInt()) {
        val d = kotlin.math.sqrt((c - x) * (c - x) + (r - y) * (r - y))
        val k = (rad + 0.5f - d).coerceIn(0f, 1f)
        if (k > 0.04f) lift(c, r, v * k, slot)
    }
}
