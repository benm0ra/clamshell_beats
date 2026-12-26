// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.stems

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class StemMathTest {
    private fun sines(n: Int, rate: Int, vararg hz: Double) = FloatArray(n) { i -> hz.sumOf { 0.3 * sin(2 * PI * it * i / rate) }.toFloat() }
    private fun Pcm.all(): Pair<FloatArray, FloatArray> {
        val l = FloatArray(frames.toInt()); val r = FloatArray(frames.toInt()); read(0, frames.toInt(), l, r, 0); return l to r
    }

    @Test fun resamplerLengthAndDc() {
        val src = ArrayPcm(FloatArray(48000) { 0.5f })
        val down = SincResampler(src, 48000, 44100)
        assertEquals(44100L, down.frames)
        val (l, _) = down.all()
        for (i in 200 until 43900) assertTrue(abs(l[i] - 0.5f) < 1e-5f, "DC at $i: ${l[i]}")
    }

    @Test fun resamplerRoundTripLinesUp() {
        val x = sines(48000, 48000, 1000.0, 5300.0)
        val down = SincResampler(ArrayPcm(x), 48000, 44100)
        val back = SincResampler(down, 44100, 48000, 48000)
        val (l, _) = back.all()
        var worst = 0f
        for (i in 2000 until 46000) worst = maxOf(worst, abs(l[i] - x[i]))
        assertTrue(worst < 2e-3f, "there and back: worst error $worst")
    }

    @Test fun resamplerReadsInAnyOrder() {
        val x = sines(10000, 48000, 700.0)
        val rs = SincResampler(ArrayPcm(x), 48000, 44100)
        val (whole, _) = rs.all()
        val a = FloatArray(300); val b = FloatArray(300)
        rs.read(5000, 300, a, b, 0)
        for (i in 0 until 300) assertEquals(whole[5000 + i], a[i], 1e-6f)
    }

    /** Stems are fixed shares of the mix: what comes out must be exactly those shares, joins and all. */
    private class Shares(override val segment: Int, override val sampleRate: Int = 44100) : Separator {
        override val stems = listOf("drums", "bass", "other", "vocals")
        val share = floatArrayOf(0.5f, 0.25f, 0.1f, 0.25f)
        var calls = 0
        override fun run(mix: FloatArray, out: FloatArray) {
            calls++
            for (s in 0 until 4) for (c in 0 until 2) for (i in 0 until segment) out[(s * 2 + c) * segment + i] = mix[c * segment + i] * share[s]
        }
    }

    private class Collect(n: Long) : StemSink {
        val stems = Array(8) { FloatArray(n.toInt()) }
        var at = 0
        override fun write(n: Int, stems: Array<FloatArray>) {
            for (k in 0 until 8) System.arraycopy(stems[k], 0, this.stems[k], at, n)
            at += n
        }
    }

    @Test fun sameRateSplitIsExactAcrossJoins() {
        val rnd = Random(3)
        val l = FloatArray(44100) { rnd.nextFloat() - 0.5f }
        val r = FloatArray(44100) { rnd.nextFloat() - 0.5f }
        val model = Shares(4410)
        val sink = Collect(44100)
        var last = 0f
        StemSplitter(model).split(ArrayPcm(l, r), 44100, sink, progress = { last = it })
        assertEquals(44100, sink.at)
        assertEquals(1f, last)
        assertTrue(model.calls >= 13, "overlapping windows: ${model.calls}")
        for (i in l.indices) {
            assertEquals(0.5f * l[i], sink.stems[0][i], 1e-5f, "drums L at $i")
            assertEquals(0.25f * r[i], sink.stems[7][i], 1e-5f, "vocals R at $i")
            val sum = sink.stems[0][i] + sink.stems[2][i] + sink.stems[4][i] + sink.stems[6][i]
            assertEquals(l[i], sum, 1e-5f, "stems add back to the mix at $i")
        }
        // other is the residual (0.5 - 0.25 - 0.25 = 0), not the model's 0.1
        assertTrue(sink.stems[4].all { abs(it) < 1e-5f })
    }

    @Test fun otherRateSplitLinesUpWithTheSample() {
        val n = 24000
        val x = sines(n, 48000, 440.0, 2500.0, 9000.0)
        val sink = Collect(n.toLong())
        StemSplitter(Shares(4410)).split(ArrayPcm(x), 48000, sink)
        assertEquals(n, sink.at)
        var worst = 0f
        for (i in 600 until n - 600) worst = maxOf(worst, abs(sink.stems[0][i] - 0.5f * x[i]))
        assertTrue(worst < 2e-3f, "drums are half the mix, frame for frame: worst $worst")
        for (i in 0 until n) {
            val sum = sink.stems[0][i] + sink.stems[2][i] + sink.stems[4][i] + sink.stems[6][i]
            assertEquals(x[i], sum, 1e-5f, "exact sum at $i")
        }
    }

    @Test fun sliceSplitKeepsLengthAndAddsUp() {
        val rnd = Random(9)
        val n = 30000
        val x = FloatArray(n) { rnd.nextFloat() - 0.5f }
        val sink = Collect(n.toLong())
        val model = Shares(4410)
        StemSplitter(model).splitRegion(ArrayPcm(x), 44100, 10000, 20000, sink)
        assertEquals(n, sink.at)
        for (i in 0 until n) {
            val inside = i in 10000 until 20000
            assertEquals(if (inside) 0.5f * x[i] else 0f, sink.stems[0][i], 1e-5f, "drums at $i")
            assertEquals(if (inside) 0f else x[i], sink.stems[4][i], 1e-5f, "other at $i")
            assertEquals(x[i], sink.stems[0][i] + sink.stems[2][i] + sink.stems[4][i] + sink.stems[6][i], 1e-5f, "sum at $i")
        }
        assertTrue(model.calls in 3..4, "only the slice is separated: ${model.calls} windows")
    }

    @Test fun shortSampleIsOneWindow() {
        val x = sines(1000, 44100, 300.0)
        val model = Shares(4410)
        val sink = Collect(1000)
        StemSplitter(model).split(ArrayPcm(x), 44100, sink)
        assertEquals(1, model.calls)
        assertEquals(1000, sink.at)
        assertEquals(0.25f * x[500], sink.stems[2 * 1][500], 1e-6f)
    }

    @Test fun cancelStops() {
        val model = Shares(4410)
        var steps = 0
        assertFailsWith<StemSplitter.Cancelled> {
            StemSplitter(model).split(ArrayPcm(FloatArray(44100)), 44100, Collect(44100), progress = { steps++ }, cancelled = { steps >= 2 })
        }
        assertEquals(2, model.calls)
    }

    @Test fun muteAndSolo() {
        val g = listOf(1f, 0.5f, 1f, 1.2f)
        assertEquals(listOf(1f, 0.5f, 0f, 1.2f), stemGains(g, listOf(false, false, true, false), listOf(false, false, false, false)).toList())
        assertEquals(listOf(0f, 0.5f, 0f, 0f), stemGains(g, listOf(false, false, false, false), listOf(false, true, false, false)).toList())
    }

    @Test fun wavRoundTrip() {
        val buf = java.io.ByteArrayOutputStream()
        val w = WavWriter(buf, 48000, 3)
        w.write(floatArrayOf(0f, 0.5f, -1f), floatArrayOf(1f, -0.25f, 2f), 3)
        w.close()
        val bytes = buf.toByteArray()
        assertEquals(44 + 3 * 6, bytes.size)
        val rd = WavReader(java.io.ByteArrayInputStream(bytes))
        assertEquals(48000, rd.sampleRate); assertEquals(3L, rd.frames)
        val l = FloatArray(3); val r = FloatArray(3)
        assertEquals(3, rd.read(l, r, 3))
        assertEquals(0.5f, l[1], 1e-6f); assertEquals(-1f, l[2], 1e-6f)
        assertEquals(1f, r[0], 1e-6f); assertEquals(-0.25f, r[1], 1e-6f); assertEquals(1f, r[2], 1e-6f)   // clipped
    }

    @Test fun aStemsFaderSitsOnTheSourcesOwn() {
        assertEquals(-7.5f, stemFader(-7.5f, 1f))
        assertEquals(-13.52f, stemFader(-7.5f, 0.5f), 0.01f)
        assertEquals(6f, stemFader(3f, 2f))                       // a fader stops at +6
        assertEquals(-60f, stemFader(-50f, 0.1f))
        assertEquals(-60f, stemFader(0f, 0f))
    }
}
