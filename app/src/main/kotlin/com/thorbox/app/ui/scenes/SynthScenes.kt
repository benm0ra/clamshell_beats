// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.scenes

import com.thorbox.model.SynthPatch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * The synth's machines (docs/DESIGN.md, SCENES). Each explains one thing about the sound and is moved by real notes.
 * knob[0] brightness, [1] movement, [2] length (pluck … pad), [3] width / detune (FM: ratio, KEYS: bark).
 * Designed in the browser twin first, then ported line by line. Nothing here allocates after the constructor.
 */

val SYNTH_SCENES: List<SceneSpec> = listOf(
    SceneSpec("rope", "ROPE WALKER", "he walks the wave") { c, r, s -> RopeScene(c, r, s) },
    SceneSpec("springs", "SPRING LINE", "detune drifts them out of step") { c, r, s -> SpringScene(c, r, s) },
    SceneSpec("lift", "THE LIFT", "pitch is a floor") { c, r, s -> LiftScene(c, r, s) },
    SceneSpec("spiro", "DRAWING MACHINE", "a wheel on a wheel: that is FM") { c, r, s -> SpiroScene(c, r, s) },
    SceneSpec("plates", "PLATE SPINNER", "every note spins one up") { c, r, s -> PlateScene(c, r, s) },
    SceneSpec("divers", "HIGH DIVERS", "each note is a springboard") { c, r, s -> DiverScene(c, r, s) },
)

private val FITS_POLY = listOf("rope", "springs", "lift")
private val FITS_MONO = listOf("lift", "rope")
private val FITS_FM = listOf("spiro", "plates", "divers")
private val FITS_KEYS = listOf("divers", "plates", "springs")

/** The scenes that suit a sound: FM draws, KEYS dives, a mono line takes the lift. Any other is a tap away. */
fun synthFits(p: SynthPatch): List<String> = when {
    p.keys.on -> FITS_KEYS
    p.fm.on -> FITS_FM
    p.voice.mono -> FITS_MONO
    else -> FITS_POLY
}

private const val TAU = 6.2831853f
private const val PIF = PI.toFloat()
/** Physics runs in steps of at most this, so 30 and 120 frames a second move alike. */
private const val TICK = 1f / 120f

/** What the synth scenes share: the grid, the scale, fixed physics steps and crisp (unsplit) strokes for the figures. */
private abstract class SynthScene(protected val cols: Int, protected val rows: Int, seed: Int) : Scene {
    protected val rnd = SceneRandom(seed)
    /** 1 on the 40-row stage, 0.6 on a mixer tile. */
    protected val u = rows / 40f
    protected val big = u > 0.8f
    protected var bright = 0f; protected var move = 0f; protected var len = 0f; protected var wide = 0f

    final override fun frame(input: SceneInput, out: SceneCanvas) {
        bright = input.knob[0].coerceIn(0f, 1f); move = input.knob[1].coerceIn(0f, 1f)
        len = input.knob[2].coerceIn(0f, 1f); wide = input.knob[3].coerceIn(0f, 1f)
        for (i in 0 until min(input.hits, input.hitNote.size)) hit(input.hitNote[i], input.hitVel[i].coerceIn(0f, 1f), input.hits, i == input.hits - 1)
        val dt = input.dt.coerceIn(0f, 0.1f)
        val n = ceil(dt / TICK - 0.01f).toInt()
        if (n > 0) { val h = dt / n; for (k in 0 until n) step(input, h) }
        draw(input, out)
    }
    /** A note starts: [of] notes start with it, [last] is the newest. */
    protected abstract fun hit(note: Int, vel: Float, of: Int, last: Boolean)
    protected abstract fun step(inp: SceneInput, dt: Float)
    protected abstract fun draw(inp: SceneInput, o: SceneCanvas)

    protected fun fall(dt: Float, tau: Float) = exp(-dt / tau)
    protected fun clamp(v: Float, a: Float, b: Float) = if (v < a) a else if (v > b) b else v
    protected fun SceneCanvas.px(x: Float, y: Float, v: Float, s: Int) = dot(floor(x + 0.5f).toInt(), floor(y + 0.5f).toInt(), v, s)
    protected fun SceneCanvas.seg(x0: Float, y0: Float, x1: Float, y1: Float, v: Float, s: Int) {
        val n = max(1, ceil(max(abs(x1 - x0), abs(y1 - y0))).toInt())
        for (i in 0..n) px(x0 + (x1 - x0) * i / n, y0 + (y1 - y0) * i / n, v, s)
    }
}

/**
 * ROPE WALKER: the rope he walks is the sound. A note throws the rope, and him; a bright sound makes it jagged, a long
 * one lets it swing on, movement is the wind, width is a second rope drifting apart behind. Now and then a bird lands
 * on the end of his pole, until a loud note.
 */
private class RopeScene(cols: Int, rows: Int, seed: Int) : SynthScene(cols, rows, seed) {
    private val left = (cols * 0.06f).roundToInt()
    private val right = cols - 1 - left
    private val span = (right - left).toFloat()
    private val topY = (rows * rnd.range(0.46f, 0.52f)).roundToInt()
    private val ground = rows - 1
    private val hat = rnd.int(3); private val hatSlot = 3 + rnd.int(2); private val gait = rnd.range(0.8f, 1.15f)
    private val a = FloatArray(MODES); private val v = FloatArray(MODES); private val a2 = FloatArray(MODES); private val v2 = FloatArray(MODES)
    private val nLamp = (cols / 12f).roundToInt().coerceIn(4, 9)
    private val lamp = FloatArray(nLamp)
    private var at = 0.3f; private var dir = 1; private var h = 0f; private var hv = 0f; private var walk = 0f
    private var tilt = 0f; private var tiltV = 0f; private var gust = rnd.range(0f, 6f)
    private var bird = -1f; private var birdIn = rnd.range(24f, 50f); private var birdSide = 1; private var scare = false

    override fun hit(note: Int, vel: Float, of: Int, last: Boolean) {
        val p = clamp((note - 30) / 60f, 0.08f, 0.92f); val e = vel / sqrt(of.toFloat())
        for (m in 0 until MODES) {
            val lift = if (m == 0) 1f - 0.55f * bright else exp(-(m - 1) * (2.6f - 2.3f * bright)) * (0.25f + 1.35f * bright)
            val w = sin((m + 1) * PIF * p) * lift * rows * 0.15f * e * (4f + m * 3.4f)
            v[m] -= w; v2[m] -= w * 0.85f
        }
        if (h > -1.2f) { hv = -rows * (0.55f + 0.7f * vel); h = min(h, -0.6f) }
        lamp[(p * nLamp).toInt().coerceIn(0, nLamp - 1)] = vel
        if (vel > 0.7f) scare = true
    }

    private fun wind() = sin(gust) * 0.6f + sin(gust * 2.3f + 1f) * 0.4f
    /** Each mode's shape along the rope, one row per mode. */
    private val points = right - left + 1
    private val shape = FloatArray(MODES * points) { sin((it / points + 1) * PIF * (it % points) / span) }
    private var blow = 0f
    private fun ropeAt(i: Int, second: Boolean): Float {
        val q = if (second) a2 else a
        var s = 0f; for (m in 0 until MODES) s += q[m] * shape[m * points + i]
        val lim = rows * 0.24f; val belly = shape[i]; val t = i / span
        val sag = rows * (0.06f + 0.13f * (0.35f + 0.65f * len))
        return topY + sag * 4f * t * (1f - t) + blow * belly + (if (second) wide * rows * 0.13f * belly else 0f) + lim * s / (lim + abs(s))
    }
    /** The rope's height at [t] (0…1 along it). */
    private fun ropeY(t: Float): Float {
        val x = clamp(t, 0f, 1f) * span; val i = min(x.toInt(), points - 2); val f = x - i
        return ropeAt(i, false) * (1f - f) + ropeAt(i + 1, false) * f
    }

    override fun step(inp: SceneInput, dt: Float) {
        val damp = 2.8f - 2.3f * len
        for (m in 0 until MODES) {
            val w = 4f + m * 3.4f; val d = damp * (0.7f + m * 0.35f); val w2 = w * (1f + 0.16f * wide)
            v[m] += (-w * w * a[m] - d * v[m]) * dt; a[m] += v[m] * dt
            v2[m] += (-w2 * w2 * a2[m] - d * v2[m]) * dt; a2[m] += v2[m] * dt
        }
        gust += dt * (0.5f + 2.6f * move); val air = wind(); blow = air * move * rows * 0.09f
        val lk = fall(dt, 0.12f + 0.7f * len); for (i in 0 until nLamp) lamp[i] *= lk
        val pace = if (inp.playing) inp.bpm / 90f else if (inp.level > 0.02f) 0.35f else 0.21f
        if (h >= 0f) {
            walk += dt * pace * gait * 2.2f; at += dir * dt * pace * gait * 0.045f
            if (at > 0.9f) { at = 0.9f; dir = -1 }; if (at < 0.1f) { at = 0.1f; dir = 1 }
        }
        hv += rows * 5f * dt; h += hv * dt; if (h >= 0f) { h = 0f; hv = 0f }
        val e = 2f / span; val slope = (ropeY(at + e) - ropeY(at - e)) / 4f
        val lean = slope * 1.3f + air * move * 0.35f + (if (bird >= 0f) birdSide * 0.16f else 0f)
        tiltV += ((lean - tilt) * 70f - tiltV * 5f) * dt; tilt = clamp(tilt + tiltV * dt, -0.9f, 0.9f)
        if (bird < 0f) { birdIn -= dt; scare = false; if (birdIn <= 0f) { bird = 0f; birdSide = rnd.int(2) * 2 - 1 } }
        else {
            if (bird < 20f && (scare && bird > 4f || bird >= 14f)) bird = 20f
            scare = false; bird += dt
            if (bird > 21.4f) { bird = -1f; birdIn = rnd.range(40f, 80f) }
        }
    }

    override fun draw(inp: SceneInput, o: SceneCanvas) {
        val post = topY - (3 * u).roundToInt()
        for (s in 0..1) {
            val x = if (s == 1) right else left; val l = if (s == 1) 1 else -1
            for (y in post until ground) o.dot(x, y, 0.55f, 2)
            var y = topY; while (y < ground) { o.dot(x + l * ((y - topY) * 0.14f).roundToInt(), y, 0.28f, 1); y += 2 }
            for (i in -1..1) { o.dot(x + i, post, 0.8f, 3); o.dot(x + i, ground, 0.4f, 1) }
        }
        // lamps on the ground: each lights for its part of the keyboard
        for (i in 0 until nLamp) {
            val x = left + span * (i + 0.5f) / nLamp; val q = lamp[i]
            o.point(x, ground.toFloat(), 0.22f + 0.78f * q, if (q > 0.35f) 4 else 1); if (q > 0.12f) o.point(x, ground - 1f, q * 0.7f, 3)
        }
        if (wide > 0.06f) for (x in left..right) o.point(x.toFloat(), ropeAt(x - left, true), 0.2f + 0.42f * wide, if (wide > 0.5f) 2 else 1)
        val glow = min(1f, 0.62f + 0.38f * inp.level); val slot = if (inp.level > 0.4f) 4 else 3
        var y0 = ropeAt(0, false)
        for (x in left until right) {
            val y1 = ropeAt(x + 1 - left, false); val n = ceil(abs(y1 - y0)).toInt().coerceIn(1, 6)
            for (k in 0 until n) o.point(x + k.toFloat() / n, y0 + (y1 - y0) * k / n, glow, slot)
            y0 = y1
        }
        o.point(right.toFloat(), y0, glow, slot)
        // him
        val x = left + span * at; val fy = max(ropeY(at) + h, rows * 0.31f); val lean = -tilt * 3.2f * u
        val hipX = x + lean * 0.3f; val hipY = fy - 3.2f * u; val shX = x + lean * 0.75f; val shY = fy - 6 * u; val hdX = x + lean * 1.1f; val hdY = fy - 8.6f * u
        if (h < -1.2f) { o.seg(hipX, hipY, x - 1.8f * u, fy - 1.2f * u, 0.95f, 0); o.seg(hipX, hipY, x + 1.8f * u, fy - 1.2f * u, 0.95f, 0) }
        else {
            val sw = sin(walk * PIF)
            o.seg(hipX, hipY, x + sw * 2 * u, fy - 1f - (if (sw > 0) 0f else 0.6f * abs(cos(walk * PIF))), 0.95f, 0)
            o.seg(hipX, hipY, x - sw * 2 * u, fy - 1f, 0.95f, 0)
        }
        o.seg(hipX, hipY, shX, shY, 1f, 0)
        val cx = shX + dir * 0.6f; val cy = shY + 1.2f * u; val dx = cos(tilt) * 11 * u; val dy = sin(tilt) * 11 * u
        for (i in -10..10) { val k = i / 10f; o.point(cx + dx * k, cy + dy * k + k * k * 1.5f * u, 0.8f, if (abs(i) > 8) 4 else 2) }
        o.disc(hdX, hdY, max(0.8f, 1.5f * u), 1f, 0)
        val hy = hdY - max(1.4f, 2 * u)
        when (hat) {
            0 -> {
                for (i in -2..2) o.point(hdX + i * u * 0.9f, hy, 1f, hatSlot); o.point(hdX, hy - 1, 1f, hatSlot)
                if (big) { o.point(hdX - 1, hy - 1, 1f, hatSlot); o.point(hdX + 1, hy - 1, 1f, hatSlot); o.point(hdX, hy - 2, 0.8f, hatSlot) }
            }
            1 -> {                                                       // a scarf that shows the wind
                o.point(hdX, hy, 1f, hatSlot); o.point(hdX - dir * 1.4f * u, hy + 0.6f * u, 0.9f, hatSlot)
                o.point(hdX - dir * 2.6f * u - wind() * move, hy + 1.4f * u + sin(gust * 3) * 0.5f, 0.7f, hatSlot)
            }
            else -> { for (i in -1..1) o.point(hdX + i * u, hy, 1f, hatSlot); o.point(hdX + dir * 2 * u, hy + 0.8f * u, 1f, hatSlot) }
        }
        if (bird >= 0f) {
            var bx = cx + dx * birdSide; var by = cy + dy * birdSide + 1.5f * u - 1.6f
            val fly = bird < 1.4f || bird >= 20f; val flap = sin(bird * 30f) > 0f
            if (bird < 1.4f) { val k = 1f - bird / 1.4f; bx += birdSide * k * cols * 0.3f; by -= k * rows * 0.45f }
            if (bird >= 20f) { val k = (bird - 20f) / 1.4f; bx += birdSide * k * k * cols * 0.4f; by -= k * rows * 0.6f }
            o.point(bx, by, 1f, 4); o.point(bx - birdSide, by - 1, 1f, 4)
            o.point(bx + birdSide, by + (if (!fly) 0f else if (flap) -1f else 1f), 0.9f, 3)
            if (fly) o.point(bx + birdSide * 0.2f, by + (if (flap) -1.6f else 1f), 0.8f, 3)
        }
    }
    private companion object { const val MODES = 7 }
}

/**
 * SPRING LINE: a row of weights on springs, in step until the sound is wide. DETUNE sets their clocks apart, so width is a
 * wave you watch roll along the row and fold flat again. Notes pull the weights under them, length is how long they
 * bounce, movement rocks the beam. The keeper on the beam swings his legs in time and nods off when nothing plays.
 */
private class SpringScene(cols: Int, rows: Int, seed: Int) : SynthScene(cols, rows, seed) {
    private val n = (cols / rnd.range(7f, 8.6f)).roundToInt().coerceIn(6, 13)
    private val beam = (rows * 0.3f).roundToInt()
    private val a = FloatArray(n) { rows * 0.05f }; private val v = FloatArray(n); private val hot = FloatArray(n)
    private val order: FloatArray
    private val r0: Float; private val side: Int; private val odd: Int; private val kind: Int
    private var rock: Float; private var nod = 0f; private var quiet = 0f; private var kick = 0f
    private val x0 = cols * 0.08f; private val span = cols * 0.84f; private val gap = span / n
    init {
        val shape = rnd.int(3)
        r0 = rnd.range(1.3f, 1.75f) * max(0.7f, u); side = rnd.int(2) * 2 - 1; odd = rnd.int(n); kind = rnd.int(3)
        order = FloatArray(n) { i -> val k = i / (n - 1f); when (shape) { 0 -> k; 1 -> 1f - abs(2 * k - 1); else -> abs(2 * k - 1) } }
        rock = rnd.range(0f, 6f)
    }

    override fun hit(note: Int, vel: Float, of: Int, last: Boolean) {
        val at = clamp((note - 36) / 48f, 0f, 1f) * (n - 1)
        for (k in 0 until n) { val d = k - at; val g = exp(-d * d / 2.2f); v[k] += vel * rows * (0.32f + 1.25f * g) / sqrt(of.toFloat()); hot[k] = max(hot[k], vel * g) }
        kick = vel; quiet = 0f
    }

    override fun step(inp: SceneInput, dt: Float) {
        quiet += dt; kick *= fall(dt, 0.22f); rock += dt * (0.4f + 2.2f * move)
        val base = 6.4f - 2.6f * len; val damp = 1.25f - 1.12f * len; val calm = rows * 0.045f; val hk = fall(dt, 0.18f + 1.1f * len)
        for (i in 0 until n) {
            val w = base * (1f + wide * 0.3f * (order[i] - 0.5f)); val e = a[i] * a[i] + v[i] * v[i] / (w * w)
            val d = if (e < calm * calm) -0.6f else damp                 // small swings are kept alive: silence is a slow breath
            v[i] += (-w * w * a[i] - d * v[i]) * dt; a[i] += v[i] * dt; hot[i] *= hk
        }
        nod += ((if (quiet > 9f && !inp.playing) 1f else 0f) - nod) * min(1f, dt * 2f)
    }

    private fun beamY(k: Float) = beam + sin(rock) * move * rows * 0.1f * (k - 0.5f) * 2f

    override fun draw(inp: SceneInput, o: SceneCanvas) {
        for (i in 0..span.toInt()) o.point(x0 + i, beamY(i / span), 0.85f, 2)
        for (s in 0..1) { val k = if (s == 1) 0.96f else 0.04f; var y = 0; while (y < beamY(k) - 1) { o.px(x0 + span * k, y.toFloat(), 0.35f, 1); y += 2 } }
        val rest = rows * (0.24f + 0.13f * len); val lim = rows * 0.2f; val floorY = rows - 1
        for (i in 0 until n) {
            val k = (i + 0.5f) / n; val top = beamY(k); val y = top + rest + lim * a[i] / (lim + abs(a[i])); val cx = (x0 + gap * (i + 0.5f)).roundToInt()
            val lit = hot[i] > 0.4f; val turns = max(3, (rest / 2.1f).roundToInt())
            for (j in 1..turns) o.dot(cx + (if (j % 2 == 1) -1 else 1), (top + (y - r0 - top) * j / (turns + 0.6f)).roundToInt(), 0.5f + 0.2f * bright + 0.3f * hot[i], if (lit) 3 else 2)
            val r = r0 * (if (i == odd) 1.35f else 1f) * (1f + 0.3f * hot[i]); val s = if (lit) 4 else if (bright > 0.62f) 3 else 2
            for (q in floor(y - r).toInt()..(y + r + 1).toInt()) for (c in floor(cx - r).toInt()..(cx + r + 1).toInt()) {
                val dx = abs(c - cx).toFloat(); val dy = abs(q - y)
                val m = when (kind) { 0 -> sqrt(dx * dx + dy * dy); 1 -> max(dx, dy) * 1.12f; else -> (dx + dy) * 0.8f }
                val e = r + 0.5f - m
                if (e > 0f) o.dot(c, q, min(1f, e) * (0.6f + 0.3f * bright + 0.3f * hot[i]), s)
            }
            if (bright > 0.3f && r > 1f) o.dot(cx - 1, (y - 0.6f * r).roundToInt(), bright, 4)
            val h = (floorY - y) / (rows * 0.5f); val sw = max(0.5f, r * (1.3f - 0.6f * h)).toInt()
            for (c in -sw..sw) o.dot(cx + c, floorY, max(0.12f, 0.5f - 0.35f * h), if (lit) 3 else 1)
        }
        // the keeper
        val kx = if (side > 0) 1f - 1f / n else 1f / n; val sx = (x0 + span * kx).roundToInt(); val sy = beamY(kx).roundToInt()
        val asleep = quiet > 9f && !inp.playing
        val b = if (inp.playing) sin((inp.beats % 2.0).toFloat() * PIF) else sin(inp.time * 1.4f) * 0.6f
        val y = sy - 1 - (if (kick > 0.55f) 1 else 0); val hh = if (big) 3 else 1
        for (i in 0 until hh) o.dot(sx, y - i, 1f, 0)
        val nd = nod.roundToInt(); val hx = sx + nd * side; val hy = y - hh + nd
        if (big) {
            for (c in 0..1) { o.dot(hx + c, hy, 1f, 0); o.dot(hx + c, hy - 1, 1f, 0); o.dot(hx + c, hy - 2, 1f, 3) }
            o.dot(hx + (if (side > 0) -1 else 2), hy - 2, 0.9f, 3); o.dot(sx + side, y - 1, 0.7f, 0)
        } else { o.dot(hx, hy, 1f, 0); o.dot(hx, hy - 1, 1f, 3) }
        for (i in 0..1) {
            val q = (if (i == 1) -b else b) * (if (asleep) 0.1f else 1f); val lx = sx + i * 2f
            o.dot(sx + i * 2, sy + 1, 1f, 0); o.point(lx + q * 0.9f, sy + 2f, 1f, 0); if (big) o.point(lx + q * 1.6f, sy + 3f, 1f, 0)
        }
        if (asleep) { val z = (inp.time * 0.5f) % 1f; o.point(hx + 3 + z * 3, hy - 2 - z * 4, 1f - z, 3) }
    }
}

/**
 * THE LIFT: pitch is a floor, and the newest note calls the lift. A short sound snaps between floors, a long one glides;
 * brightness is how many windows are still lit, movement swings the car, width sends a second lift lagging behind. The
 * passenger never gets a say; someone on another floor gives up waiting.
 */
private class LiftScene(cols: Int, rows: Int, seed: Int) : SynthScene(cols, rows, seed) {
    private val floors = max(4, rows / 8); private val fh = rows / floors
    private val mid = (cols * (if (rnd.int(2) == 1) 0.42f else 0.58f)).toInt(); private val cw = max(5, (7 * u).roundToInt()); private val foot = rows - 1
    private val half = ceil(cw / 2f).toInt()
    /** The second lift's shaft: on the roomier side. */
    private val far = if (mid * 2 < cols) 1 else -1; private val mid2 = mid + far * (cols * 0.34f).roundToInt()
    private val lit = FloatArray(floors); private val plant = rnd.int(floors); private val win = FloatArray(floors * 32) { rnd.next() }
    private var y = foot.toFloat(); private var vy = 0f; private var y2 = y; private var v2 = 0f; private var goal = 0
    private var door = 0f; private var sway = rnd.range(0f, 6f); private var swing = 0f; private var swV = 0f; private var squash = 0f; private var sqV = 0f
    private var mate = rnd.int(floors); private var mateX = mid + cols * 0.2f; private var out = 0f; private var strides = 0f; private var walking = false

    private fun floorY(f: Int) = foot - f * fh
    private fun near() = abs(y - floorY(goal)) < 1f && abs(vy) < rows * 0.35f

    override fun hit(note: Int, vel: Float, of: Int, last: Boolean) {
        val f = floor((note - 30) / 48f * floors).toInt().coerceIn(0, floors - 1)
        lit[f] = vel; if (last) goal = f
        swV += (if (note % 2 == 0) 1f else -1f) * vel * 5f / sqrt(of.toFloat()); sqV += vel * 9f / sqrt(of.toFloat())
    }

    override fun step(inp: SceneInput, dt: Float) {
        val w = 15f - 11.5f * len; val z = 0.72f + 0.25f * len; val to = floorY(goal)
        vy += ((to - y) * w * w - 2f * z * w * vy) * dt; y = min(foot + 1f, y + vy * dt)
        val w2 = w * (1f - 0.55f * wide); v2 += ((to - y2) * w2 * w2 - 1.2f * w2 * v2) * dt; y2 = min(foot + 1f, y2 + v2 * dt)
        sqV += (-squash * 220f - sqV * 11f) * dt; squash += sqV * dt
        swV += (-swing * 22f - swV * 1.6f) * dt; swing += swV * dt; sway += dt * (0.6f + 3f * move)
        val open = near(); door += ((if (open) 1f else 0f) - door) * min(1f, dt * (if (open) 16f else 26f))
        val lk = fall(dt, 0.18f + 1.1f * len); for (f in 0 until floors) lit[f] *= lk
        val want = if (mate == goal && open) mid + cw / 2f + 3f else mid + (if (mate % 2 == 1) 1f else -1f) * cols * 0.2f
        val d = want - mateX; walking = abs(d) > 0.6f
        if (walking) { mateX += sign(d) * cols * 0.09f * dt; strides += dt * 11f }
        if (mate == goal) out = 0f else out += dt
        if (out > 9f) { out = 0f; mate = (mate + 1 + rnd.int(floors - 1)) % floors; mateX = if (rnd.int(2) == 1) 2f else cols - 3f }
    }

    private fun man(o: SceneCanvas, xf: Float, yf: Float, stride: Float, hat: Int) {
        val x = floor(xf + 0.5f).toInt(); val y = floor(yf + 0.5f).toInt(); val s = (sin(stride) * 1.2f).roundToInt()
        if (fh >= 8) {
            o.dot(x - 1 + s, y, 1f, 0); o.dot(x + 1 - s, y, 1f, 0); for (i in 1..4) o.dot(x, y - i, 1f, 0); o.dot(x + 1, y - 4, 1f, 0)
            if (hat > 0) { o.dot(x, y - 5, 1f, hat); o.dot(x + 1, y - 5, 1f, hat) }
        } else { for (i in 0..2) o.dot(x, y - i, 1f, 0); if (hat > 0) o.dot(x, y - 3, 1f, hat) }
    }

    override fun draw(inp: SceneInput, o: SceneCanvas) {
        val pace = max(4, (6 * u).roundToInt())
        val two = wide > 0.06f
        for (f in 0 until floors) {
            val yy = floorY(f); val on = lit[f] > 0.25f
            for (c in 0 until cols) if (abs(c - mid) > cw / 2f + 1f && !(two && abs(c - mid2) <= cw / 2f + 1f)) o.dot(c, yy, if (on) 0.75f else 0.3f, if (on) 3 else 1)
            var k = 0; var c = 3
            while (c < cols - 3) {
                if (abs(c - mid) >= cw / 2f + 4f && !(two && abs(c - mid2) < cw / 2f + 4f)) {
                    val q = win[f * 32 + (k++ % 32)]
                    if (q < bright * 0.85f + (if (on) 0.08f else 0f)) {
                        val v = 0.28f + 0.3f * q + 0.45f * lit[f]; val top = yy - (fh * 0.68f).roundToInt(); val s = if (on) 4 else 2
                        for (i in 0..1) for (j in 0..1) o.dot(c + i, top + j, v, s)
                    }
                }
                c += pace
            }
            o.dot(mid + half + 2, yy - (fh * 0.5f).roundToInt(), if (goal == f) 1f else 0.3f, if (goal == f) 4 else 1)      // the call lamp
        }
        for (r in 0 until rows) { o.dot(mid - half - 1, r, 0.42f, 2); o.dot(mid + half + 1, r, 0.42f, 2) }
        val hang = swing * 0.35f * u + sin(sway) * move * 2.2f * u; val hw = cw / 2f - 0.5f
        if (two) {
            val g = 0.4f + 0.45f * wide; val x = mid2 - hang * 0.6f; val t = y2 - fh + 2f
            for (r in 0 until rows) { o.dot(mid2 - half - 1, r, 0.3f + 0.12f * wide, 1); o.dot(mid2 + half + 1, r, 0.3f + 0.12f * wide, 1) }
            var r = 0; while (r < t) { o.point(x, r.toFloat(), g * 0.7f, 2); r += 2 }
            for (i in 0..cw - 2) { o.point(x - cw / 2f + 1 + i, t, g, 2); o.point(x - cw / 2f + 1 + i, y2 - 1, g, 2) }
            for (i in 1 until fh - 2) { o.point(x - cw / 2f + 1, t + i, g, 2); o.point(x + cw / 2f - 1, t + i, g, 2) }
        }
        val top = y - fh + 2f; val cx = mid + hang; val sq = clamp(squash, -1.4f, 1.4f)
        var r = 0; while (r < top) { val t = r / max(1f, top); o.point(cx - hang + hang * t * t + sin(t * 9f + inp.time * 24f) * min(6f, abs(swV)) * 0.05f * u, r.toFloat(), 0.6f, 3); r++ }
        var i = -hw; while (i <= hw) { o.point(cx + i, top + sq * 0.4f, 1f, 4); o.point(cx + i, y - 1, 0.9f, 3); i += 0.5f }
        val tall = y - 1f - top
        i = 0f; while (i <= tall) { o.point(cx - hw, top + i, 0.9f, 3); o.point(cx + hw, top + i, 0.9f, 3); i += 0.5f }
        if (door < 0.9f) { i = 1f; while (i < tall) { val v = 0.55f * (1f - door * 0.6f); o.point(cx - door * hw, top + i, v, 2); o.point(cx + door * hw, top + i, v, 2); i += 1f } }
        man(o, cx - 0.4f, y - 2f - clamp(vy / rows * u, 0f, 2.4f * u), 0f, 0)          // his feet leave the floor when it drops
        man(o, mateX, floorY(mate) - 1f, if (walking) strides else 0f, 3)
        val px = mid + -far * (cols * 0.27f).roundToInt(); val py = floorY(plant) - 1     // a pot plant, nothing to do with anything
        o.dot(px, py, 0.8f, 2); o.dot(px, py - 1, 0.8f, 3); o.point(px - 1 + sin(inp.time + plant) * 0.3f, py - 2f, 0.8f, 3); o.point(px + 1 + sin(inp.time * 0.8f) * 0.3f, py - 2f, 0.8f, 3)
    }
}

/**
 * DRAWING MACHINE: FM is a wheel riding on a wheel. Brightness (TONE) grows the small wheel, the ratio adds petals, length
 * is how long the ink lasts, movement turns the sheet, and a note throws the drawing open. The man at the handle winds
 * exactly as fast as the pen goes.
 */
private class SpiroScene(cols: Int, rows: Int, seed: Int) : SynthScene(cols, rows, seed) {
    private val cx = (cols * 0.58f).roundToInt().toFloat(); private val cy = (rows - 1) * 0.5f; private val fit = rows * 0.47f
    private val flat = clamp(cols * 0.37f / fit, 1f, 1.35f)
    private val flip = rnd.int(2) * 2 - 1; private val extra = rnd.int(3); private val hat = 3 + rnd.int(2)
    private var t = rnd.range(0f, 6f); private var rot = rnd.range(0f, 3f); private var pop = 1f; private var popV = 0f; private var ink = 0.3f
    private var hot = 0f; private var mod = 0.2f; private var crank = 0f; private var push = 0f

    override fun hit(note: Int, vel: Float, of: Int, last: Boolean) { popV += 2.6f * vel / sqrt(of.toFloat()); hot = max(hot, vel); push = 1f }

    override fun step(inp: SceneInput, dt: Float) {
        popV += ((1f - pop) * 150f - popV * 10f) * dt; pop = clamp(pop + popV * dt, 0.75f, 1.1f)
        hot *= fall(dt, 0.15f + 0.7f * len); push *= fall(dt, 0.2f)
        val on = inp.held > 0
        ink += ((if (on || inp.level > 0.03f) 1f else 0.3f) - ink) * min(1f, dt * (if (on) 10f else 1.2f))
        mod += ((0.03f + 0.4f * bright) * (0.7f + 0.3f * min(1f, inp.level + hot)) - mod) * min(1f, dt * 8f)
        rot = (rot + dt * (move * 1.1f + 0.03f) * flip) % TAU
        val speed = 0.9f + 3.4f * ink * (0.5f + 0.5f * min(1f, inp.level * 1.4f)); t = (t + speed * dt) % TAU; crank = (crank + speed * dt * 2.2f) % TAU
    }

    override fun draw(inp: SceneInput, o: SceneCanvas) {
        val q = 2 + (wide * (if (big) 6f else 3f)).roundToInt() + (if (extra == 2) 1 else 0)
        val r1 = 1f - mod; val r2 = mod; val r = fit * pop * (0.8f + 0.2f * ink); val rx = r * flat
        // the curve, walked back from the pen by two turning wheels (no trigonometry per dot): fresh ink is hot, old ink deep
        val reach = TAU * (0.3f + 0.7f * len); val n = ceil(reach * rx * (r1 + r2 * q) * 0.95f).toInt().coerceIn(8, 520); val st = -reach / n
        var c1 = cos(t + rot); var s1 = sin(t + rot); var c2 = cos(-t * q + rot); var s2 = sin(-t * q + rot)
        val dc1 = cos(st); val ds1 = sin(st); val dc2 = cos(-st * q); val ds2 = sin(-st * q)
        val wx = cx + c1 * r1 * rx; val wy = cy + s1 * r1 * r; val px = wx + c2 * r2 * rx; val py = wy + s2 * r2 * r
        for (i in 0..n) {
            val f = 1f - i.toFloat() / n
            o.point(cx + (c1 * r1 + c2 * r2) * rx, cy + (s1 * r1 + s2 * r2) * r, (0.5f + 0.5f * f) * (0.6f + 0.4f * ink), if (f > 0.9f - 0.6f * hot) 4 else if (f > 0.5f) 3 else 2)
            var z = c1 * dc1 - s1 * ds1; s1 = s1 * dc1 + c1 * ds1; c1 = z
            z = c2 * dc2 - s2 * ds2; s2 = s2 * dc2 + c2 * ds2; c2 = z
        }
        // the machine: the arm, the wheel it carries, the pen
        val al = sqrt((wx - cx) * (wx - cx) + (wy - cy) * (wy - cy)); var k = 0f
        while (k < al) { o.point(cx + (wx - cx) * k / al, cy + (wy - cy) * k / al, 0.4f, 1); k += 2f }
        o.disc(cx, cy, max(0.6f, 1.2f * u), 0.9f, 2)
        val wr = max(1.2f, r2 * r * 0.9f); val m = max(8, (wr * 4).toInt())
        for (i in 0 until m) { val g = i * TAU / m; o.point(wx + cos(g) * wr * flat * 0.9f, wy + sin(g) * wr * 0.9f, 0.55f, 2) }
        val bx = px.roundToInt(); val by = py.roundToInt()
        for (i in 0..1) for (j in 0..1) o.dot(bx + i, by + j, 1f, 0)
        if (hot > 0.4f) { o.dot(bx - 1, by, 1f, 4); o.dot(bx + 2, by + 1, 1f, 4); o.dot(bx, by - 1, 1f, 4); o.dot(bx + 1, by + 2, 1f, 4) }
        // the man and his handle
        val mx = (cols * 0.07f).roundToInt().toFloat(); val fl = rows - 2f; val hx = mx + (6 * u).roundToInt(); val hy = fl - (5 * u).roundToInt()
        val c = cos(crank); val s = sin(crank); val rr = max(1.4f, 2.3f * u)
        o.ring(hx, hy, rr, 0.75f, 3); o.point(hx + c * rr, hy + s * rr, 1f, 4); o.seg(hx, hy + rr + 1, hx, fl, 0.5f, 1)
        var g = 0; while (g < cols) { o.dot(g, rows - 1, 0.24f, 1); g += 2 }
        val lean = (c * 1.2f * u).roundToInt(); val top = fl - (6 * u).roundToInt(); val hop = if (push > 0.5f) 1 else 0
        o.seg(mx - 1, fl, mx, fl - 3 * u, 1f, 0); o.seg(mx + 2 * u, fl, mx, fl - 3 * u, 1f, 0); o.seg(mx, fl - 3 * u, mx + lean, top, 1f, 0)
        o.seg(mx + lean, top + 1, hx + c * rr - 1, hy + s * rr, 0.85f, 0)
        o.disc(mx + lean, top - max(1f, 1.8f * u) - hop, max(0.6f, 1.4f * u), 1f, 0)
        if (big) for (i in -1..2) o.px(mx + lean + i, top - 4 - hop, if (i == 2) 0.8f else 1f, hat)
    }
}

/**
 * PLATE SPINNER: a note spins its plate up; LENGTH is how long before it wobbles, so a pluck keeps the poor man running
 * and a pad lets him rest. Brightness is the shine that chases round, movement bends the poles, width is the china. With
 * nothing playing he still saves the worst one.
 */
private class PlateScene(cols: Int, rows: Int, seed: Int) : SynthScene(cols, rows, seed) {
    private val n = (cols / rnd.range(12f, 15f)).roundToInt().coerceIn(4, 8); private val ground = rows - 2f; private val gap = cols / n.toFloat()
    private val spin = FloatArray(n); private val ph = FloatArray(n); private val hot = FloatArray(n); private val tall = FloatArray(n); private val bend = FloatArray(n); private val bv = FloatArray(n)
    private var x = cols * 0.5f; private var vx = 0f; private var goal = -1; private var run = 0f; private var reach = 0f; private var idle = rnd.range(3f, 6f); private var face = 1f; private var sweat = 0f; private var turn = 0f
    private val cap = rnd.int(2) == 1
    private val rim = max(10, min(gap * 0.43f * 5f, 40f).roundToInt()); private val rc = FloatArray(rim) { cos(it * TAU / rim) }; private val rs = FloatArray(rim) { sin(it * TAU / rim) }
    init { for (i in 0 until n) { tall[i] = rnd.range(0.5f, 0.72f); ph[i] = rnd.range(0f, 6f); spin[i] = 0.18f + 0.2f * rnd.next() } }

    override fun hit(note: Int, vel: Float, of: Int, last: Boolean) {
        val k = floor((note - 33) / 54f * n).toInt().coerceIn(0, n - 1)
        spin[k] = min(1f, 0.55f + 0.5f * vel); hot[k] = vel; bv[k] += (if (k % 2 == 1) -1f else 1f) * vel * 16f * u; goal = k; turn = 0f
    }

    override fun step(inp: SceneInput, dt: Float) {
        if (goal < 0) { idle -= dt; if (idle < 0f) { var w = 0; for (i in 1 until n) if (spin[i] < spin[w]) w = i; goal = w; idle = rnd.range(2.5f, 5f) } }
        val life = 0.55f + 7f * len * len; var worst = 1f; val hk = fall(dt, 0.12f + 0.5f * len)
        for (i in 0 until n) {
            spin[i] = max(0.05f, spin[i] * fall(dt, if (spin[i] < 0.3f) life * 2f else life)); hot[i] *= hk; worst = min(worst, spin[i])
            ph[i] = (ph[i] + dt * (3f + 13f * spin[i])) % (TAU * 10f)
            bv[i] += (-90f * bend[i] - 4f * bv[i]) * dt; bend[i] += bv[i] * dt
        }
        var want = 0f; reach *= fall(dt, 0.18f)
        if (goal >= 0) {
            val d = gap * (goal + 0.5f) - 2.5f * u * face - x
            if (abs(d) > 1.2f) { want = sign(d) * min(cols * 1.5f, 30f * u + abs(d) * 9f); if (abs(d) > 5f * u + 1f) face = sign(d) }
            else { turn += dt; reach = 1f; if (turn > 0.05f && spin[goal] < 0.5f) spin[goal] = min(0.8f, spin[goal] + dt * 3f); if (turn > 0.55f) goal = -1 }
        }
        vx += (want - vx) * min(1f, dt * 14f); x = clamp(x + vx * dt, 2f, cols - 3f); run = (run + abs(vx) * dt * 0.32f / u) % (TAU * 10f)
        sweat = clamp(sweat + dt * (if (worst < 0.16f && inp.playing) 1f else -1f), 0f, 1.2f)
    }

    override fun draw(inp: SceneInput, o: SceneCanvas) {
        val r = min(gap * 0.43f, (3.2f + 3.4f * wide) * max(0.6f, u) + 0.6f)
        for (i in 0 until n) {
            val px = gap * (i + 0.5f); val wind = sin(inp.time * (0.7f + 2.6f * move) + i * 0.9f) * move * 3.2f * u; val top = ground - rows * tall[i]; val tx = px + bend[i] + wind
            val m = ceil(ground - top).toInt()
            for (j in 0..m) { val t = j.toFloat() / m; o.point(px + (tx - px) * t * t, ground - (ground - top) * t, 0.34f + 0.3f * hot[i] * t, if (hot[i] > 0.4f) 3 else 1) }
            // flat and quiet when fast, a sickening roll when slow
            val slow = 1f - spin[i]; val tl = slow * slow * 0.95f; val roll = cos(ph[i]) * tl * 0.8f; val open = 0.16f + 0.5f * abs(sin(ph[i])) * tl
            val y = top + slow * slow * 1.4f * u - 0.6f; val cr = cos(roll); val sr = sin(roll); val s = if (hot[i] > 0.35f) 4 else if (spin[i] > 0.5f) 3 else 2
            for (j in 0 until rim) { val ex = rc[j] * r; val ey = rs[j] * r * open; o.point(tx + ex * cr - ey * sr * 0.3f, y + ey + ex * sr, 0.4f + 0.3f * bright + 0.3f * spin[i], s)
                if (j % 2 == 0) o.point(tx + (ex * cr - ey * sr * 0.3f) * 0.5f, y + (ey + ex * sr) * 0.5f, bright * (0.35f + 0.45f * spin[i]), s) }                // the glaze
            for (j in 0..(3 * bright).roundToInt()) { val q = ph[i] * 1.7f - j * 0.38f; val ex = cos(q) * r * 0.72f; o.point(tx + ex, y + sin(q) * r * open * 0.7f + ex * sr, (1f - j * 0.2f) * (0.35f + 0.65f * spin[i]), 4) }
        }
        // the man
        val sp = min(1f, abs(vx) / (cols * 0.5f)); val mx = floor(x + 0.5f); val lean = (sp * 1.6f * sign(vx) * u).roundToInt(); val bob = if (sp > 0.1f && sin(run * 2) > 0) 1 else 0
        val hip = ground - (3 * u).roundToInt() - bob; val sh = hip - max(1, (3 * u).roundToInt()); val hd = sh - max(1, (1.7f * u).roundToInt())
        val st = sin(run) * 2.4f * u * min(1f, sp * 3f); val stand = if (sp < 0.1f) u else 0f; val going = sp > 0.1f; val lx = mx + lean
        o.seg(mx, hip, mx + st + stand, ground - (if (st > 0 && going) 1 else 0), 1f, 0); o.seg(mx, hip, mx - st - stand, ground - (if (st < 0 && going) 1 else 0), 1f, 0)
        o.seg(mx, hip, lx, sh, 1f, 0)
        if (reach > 0.2f) { o.seg(lx, sh, lx + face * 2.4f * u, sh - 2.6f * u, 1f, 0); o.seg(lx, sh, lx + face * u, sh - 3.2f * u, 0.8f, 0) }
        else if (sp > 0.15f) { o.seg(lx, sh + 1, lx + face * 2.4f * u, sh + sin(run) * 1.2f, 0.9f, 0); o.seg(lx, sh + 1, lx - face * 2 * u, sh + 1 - sin(run) * 1.2f, 0.7f, 0) }
        else { o.seg(mx, sh + 1, mx - 1.6f * u, hip, 0.8f, 0); o.seg(mx, sh + 1, mx + 1.6f * u, hip, 0.8f, 0) }
        o.disc(lx, hd, max(0.6f, 1.4f * u), 1f, 0)
        if (big) { for (i in -1..1) o.px(lx + i, hd - 2, 1f, if (cap) 4 else 3); if (cap) o.px(lx + 2 * face, hd - 2, 0.9f, 4) else o.px(lx, hd - 3, 1f, 3) }
        if (sweat > 0.8f) { val z = (inp.time * 1.6f) % 1f; o.point(lx - face * (2 + z * 2) * u, hd - 1 + z * 3 * u, 1f - z, 4) }
        var c = 0; while (c < cols) { o.dot(c, rows - 1, 0.26f, 1); c += 2 }
    }
}

/**
 * HIGH DIVERS: a struck tine is a springboard. A note sends the diver off its board (low, middle, high), LENGTH is how long
 * the board rings and how long they hang in the air, BARK the splash, movement the swell, brightness the glitter. The one
 * at the top leans out and looks down. Once in a while a duck swims past, unbothered.
 */
private class DiverScene(cols: Int, rows: Int, seed: Int) : SynthScene(cols, rows, seed) {
    private val boards = if (rows < 32) 2 else 3
    private val tower = (cols * rnd.range(0.11f, 0.16f)).roundToInt(); private val sea = (rows * rnd.range(0.76f, 0.83f)).roundToInt(); private val mirror = rnd.int(2) == 1
    private val by = FloatArray(boards) { (rows * ((if (boards == 3) 0.6f - 0.18f * it else 0.57f - 0.28f * it) + rnd.range(-0.02f, 0.02f))).roundToInt().toFloat() }
    private val bl = IntArray(boards) { (cols * ((if (boards == 3) 0.23f - 0.07f * it else 0.27f - 0.11f * it) + rnd.range(-0.02f, 0.02f))).roundToInt() }
    private val bend = FloatArray(boards); private val bv = FloatArray(boards); private val bhot = FloatArray(boards)
    private val air = FloatArray(D) { -1f }; private val x = FloatArray(D); private val y = FloatArray(D); private val vx = FloatArray(D); private val vy = FloatArray(D); private val an = FloatArray(D); private val av = FloatArray(D)
    private val sx = FloatArray(S); private val sy = FloatArray(S); private val su = FloatArray(S); private val sv = FloatArray(S); private val sl = FloatArray(S)
    private val glitter = FloatArray(cols * rows) { rnd.next() }
    private val w = FloatArray(cols); private val wv = FloatArray(cols)
    private var nd = 0; private var ns = 0; private var duck = -1f; private var duckIn = rnd.range(18f, 40f); private var wait = 0f; private var clock = 0f; private val hat = rnd.int(2)

    private fun SceneCanvas.soft(px: Float, py: Float, v: Float, s: Int) = point(if (mirror) cols - 1 - px else px, py, v, s)
    private fun SceneCanvas.hard(px: Float, py: Float, v: Float, s: Int) { val c = floor(px + 0.5f).toInt(); dot(if (mirror) cols - 1 - c else c, floor(py + 0.5f).toInt(), v, s) }
    private fun line(c: Int) = sea + w[c] + sin(c * 0.13f + clock * (1f + 2.4f * move)) * move * 2f * u + sin(c * 0.31f - clock * 1.1f) * (0.25f + move * 0.6f) * u

    override fun hit(note: Int, vel: Float, of: Int, last: Boolean) {
        val b = if (note < 54) 0 else if (note < 66 || boards == 2) 1 else 2
        bv[b] += rows * (0.8f + 0.8f * vel); bhot[b] = vel; wait = 0f
        air[nd] = 0f; x[nd] = (tower + bl[b]).toFloat(); y[nd] = by[b] - 1f; vx[nd] = cols * (0.17f + 0.26f * ((note * 5) % 12) / 12f); vy[nd] = -rows * (0.5f + 0.45f * vel)
        av[nd] = (if (vel > 0.45f) 1f else 0.35f) * (7 + (note * 7) % 5); an[nd] = 0f; nd = (nd + 1) % D
    }

    override fun step(inp: SceneInput, dt: Float) {
        wait += dt; clock += dt
        // the water is a real little wave
        for (c in 0 until cols) { val l = if (c > 0) w[c - 1] else w[c]; val r = if (c < cols - 1) w[c + 1] else w[c]; wv[c] += ((l + r - 2f * w[c]) * 900f - w[c] * 5f - wv[c] * 1.5f) * dt }
        for (c in 0 until cols) w[c] += wv[c] * dt
        val d = 7.5f - 6.6f * len; val hk = fall(dt, 0.12f + 0.9f * len)
        for (b in 0 until boards) { bv[b] += (-1217f * bend[b] - d * bv[b]) * dt; bend[b] = clamp(bend[b] + bv[b] * dt, -6f * u, 6f * u); bhot[b] *= hk }
        val g = rows * (2.5f - len)
        for (i in 0 until D) {
            if (air[i] < 0f) continue
            air[i] += dt; vy[i] += g * dt; x[i] += vx[i] * dt; y[i] += vy[i] * dt; an[i] += av[i] * dt
            if (x[i] > cols - 3f) { x[i] = cols - 3f; vx[i] *= -0.3f }
            val c = x[i].toInt().coerceIn(0, cols - 1); val l = line(c)
            if (y[i] >= l) { splash(x[i], c, l, min(1.3f, vy[i] / (rows * 1.4f))); air[i] = -1f }
        }
        for (i in 0 until S) if (sl[i] > 0f) { sv[i] += rows * 2.6f * dt; sx[i] += su[i] * dt; sy[i] += sv[i] * dt; sl[i] -= dt * 0.9f; if (sy[i] > sea + 1 && sv[i] > 0f) sl[i] = 0f }
        if (duck < 0f) { duckIn -= dt; if (duckIn < 0f) duck = 0f } else { duck += dt * cols * 0.07f; if (duck > cols + 4f) { duck = -1f; duckIn = rnd.range(45f, 90f) } }
    }
    private fun splash(px: Float, c: Int, l: Float, f: Float) {
        for (q in -3..3) if (c + q in 0 until cols) wv[c + q] += (if (q == 0) 1f else if (abs(q) == 1) 0.7f else -0.45f) * f * (26f + 60f * wide) * u
        val m = 3 + (8 * wide).roundToInt()
        for (q in 0 until m) {
            val e = (q + 0.5f) / m * 2f - 1f
            sx[ns] = px + e * 1.5f; sy[ns] = l - 1f; su[ns] = e * cols * (0.07f + 0.1f * wide) * (0.6f + 0.8f * rnd.next())
            sv[ns] = -rows * (0.35f + 0.75f * wide) * f * (1f - 0.45f * e * e) * (0.7f + 0.5f * rnd.next()); sl[ns] = 1f; ns = (ns + 1) % S
        }
    }

    override fun draw(inp: SceneInput, o: SceneCanvas) {
        val rail = (4 * u).roundToInt()
        for (r in (by[boards - 1] - (5 * u).roundToInt()).toInt() until rows) {
            o.hard(tower.toFloat(), r.toFloat(), 0.5f, 2); o.hard((tower - rail).toFloat(), r.toFloat(), 0.5f, 2)
            if (r % 3 == 0) for (c in 1 until rail) o.hard((tower - c).toFloat(), r.toFloat(), 0.28f, 1)
        }
        for (b in 0 until boards) {
            for (i in -1..bl[b]) { val t = max(0f, i.toFloat() / bl[b]); o.soft((tower + i).toFloat(), by[b] + bend[b] * t * t, 0.7f + 0.3f * bhot[b], if (bhot[b] > 0.3f) 4 else 3) }
            // the next one waits at the end; the one at the top looks down, and thinks about it
            val peek = if (wait > 4f && b == boards - 1 && sin(clock * 1.1f) > 0.55f) 1f else 0f
            man(o, tower + bl[b] - 1f + peek, by[b] + bend[b] - 1f - (if (abs(bend[b]) > 1.2f) 0.6f else 0f), if (peek > 0f) 1f else 0f, 3 + (b + hat) % 2)
        }
        for (i in 0 until D) {
            if (air[i] < 0f) continue
            if (air[i] > 0.12f && y[i] < line(x[i].toInt().coerceIn(0, cols - 1)) - 5 * u && av[i] > 4f) {             // tucked, turning
                val r = 1.5f * u; val cy = y[i] - r
                for (q in 0 until 5) o.hard(x[i] + cos(an[i] + q * 0.9f) * r, cy + sin(an[i] + q * 0.9f) * r, 1f, 0)
                o.hard(x[i], cy, 1f, 0); o.hard(x[i] + cos(an[i]) * r * 1.6f, cy + sin(an[i]) * r * 1.6f, 1f, 4)
            } else {                                                                                               // laid out, head first
                val dir = atan2(vy[i], vx[i]); val dx = cos(dir); val dy = sin(dir); var q = 0f
                while (q <= 5 * u) { o.hard(x[i] - dx * q, y[i] - 1 - dy * q, 1f, if (q < 0.7f) 4 else 0); q += 0.7f }
            }
        }
        for (i in 0 until S) if (sl[i] > 0f) o.soft(sx[i], sy[i], min(1f, 0.4f + sl[i]), if (bright > 0.5f) 4 else 3)
        for (c in 0 until cols) {
            val l = line(c); val cf = c.toFloat()
            o.soft(cf, l, 0.95f, if (abs(w[c]) > 0.8f * u) 4 else 3)
            for (r in floor(l).toInt() + 2 until rows) {
                val dp = (r - l) / (rows - l)
                if ((r + c) % 2 == 0) o.hard(cf, r.toFloat(), 0.5f - 0.3f * dp, if (dp < 0.35f) 2 else 1)
                if (bright > 0.15f && glitter[r * cols + c] < bright * 0.12f) { val s = sin(clock * 2.2f + c * 1.7f + r); if (s > 0.4f) o.hard(cf, r.toFloat(), s * 0.8f, 3) }
            }
        }
        if (duck >= 0f) {
            val l = line(duck.toInt().coerceIn(0, cols - 1)) - 1f
            for (i in 0 until 4) o.hard(duck - i, l, 1f, 0)
            o.hard(duck - 3, l - 1, 0.8f, 0); o.hard(duck, l - 1, 1f, 0); o.hard(duck, l - 2, 1f, 0); o.hard(duck + 1, l - 2, 1f, 4)
        }
    }
    private fun man(o: SceneCanvas, px: Float, py: Float, bow: Float, hat: Int) {
        o.hard(px, py, 1f, 0); o.hard(px, py - 1, 1f, 0); o.hard(px + bow, py - 2, 1f, 0)
        if (big) for (i in 0..1) { o.hard(px + bow + i, py - 3, 1f, 0); o.hard(px + bow + i, py - 4, 1f, hat) } else o.hard(px, py - 3, 1f, 3)
    }
    private companion object { const val D = 8; const val S = 36 }
}
