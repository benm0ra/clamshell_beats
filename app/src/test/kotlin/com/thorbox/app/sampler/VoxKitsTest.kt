// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.sampler

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class VoxKitsTest {
    /** Total samples (the last page's granule position) and sample rate (the Vorbis identification header) of an Ogg Vorbis file. */
    private fun oggInfo(f: File): Pair<Long, Int> {
        val b = f.readBytes()
        assertEquals("OggS", String(b, 0, 4, Charsets.US_ASCII), "${f.name} is an Ogg file")
        val id = String(b, 0, minOf(b.size, 200), Charsets.ISO_8859_1).indexOf("\u0001vorbis")
        assertTrue(id > 0, "${f.name} is Vorbis")
        fun le(at: Int, n: Int) = (0 until n).fold(0L) { acc, k -> acc or ((b[at + k].toLong() and 0xFF) shl (8 * k)) }
        val rate = le(id + 12, 4).toInt()                           // 0x01 "vorbis", version (4), channels (1), rate (4)
        val last = String(b, Charsets.ISO_8859_1).lastIndexOf("OggS")
        return le(last + 6, 8) to rate
    }

    @Test fun twoKitsOfSixteenLines() {
        assertEquals(2, VoxKits.all.size)
        for (k in VoxKits.all) {
            assertEquals(16, k.labels.size, k.id)
            assertEquals(k.labels.size, k.regionList().size)
            assertEquals(k, VoxKits.byId(k.id))
        }
    }

    @Test fun regionsAreInOrderAndInsideTheirFile() {
        for (k in VoxKits.all) {
            val f = File("src/main/assets/${k.asset}")
            assertTrue(f.isFile, "${k.asset} ships with the app")
            val (total, rate) = oggInfo(f)
            assertEquals(44100, rate, "${k.id} is 44.1 kHz")
            var prevEnd = 0L
            for ((i, r) in k.regionList().withIndex()) {
                assertTrue(r.start >= prevEnd && r.end > r.start, "${k.id} pad ${i + 1} starts after the last one ends")
                val secs = r.length / 44100.0
                assertTrue(secs in 0.15..2.5, "${k.id} pad ${i + 1} (${k.labels[i]}) is ${secs}s, a vocal line")
                prevEnd = r.end
            }
            assertTrue(prevEnd <= total, "${k.id}: the last pad ends inside the file ($prevEnd of $total frames)")
        }
    }

    @Test fun theLicenseShipsWithTheKits() {
        val lic = File("src/main/assets/vox/LICENSE.txt").readText()
        assertTrue("https://elevenlabs.io/terms-of-use" in lic)
        assertTrue("not public domain" in lic)
    }
}
