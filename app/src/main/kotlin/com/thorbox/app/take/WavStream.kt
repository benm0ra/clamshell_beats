// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.take

import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/**
 * A 16-bit stereo WAV that grows while you play. The sizes in its header are brought up to date every few seconds, so a
 * file the app never got to close is still a good WAV up to there, and [repair] finds the rest.
 */
class WavStream(private val ch: FileChannel, val rate: Int) : Closeable {
    var frames = 0L; private set
    private var told = 0L
    @Volatile private var due = false
    /** Time for the next file (just under 2 GB, about three hours: past that, players and editors give up). */
    val full get() = frames >= MAX_FRAMES

    init { ch.truncate(0); header(ch, rate) }

    /** [pcm]: left, right, left … in little-endian 16-bit, whole frames. */
    fun append(pcm: ByteBuffer) {
        val n = pcm.remaining() / FRAME
        var at = HEAD + frames * FRAME
        while (pcm.hasRemaining()) at += ch.write(pcm, at)
        frames += n
        if (frames - told >= rate * 5L) tell()
    }

    private fun tell() { sizes(ch, frames * FRAME); told = frames; due = true }

    /**
     * After the header was brought up to date: put it all on the disk itself, where a dead battery can't take it. That can
     * take a while, so it's for a thread that nothing waits for; [append] goes on meanwhile.
     */
    fun sync() { if (due) { due = false; ch.force(false) } }
    override fun close() { try { tell(); ch.force(true) } finally { ch.close() } }

    companion object {
        const val HEAD = 44
        const val FRAME = 4
        /** What the engine asks every device for. */
        const val USUAL_RATE = 48000
        /** [full] is looked at between drains, and a late one brings up to a whole ring (8 MB): room for four of them. */
        const val MAX_FRAMES = Int.MAX_VALUE.toLong() / FRAME - 4 * TapeReader.RING

        private fun header(ch: FileChannel, rate: Int) {
            val h = ByteBuffer.allocate(HEAD).order(ByteOrder.LITTLE_ENDIAN)
            h.put("RIFF".toByteArray()).putInt(HEAD - 8).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(2)
                .putInt(rate).putInt(rate * FRAME).putShort(FRAME.toShort()).putShort(16).put("data".toByteArray()).putInt(0)
            h.flip(); var at = 0L
            while (h.hasRemaining()) at += ch.write(h, at)
        }

        /** The rate in the header of a file like the ones written here, or 0: it's another kind of file, or the header is damaged. */
        private fun rateIn(ch: FileChannel): Int {
            val h = ByteBuffer.allocate(HEAD).order(ByteOrder.LITTLE_ENDIAN)
            while (h.hasRemaining()) if (ch.read(h, h.position().toLong()) <= 0) return 0
            fun tag(at: Int, s: String) = s.indices.all { h.get(at + it) == s[it].code.toByte() }
            val ours = tag(0, "RIFF") && tag(8, "WAVEfmt ") && h.getInt(16) == 16 && h.getShort(20) == 1.toShort() && h.getShort(22) == 2.toShort() && h.getShort(34) == 16.toShort() && tag(36, "data")
            return h.getInt(24).takeIf { ours && it in 8_000..384_000 } ?: 0
        }

        private fun sizes(ch: FileChannel, bytes: Long) {
            fun put(v: Long, at: Long) { val b = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v.toInt()); b.flip(); while (b.hasRemaining()) ch.write(b, at + b.position()) }
            put(HEAD - 8 + bytes, 4); put(bytes, 40)
        }

        class Found(val frames: Long, val rate: Int) { val seconds get() = frames.toDouble() / rate }

        /**
         * Make a file that was cut off whole: its sizes say what's really in it, and a damaged header is written again, with
         * [rate]. ([read] and [write] are the same file.)
         */
        fun repair(read: FileChannel, write: FileChannel, rate: Int): Found {
            val frames = ((read.size() - HEAD) / FRAME).coerceAtLeast(0)
            val said = rateIn(read)
            if (frames > 0) {
                if (said == 0) header(write, rate)
                write.truncate(HEAD + frames * FRAME); sizes(write, frames * FRAME); write.force(true)
            }
            return Found(frames, if (said == 0) rate else said)
        }

        /** The whole length in seconds of a recording longer than [seconds], whose start is now in [to]; 0: it isn't longer (or not one of ours). */
        fun firstPart(from: FileChannel, seconds: Int, to: () -> FileChannel): Double {
            val rate = rateIn(from)
            val frames = (from.size() - HEAD) / FRAME
            if (rate == 0 || frames <= seconds.toLong() * rate) return 0.0
            to().use { out ->
                header(out, rate)
                val end = HEAD + seconds.toLong() * rate * FRAME
                var at = HEAD.toLong()
                out.position(at)
                while (at < end) { val n = from.transferTo(at, minOf(end - at, 1L shl 20), out); if (n <= 0) throw java.io.IOException("the recording can't be read"); at += n }
                sizes(out, end - HEAD)
            }
            return frames.toDouble() / rate
        }
    }
}

/**
 * Follows the engine's ring of recent audio and hands on every frame of it once, in order. The ring holds over 20 seconds
 * and this looks a few times a second, so a slow moment on the device costs nothing.
 */
class TapeReader(from: Long, private val cursor: () -> Long, private val copy: (end: Long, into: ByteBuffer) -> Boolean, private val sink: (ByteBuffer) -> Unit) {
    private var at = from
    /** Frames that went by without being handed over. */
    var lost = 0L; private set
    private val buf = ByteBuffer.allocateDirect(CHUNK * WavStream.FRAME)
    /** Times the audio device was changed or restarted: what played in that moment isn't in the file. */
    var breaks = 0; private set

    /** Everything up to [end]. False: the engine isn't giving any now (its stream is closed, or runs at another rate). */
    fun drain(end: Long = cursor()): Boolean {
        // a new stream starts a whole ring further on, and whatever it hadn't handed over is gone
        if (end - at >= RING) { lost += (end - at) % RING; at = end; breaks++; return true }
        while (at < end) {
            val n = minOf(end - at, CHUNK.toLong()).toInt()
            buf.clear(); buf.limit(n * WavStream.FRAME)
            val part = buf.slice()                                   // (the engine fills a buffer's whole capacity)
            if (!copy(at + n, part)) return false
            sink(part.duplicate().apply { clear() })
            at += n
        }
        return true
    }

    companion object {
        /** LiveTape.h's capacity, in frames. */
        const val RING = 1L shl 21
        private const val CHUNK = 1 shl 14
    }
}
