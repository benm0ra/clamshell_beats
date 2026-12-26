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
        repair(44100).let { assertEquals(360_000L, it.frames); assertEquals(48000, it.rate, "the header's own rate counts") }
        assertEquals(360_000 * 4, size(40)); assertEquals((0 until 360_000).toList(), ints())
    }

    private fun repair(rate: Int) = RandomAccessFile(f, "rw").channel.use { WavStream.repair(it, it, rate) }

    @Test fun aDamagedHeaderIsWrittenAgain() {
        val r = Ring(0); val w = wav(); val t = TapeReader(0, { r.pos }, r::copy) { w.append(it) }
        r.pos += 100_000; t.drain(); w.close()
        val good = f.readBytes()
        RandomAccessFile(f, "rw").use { it.seek(24); it.writeInt(0) }                    // the rate reads 0
        repair(48000).let { assertEquals(100_000L, it.frames); assertEquals(48000, it.rate) }
        assertTrue(good.contentEquals(f.readBytes()), "whole again, sound and all")
        RandomAccessFile(f, "rw").use { it.write(ByteArray(44)) }                        // nothing of it left
        repair(48000); assertTrue(good.contentEquals(f.readBytes()))
    }

    @Test fun aFileWithNoSoundIsLeftAlone() {
        wav().close(); assertEquals(0L, repair(48000).frames); assertEquals(44L, f.length())
        f.writeBytes(ByteArray(0)); assertEquals(0L, repair(48000).frames); assertEquals(0L, f.length())
    }

    @Test fun forcingItToTheDiskChangesNothing() {
        val r = Ring(0); val w = wav(); val t = TapeReader(0, { r.pos }, r::copy) { w.append(it) }
        w.sync(); r.pos += 300_000; t.drain(); w.sync(); w.sync(); r.pos += 10; t.drain(); w.close()
        assertEquals((0 until 300_010).toList(), ints())
    }

    /** A disk that only counts. */
    private class Counting : java.nio.channels.FileChannel() {
        var end = 0L
        override fun write(src: ByteBuffer, position: Long): Int { val n = src.remaining(); src.position(src.limit()); end = maxOf(end, position + n); return n }
        override fun truncate(size: Long) = this.also { end = minOf(end, size) }
        override fun size() = end
        override fun force(metaData: Boolean) {}
        override fun implCloseChannel() {}
        override fun read(dst: ByteBuffer) = throw UnsupportedOperationException()
        override fun read(dsts: Array<out ByteBuffer>, offset: Int, length: Int) = throw UnsupportedOperationException()
        override fun read(dst: ByteBuffer, position: Long) = throw UnsupportedOperationException()
        override fun write(src: ByteBuffer) = throw UnsupportedOperationException()
        override fun write(srcs: Array<out ByteBuffer>, offset: Int, length: Int) = throw UnsupportedOperationException()
        override fun position() = throw UnsupportedOperationException()
        override fun position(newPosition: Long) = throw UnsupportedOperationException()
        override fun transferTo(position: Long, count: Long, target: java.nio.channels.WritableByteChannel) = throw UnsupportedOperationException()
        override fun transferFrom(src: java.nio.channels.ReadableByteChannel, position: Long, count: Long) = throw UnsupportedOperationException()
        override fun map(mode: MapMode, position: Long, size: Long) = throw UnsupportedOperationException()
        override fun lock(position: Long, size: Long, shared: Boolean) = throw UnsupportedOperationException()
        override fun tryLock(position: Long, size: Long, shared: Boolean) = throw UnsupportedOperationException()
    }

    @Test fun aFullFileStaysUnderTwoGigabytesHoweverLateTheDrain() {
        val disk = Counting(); val w = WavStream(disk, 48000); var pos = 0L
        val t = TapeReader(0, { pos }, { _, _ -> true }) { w.append(it) }
        while (!w.full) { pos += minOf(48_000L, WavStream.MAX_FRAMES - 1 - w.frames).coerceAtLeast(1); t.drain()
            if (w.frames == WavStream.MAX_FRAMES - 1) break }
        assertTrue(!w.full)                                                              // the worst case: one frame short of it,
        repeat(2) { pos += TapeReader.RING - 1; assertTrue(t.drain()) }                  // then a late look, and KEEP's own just after
        assertTrue(w.full); w.close()
        assertTrue(disk.end <= Int.MAX_VALUE, "${disk.end} bytes"); assertEquals(0L, t.lost)
        assertTrue(WavStream.MAX_FRAMES / 48000 > 3 * 3600, "still about three hours")
    }

    @Test fun theFirstMinutesOfALongRecording() {
        val out = File.createTempFile("first", ".wav")
        try {
            val w = WavStream(RandomAccessFile(f, "rw").channel, 8000)
            val r = Ring(0); val t = TapeReader(0, { r.pos }, r::copy) { w.append(it) }
            r.pos += 8000L * 70; t.drain(); w.close()
            var made = false
            fun first(s: Int) = RandomAccessFile(f, "r").channel.use { c -> WavStream.firstPart(c, s) { made = true; java.io.FileOutputStream(out).channel } }
            assertEquals(0.0, first(70)); assertTrue(!made, "no copy of what isn't longer")
            assertEquals(70.0, first(60))
            val b = out.readBytes(); val h = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(44 + 60 * 8000 * 4, b.size); assertEquals(b.size - 8, h.getInt(4)); assertEquals(b.size - 44, h.getInt(40)); assertEquals(8000, h.getInt(24))
            assertTrue(b.copyOfRange(44, b.size).contentEquals(f.readBytes().copyOfRange(44, b.size)))
            RandomAccessFile(f, "rw").use { it.write(ByteArray(44)) }; assertEquals(0.0, first(60))      // not one of ours: the sampler reads it itself
        } finally { out.delete() }
    }
}
