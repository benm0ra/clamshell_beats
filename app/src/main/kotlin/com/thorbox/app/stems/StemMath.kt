// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.stems

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * STEMS, the maths (no Android, unit-tested on the JVM): a separation model takes fixed-length
 * windows of a 44.1 kHz stereo mix and returns one stereo signal per stem. This file feeds it a sample
 * of any rate and length, a window at a time, and puts the answer back at the sample's own rate,
 * frame for frame, so the stems line up with the pads' chop points.
 *
 * Memory stays flat however long the sample: input is read as it's needed, output is written as soon
 * as it's final.
 */

/** Stereo audio readable anywhere; outside [0, frames) reads as silence. */
interface Pcm {
    val frames: Long
    /** Frames [from, from + n) into [l] / [r] at [off]. */
    fun read(from: Long, n: Int, l: FloatArray, r: FloatArray, off: Int = 0)
}

/** A [Pcm] over two arrays (tests, short clips). */
class ArrayPcm(private val l: FloatArray, private val r: FloatArray = l) : Pcm {
    override val frames get() = l.size.toLong()
    override fun read(from: Long, n: Int, l: FloatArray, r: FloatArray, off: Int) {
        for (i in 0 until n) {
            val t = from + i
            val inside = t >= 0 && t < frames
            l[off + i] = if (inside) this.l[t.toInt()] else 0f
            r[off + i] = if (inside) this.r[t.toInt()] else 0f
        }
    }
}

/**
 * Band-limited rate conversion: Kaiser-windowed sinc, table-driven, normalised per output frame so a
 * constant stays constant. Output frame t sits exactly at source position t · from / to, so a trip
 * there and back lines up frame for frame. Reads its source in blocks, in any order.
 */
class SincResampler(private val src: Pcm, from: Int, to: Int, outFrames: Long? = null) : Pcm {
    private val step = from.toDouble() / to
    /** Below the lower of the two Nyquists, with a little room for the transition band. */
    private val cutoff = min(1.0, to.toDouble() / from) * 0.94
    /** Half-width of the kernel in source frames. */
    private val half = ZEROS / cutoff
    /** How far past a position this reads (source frames): a streaming caller keeps that much ahead. */
    val reach: Int = ceil(half).toInt() + 2
    override val frames: Long = outFrames ?: ceil(src.frames / step - 1e-9).toLong()
    private var bl = FloatArray(0); private var br = FloatArray(0)

    override fun read(from: Long, n: Int, l: FloatArray, r: FloatArray, off: Int) {
        if (n <= 0) return
        val p0 = from * step
        val p1 = (from + n - 1) * step
        val s0 = floor(p0 - half).toLong()
        val s1 = ceil(p1 + half).toLong()
        val len = (s1 - s0 + 1).toInt()
        if (bl.size < len) { bl = FloatArray(len); br = FloatArray(len) }
        src.read(s0, len, bl, br, 0)
        for (i in 0 until n) {
            val t = from + i
            if (t < 0 || t >= frames) { l[off + i] = 0f; r[off + i] = 0f; continue }
            val p = t * step
            val k0 = ceil(p - half).toLong().coerceAtLeast(s0)
            val k1 = floor(p + half).toLong().coerceAtMost(s1)
            var sl = 0.0; var sr = 0.0; var sw = 0.0
            var k = k0
            while (k <= k1) {
                val w = kernel((p - k) * cutoff)
                val j = (k - s0).toInt()
                sl += bl[j] * w; sr += br[j] * w; sw += w
                k++
            }
            val g = if (sw > 1e-9) 1.0 / sw else 0.0
            l[off + i] = (sl * g).toFloat(); r[off + i] = (sr * g).toFloat()
        }
    }

    companion object {
        /** Zero crossings each side: about −80 dB of stop band with the Kaiser window below. */
        const val ZEROS = 16
        private const val RES = 512
        private const val BETA = 8.6
        private val table = DoubleArray(ZEROS * RES + 2).also { t ->
            fun i0(x: Double): Double { var s = 1.0; var term = 1.0; var k = 1; while (k < 40) { term *= (x / (2 * k)) * (x / (2 * k)); s += term; k++ }; return s }
            val norm = i0(BETA)
            for (i in t.indices) {
                val u = i.toDouble() / RES
                val sinc = if (u == 0.0) 1.0 else sin(PI * u) / (PI * u)
                val x = u / ZEROS
                t[i] = if (x >= 1.0) 0.0 else sinc * i0(BETA * sqrt(1 - x * x)) / norm
            }
        }
        /** Windowed sinc at [u] zero crossings from the centre (linear between table points). */
        fun kernel(u: Double): Double {
            val a = kotlin.math.abs(u) * RES
            val i = a.toInt()
            if (i >= ZEROS * RES) return 0.0
            val f = a - i
            return table[i] * (1 - f) + table[i + 1] * f
        }
    }
}

/**
 * A window onto a signal that is still being produced: frames are appended in order, read back while
 * they're held, and dropped once nothing needs them. [frames] is the final length, so reads at or past
 * it are silence even before the end has been written.
 */
class RingPcm(override val frames: Long, private val cap: Int) : Pcm {
    private val l = FloatArray(cap); private val r = FloatArray(cap)
    var base = 0L; private set
    var end = 0L; private set
    fun append(sl: FloatArray, sr: FloatArray, off: Int, n: Int) {
        check(end + n - base <= cap) { "ring overflow" }
        for (i in 0 until n) { val j = ((end + i) % cap).toInt(); l[j] = sl[off + i]; r[j] = sr[off + i] }
        end += n
    }
    /** Nothing before [t] will be read again. */
    fun dropBefore(t: Long) { base = t.coerceIn(base, end) }
    override fun read(from: Long, n: Int, l: FloatArray, r: FloatArray, off: Int) {
        for (i in 0 until n) {
            val t = from + i
            if (t < 0 || t >= frames) { l[off + i] = 0f; r[off + i] = 0f; continue }
            check(t in base until end) { "frame $t not held ($base until $end)" }
            val j = (t % cap).toInt()
            l[off + i] = this.l[j]; r[off + i] = this.r[j]
        }
    }
}

/** Frames [from, from + frames) of [src], read as 0 until [frames]. */
class OffsetPcm(private val src: Pcm, private val from: Long, override val frames: Long) : Pcm {
    override fun read(from: Long, n: Int, l: FloatArray, r: FloatArray, off: Int) {
        for (i in 0 until n) { val t = from + i; if (t < 0 || t >= frames) { l[off + i] = 0f; r[off + i] = 0f } }
        val a = maxOf(0L, from); val b = minOf(frames, from + n)
        if (b > a) src.read(this.from + a, (b - a).toInt(), l, r, off + (a - from).toInt())
    }
}

/** A separation model: fixed windows of [segment] frames at [sampleRate]. */
interface Separator {
    val segment: Int
    val sampleRate: Int
    val stems: List<String>
    /** [mix]: planar stereo, 2 × [segment]. [out]: planar, stems × 2 × [segment]. */
    fun run(mix: FloatArray, out: FloatArray)
}

/** Receives the finished stems, in order, a block at a time: [stems][2 · s + ch] holds [n] frames. */
fun interface StemSink { fun write(n: Int, stems: Array<FloatArray>) }

/**
 * Runs [model] over a whole sample. Windows overlap by a quarter and are cross-faded linearly (the two
 * weights always add to 1, so a model that changes nothing gives back exactly its input). The stem named
 * [residual] isn't taken from the model: it's what's left of the mix once the others are taken out, so
 * the stems always add back up to the original, sample for sample.
 */
class StemSplitter(private val model: Separator, private val residual: String = "other") {
    class Cancelled : RuntimeException("cancelled")

    fun split(src: Pcm, rate: Int, sink: StemSink, progress: (Float) -> Unit = {}, cancelled: () -> Boolean = { false }) {
        val m = model.sampleRate
        val seg = model.segment
        val ov = seg / 4
        val stride = seg - ov
        val ns = model.stems.size
        val res = model.stems.indexOf(residual)
        val input: Pcm = if (rate == m) src else SincResampler(src, rate, m)
        val nm = input.frames
        val chunks = if (nm <= seg) 1 else 1 + ceil((nm - seg).toDouble() / stride).toInt()

        // model-rate stems that are final, then the same at the sample's rate
        val ringCap = 2 * seg + 4 * BLOCK + 4096
        val rings = Array(ns) { RingPcm(nm, ringCap) }
        val back = Array(ns) { s -> if (rate == m) rings[s] else SincResampler(rings[s], m, rate, src.frames) }
        val reach = (back.firstOrNull() as? SincResampler)?.reach ?: 0

        val inBuf = FloatArray(2 * seg)
        val out = FloatArray(ns * 2 * seg)
        val tail = FloatArray(ns * 2 * ov)
        val fl = FloatArray(seg); val fr = FloatArray(seg)
        val blocks = Array(2 * ns) { FloatArray(BLOCK) }
        val ml = FloatArray(BLOCK); val mr = FloatArray(BLOCK)
        var done = 0L                                     // sample-rate frames handed to the sink

        fun emit(finalModel: Long, all: Boolean) {
            val upTo = if (all) src.frames
                else if (rate == m) finalModel
                else floor((finalModel - reach - 2) * rate.toDouble() / m).toLong().coerceIn(done, src.frames)
            while (done < upTo) {
                val n = min(BLOCK.toLong(), upTo - done).toInt()
                for (s in 0 until ns) if (s != res) back[s].read(done, n, blocks[2 * s], blocks[2 * s + 1], 0)
                if (res >= 0) {
                    src.read(done, n, ml, mr, 0)
                    val ol = blocks[2 * res]; val or = blocks[2 * res + 1]
                    for (i in 0 until n) {
                        var a = ml[i]; var b = mr[i]
                        for (s in 0 until ns) if (s != res) { a -= blocks[2 * s][i]; b -= blocks[2 * s + 1][i] }
                        ol[i] = a; or[i] = b
                    }
                }
                sink.write(n, blocks)
                done += n
            }
            val keep = if (rate == m) done else floor(done * m.toDouble() / rate).toLong() - reach - 2
            for (rg in rings) rg.dropBefore(keep)
        }

        for (k in 0 until chunks) {
            if (cancelled()) throw Cancelled()
            val start = k.toLong() * stride
            input.read(start, seg, fl, fr, 0)
            System.arraycopy(fl, 0, inBuf, 0, seg); System.arraycopy(fr, 0, inBuf, seg, seg)
            model.run(inBuf, out)
            val last = k == chunks - 1
            val finalCount = if (last) min(seg.toLong(), nm - start).toInt().coerceAtLeast(0) else stride
            for (s in 0 until ns) for (c in 0 until 2) {
                val o = (s * 2 + c) * seg
                val t = (s * 2 + c) * ov
                for (i in 0 until seg) {
                    var v = out[o + i]
                    if (!v.isFinite()) v = 0f
                    val w = when {
                        k > 0 && i < ov -> (i + 1f) / (ov + 1f)
                        !last && i >= stride -> (seg - i).toFloat() / (ov + 1f)
                        else -> 1f
                    }
                    v *= w
                    if (k > 0 && i < ov) v += tail[t + i]
                    if (!last && i >= stride) tail[t + i - stride] = v else out[o + i] = v
                }
            }
            for (s in 0 until ns) {
                val o = s * 2 * seg
                appendPlanar(rings[s], out, o, o + seg, finalCount)
            }
            progress((k + 1f) / chunks)
            emit(start + finalCount, all = last)
        }
    }

    /**
     * Separate only frames [from, to) of [src] (a slice): the stems are still [src]'s full length, so they
     * line up with the chops. Outside the slice nothing is separated: the residual stem carries the audio
     * there and the others are silent, so the stems still add up to the original everywhere.
     */
    fun splitRegion(src: Pcm, rate: Int, from: Long, to: Long, sink: StemSink, progress: (Float) -> Unit = {}, cancelled: () -> Boolean = { false }) {
        val a = from.coerceIn(0L, src.frames); val b = to.coerceIn(a, src.frames)
        passThrough(src, 0L, a, sink)
        if (b > a) split(OffsetPcm(src, a, b - a), rate, sink, progress, cancelled)
        passThrough(src, b, src.frames, sink)
    }

    private fun passThrough(src: Pcm, from: Long, to: Long, sink: StemSink) {
        val ns = model.stems.size
        val res = model.stems.indexOf(residual)
        val blocks = Array(2 * ns) { FloatArray(BLOCK) }
        var t = from
        while (t < to) {
            val n = min(BLOCK.toLong(), to - t).toInt()
            for (s in 0 until ns) if (s != res) { blocks[2 * s].fill(0f, 0, n); blocks[2 * s + 1].fill(0f, 0, n) }
            if (res >= 0) src.read(t, n, blocks[2 * res], blocks[2 * res + 1], 0)
            sink.write(n, blocks)
            t += n
        }
    }

    private fun appendPlanar(ring: RingPcm, a: FloatArray, lo: Int, ro: Int, n: Int) {
        var i = 0
        while (i < n) {
            val c = min(BLOCK, n - i)
            System.arraycopy(a, lo + i, tmpL, 0, c); System.arraycopy(a, ro + i, tmpR, 0, c)
            ring.append(tmpL, tmpR, 0, c)
            i += c
        }
    }
    private val tmpL = FloatArray(BLOCK); private val tmpR = FloatArray(BLOCK)

    companion object { const val BLOCK = 8192 }
}

/** How loud each stem goes into a mix: [gains] per stem, then MUTE / SOLO. */
fun stemGains(gains: List<Float>, muted: List<Boolean>, solo: List<Boolean>): FloatArray {
    val anySolo = solo.any { it }
    return FloatArray(gains.size) { i -> if (muted[i] || (anySolo && !solo[i])) 0f else gains[i] }
}

/** Where a stem's own fader goes: the split track's fader ([sourceDb]) with the stem's [gain] on top, within a fader's range. */
fun stemFader(sourceDb: Float, gain: Float): Float =
    if (gain <= 0f) -60f else (sourceDb + 20f * kotlin.math.log10(gain)).coerceIn(-60f, 6f)
