// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.take

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WavStreamTest {
    private val f = File.createTempFile("set", ".wav")
    @AfterTest fun clean() { f.delete() }

    /** A ring like the engine's: frame i holds the number i. */
    private class Ring(var pos: Long) {
        var start = pos; var open = true
        fun copy(end: Long, into: ByteBuffer): Boolean {
            val n = into.capacity() / 4
            if (!open || end > pos || end - n < start || end - n < pos - TapeReader.RING) return false
            into.order(ByteOrder.LITTLE_ENDIAN); for (i in 0 until n) into.putInt(4 * i, (end - n + i).toInt())
            return true
        }
        /** The audio device changed. */
        fun restart() { pos += TapeReader.RING; start = pos }
    }
    private fun ints(): List<Int> = ByteBuffer.wrap(f.readBytes()).order(ByteOrder.LITTLE_ENDIAN).let { b -> b.position(44); List(b.remaining() / 4) { b.int } }
    private fun size(at: Int) = ByteBuffer.wrap(f.readBytes()).order(ByteOrder.LITTLE_ENDIAN).getInt(at)
    private fun wav() = WavStream(RandomAccessFile(f, "rw").channel, 48000)

    @Test fun everyFrameOnceAndInOrder() {
        val r = Ring(1000); val w = wav()
        val t = TapeReader(1000, { r.pos }, r::copy) { w.append(it) }
        for (n in listOf(1, 17, 16384, 16385, 100_000, 0, 5)) { r.pos += n; assertTrue(t.drain()) }
        w.close()
        assertEquals((1000 until r.pos.toInt()).toList(), ints())
        assertEquals(f.length().toInt() - 8, size(4)); assertEquals(f.length().toInt() - 44, size(40)); assertEquals(48000, size(24))
    }

    @Test fun aClosedStreamWaitsAndANewOneGoesOn() {
        val r = Ring(0); val w = wav()
        val t = TapeReader(0, { r.pos }, r::copy) { w.append(it) }
        r.pos += 500; r.open = false
        assertTrue(!t.drain()); r.open = true; assertTrue(t.drain())                   // nothing lost by asking too early
        r.restart(); r.pos += 300; assertTrue(t.drain()); assertEquals(1, t.breaks); assertEquals(300L, t.lost)
        val from = r.pos; r.pos += 200; t.drain(); w.close()
        assertEquals((0 until 500).toList() + (from.toInt() until r.pos.toInt()).toList(), ints())
    }

    @Test fun aFileCutOffIsStillAWav() {
        val r = Ring(0); val w = wav(); val t = TapeReader(0, { r.pos }, r::copy) { w.append(it) }
        repeat(30) { r.pos += 12_000; t.drain() }                                      // 7.5 s, never closed
        assertTrue(size(40) >= 5 * 48000 * 4 - 48000, "the header was brought up to date on the way")
        f.appendBytes(byteArrayOf(1, 2, 3))                                             // and cut in the middle of a frame
        RandomAccessFile(f, "rw").channel.use { assertEquals(360_000L, WavStream.repair(it)) }
        assertEquals(360_000 * 4, size(40)); assertEquals((0 until 360_000).toList(), ints())
    }
}
