// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.groove

import com.thorbox.engine.NativeEngine
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** A band's shape. Ordinals match eq::Shape (ChannelEq.h). */
enum class EqShape(val tag: String, val title: String, val hasGain: Boolean, val isCut: Boolean = false) {
    BELL("BELL", "BELL", true), LOW_SHELF("LO SH", "LOW SHELF", true), HIGH_SHELF("HI SH", "HIGH SHELF", true),
    LOW_CUT("LO CUT", "LOW CUT", false, true), HIGH_CUT("HI CUT", "HIGH CUT", false, true),
    NOTCH("NOTCH", "NOTCH", false), BAND_PASS("B PASS", "BAND PASS", false), TILT("TILT", "TILT", true);
    /** Dynamic gain only makes sense where there's a gain to move. */
    val canDynamic get() = hasGain
}

/**
 * One of the EQ's eight slots. [used] = the band exists (drawn, has a handle); [on] = not bypassed.
 * [dynDb] ≠ 0 makes it dynamic: once the signal around [hz] passes [threshDb], the gain moves by up
 * to [dynDb] (negative tames, positive lifts).
 */
data class EqBand(
    val used: Boolean = false, val on: Boolean = true, val shape: EqShape = EqShape.BELL,
    val hz: Float = 1000f, val db: Float = 0f, val q: Float = Q_DEFAULT, val slope: Int = 12,
    val dynDb: Float = 0f, val threshDb: Float = -24f,
) {
    val live get() = used && on
    val dynamic get() = dynDb != 0f && shape.canDynamic

    fun clamped() = copy(
        hz = hz.coerceIn(MIN_HZ, MAX_HZ), db = db.coerceIn(-MAX_DB, MAX_DB), q = q.coerceIn(MIN_Q, MAX_Q),
        slope = SLOPES.minBy { abs(it - slope) }, dynDb = dynDb.coerceIn(-MAX_DYN, MAX_DYN), threshDb = threshDb.coerceIn(-60f, 0f),
    )

    /** The engine's 8 values, in eq::Field order. */
    fun values() = floatArrayOf(if (live) 1f else 0f, shape.ordinal.toFloat(), hz, db, q, slope.toFloat(), dynDb, threshDb)

    /** This band's curve in dB at [f] ([extraDb]: a dynamic band's current movement). Same designs as ChannelEq.h. */
    fun responseDb(f: Float, sr: Float = 48000f, extraDb: Float = 0f): Float {
        if (!live) return 0f
        var db = 0.0
        for (k in design(sr, extraDb)) db += mag(k, f, sr)
        return db.toFloat()
    }

    /** The biquads (b0 b1 b2 a1 a2) for this band. */
    fun design(sr: Float, extraDb: Float = 0f): List<DoubleArray> {
        val f = hz.toDouble().coerceIn(MIN_HZ.toDouble(), 0.45 * sr); val g = (db + extraDb).toDouble(); val qq = q.toDouble()
        return when (shape) {
            EqShape.BELL -> listOf(bell(f, qq, g, sr))
            EqShape.LOW_SHELF -> listOf(lowShelf(f, qq, g, sr))
            EqShape.HIGH_SHELF -> listOf(highShelf(f, qq, g, sr))
            EqShape.TILT -> listOf(highShelf(f, qq, g, sr).also { val s = 10.0.pow(-g / 40); it[0] *= s; it[1] *= s; it[2] *= s })
            EqShape.NOTCH -> listOf(notch(f, qq, sr))
            EqShape.BAND_PASS -> listOf(bandpass(f, qq, sr))
            EqShape.LOW_CUT, EqShape.HIGH_CUT -> {
                val low = shape == EqShape.LOW_CUT
                val (first, qs) = cutStages(slope)
                val res = qq / 0.70710678
                qs.mapIndexed { i, qi ->
                    if (i == 0 && first) (if (low) highpass1(f, sr) else lowpass1(f, sr))
                    else { val q2 = if (i == qs.lastIndex) qi * res else qi; if (low) highpass(f, q2, sr) else lowpass(f, q2, sr) }
                }
            }
        }
    }

    companion object {
        const val MIN_HZ = 10f
        const val MAX_HZ = 22000f
        const val MAX_DB = 30f
        const val MAX_DYN = 24f
        const val MIN_Q = 0.1f
        const val MAX_Q = 30f
        const val Q_DEFAULT = 0.70710678f
        val SLOPES = listOf(6, 12, 18, 24, 36, 48)

        /** (first stage is first-order, the stages' Butterworth Qs; a first-order slot's Q is unused). */
        private fun cutStages(slope: Int): Pair<Boolean, List<Double>> = when (slope) {
            6 -> true to listOf(0.0)
            12 -> false to listOf(0.70710678)
            18 -> true to listOf(0.0, 1.0)
            24 -> false to listOf(0.54119610, 1.30656296)
            36 -> false to listOf(0.51763809, 0.70710678, 1.93185165)
            else -> false to listOf(0.50979558, 0.60134489, 0.89997622, 2.56291545)
        }
        private fun lowpass(f: Double, q: Double, sr: Float): DoubleArray {
            val w = 2 * PI * f / sr; val c = cos(w); val al = sin(w) / (2 * q); val a0 = 1 + al
            return doubleArrayOf((1 - c) / 2 / a0, (1 - c) / a0, (1 - c) / 2 / a0, -2 * c / a0, (1 - al) / a0)
        }
        private fun highpass(f: Double, q: Double, sr: Float): DoubleArray {
            val w = 2 * PI * f / sr; val c = cos(w); val al = sin(w) / (2 * q); val a0 = 1 + al
            return doubleArrayOf((1 + c) / 2 / a0, -(1 + c) / a0, (1 + c) / 2 / a0, -2 * c / a0, (1 - al) / a0)
        }
        private fun lowpass1(f: Double, sr: Float): DoubleArray { val k = tan(PI * f / sr); return doubleArrayOf(k / (1 + k), k / (1 + k), 0.0, (k - 1) / (k + 1), 0.0) }
        private fun highpass1(f: Double, sr: Float): DoubleArray { val k = tan(PI * f / sr); return doubleArrayOf(1 / (1 + k), -1 / (1 + k), 0.0, (k - 1) / (k + 1), 0.0) }
        private fun bell(f: Double, q: Double, db: Double, sr: Float): DoubleArray {
            val a = 10.0.pow(db / 40.0); val w = 2 * PI * f / sr; val c = cos(w); val al = sin(w) / (2 * q); val a0 = 1 + al / a
            return doubleArrayOf((1 + al * a) / a0, -2 * c / a0, (1 - al * a) / a0, -2 * c / a0, (1 - al / a) / a0)
        }
        private fun notch(f: Double, q: Double, sr: Float): DoubleArray {
            val w = 2 * PI * f / sr; val c = cos(w); val al = sin(w) / (2 * q); val a0 = 1 + al
            return doubleArrayOf(1 / a0, -2 * c / a0, 1 / a0, -2 * c / a0, (1 - al) / a0)
        }
        private fun bandpass(f: Double, q: Double, sr: Float): DoubleArray {
            val w = 2 * PI * f / sr; val c = cos(w); val al = sin(w) / (2 * q); val a0 = 1 + al
            return doubleArrayOf(al / a0, 0.0, -al / a0, -2 * c / a0, (1 - al) / a0)
        }
        private fun lowShelf(f: Double, q: Double, db: Double, sr: Float): DoubleArray {
            val a = 10.0.pow(db / 40.0); val w = 2 * PI * f / sr; val c = cos(w); val al = sin(w) / (2 * q); val sa = 2 * sqrt(a) * al
            val a0 = (a + 1) + (a - 1) * c + sa
            return doubleArrayOf(a * ((a + 1) - (a - 1) * c + sa) / a0, 2 * a * ((a - 1) - (a + 1) * c) / a0, a * ((a + 1) - (a - 1) * c - sa) / a0,
                -2 * ((a - 1) + (a + 1) * c) / a0, ((a + 1) + (a - 1) * c - sa) / a0)
        }
        private fun highShelf(f: Double, q: Double, db: Double, sr: Float): DoubleArray {
            val a = 10.0.pow(db / 40.0); val w = 2 * PI * f / sr; val c = cos(w); val al = sin(w) / (2 * q); val sa = 2 * sqrt(a) * al
            val a0 = (a + 1) - (a - 1) * c + sa
            return doubleArrayOf(a * ((a + 1) + (a - 1) * c + sa) / a0, -2 * a * ((a - 1) + (a + 1) * c) / a0, a * ((a + 1) + (a - 1) * c - sa) / a0,
                2 * ((a - 1) - (a + 1) * c) / a0, ((a + 1) - (a - 1) * c - sa) / a0)
        }
        /** |H(e^jw)| in dB. */
        fun mag(k: DoubleArray, hz: Float, sr: Float): Double {
            val w = 2 * PI * hz / sr
            val c1 = cos(w); val s1 = sin(w); val c2 = cos(2 * w); val s2 = sin(2 * w)
            val nr = k[0] + k[1] * c1 + k[2] * c2; val ni = -(k[1] * s1 + k[2] * s2)
            val dr = 1 + k[3] * c1 + k[4] * c2; val di = -(k[3] * s1 + k[4] * s2)
            val m2 = (nr * nr + ni * ni) / (dr * dr + di * di)
            return 10 * log10(m2.coerceAtLeast(1e-12))
        }
    }
}

/**
 * A mixer strip's EQ (engine: ChannelEq.h): eight band slots, an output gain and a bypass. The
 * default has no bands, so a strip is untouched until a band is added.
 */
data class TrackEq(
    val on: Boolean = true,
    val outDb: Float = 0f,
    val bands: List<EqBand> = List(BANDS) { EqBand() },
) {
    val used get() = bands.indices.filter { bands[it].used }
    /** Anything other than flat (drawn on the strip; OFF still counts, it has settings to come back to). */
    val shaped get() = outDb != 0f || bands.any { it.live && (!it.shape.hasGain || it.db != 0f || it.dynamic) }

    fun clamped() = copy(outDb = outDb.coerceIn(-EqBand.MAX_DB, EqBand.MAX_DB),
        bands = List(BANDS) { (bands.getOrNull(it) ?: EqBand()).clamped() })

    fun band(i: Int, f: (EqBand) -> EqBand) = copy(bands = bands.mapIndexed { j, b -> if (j == i) f(b) else b })
    /** A free slot for a new band, or −1 when all eight are in use. */
    fun freeSlot() = bands.indexOfFirst { !it.used }

    /** The engine's values: [0] on, [1] output dB, then each band's 8 (see [paramId]). */
    fun values(): FloatArray {
        val v = FloatArray(2 + BANDS * FIELDS)
        v[0] = if (on) 1f else 0f; v[1] = outDb
        for (b in 0 until BANDS) bands[b].values().copyInto(v, 2 + b * FIELDS)
        return v
    }

    /** The whole curve the engine applies, in dB at [hz]; [dyn] = each band's live dynamic movement. */
    fun responseDb(hz: Float, sr: Float = 48000f, dyn: FloatArray? = null): Float {
        if (!on) return 0f
        var db = outDb
        for (i in bands.indices) db += bands[i].responseDb(hz, sr, dyn?.getOrNull(i) ?: 0f)
        return db
    }

    companion object {
        const val BANDS = 8
        const val FIELDS = 8
        /** The engine id for index [i] of [values]. */
        fun paramId(i: Int) = if (i < 2) NativeEngine.Ch.EQ_BASE + i else NativeEngine.Ch.EQ_BAND_BASE + (i - 2)
        /** Solo (audition) a band: an engine-only setting, not saved. */
        val SOLO_ID get() = NativeEngine.Ch.EQ_BASE + 2

        /** Sends what differs between [old] and [new] (old null: everything) to [strip]. */
        fun push(strip: Int, old: TrackEq?, new: TrackEq) {
            val a = old?.values(); val b = new.values()
            for (i in b.indices) if (a == null || a[i] != b[i]) NativeEngine.setChannel(strip, paramId(i), b[i])
        }

        /**
         * The old five-handle EQ as bands (projects saved before the band EQ): a low cut, low shelf,
         * mid bell, high shelf and high cut, each only if it was doing something.
         */
        fun classic(on: Boolean = true, hpHz: Float = 20f, hp24: Boolean = false, lpHz: Float = 20000f, lp24: Boolean = false,
                    lowDb: Float = 0f, lowHz: Float = 100f, midDb: Float = 0f, midHz: Float = 1000f, midQ: Float = 0.7f,
                    highDb: Float = 0f, highHz: Float = 8000f): TrackEq {
            val b = MutableList(BANDS) { EqBand() }
            if (hpHz > 20.2f) b[0] = EqBand(true, shape = EqShape.LOW_CUT, hz = hpHz, slope = if (hp24) 24 else 12)
            if (lowDb != 0f) b[1] = EqBand(true, shape = EqShape.LOW_SHELF, hz = lowHz, db = lowDb)
            if (midDb != 0f) b[3] = EqBand(true, shape = EqShape.BELL, hz = midHz, db = midDb, q = midQ)
            if (highDb != 0f) b[5] = EqBand(true, shape = EqShape.HIGH_SHELF, hz = highHz, db = highDb)
            if (lpHz < 19800f) b[7] = EqBand(true, shape = EqShape.HIGH_CUT, hz = lpHz, slope = if (lp24) 24 else 12)
            return TrackEq(on, 0f, b).clamped()
        }
    }
}

fun TrackEq.toDto() = com.thorbox.model.EqDto(
    on = on, outDb = outDb,
    bands = bands.mapIndexedNotNull { i, b ->
        if (!b.used) null else com.thorbox.model.EqBandDto(i, b.on, b.shape.name, b.hz, b.db, b.q, b.slope, b.dynDb, b.threshDb)
    },
)

/** From a saved project; anything out of range (a hand-edited file) is pulled back in. Old projects convert. */
fun com.thorbox.model.EqDto.toTrackEq(): TrackEq {
    val bl = bands
    if (bl == null) {
        val nums = listOf(hpHz, lpHz, lowDb, lowHz, midDb, midHz, midQ, highDb, highHz)
        if (!nums.all { it.isFinite() }) return TrackEq()
        return TrackEq.classic(on, hpHz, hp24, lpHz, lp24, lowDb, lowHz, midDb, midHz, midQ, highDb, highHz)
    }
    val b = MutableList(TrackEq.BANDS) { EqBand() }
    for (d in bl) {
        if (d.slot !in 0 until TrackEq.BANDS) continue
        if (!listOf(d.hz, d.db, d.q, d.dynDb, d.threshDb).all { it.isFinite() }) continue
        val shape = EqShape.entries.firstOrNull { it.name == d.shape } ?: continue
        b[d.slot] = EqBand(true, d.on, shape, d.hz, d.db, d.q, d.slope, d.dynDb, d.threshDb)
    }
    return TrackEq(on, if (outDb.isFinite()) outDb else 0f, b).clamped()
}
