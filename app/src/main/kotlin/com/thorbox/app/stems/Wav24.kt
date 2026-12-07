// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.stems

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlin.math.roundToInt

/**
 * A 24-bit stereo WAV written in one pass: the length is known up front (stems are exactly as long as
 * their sample), so the header is final from the start. Samples past ±1 are clipped; a short write is
 * padded with silence on [close] so the header never lies.
 */
class WavWriter(out: OutputStream, val sampleRate: Int, val frames: Long) : Closeable {
    private val o = BufferedOutputStream(out, 1 shl 16)
    private var written = 0L
    private val buf = ByteArray(6 * 4096)

    init {
        val data = frames * 6
        require(data + 36 <= 0xFFFFFFFFL) { "too long for a WAV" }
        val h = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        h.put("RIFF".toByteArray()); h.putInt((36 + data).toInt()); h.put("WAVE".toByteArray())
        h.put("fmt ".toByteArray()); h.putInt(16); h.putShort(1); h.putShort(2); h.putInt(sampleRate)
        h.putInt(sampleRate * 6); h.putShort(6); h.putShort(24)
        h.put("data".toByteArray()); h.putInt(data.toInt())
        o.write(h.array())
    }

    fun write(l: FloatArray, r: FloatArray, n: Int) {
        var i = 0
        while (i < n) {
            val c = minOf(4096, n - i)
            var b = 0
            for (k in 0 until c) { b = put(b, l[i + k]); b = put(b, r[i + k]) }
            o.write(buf, 0, b)
            i += c
        }
        written += n
    }

    private fun put(at: Int, v: Float): Int {
        val s = (v.coerceIn(-1f, 1f) * 8388608f).roundToInt().coerceIn(-8388608, 8388607)
        buf[at] = s.toByte(); buf[at + 1] = (s shr 8).toByte(); buf[at + 2] = (s shr 16).toByte()
        return at + 3
    }

    override fun close() {
        if (written < frames) {
            val z = FloatArray(4096)
            while (written < frames) write(z, z, minOf(4096L, frames - written).toInt())
        }
        o.flush(); o.close()
    }
}

/** Reads back what [WavWriter] wrote (24-bit stereo PCM, the plain 44-byte header). */
class WavReader(input: InputStream) : Closeable {
    private val inp = BufferedInputStream(input, 1 shl 16)
    val sampleRate: Int
    val frames: Long
    private var left: Long
    private val buf = ByteArray(6 * 4096)

    init {
        val h = ByteArray(44)
        readFully(h, 44)
        val b = java.nio.ByteBuffer.wrap(h).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        if (String(h, 0, 4) != "RIFF" || String(h, 8, 4) != "WAVE" || b.getShort(22).toInt() != 2 || b.getShort(34).toInt() != 24)
            throw IOException("not a 24-bit stereo WAV")
        sampleRate = b.getInt(24)
        frames = (b.getInt(40).toLong() and 0xFFFFFFFFL) / 6
        left = frames
    }

    private fun readFully(a: ByteArray, n: Int) {
        var got = 0
        while (got < n) { val k = inp.read(a, got, n - got); if (k < 0) throw IOException("short WAV"); got += k }
    }

    /** Up to [n] frames; returns how many (0 at the end). */
    fun read(l: FloatArray, r: FloatArray, n: Int): Int {
        val c = minOf(n.toLong(), left, 4096L).toInt()
        if (c <= 0) return 0
        readFully(buf, c * 6)
        for (k in 0 until c) {
            l[k] = sample(k * 6); r[k] = sample(k * 6 + 3)
        }
        left -= c
        return c
    }

    private fun sample(at: Int): Float {
        val s = (buf[at].toInt() and 0xFF) or ((buf[at + 1].toInt() and 0xFF) shl 8) or (buf[at + 2].toInt() shl 16)
        return s / 8388608f
    }

    override fun close() = inp.close()
}
