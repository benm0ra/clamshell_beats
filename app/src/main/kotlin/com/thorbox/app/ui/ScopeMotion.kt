// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import com.thorbox.app.synth.PathMath
import kotlin.math.exp
import kotlin.math.max

/*
 * How the synth display moves, as plain numbers (ScopeMotionTest checks them without a screen). Nothing here bends the
 * wave: its shape and height are always the sound's own. What moves is light, and the way from one picture to the next.
 */

/**
 * The light on the wave. A note that lands sends a crest of it across, left to right as the signal path runs; while the
 * note is held, the path's own pulse runs along the wave too, in step with the line above it.
 */
class WaveLight {
    /** The light along the wave, 0..1, left to right. */
    val glow = FloatArray(POINTS)
    private var age = 99f; private var force = 0f
    var on = false; private set

    fun strike(how: Float) { age = 0f; force = how.coerceIn(0f, 1f) }
    fun off() { if (on || age < 99f) { glow.fill(0f); on = false; age = 99f } }

    /** [level] 0..1: how loud the held note is now. [time]: the clock the signal path's pulse runs on. */
    fun step(dt: Float, level: Float, time: Float) {
        age += dt
        val crest = age / CROSS; val fade = force * exp(-age / FADE)
        var top = 0f
        for (i in glow.indices) {
            val x = i / (POINTS - 1f)
            val d = crest - x                                    // how long ago the crest was here
            val hit = if (d < 0f) exp(d / 0.03f) else exp(-d / 0.3f)
            val g = max(hit * fade, RUN * level * PathMath.pulse(x, time))
            glow[i] = g; top = max(top, g)
        }
        on = top > 0.01f
        if (!on) glow.fill(0f)
    }

    companion object {
        const val POINTS = 64
        const val CROSS = 0.26f                                  // seconds from edge to edge
        const val FADE = 0.3f
        const val RUN = 0.4f
        /** [glow] at column [c] of [cols]. */
        fun at(glow: FloatArray, c: Int, cols: Int): Float {
            val x = c * (glow.size - 1f) / max(1, cols - 1); val i = x.toInt().coerceIn(0, glow.size - 2); val f = x - i
            return glow[i] + (glow[i + 1] - glow[i]) * f
        }
    }
}

/** From one picture to the next: [left] is how much of the old one still shows, 1 at the change and gone soon after. */
class Morph {
    var left = 0f; private set
    fun start() { left = 1f }
    fun stop() { left = 0f }
    fun step(dt: Float, tau: Float) { left *= exp(-dt / tau); if (left < 0.004f) left = 0f }
}

/**
 * The wake: where the wave was a moment ago, thin and fading behind it. A sound that stands still covers its own wake;
 * one that moves (detune, a filter opening, an LFO) opens it up, so you see how far and how fast.
 */
class WaveWake {
    private val shots = Array(SHOTS) { FloatArray(POINTS) }
    private val age = FloatArray(SHOTS) { 99f }
    private var next = 0; private var since = 99f

    fun step(dt: Float) { since += dt; for (i in age.indices) age[i] = minOf(99f, age[i] + dt) }
    /** Keep the wave as it is now, if it's time for another: [scale] turns its samples into shares of the height. */
    fun keep(w: FloatArray, scale: Float) {
        if (since < EVERY) return
        since = 0f
        val s = shots[next]; val d = w.size / POINTS
        for (i in s.indices) s[i] = w[i * d] * scale
        age[next] = 0f; next = (next + 1) % SHOTS
    }
    fun clear() { age.fill(99f); since = 99f }
    val size get() = SHOTS
    fun wave(i: Int) = shots[i]
    fun light(i: Int): Float { val k = 1f - age[i] / (EVERY * SHOTS); return if (k <= 0f) 0f else 0.62f * k }

    companion object { const val SHOTS = 5; const val POINTS = 256; const val EVERY = 0.06f }
}

/** Where the sound comes from: the engine, or a stand-in when a test watches the display. */
interface WaveSource {
    fun tap(on: Boolean)
    fun live(pre: FloatArray, post: FloatArray, info: FloatArray, follow: Boolean): Boolean
    fun preview(params: FloatArray, note: Int, pre: FloatArray, post: FloatArray, rows: FloatArray, info: FloatArray): Boolean
}
