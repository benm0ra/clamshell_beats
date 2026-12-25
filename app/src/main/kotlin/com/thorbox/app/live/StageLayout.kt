// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.live

/*
 * Where things go on LIVE while SCRATCH is open, as plain sums (no Android, so StageLayoutTest checks them): the
 * record between the stage's two numbers, and DROP and BUILD beside the record on the deck.
 */

/**
 * The stage's middle: the dots between the playing pattern's number (left) and the count (right). Widths are in dots, and
 * a number's own width is at scale 1 (DotFont.width).
 */
internal object StageMiddle {
    /** The stage's margin, and the black between a number and what's next to it. */
    const val EDGE = 2
    const val GAP = 3
    /** The narrowest record that still reads as one; under it there's none, and the stage is as it always was. */
    const val LEAST = 16
    /** With less than this between the numbers, they give up a size (but never go under 3 dots a stroke for it). */
    const val WANT = 30
    /** A count can have two digits: room is kept for them, so the numbers don't change size while it runs down. */
    private const val COUNT = 11

    /** The record takes the dots [from] until [to]; the next pattern's number starts at [nextAt], [nextScale] dots a stroke (0: no room). */
    class Slot(val from: Int, val to: Int, val nextAt: Int = 0, val nextScale: Int = 0)

    /** The size of the two numbers: [k], or less where the record would have no room. */
    fun scale(cols: Int, k: Int, number: Int): Int {
        var s = k
        while (s > 3 && cols - 2 * (EDGE + GAP) - (number + COUNT) * s < WANT) s--
        return s
    }

    /** Between a [number] and a [count] drawn at [k] (0: no count), beside the [next] number (0: nothing waits). Null: no room for a record. */
    fun slot(cols: Int, k: Int, number: Int, count: Int, next: Int): Slot? {
        val from = EDGE + number * k + GAP
        val to = cols - EDGE - if (count > 0) count * k + GAP else 0
        if (next > 0) for (s in k - 1 downTo 1) {
            val at = to - next * s
            if (at - GAP - from >= LEAST + GAP) return Slot(from, at - GAP, at, s)
        }
        return if (to - from >= LEAST) Slot(from, to) else null
    }
}

/**
 * DROP and BUILD on LIVE's SCRATCH page: they take what the round record leaves free of its box, a [column] at its side or a row under
 * it, [size] dp wide or tall. The record is [record] dp across.
 */
internal class MovesRoom(val column: Boolean, val size: Float, val record: Float) {
    companion object {
        /** The least a key gets: BUILD's word at 12 sp, and a thumb. */
        const val KEY_W = 56f
        const val KEY_H = 48f
        const val GAP = 8f
        /** The record never shrinks under this for them. */
        const val LEAST_RECORD = 140f

        /** For a box of [w] × [h] dp. Null: no room for keys you could hit. */
        fun of(w: Float, h: Float): MovesRoom? {
            val beside = minOf(h, w - KEY_W - GAP); val above = minOf(w, h - KEY_H - GAP)
            val column = beside >= above
            val record = maxOf(beside, above)
            if (record < LEAST_RECORD) return null
            val spare = (if (column) w else h) - record - GAP
            return MovesRoom(column, spare.coerceAtMost(if (column) 200f else 96f), record)
        }
    }
}
