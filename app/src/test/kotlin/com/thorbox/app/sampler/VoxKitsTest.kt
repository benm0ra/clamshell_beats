// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.sampler

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class VoxKitsTest {
    /** Total samples and sample rate from a FLAC's STREAMINFO block. */
    private fun flacInfo(f: File): Pair<Long, Int> {
        val b = f.readBytes()
        assertEquals("fLaC", String(b, 0, 4, Charsets.US_ASCII), "${f.name} is a FLAC")
        val si = 8                                                  // "fLaC" + the block header
        fun u(i: Int) = b[si + i].toLong() and 0xFF
        val rate = ((u(10) shl 12) or (u(11) shl 4) or (u(12) shr 4)).toInt()
        val total = ((u(13) and 0x0F) shl 32) or (u(14) shl 24) or (u(15) shl 16) or (u(16) shl 8) or u(17)
        return total to rate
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
            val (total, rate) = flacInfo(f)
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
        assertTrue("CC0" in lic)
    }
}
