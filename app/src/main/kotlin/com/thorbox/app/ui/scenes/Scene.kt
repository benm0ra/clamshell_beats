// SPDX-License-Identifier: GPL-3.0-or-later
// SCENES: small animated machines that stand for a sound: a pendulum, a dripping tap, a train set. Each is a tiny
// simulation drawn in dots and moved by what is really playing. Pure Kotlin (no Android), so scenes can be unit-tested.
package com.thorbox.app.ui.scenes

/** What a scene can hear and see this frame. One instance is reused: read it, never keep it. */
class SceneInput {
    /** Seconds since the last frame (0…0.05) and since the scene started. */
    var dt = 0f; var time = 0f
    /** The song position in beats (runs only while [playing]) and the tempo. */
    var beats = 0.0; var bpm = 90f; var playing = false
    /** The instrument's level now, 0…1, smoothed. */
    var level = 0f
    /** Notes or hits that started this frame: count, then note (MIDI, or drum slot 0…15) and velocity 0…1 per hit. */
    var hits = 0; val hitNote = IntArray(16); val hitVel = FloatArray(16)
    /** Notes held now (synth) and the newest one. */
    var held = 0; var lastNote = 60
    /** The sound's own controls, 0…1: what four main things this sound is doing (see each scene for how it uses them). */
    val knob = FloatArray(4)
    /** An effect's XY and whether it is on (FX scenes). */
    var x = 0f; var y = 0f; var on = false
}

/** Where a scene draws: a grid of dots. Colour slots: 0 white, 1…4 the instrument's colour from deep to hot. */
interface SceneCanvas {
    val cols: Int
    val rows: Int
    /** Raise one cell to at least [v] (0…1). Out of range is ignored. */
    fun dot(c: Int, r: Int, v: Float = 1f, slot: Int = 0)
    /** Light a point at a fractional place: shared between its four nearest cells, so slow motion glides. */
    fun point(x: Float, y: Float, v: Float = 1f, slot: Int = 0)
}

/**
 * One scene. Make it with a [seed]: the same seed always gives the same machine, so a sound keeps its scene, and
 * another sound gets another. [frame] runs once per display frame and must not allocate.
 */
interface Scene {
    fun frame(input: SceneInput, out: SceneCanvas)
}

/** A scene in the catalogue. [make] gets the grid size and the seed. */
class SceneSpec(val id: String, val title: String, val blurb: String, val make: (cols: Int, rows: Int, seed: Int) -> Scene)

fun SceneCanvas.line(x0: Float, y0: Float, x1: Float, y1: Float, v: Float = 1f, slot: Int = 0) {
    val n = maxOf(1, kotlin.math.ceil(maxOf(kotlin.math.abs(x1 - x0), kotlin.math.abs(y1 - y0))).toInt())
    for (i in 0..n) { val t = i.toFloat() / n; point(x0 + (x1 - x0) * t, y0 + (y1 - y0) * t, v, slot) }
}
fun SceneCanvas.ring(cx: Float, cy: Float, r: Float, v: Float = 1f, slot: Int = 0) {
    val n = maxOf(8, (r * 6.3f).toInt())
    for (i in 0 until n) { val a = i * 6.2831853f / n; point(cx + kotlin.math.cos(a) * r, cy + kotlin.math.sin(a) * r, v, slot) }
}
fun SceneCanvas.disc(cx: Float, cy: Float, r: Float, v: Float = 1f, slot: Int = 0) {
    for (y in (cy - r).toInt()..(cy + r + 1).toInt()) for (x in (cx - r).toInt()..(cx + r + 1).toInt()) {
        val dx = x - cx; val dy = y - cy
        if (dx * dx + dy * dy <= r * r) dot(x, y, v, slot)
    }
}

/** A small, repeatable random generator (no allocation, same numbers for the same seed on every device). */
class SceneRandom(seed: Int) {
    private var s = if (seed == 0) 0x2545F491 else seed
    fun next(): Float { s = s xor (s shl 13); s = s xor (s ushr 17); s = s xor (s shl 5); return (s ushr 8) / 16777216f }
    fun range(a: Float, b: Float) = a + (b - a) * next()
    fun int(n: Int) = (next() * n).toInt().coerceIn(0, n - 1)
}
