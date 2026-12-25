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
    /** No room for more in one file (2 GB, about three hours: past that, players and editors give up). */
    val full get() = frames >= MAX_FRAMES

    init {
        ch.truncate(0)
        val h = ByteBuffer.allocate(HEAD).order(ByteOrder.LITTLE_ENDIAN)
        h.put("RIFF".toByteArray()).putInt(HEAD - 8).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(2)
            .putInt(rate).putInt(rate * FRAME).putShort(FRAME.toShort()).putShort(16).put("data".toByteArray()).putInt(0)
        h.flip(); var at = 0L
        while (h.hasRemaining()) at += ch.write(h, at)
    }

    /** [pcm]: left, right, left … in little-endian 16-bit, whole frames. */
    fun append(pcm: ByteBuffer) {
        val n = pcm.remaining() / FRAME
        var at = HEAD + frames * FRAME
        while (pcm.hasRemaining()) at += ch.write(pcm, at)
        frames += n
        if (frames - told >= rate * 5L) tell()
    }

    private fun tell() { sizes(ch, frames * FRAME); told = frames }
    override fun close() { try { tell(); ch.force(true) } finally { ch.close() } }

    companion object {
        const val HEAD = 44
        const val FRAME = 4
        const val MAX_FRAMES = (Int.MAX_VALUE.toLong() - 4096) / FRAME

        private fun sizes(ch: FileChannel, bytes: Long) {
            fun put(v: Long, at: Long) { val b = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v.toInt()); b.flip(); while (b.hasRemaining()) ch.write(b, at + b.position()) }
            put(HEAD - 8 + bytes, 4); put(bytes, 40)
        }

        /** Make a file that was cut off whole: its sizes say what's really in it. Returns its frames. */
        fun repair(ch: FileChannel): Long {
            val frames = ((ch.size() - HEAD) / FRAME).coerceAtLeast(0)
            if (frames > 0) { ch.truncate(HEAD + frames * FRAME); sizes(ch, frames * FRAME); ch.force(true) }
            return frames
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
