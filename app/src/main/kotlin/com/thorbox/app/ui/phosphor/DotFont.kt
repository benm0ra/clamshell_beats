// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.phosphor

/**
 * The 5 × 7 matrix font for live readouts (BPM, position, values). Drawn by a [DotField], so a changed
 * digit cross-fades dot by dot like everything else. Built in: no font file, no licence.
 */
object DotFont {
    const val H = 7
    private val G: Map<Char, Array<String>> = mapOf(
        '0' to arrayOf("01110", "10001", "10011", "10101", "11001", "10001", "01110"),
        '1' to arrayOf("00100", "01100", "00100", "00100", "00100", "00100", "01110"),
        '2' to arrayOf("01110", "10001", "00001", "00010", "00100", "01000", "11111"),
        '3' to arrayOf("11110", "00001", "00001", "01110", "00001", "00001", "11110"),
        '4' to arrayOf("00010", "00110", "01010", "10010", "11111", "00010", "00010"),
        '5' to arrayOf("11111", "10000", "11110", "00001", "00001", "10001", "01110"),
        '6' to arrayOf("00110", "01000", "10000", "11110", "10001", "10001", "01110"),
        '7' to arrayOf("11111", "00001", "00010", "00100", "01000", "01000", "01000"),
        '8' to arrayOf("01110", "10001", "10001", "01110", "10001", "10001", "01110"),
        '9' to arrayOf("01110", "10001", "10001", "01111", "00001", "00010", "01100"),
        '.' to arrayOf("0", "0", "0", "0", "0", "0", "1"),
        ':' to arrayOf("0", "0", "1", "0", "0", "1", "0"),
        '-' to arrayOf("000", "000", "000", "111", "000", "000", "000"),
        '+' to arrayOf("00000", "00100", "00100", "11111", "00100", "00100", "00000"),
        ' ' to arrayOf("00", "00", "00", "00", "00", "00", "00"),
        '>' to arrayOf("10000", "11000", "11100", "11110", "11100", "11000", "10000"),   // play
        '#' to arrayOf("00000", "11111", "11111", "11111", "11111", "11111", "00000"),   // stop
    )

    fun glyph(c: Char): Array<String> = G[c] ?: G.getValue(' ')

    /** Columns [text] needs (glyphs plus one blank column between them). */
    fun width(text: String): Int = if (text.isEmpty()) 0 else text.sumOf { glyph(it)[0].length } + text.length - 1

    /** Write [text] into [f] with its top-left cell at (c0, r0). Returns the column after the last glyph. */
    fun write(f: DotField, text: String, c0: Int, r0: Int, v: Float = 1f, colorSlot: Int = 0): Int {
        var x = c0
        for (ch in text) {
            val g = glyph(ch)
            for (r in g.indices) { val row = g[r]; for (c in row.indices) if (row[c] == '1') f.lift(x + c, r0 + r, v, colorSlot) }
            x += g[0].length + 1
        }
        return x
    }
}
