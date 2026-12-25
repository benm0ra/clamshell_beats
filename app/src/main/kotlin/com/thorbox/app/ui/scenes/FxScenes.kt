// SPDX-License-Identifier: GPL-3.0-or-later
// FX SCENES: one small machine per punch-in effect. X and Y do to the machine what they do to the sound, with the
// engine's own numbers (MasterFx.h). Pure Kotlin. See FxSceneBase.kt for what they share (dimming, clock, still pose).
//
//   FILTER     a submarine: dives for low-pass, takes off for high-pass, at the depth of the cutoff
//   ISOLATOR   three jellies under three presses: the band you cut is the one that gets flattened
//   LO-FI      a passport photo that falls to blocks: rate is how big, bits is how many shades
//   LOOPER     a toy train: one lap is one loop, and it backs up when the loop runs in reverse
//   SCATTER    a frog crossing sixteen lily pads who no longer lands where the bar says
//   SLICER     a salami under a guillotine: what comes out is the gate pattern
//   ECHO       a ball down a staircase: one bounce per repeat, each as high as the repeat is loud
//   REVERB     one clap in a room: X builds the room, the clap runs round it for the real decay time
//   RESONATOR  a bird on a tuning fork: the note is its length, the ring is how long the bird suffers
//   VINYL      a skater on a warped record: X is the warp, Y the dust under the skates
//   CASSETTE   a tape with a face: X ages it, Y shouts through it
//   TAPE STOP  a runner on a treadmill when somebody pulls the plug, or throws it in reverse
package com.thorbox.app.ui.scenes

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** The twelve effects' scenes; ids are the effects' names on the FX deck. */
val FX_SCENES: List<SceneSpec> = listOf(
    SceneSpec("FILTER", "SUBMARINE", "Dives for low-pass, takes off for high-pass.") { c, r, s -> SubmarineScene(c, r, s) },
    SceneSpec("ISOLATOR", "THE PRESS", "The band you cut gets flattened.") { c, r, s -> PressScene(c, r, s) },
    SceneSpec("LO-FI", "PASSPORT PHOTO", "Fewer samples, bigger blocks. Fewer bits, fewer shades.") { c, r, s -> PhotoScene(c, r, s) },
    SceneSpec("LOOPER", "TOY TRAIN", "One lap is one loop. Reverse backs it up.") { c, r, s -> TrainScene(c, r, s) },
    SceneSpec("SCATTER", "LILY PADS", "A frog who lands on the wrong slice.") { c, r, s -> FrogScene(c, r, s) },
    SceneSpec("SLICER", "THE DELI", "What leaves the blade is the gate pattern.") { c, r, s -> DeliScene(c, r, s) },
    SceneSpec("ECHO", "STAIRWELL", "One bounce per repeat, as high as it's loud.") { c, r, s -> StairScene(c, r, s) },
    SceneSpec("REVERB", "ONE CLAP", "X builds the room. The clap runs round it.") { c, r, s -> ClapScene(c, r, s) },
    SceneSpec("RESONATOR", "BIRD ON A FORK", "Long fork, low note. The bird holds on.") { c, r, s -> ForkScene(c, r, s) },
    SceneSpec("VINYL", "WARPED RECORD", "X warps it, Y dusts it, she skates on.") { c, r, s -> SkaterScene(c, r, s) },
    SceneSpec("CASSETTE", "OLD TAPE", "X ages the face, Y makes it shout.") { c, r, s -> TapeFaceScene(c, r, s) },
    SceneSpec("TAPE STOP", "TREADMILL", "Pull the plug, or throw it in reverse.") { c, r, s -> TreadmillScene(c, r, s) },
)

// ------------------------------------------------------------------------------------------------ FILTER

internal class SubmarineScene(cols: Int, rows: Int, seed: Int) : FxScene(cols, rows, seed) {
    private val sea = this.rows * 0.42f
    private val y = Spring(sea)
    private val windows = 2 + rnd.int(2)
    private val fishRow = rnd.range(0.55f, 0.9f)
    private val cloudAt = rnd.next()

    /** Where the sub floats at filter position [x]: the surface when open, down for LP, up for HP. */
    fun level(x: Float): Float {
        val d = (x - 0.5f) * 2f
        return if (d < 0f) sea - d * (rows - 3.2f * u - sea) else sea - d * (sea - 5.2f * u)
    }

    override fun draw(inp: SceneInput) {
        val target = if (on || still) level(sx) else sea
        y.to(target, dt, 9f, 0.55f)
        val drive = if (on) ((sy - 0.5f) * 2f).coerceIn(0f, 1f) else 0f
        val res = if (on) sy else 0.15f
        // the sea: a swell every two beats, higher as the resonance rises; speckled water under it
        val swell = u * (0.35f + 1.1f * res)
        val ph = (clk * 0.5).frac() * TAU
        for (c in 0 until cols) {
            val yy = sea + 0.6f * u + swell * sin(c / (5.5f * u) - ph)
            point(c.toFloat(), yy, 0.85f, 2)
            var r = ceil(yy + 2f).toInt()
            while (r < rows) { if ((c + r * 2) % 5 == 0 && (r and 1) == 0) dot(c, r, 0.32f, 1); r++ }
        }
        // a cloud above and a fish below: what's up there is treble, what's down there is bass
        val cx0 = ((cloudAt + (if (on) t * 0.012 else 0.0)).frac()) * cols
        fillOval(cx0, 1.6f * u, 3.2f * u, 0.9f * u, 0.3f, 2)
        val fx = cols - ((cloudAt * 0.5f + (if (on) t * 0.05 else 0.0)).frac()) * cols
        val fy = sea + (rows - sea) * fishRow
        fillOval(fx, fy, 1.5f * u, 0.8f * u, 0.45f, 2)
        line(fx + 1.4f * u, fy, fx + 2.6f * u, fy - 0.8f * u, 0.4f, 2); line(fx + 1.4f * u, fy, fx + 2.6f * u, fy + 0.8f * u, 0.4f, 2)

        // the sub
        val shake = if (drive > 0f) 0.35f * u * drive * osc(17f) else 0f
        val cx = cols * 0.5f; val cy = y.v + shake
        val pitch = (y.vel * 0.02f).coerceIn(-0.35f, 0.35f)             // the nose leads the way
        val rx = 5.2f * u; val ry = 1.9f * u
        // sonar: a ping on every beat; how many rings, and how bright, is the resonance
        if (on) {
            val rings = 1 + (res * 2.99f).toInt()
            for (k in 0 until rings) {
                val a = beat() - k * 0.24f
                if (a !in 0f..0.8f) continue
                val rr = rx + (1f + a * 15f) * u; val vv = (1f - a / 0.8f) * (0.35f + 0.6f * res)
                for (j in -3..3) { val an = j * 0.17f; val ox = cos(an) * rr; val oy = sin(an) * rr * 0.8f; point(cx - ox, cy + oy, vv, if (drive > 0f) 3 else 2); point(cx + ox, cy + oy, vv, if (drive > 0f) 3 else 2) }
            }
        }
        val x0 = floor(cx - rx).toInt(); val x1 = ceil(cx + rx).toInt()
        for (c in x0..x1) {
            val k = (c - cx) / rx; if (abs(k) > 1f) continue
            val half = ry * sqrt(1f - k * k); val mid = cy + pitch * (c - cx)
            point(c.toFloat(), mid - half, 1f); point(c.toFloat(), mid + half, 1f)
            // driven: the hull glows from the engine room (the tail) forward
            if (drive > 0f && k < drive * 2f - 1f) { var r = mid - half + 1f; while (r < mid + half) { point(c.toFloat(), r, 0.75f, 4); r += 1f } }
        }
        for (i in 0 until windows) point(cx + (i - (windows - 1) / 2f) * 2.6f * u, cy + pitch * (i - (windows - 1) / 2f) * 2.6f * u, 1f, 4)
        val towerX = cx + 0.6f * u; val towerY = cy - ry
        bar(towerX - 1.1f * u, towerY - 1.5f * u, towerX + 1.1f * u, towerY, 0.95f)
        // afloat and flying it needs a rotor; under water a periscope will do
        val out = (sea - cy) / (3f * u)
        if (out > 0.35f) {
            val w = 5.5f * u * (if (on) abs(cos(((t * 5.0).frac()) * TAU)) else 1f)
            line(towerX - w, towerY - 2.6f * u, towerX + w, towerY - 2.6f * u, 0.9f)
            point(towerX, towerY - 2f * u, 0.8f)
        } else { line(towerX, towerY - 1.5f * u, towerX, towerY - 3f * u, 0.8f); point(towerX + 1f, towerY - 3f * u, 0.8f) }
        // propeller, and what it leaves: bubbles in the water, smoke in the air, more of it with drive
        val tail = cx - rx - 0.8f * u; val ty = cy - pitch * rx
        val blade = 1.5f * u * (if (on) osc(6f) else 1f)
        line(tail, ty - blade, tail, ty + blade, 0.9f)
        if (on) {
            val n = 3 + (drive * 7f).toInt()
            for (i in 0 until n) {
                val a = (t * (0.7 + 0.5 * drive) + i.toDouble() / n).frac()
                val bx = tail - a * 13f * u
                val by = ty - a * a * 5f * u + 0.7f * u * sin((a * 9f + i * 2f))
                if (by > sea || cy < sea) point(bx, by, (1f - a) * 0.9f, if (drive > 0f) 4 else 3)
            }
        }
        val r = rare()
        if (r >= 0f) duck(cols * (1.1f - 1.2f * r), sea - 0.4f * u)       // once in a while, a duck
    }

    private fun duck(x: Float, y: Float) { bar(x - 1f * u, y - 0.6f * u, x + 1f * u, y + 0.3f * u, 0.9f, 3); point(x - 1.2f * u, y - 1.4f * u, 1f); point(x - 2f * u, y - 1.2f * u, 0.9f, 4) }
}

// ---------------------------------------------------------------------------------------------- ISOLATOR

internal class PressScene(cols: Int, rows: Int, seed: Int) : FxScene(cols, rows, seed) {
    private val cutS = Array(3) { Spring(0f) }
    private val blinkAt = FloatArray(3) { rnd.next() }
    private val hw = floatArrayOf(6.2f, 4.6f, 3.1f)
    private val hh = floatArrayOf(11f, 8.8f, 6.6f)

    /** How much of band [b] (low, mid, high) is gone, as MasterFx: the band under X, crossfading into its neighbour. */
    fun cut(b: Int, x: Float, y: Float): Float {
        val pos = x * 2f; val depth = min(1f, y * 1.15f)
        return depth * when (b) { 0 -> (1f - pos).coerceIn(0f, 1f); 1 -> (1f - abs(pos - 1f)).coerceIn(0f, 1f); else -> (pos - 1f).coerceIn(0f, 1f) }
    }

    override fun draw(inp: SceneInput) {
        val floorY = rows - 1.5f
        for (c in 0 until cols) dot(c, rows - 1, 0.4f, 1)
        val gap = min(cols / 3f, 21f * u)
        for (b in 0 until 3) {
            val cx = cols / 2f + (b - 1) * gap + (if (b == 1) 0.8f * u else 0f)
            cutS[b].to(if (on) cut(b, sx, sy) else 0f, dt, 14f, 0.6f)
            val k = cutS[b].v.coerceIn(0f, 1.03f)
            // the lows jump on the beat, the mids on the eighths, the highs on the sixteenths; squashed ones can't
            val rate = when (b) { 0 -> 1.0; 1 -> 2.0; else -> 4.0 }
            val p = (clk * rate).frac()
            val hop = if (on) (1f - k.coerceIn(0f, 1f)) * exp(-4f * p) else 0f
            val h = hh[b] * u * (1f - 0.87f * k) * (1f + 0.16f * hop)
            val w = hw[b] * u * (1f + 0.42f * k) * (1f - 0.08f * hop)
            val slot = if (k > 0.5f) 1 else 2 + (if (hop > 0.4f) 1 else 0)
            val x0 = ceil(cx - w).toInt(); val x1 = floor(cx + w).toInt()
            var last = floorY
            for (c in x0..x1) {
                val q = abs((c - cx) / w); val top = floorY - h * sqrt(max(0f, 1f - q * q * q))
                point(c.toFloat(), top, 0.95f, slot + 1)
                if (abs(top - last) > 1.5f) line(c.toFloat(), top, c - (if (c < cx) 0f else 1f), min(last, floorY), 0.8f, slot + 1)
                last = top
                var r = ceil(top + 1.5f).toInt()
                while (r <= floorY) { if ((c + r) % 2 == 0) dot(c, r, 0.4f, slot); r++ }
            }
            line(cx + w, floorY - h * 0.3f, cx + w, floorY, 0.8f, slot + 1); line(cx - w, floorY - h * 0.3f, cx - w, floorY, 0.8f, slot + 1)
            // eyes: they watch the press come down, then go flat
            val eye = floorY - h * 0.62f; val sep = w * 0.3f
            val blink = on && ((t * 0.31 + blinkAt[b]).frac()) < 0.035f
            if (k > 0.75f || blink) { line(cx - sep - 0.7f * u, eye, cx - sep + 0.7f * u, eye, 0.9f); line(cx + sep - 0.7f * u, eye, cx + sep + 0.7f * u, eye, 0.9f) }
            else { val rr = (0.6f + 0.5f * k) * u; blob(cx - sep, eye, rr, 1f); blob(cx + sep, eye, rr, 1f) }
            // the press: resting at the ceiling, on the jelly's head as soon as it bites
            val bite = smooth(k / 0.12f)
            val plate = lerp(1.2f * u, floorY - h - 1.3f * u, bite)
            val pw = hw[b] * u * 0.95f
            bar(cx - pw, plate - 0.7f * u, cx + pw, plate, if (k > 0.05f) 0.95f else 0.5f, if (k > 0.05f) 4 else 2)
            line(cx, 0f, cx, plate - 0.7f * u, 0.55f, 2)
            if (u > 1.4f) { line(cx - u, 0f, cx - u, plate - 0.7f * u, 0.4f, 2); line(cx + u, 0f, cx + u, plate - 0.7f * u, 0.4f, 2) }
        }
    }
}

// ------------------------------------------------------------------------------------------------- LO-FI

internal class PhotoScene(cols: Int, rows: Int, seed: Int) : FxScene(cols, rows, seed) {
    private val ph = this.rows - 2
    private val pw = min(this.cols - 2, (ph * 1.25f).toInt())
    private val pic = FloatArray(pw * ph)
    private val eyeRow: Int; private val eyeL: Int; private val eyeR: Int

    init {
        // the sitter: head, hair or a hat, glasses or not, a moustache if the seed says so
        val hat = rnd.next() < 0.4f; val glasses = rnd.next() < 0.45f; val tache = rnd.next() < 0.35f; val part = rnd.range(-0.25f, 0.25f)
        for (r in 0 until ph) for (c in 0 until pw) {
            val x = (c + 0.5f - pw / 2f) / (ph / 2f) * ZOOM; val y = (r + 0.5f - ph / 2f) / (ph / 2f) * ZOOM - 0.1f
            var l = 0.03f
            if (sq(x / 0.95f) + sq((y - 1.15f) / 0.55f) < 1f) l = 0.38f + 0.1f * x                  // shoulders
            if (abs(x) < 0.17f && y in 0.35f..0.75f) l = 0.5f                                            // neck
            val face = sq(x / 0.46f) + sq((y + 0.08f) / 0.62f)
            if (face < 1f) l = 0.86f - 0.3f * max(0f, x + 0.1f) - 0.12f * face                           // face, lit from the left
            if (hat) { if (abs(x) < 0.46f && y in -0.98f..-0.5f) l = 0.45f; if (abs(x) < 0.68f && y in -0.56f..-0.42f) l = 0.62f }
            else if (sq(x / 0.54f) + sq((y + 0.2f) / 0.68f) < 1f && (y < -0.42f + 0.35f * abs(x - part) || abs(x) > 0.43f)) l = 0.26f
            if (abs(x - 0.02f) < 0.07f && y in -0.02f..0.16f) l = 0.58f                                 // nose
            if (tache && abs(x) < 0.24f && y in 0.17f..0.27f) l = 0.2f
            if (abs(x) < 0.17f && abs(y - 0.35f - 0.5f * x * x) < 0.045f) l = 0.2f              // mouth
            if (glasses) { val gx = abs(abs(x) - 0.2f); if (abs(y + 0.14f) < 0.03f && abs(x) < 0.4f || abs(gx - 0.13f) < 0.03f && abs(y + 0.12f) < 0.12f) l = 0.2f }
            pic[r * pw + c] = l.coerceIn(0f, 1f)
        }
        eyeRow = ((1f - 0.02f / ZOOM) * ph / 2f).toInt(); eyeL = (pw / 2f - 0.2f * ph / 2f / ZOOM - 0.5f).toInt(); eyeR = (pw / 2f + 0.2f * ph / 2f / ZOOM).toInt()
    }

    private companion object { const val ZOOM = 0.86f }

    /** Shades above black at Y: 15 down to 1, halving evenly like the bits do. */
    fun shades(y: Float) = max(1, (15f * 2f.pow(-3.9f * y * sqrt(y)) + 0.5f).toInt())
    /** Block size in dots at X: the engine's hold, 1 + 30·x² samples, on this photo's scale. */
    fun block(x: Float) = max(1, (1f + x * x * (ph / 5.5f) + 0.5f).toInt())

    override fun draw(inp: SceneInput) {
        val b = if (on) block(sx) else 1; val sh = if (on) shades(sy) else 6
        // sampled in time too: the slower the rate, the longer each picture is held
        val hold = if (on) 0.02 + 0.45 * sx * sx else 1.0
        val tt = floor(t / hold) * hold; val bt = floor(clk / (hold * inp.bpm / 60.0)) * (hold * inp.bpm / 60.0)
        val nod = if (on) (exp(-5f * bt.frac()) * 0.07f * ph + 0.5f).toInt() else 0
        val tilt = if (on) (0.05f * ph * sin(((bt * 0.25).frac()) * TAU)) else 0f
        val shut = on && (tt * 0.23).frac() < 0.04f
        val x0 = (cols - pw) / 2; val y0 = 1
        val eyeH = max(1, (ph * 0.055f + 0.3f).toInt())
        var br = 0
        while (br < ph) {
            var bc = 0
            while (bc < pw) {
                val sr = (br + b / 2).coerceAtMost(ph - 1); val sc = (bc + b / 2).coerceAtMost(pw - 1)
                val rr = (sr - nod).coerceIn(0, ph - 1); val cc = (sc - (tilt * (1f - rr.toFloat() / ph)).toInt()).coerceIn(0, pw - 1)
                var l = pic[rr * pw + cc]
                if (!shut && abs(rr - eyeRow) < eyeH && (abs(cc - eyeL) < eyeH || abs(cc - eyeR) < eyeH)) l = 0f
                val q = (l * sh + 0.5f).toInt().coerceAtMost(sh) / sh.toFloat()
                if (q > 0f) {
                    val slot = 1 + (q * 3.2f).toInt().coerceIn(0, 3)
                    for (dr in 0 until b) for (dc in 0 until b) if (br + dr < ph && bc + dc < pw) dot(x0 + bc + dc, y0 + br + dr, 0.3f + 0.7f * q, slot)
                }
                bc += b
            }
            br += b
        }
        // photo corners
        for (i in 0..(1.5f * u).toInt()) {
            dot(x0 - 1 + i, 0, 0.9f); dot(x0 - 1, i, 0.9f); dot(x0 + pw - i, 0, 0.9f); dot(x0 + pw, i, 0.9f)
            dot(x0 - 1 + i, y0 + ph, 0.9f); dot(x0 - 1, y0 + ph - i, 0.9f); dot(x0 + pw - i, y0 + ph, 0.9f); dot(x0 + pw, y0 + ph - i, 0.9f)
        }
        // crumbs: blocks that let go of the edge and drift off, more as either axis rises
        if (on) {
            val n = (max(sx, sy) * 7f).toInt()
            for (i in 0 until n) {
                val a = (clk * 0.4 + i / 7.0).frac(); val r = hash01(i + floor(clk * 0.4 + i / 7.0).toInt() * 31, 5)
                val px = x0 + pw + 2 + a * a * min(16f * u, (cols - x0 - pw).toFloat()); val py = y0 + r * ph * 0.6f + a * a * ph * 0.5f
                val bs = max(1, b * 2 / 3)
                for (dr in 0 until bs) for (dc in 0 until bs) dot((px + dc).toInt(), (py + dr).toInt(), (1f - a) * 0.8f, 2 + (r * 2.9f).toInt())
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------ LOOPER

internal class TrainScene(cols: Int, rows: Int, seed: Int) : FxScene(cols, rows, seed) {
    private val size = Spring(1f)
    /** Laps since the loop was punched in: one lap is one pass of the loop. */
    var laps = 0.0; private set
    private val cars = 2 + rnd.int(2)
    private val treeA = rnd.range(-0.35f, -0.1f); private val treeB = rnd.range(0.1f, 0.4f)

    override fun engaged(inp: SceneInput) { laps = 0.0 }

    /** Laps per second: the loop's length and the speed Y picks (negative = reverse). */
    fun rate(x: Float, y: Float, bpm: Float): Double = speed(y) / (LOOP_BEATS[(x * 7f).toInt().coerceIn(0, 6)] * 60.0 / bpm)
    private fun speed(y: Float) = if (y >= 0.6f) 1f + (y - 0.6f) / 0.4f else if (y > 0.4f) 1f else -(0.5f + 0.5f * y / 0.4f)

    override fun draw(inp: SceneInput) {
        val beats = if (on) LOOP_BEATS[(inp.x * 7f).toInt().coerceIn(0, 6)] else 1f
        size.to(beats.pow(0.42f), dt, 12f, 0.55f)
        val v = if (on) rate(inp.x, inp.y, inp.bpm) else 0.0
        laps += v * dt
        val cx = cols / 2f; val cy = rows * 0.52f
        val rx = max(6f * u, min(cols * 0.45f, rows * 1.45f) * size.v); val ry = max(3f * u, (rows * 0.5f - 2.2f * u) * size.v)
        // rails and sleepers
        val n = max(24, (rx * 3.2f).toInt())
        for (i in 0 until n) { val a = i * TAU / n; point(cx + cos(a) * rx, cy + sin(a) * ry, 0.55f, 2) }
        val sl = max(8, (rx * 0.8f).toInt())
        for (i in 0 until sl) { val a = i * TAU / sl; point(cx + cos(a) * (rx + 1.4f * u), cy + sin(a) * (ry + 1.1f * u), 0.35f, 1) }
        // the middle of the layout: two trees while there's room
        if (size.v > 0.62f) { tree(cx + treeA * rx, cy + ry * 0.35f); tree(cx + treeB * rx, cy + ry * 0.05f) }
        // the station: where the loop starts. Its lamp lights as the train comes past.
        val p = laps.frac(); val near = min(p, 1f - p)
        val pass = if (on) exp(-near * 14f) else 0f
        val sX = cx; val sY = cy + ry + 1.4f * u
        line(sX, sY, sX, sY - 4.5f * u, 0.5f + 0.4f * pass, 3); blob(sX, sY - 5f * u, (0.7f + 0.5f * pass) * u, 0.45f + 0.55f * pass, 4)
        // the train. Faster than the eye, it smears round the track instead of flickering.
        val smear = min(0.9f, abs(v).toFloat() * 0.03f)
        val gap = 3.9f * u / (rx * 5f) * 1.25f
        for (k in cars downTo 0) {
            val m = max(1, (smear * rx * 5f / 2f).toInt())
            for (j in 0 until m) {
                val q = p - k * gap - (if (v >= 0) 1f else -1f) * smear * j / m
                val a = TAU * (q + 0.25f)
                val px = cx + cos(a) * rx; val py = cy + sin(a) * ry - 0.8f * u
                val fade = (if (j == 0) 1f else 0.5f * (1f - j.toFloat() / m))
                val near1 = 0.85f + 0.3f * sin(a)                                     // nearer is bigger
                if (k == 0) {
                    bar(px - 1.3f * u * near1, py - 0.9f * u * near1, px + 1.3f * u * near1, py + 0.6f * u, fade)
                    if (j == 0) line(px - cos(a + 1.57f) * -0.8f * u, py - 1f * u, px - cos(a + 1.57f) * -0.8f * u, py - 2.4f * u, 1f)
                } else bar(px - 1.1f * u * near1, py - 0.5f * u * near1, px + 1.1f * u * near1, py + 0.6f * u, fade * 0.9f, 2 + (k % 3))
            }
        }
        // smoke hangs where the engine was, which is behind it or, in reverse, in front
        if (on) for (i in 0 until 4) {
            val age = ((t * 1.1).frac() + i) / 4f; val sec = age * 1.1f
            val q = p - (v * sec).toFloat().coerceIn(-0.6f, 0.6f); val a = TAU * (q + 0.25f)
            point(cx + cos(a) * rx, cy + sin(a) * ry - 3f * u - age * 4f * u, (1f - age) * 0.5f, 2)
        }
        if (rare() >= 0f && size.v > 0.62f) { val r = rare(); val bx = cx + (r - 0.5f) * rx; point(bx, cy - ry * 0.2f + osc(4f) * 0.8f, 1f); point(bx + 1f, cy - ry * 0.2f - osc(4f) * 0.8f, 0.9f, 4) }   // a butterfly
    }
    private fun tree(x: Float, y: Float) { line(x, y, x, y - 1.2f * u, 0.5f, 1); fillOval(x, y - 2.6f * u, 1.5f * u, 1.6f * u, 0.45f, 2) }
}

// ----------------------------------------------------------------------------------------------- SCATTER

internal class FrogScene(cols: Int, rows: Int, seed: Int) : FxScene(cols, rows, seed) {
    private var luck = seed * 1664525 + 1013904223
    private val reeds = FloatArray(4) { rnd.next() }
    private val moonAt = rnd.range(0.12f, 0.88f)

    override fun engaged(inp: SceneInput) { luck = luck * 1664525 + 1013904223 }       // a new order every punch, like the engine

    /** What happens to slice [step]: 0 plays, 1 repeats the last, 2 reversed, 3 stutters, 4 drops out, 5 half speed. The engine's own rule. */
    fun action(step: Int, x: Float, y: Float): Int {
        val n = if (x < 0.5f) 16 else 8; val k = mod(step, n)
        var h = (luck xor (k * -1640531535)) * -2048144777; h = h xor (h ushr 15)
        val roll = (h and 0xFFFF) / 65536f; val d = 0.15f + 0.8f * y
        return if (roll < d * (if (k % 4 == 0) 0.5f else 1f)) 1 + (h ushr 16) % (if (x < 0.5f) 4 else 5) else 0
    }
    private fun act(step: Int, inp: SceneInput) = if (on) action(step, inp.x, inp.y) else 0
    private fun padOf(step: Int, a: Int) = if (a in 1..3) step - 1 else step

    override fun draw(inp: SceneInput) {
        val n = if (on && inp.x >= 0.5f) 8 else 16
        val sf = clk * (n / 4.0); val step = floor(sf).toInt(); val ph = (sf - floor(sf)).toFloat()
        val pitch = cols / n.toFloat(); val water = rows * 0.74f
        val cur = act(step, inp); val next = act(step + 1, inp)
        // water, moon, reeds
        for (c in 0 until cols) {
            if ((c + (if (on) (t * 1.5).toInt() else 0)) % 6 < 3) dot(c, (water + 3f * u).toInt(), 0.35f, 1)
            if ((c + 4) % 9 < 4) dot(c, rows - 1, 0.3f, 1)
        }
        ring(moonAt * cols, 2.8f * u, 1.7f * u, 0.35f, 2)
        for (i in 0 until 4) { val rx = reeds[i] * cols; line(rx, rows - 1f, rx + 0.5f * u * sin(i + (if (on) t * 0.8 else 0.0).toFloat()), rows - (3f + 2f * reeds[(i + 1) % 4]) * u, 0.3f, 2) }
        // the bar: one pad per slice, the beats bigger; a pad that was tampered with is hot
        val bar0 = step - mod(step, n)
        for (i in 0 until n) {
            val x = (i + 0.5f) * pitch; val beatPad = i % (n / 4) == 0
            val a = act(bar0 + i, inp); val here = i == mod(step, n)
            val w = pitch * (if (beatPad) 0.36f else 0.26f)
            val sink = if (here && cur != 4) 0.5f * u * (1f - ph) else 0f
            val c0 = (x - w).toInt(); val r0 = (water + sink + 0.5f).toInt()
            for (c in c0..max(c0, (x + w - 0.5f).toInt())) { dot(c, r0, if (here) 1f else if (a != 0) 0.95f else 0.6f, if (here) 4 else if (a != 0) 3 else 2); if (beatPad) dot(c, r0 + 1, 0.5f, 2) }
        }
        // the frog sits on the slice you hear and leaps to land exactly on the next one
        val from = padOf(step, cur); val to = padOf(step + 1, next)
        val leap = smooth((ph - 0.45f) / 0.55f)
        val big = 1f + 0.4f * (abs(to - from) - 1).coerceAtLeast(0)
        var x = (mod(from, n) + 0.5f + (to - from) * leap) * pitch
        val q = ((ph - 0.45f) / 0.55f).coerceIn(0f, 1f)
        var lift = 4f * q * (1f - q) * (if (to - from == 1) 3f else 6f) * u * min(1.5f, big)
        if (cur == 3) lift += abs(sin(ph * 4f * PI.toFloat())) * 2.2f * u                  // stutter: four little hops
        if (cur == 5) lift = sin(ph * PI.toFloat()) * 9f * u                               // half speed: hangs in the air
        x = ((x % cols) + cols) % cols
        val y = water - 1f - lift
        if (cur == 4) {                                                                    // dropped out: only the eyes, and the splash
            val a = min(1f, ph * 1.6f)
            for (i in -2..2) point(x + i * 1.8f * u * a, water - (6f * a * (1f - a) * 4f / 4f + 0.2f) * u * (3 - abs(i)), (1f - a) * 0.95f, 4)
            if (ph < 0.85f) { point(x - 1.2f * u, water - 0.8f, 1f); point(x + 1.2f * u, water - 0.8f, 1f) }
        } else frog(x, y, if (cur == 2) -1f else 1f, cur == 2, lift > 0.6f * u)
    }

    private fun frog(x: Float, y: Float, dir: Float, over: Boolean, air: Boolean) {
        val s = if (over) -1f else 1f; val yy = if (over) y - 2.6f * u else y            // reversed: he lands on his head
        fillOval(x, yy - 1.2f * u * s, 2.7f * u, 1.15f * u, 1f, 4)
        fillOval(x - 1.7f * u * dir, yy - 1.3f * u * s, 1.1f * u, 0.9f * u, 1f, 3)                  // the haunch he jumps with
        for (e in 0..1) { val ex = x + (2f - e * 1.9f) * u * dir; val ey = yy - 2.9f * u * s; if (u > 1.4f) { ring(ex, ey, 0.8f * u, 1f); point(ex + 0.4f * dir, ey, 0.5f, 1) } else blob(ex, ey, 0.3f, 1f) }
        if (air) { limb(x - 2.2f * u * dir, yy - 0.7f * u * s, x - 4.4f * u * dir, yy + 0.8f * u * s, 1f, 3); limb(x + 1.6f * u * dir, yy - 0.4f * u * s, x + 3.1f * u * dir, yy + 0.9f * u * s, 0.9f, 3) }
        else { line(x - 2.8f * u * dir, yy, x - 0.9f * u * dir, yy, 1f, 3); line(x + 1.4f * u * dir, yy, x + 2.6f * u * dir, yy, 1f, 3) }
    }
}

// ------------------------------------------------------------------------------------------------ SLICER

internal class DeliScene(cols: Int, rows: Int, seed: Int) : FxScene(cols, rows, seed) {
    private var blade = 0f
    private val pps = max(4f, this.cols / 13f)              // dots a sixteenth travels
    private val salt = seed

    /** Is the gate open at song position [step] (in 16ths)? The engine's pattern table and duty. */
    fun open(step: Double, x: Float, y: Float): Boolean {
        val s = floor(step); val duty = 0.15f + 0.8f * y
        return (SLICES[(x * 8f).toInt().coerceIn(0, 7)] shr mod(s.toInt(), 16)) and 1 == 1 && (step - s) < duty
    }

    override fun draw(inp: SceneInput) {
        val stepF = clk * 4.0
        val now = !on || open(stepF, inp.x, inp.y)
        val goal = if (now) 0f else 1f
        blade = if (still) goal else blade + (goal - blade) * (1f - exp(-dt / (if (goal > blade) 0.012f else 0.035f)))
        val bx = cols * 0.4f; val belt = rows - 3.5f * u; val th = max(4f, 5.4f * u); val top = belt - th
        // the belt, rolling
        val roll = ((stepF * pps).frac64f(3f))
        for (c in 0 until cols) { dot(c, belt.toInt() + 1, 0.5f, 2); if (floor(c - roll).toInt().let { mod(it, 3) } == 0) dot(c, (belt + 1.8f * u).toInt() + 1, 0.35f, 1) }
        // the salami: whole before the blade, the gate pattern after it
        for (c in 0 until cols) {
            val age = (c - bx) / pps
            if (age in -0.12f..0.12f && on) continue
            val m = stepF - age
            val vis = age < 0f || !on || open(m, inp.x, inp.y)
            if (!vis) continue
            val edge = on && age > 0f && (!open(m - 1.0 / pps, inp.x, inp.y) || !open(m + 1.0 / pps, inp.x, inp.y))
            val grain = floor(m * pps + 0.5).toInt()
            for (r in top.toInt()..belt.toInt()) {
                val rim = r == top.toInt() || r == belt.toInt()
                val fat = hash01(grain * 13 + r * 57, salt) < 0.16f
                dot(c, r, if (edge) 1f else if (rim) 0.8f else if (fat) 0.95f else 0.5f, if (edge) 4 else if (rim) 3 else if (fat) 4 else 2)
            }
        }
        // scraps: what the gate swallows drops off the end of the board
        if (on) for (i in 0 until 5) {
            val s = floor(stepF).toInt() - i; val duty = 0.15f + 0.8f * inp.y
            val from = if (open(s.toDouble(), inp.x, inp.y)) duty else 0f
            val a = ((stepF - (s + from)) * 60.0 / (4.0 * inp.bpm)).toFloat() * 2.6f        // seconds since that cut, sped up
            if (a in 0f..1f) for (j in 0 until 2) point(bx + (hash01(s, j + 1) - 0.3f) * 5f * u + a * 3f * u, belt + 1f + a * a * 5f * u, (1f - a) * 0.8f, 3)
        }
        // the guillotine: two posts and a slanted blade
        val drop = blade * (belt - 5f * u - 1f)
        line(bx - 1.6f * u, 0f, bx - 1.6f * u, top - 1.5f, 0.45f, 1); line(bx + 1.6f * u, 0f, bx + 1.6f * u, top - 1.5f, 0.45f, 1)
        line(bx - 2.2f * u, 0f, bx + 2.2f * u, 0f, 0.6f, 2)
        val by = 1f + drop
        for (c in (bx - 1.3f * u).toInt()..(bx + 1.3f * u).toInt()) {
            val slant = (c - bx + 1.3f * u) * 0.6f
            var r = by; while (r < by + 2.4f * u + slant) { point(c.toFloat(), r, 1f); r += 1f }
        }
        // the pattern itself, sixteen steps, the one playing lit
        if (on) {
            val w = min((cols - bx - 4f * u) / 16f, 2.4f * u); val x0 = bx + 4f * u; val st = mod(floor(stepF).toInt(), 16); val pat = SLICES[(inp.x * 8f).toInt().coerceIn(0, 7)]
            for (i in 0 until 16) { val o = (pat shr i) and 1 == 1; dot((x0 + i * w).toInt(), 1, if (i == st) 1f else if (o) 0.75f else 0.22f, if (i == st) 0 else if (o) 3 else 1) }
        }
    }
}

// -------------------------------------------------------------------------------------------------- ECHO

internal class StairScene(cols: Int, rows: Int, seed: Int) : FxScene(cols, rows, seed) {
    private val q = FloatArray(BALLS) { -1f }        // bounces so far (whole = just landed), −1 = no ball
    private val loud = FloatArray(BALLS)
    private val lit = FloatArray(STEPS)
    private var next = 0
    private var time = 0f                            // the delay in beats, gliding like the engine's tape
    private var throwAt = 0.0
    private val door = rnd.next()
    /** Landings since the start, and when the last one was (tests). */
    var landings = 0; private set
    private val lean = rnd.range(0.8f, 1.2f)

    override fun engaged(inp: SceneInput) { time = echoBeats(inp.x); throwBall(); throwAt = clk }

    fun echoBeats(x: Float) = ECHO_BEATS[(x * 7f).toInt().coerceIn(0, 6)]
    fun feedback(y: Float) = 0.25f + 0.8f * y
    /** Anything still bouncing? (the tail rings on after you let go) */
    val ringing: Boolean get() { for (v in q) if (v >= 0f) return true; return false }

    private fun throwBall() { q[next] = 0f; loud[next] = 1f; next = (next + 1) % BALLS }

    override fun draw(inp: SceneInput) {
        val goal = echoBeats(inp.x)
        if (time <= 0f || still) time = goal
        time += (goal - time) * (1f - exp(-dt / 0.052f))
        var fb = feedback(inp.y); if (!on) fb = min(fb, 0.7f)
        // a new ball every two beats (four when the last ones won't die)
        if (on && !still) { val every = if (fb > 0.8f) 4.0 else 2.0; if (clk - throwAt >= every || clk < throwAt) { throwAt = if (clk < throwAt) clk else throwAt + every; throwBall() } }

        val sw = cols * (0.075f + 0.14f * time)                    // longer delay, longer steps
        val n = min(STEPS, ceil(cols / sw).toInt())
        val y0 = 6.2f * u; val drop = (rows - 1.5f - y0) / max(1f, cols / sw - 1f)
        for (i in 0 until n) {
            val l = lit[i]; val x = i * sw; val y = y0 + i * drop
            line(x, y, min(cols.toFloat(), x + sw), y, 0.5f + 0.5f * l, if (l > 0.15f) 4 else 2)
            line(x + sw, y, x + sw, y + drop, 0.3f, 1)
            var r = y + 2f; while (r < rows) { var c = x + 1f; while (c < x + sw - 1f) { if ((c.toInt() + r.toInt()) % 4 == 0) dot(c.toInt(), r.toInt(), 0.2f, 1); c += 1f }; r += 1f }
            lit[i] = l * exp(-dt / 0.11f)
        }
        // the doorway they come from
        if (rows > 24) { line(1f, y0 - 1f, 1f, y0 - 5f * u, 0.3f, 1); line(1f, y0 - 5f * u, 4f * u, y0 - 5f * u, 0.3f, 1); if (door > 0.5f) point(3f * u, y0 - 2.5f * u, 0.4f, 2) }

        if (still) {                                               // one long exposure: every repeat at once
            var a = 1f; var i = 0
            while (i < n && a > 0.08f) { val lx = (i + 0.35f) * sw; blob(lx, y0 + i * drop - size(a), size(a), 0.35f + 0.65f * a, slotOf(a, i)); a *= min(fb, 1f); i++ }
            return
        }
        for (b in 0 until BALLS) {
            if (q[b] < 0f) continue
            val before = floor(q[b]).toInt()
            q[b] += dt / (time * 60f / inp.bpm)
            val hops = floor(q[b]).toInt()
            for (k in before until hops) { loud[b] = min(1.3f, loud[b] * fb); landings++; lit[mod(k + 1, n)] = max(lit[mod(k + 1, n)], min(1f, loud[b])) }
            if (loud[b] < 0.05f) { q[b] = -1f; continue }
            val p = q[b] - hops; val i = mod(hops, n)
            val x = (i + 0.35f + p) * sw; val up = 4f * p * (1f - p) * (1.2f + 5f * min(1.15f, loud[b]) * lean) * u
            val y = y0 + (i + p) * drop - up - size(loud[b])
            blob(x, max(1f, y), size(loud[b]), 0.35f + 0.65f * min(1f, loud[b]), slotOf(loud[b], hops))
        }
    }
    private fun size(l: Float) = (0.7f + 1.15f * min(1.3f, l)) * u
    /** The dry hit is white; each repeat is darker, unless the feedback has run away and it only gets hotter. */
    private fun slotOf(l: Float, hop: Int) = if (hop == 0) 0 else if (l > 1f) 4 else (1 + (l * 3.4f).toInt()).coerceIn(1, 4)

    private companion object { const val BALLS = 8; const val STEPS = 14 }
}

// ------------------------------------------------------------------------------------------------ REVERB

internal class ClapScene(cols: Int, rows: Int, seed: Int) : FxScene(cols, rows, seed) {
    private var from = 0.0; private var until = 0.0       // the claps that count: while the effect was on
    private val spin = rnd.next()
    private val lamp = rnd.next() < 0.5f

    override fun engaged(inp: SceneInput) { from = floor(clk) }

    /** The engine's decay (RT60, seconds) at size [x]: the comb feedback over the combs' mean loop. */
    fun decay(x: Float): Float = (-3f * 0.029666f / (kotlin.math.ln(0.70f + 0.27f * x) / kotlin.math.ln(10f)))

    override fun draw(inp: SceneInput) {
        if (on) until = clk
        val size = sx
        val hwid = lerp(7f * u, cols * 0.48f, size); val high = lerp(11f * u, rows - 2.5f, size)
        val cx = cols / 2f; val fl = rows - 1.5f; val roof = fl - high
        // the room: from a shower cubicle to a cathedral, its walls as bright as the tone (carpet, or bare tiles)
        val wall = 2 + (inp.y * 2.4f).toInt(); val wv = 0.45f + 0.5f * inp.y
        line(cx - hwid, fl, cx + hwid, fl, 0.6f, 2)
        line(cx - hwid, fl, cx - hwid, roof + 1f, wv, wall); line(cx + hwid, fl, cx + hwid, roof + 1f, wv, wall)
        line(cx - hwid, roof, cx + hwid, roof, wv, wall)
        val arches = (hwid / (6.5f * u)).toInt()
        if (arches >= 2) for (i in 0 until arches * 2) {
            val ax = cx - hwid + (i + 0.5f) * hwid / arches; val ar = hwid / arches * 0.28f
            if (abs(ax - cx) < 3f * u) continue
            line(ax - ar, fl - 1f, ax - ar, roof + high * 0.42f, 0.25f, 1); line(ax + ar, fl - 1f, ax + ar, roof + high * 0.42f, 0.25f, 1)
            for (k in 0..6) { val a = PI.toFloat() * k / 6f; point(ax + cos(a) * ar, roof + high * 0.42f - sin(a) * ar, 0.25f, 1) }
        }
        if (size > 0.45f && lamp) { line(cx, roof, cx, roof + high * 0.16f, 0.35f, 2); for (i in -1..1) point(cx + i * 1.5f * u, roof + high * 0.16f + 1f, 0.6f, 4) }
        if (size < 0.18f) { line(cx + hwid - 1f, roof + 2.2f * u, cx + hwid - 2.6f * u, roof + 1.8f * u, 0.5f, 2); if (on) for (i in 0 until 3) { val a = (t * 1.7 + i / 3.0).frac(); point(cx + hwid - 2.8f * u - i * 0.4f * u, roof + (2.4f + a * 6f) * u, 0.4f, 2) } }

        // one person, one clap per beat
        val bp = beat(); val clap = if (on) exp(-9f * bp) else 0f
        val px = cx; val hd = fl - 7.2f * u
        blob(px, hd, 1.05f * u, 1f)
        limb(px, hd + 1.2f * u, px, fl - 2.4f * u, 1f)
        limb(px, fl - 2.4f * u, px - 1.1f * u, fl - 0.5f, 0.9f); limb(px, fl - 2.4f * u, px + 1.1f * u, fl - 0.5f, 0.9f)
        val hand = lerp(3f * u, 0.5f * u, if (on) max(clap, smooth((bp - 0.8f) / 0.2f)) else 0f)
        val hy = hd + (if (on) 1f else 4f) * u
        limb(px, hd + 2f * u, px - hand, hy, 0.9f); limb(px, hd + 2f * u, px + hand, hy, 0.9f)

        // the clap: a shell of sound thrown out in all directions, folded at the walls, gone after the real decay time
        val rt = decay(sx); val spb = 60f / inp.bpm; val v = 34f * u
        val tone = inp.y
        val ex = px; val ey = hd + 1f * u
        val left = cx - hwid + 1f; val w = 2f * hwid - 2f; val topY = roof + 1f; val h = high - 1.5f
        val shells = min(9, ceil(rt / spb).toInt() + 1)
        val base = floor(clk)
        for (k in 0 until shells) {
            val b = base - k
            if (!still && (b < from - 0.01 || b > until)) continue
            if (still && (k > 0 || !on)) break
            val age = if (still) 0.42f else ((clk - b) * spb).toFloat()
            val e = 1f - age / rt; if (e <= 0f) continue
            for (i in 0 until RAYS) {
                val a = TAU * (i + spin + k * 0.37f) / RAYS
                val dx = ex + cos(a) * v * age - left; val dy = ey + sin(a) * v * age - topY
                val hits = abs(floor(dx / w)) + abs(floor(dy / h))
                val br = e * (0.45f + 0.55f * tone).pow(1f + hits * 0.25f)            // a dark tone loses more at every wall
                point(left + fold(dx, w), topY + fold(dy, h), 0.3f + 0.7f * br, (1.2f + 3f * tone * e + e * 0.8f).toInt().coerceIn(1, 4))
            }
        }
    }
    private fun fold(x: Float, w: Float): Float { val m = ((x % (2f * w)) + 2f * w) % (2f * w); return if (m > w) 2f * w - m else m }
    private companion object { const val RAYS = 20 }
}

// --------------------------------------------------------------------------------------------- RESONATOR

internal class ForkScene(cols: Int, rows: Int, seed: Int) : FxScene(cols, rows, seed) {
    private val long = min(this.cols - 13f * u, 62f * u)
    private val len = Spring(long * 0.5f)
    private val x0 = (this.cols - long - 13f * u) / 2f + 6f * u
    private val beak = if (rnd.next() < 0.5f) 1f else 1.4f
    private val crest = rnd.next() < 0.5f

    /** A tine is a cantilever: twice the length is a quarter of the frequency, so an octave is √2. C2 is full length. */
    fun length(x: Float) = long * 2f.pow(-2f * x)
    /** How long the comb rings at the note under X (seconds to −60 dB), from the engine's feedback. */
    fun ring(x: Float, y: Float): Float {
        val hz = 440f * 2f.pow((36f + 48f * x - 69f) / 12f); val fb = 0.72f + 0.27f * y
        return -3f / (hz * (kotlin.math.ln(fb) / kotlin.math.ln(10f)))
    }

    override fun draw(inp: SceneInput) {
        len.to(length(if (on) inp.x else 0.35f), dt, 16f, 0.5f)
        val L = len.v; val cy = rows * 0.6f; val half = 2.6f * u
        val spb = 60f / inp.bpm; val since = beat() * spb
        val tail = max(0.06f, ring(inp.x, inp.y))
        val e = if (on) exp(-since * 3f / tail) else 0f
        val amp = e * (1.1f + 1.7f * L / long) * u
        val wob = if (still) (if (on) 1f else 0f) else osc(5f + 7f * inp.x)
        // the block it's clamped in, and the handle
        bar(x0 - 6f * u, cy - 1.8f * u, x0 - 4f * u, cy + 1.8f * u, 0.5f, 2)
        line(x0 - 4f * u, cy, x0 - half, cy, 0.9f, 3)
        for (k in 0..8) { val a = PI.toFloat() * (0.5f + k / 8f); point(x0 + cos(a) * half, cy + sin(a) * half, 0.9f, 3) }
        // the tines, bending apart and together; longer is lower
        val n = max(2, ceil(L).toInt())
        for (i in 0..n) {
            val k = i.toFloat() / n; val b = amp * wob * k * k
            point(x0 + L * k, cy - half - b, 0.95f, if (e > 0.12f) 4 else 3); point(x0 + L * k, cy + half + b, 0.95f, if (e > 0.12f) 4 else 3)
            if (e > 0.05f && i % 2 == 0) { point(x0 + L * k, cy - half + b, 0.35f * e, 2); point(x0 + L * k, cy + half - b, 0.35f * e, 2) }
        }
        // the ruler: the five Cs the pad spans
        for (o in 0..4) dot((x0 + length(o / 4f)).toInt(), rows - 1, if (on) 0.6f else 0.35f, 2)
        dot((x0 + L).toInt(), rows - 2, if (on) 1f else 0f)
        // the mallet falls on the beat
        val sw = if (on) (if (beat() < 0.3f) beat() / 0.3f else 1f - smooth((beat() - 0.82f) / 0.18f)) else 1f
        val mx = x0 + 1.5f * u; val my = cy - half - 1.4f * u - 4f * u * sw
        blob(mx, my, 0.95f * u, 0.8f, 3); line(mx, my, mx - 5f * u, my - 1.2f * u, 0.5f, 2)
        // sound leaving the tips
        if (on) for (k in 0 until 3) {
            val a = (since * 2.2f - k * 0.22f); if (a !in 0f..1f) continue
            for (j in -3..3) { val an = j * 0.2f; point(x0 + L + (1.5f + a * 7f) * u * cos(an), cy + (1.5f + a * 7f) * u * sin(an) * 1.2f, (1f - a) * e * 0.8f, 3) }
        }
        // the bird
        val bx = x0 + L - 2.2f * u; val kx = 1f - 2.2f * u / max(3f * u, L)
        val hop = if (on) amp * 0.9f * abs(sin(since * 14f)) else 0f
        bird(bx, cy - half - amp * wob * kx * kx - hop - 1f, e)
    }

    private fun bird(x: Float, y: Float, panic: Float) {
        fillOval(x, y - 1.2f * u, 1.7f * u, 1.25f * u, 1f)
        blob(x + 1.3f * u, y - 2.9f * u, 0.95f * u, 1f)
        line(x + 2.2f * u, y - 2.8f * u, x + (2.2f + beak) * u, y - 2.6f * u, 1f, 4)
        line(x - 1.6f * u, y - 1.4f * u, x - 3f * u, y - 2.2f * u + 0.8f * u * panic, 0.9f)
        if (crest) point(x + 1f * u, y - 4.2f * u, 0.9f)
        if (panic > 0.1f) { val f = osc(8f) * 1.8f * u; line(x - 0.6f * u, y - 2f * u, x - 2f * u, y - 2.6f * u - f - 1f * u, panic); line(x + 0.2f * u, y - 2.2f * u, x - 0.4f * u, y - 3.4f * u - f, panic * 0.8f) }
    }
}

// ------------------------------------------------------------------------------------------------- VINYL

internal class SkaterScene(cols: Int, rows: Int, seed: Int) : FxScene(cols, rows, seed) {
    private val specks = FloatArray(26) { rnd.next() }
    private val depth = FloatArray(26) { rnd.range(0.55f, 0.98f) }
    private var hop = 0f; private var hopV = 0f
    private var lastRot = 0f
    private val scarf = 2 + rnd.int(3)
    private val rim = max(40, (min(this.cols * 0.44f, this.rows * 1.5f) * 5f).toInt())
    private val rimC = FloatArray(rim) { cos(it * TAU / rim) }; private val rimS = FloatArray(rim) { sin(it * TAU / rim) }

    /** Height of the warp in dots at X: the engine's wow depth, 0.4 … 3 ms. */
    fun warp(x: Float) = (0.4f + 2.6f * x) / 3f * 2.2f * u

    override fun draw(inp: SceneInput) {
        val rx = min(cols * 0.44f, rows * 1.5f); val ry = rx * 0.17f
        val cx = cols / 2f; val cy = rows - ry - 2.6f * u
        val rot = if (still) 0.18f else (t * 0.55).frac()               // 33⅓ rpm: the engine's wow is one turn of the record
        val z = if (on) warp(sx) else 0.4f * u
        val rc = cos(rot * TAU); val rs = sin(rot * TAU)
        for (i in 0 until rim) {
            val dx = rimC[i] * rx; val dy = rimS[i] * ry - z * (rimS[i] * rc - rimC[i] * rs)          // the warp turns with the record
            point(cx + dx, cy + dy, 0.9f, 3)
            if (rimS[i] > -0.1f) point(cx + dx, cy + dy + 1.2f, 0.5f, 2)                              // the edge has a thickness
            if (i % 2 == 0) { point(cx + dx * 0.78f, cy + dy * 0.78f, 0.35f, 1); point(cx + dx * 0.56f, cy + dy * 0.56f, 0.35f, 1) }
            if (i % 3 == 0) point(cx + dx * 0.26f, cy + dy * 0.26f, 0.8f, 4)
        }
        point(cx, cy, 1f)
        val la = rot * TAU; line(cx + cos(la) * rx * 0.08f, cy + sin(la) * ry * 0.08f, cx + cos(la) * rx * 0.24f, cy + sin(la) * ry * 0.24f, 0.8f, 3)
        // dust rides round on the record; anything that reaches the skates trips her and pops
        val dust = if (on) (2f + 23f * sy).toInt() else 2
        val here = TAU * 0.75f                                               // the far edge, so she stands against the dark
        for (i in 0 until dust) {
            val a = (specks[i] + rot) * TAU; val lift = z * sin(a - rot * TAU) * depth[i]
            point(cx + cos(a) * rx * depth[i], cy + sin(a) * ry * depth[i] - lift, 0.95f, 0)
            if (on && !still) {
                val p0 = (specks[i] + lastRot - 0.75f + 2f) % 1f; val p1 = (specks[i] + rot - 0.75f + 2f) % 1f
                if (p1 < p0 && p0 - p1 > 0.5f && hop < 0.3f * u) hopV = (10f + 9f * depth[i]) * u
            }
        }
        lastRot = rot
        // the hop: thrown up, pulled down (exact for any frame rate)
        if (hopV != 0f || hop > 0f) { val g = 95f * u; hop += hopV * dt - 0.5f * g * dt * dt; hopV -= g * dt; if (hop <= 0f) { hop = 0f; hopV = 0f } }
        // crackle: sparks at the skates, as often (÷ 12, or it would be a solid light) as the engine pops
        val sX = cx; val sY = cy - ry * 0.98f - z * 0.98f * sin(here - rot * TAU)
        if (on) for (k in 0 until 3) {
            val slot = floor(t * 14.0).toInt() - k; val rate = (9.6f + 144f * inp.y) / 12f / 14f
            if (hash01(slot, 9) < rate) { val a = ((t * 14.0).frac() + k) / 3f; val d = hash01(slot, 3) - 0.5f; point(sX + d * 14f * u * a, sY - (6f * a - 5f * a * a) * u * (0.6f + hash01(slot, 4)), 1f - a, 4) }
        }
        // the skater: white, on the front edge, pushing in time
        val lean = (if (on) 0.7f * u * cos(here - rot * TAU) * sx else 0f)
        val y = sY - 0.8f - hop; val push = if (on) sin((clk * 0.5).frac() * TAU) else 0.4f
        val hipX = sX + lean * 0.4f; val hip = y - 3.2f * u; val neck = hip - 2.9f * u; val nx = sX + lean + 0.7f * u
        limb(sX, y, hipX, hip, 1f); limb(hipX, hip, hipX - 2.6f * u * max(0f, push), y - 1.6f * u * max(0f, push), 0.9f); limb(hipX, hip, hipX + 1.6f * u * max(0f, -push), y, 0.8f)
        limb(sX - 1f * u, y, sX + 1.2f * u, y, 1f)
        limb(hipX, hip, nx, neck, 1f)
        blob(nx + 0.2f * u, neck - 1.2f * u, 0.95f * u, 1f)
        val arm = if (hop > 0.4f * u) -1.6f else 0.6f
        limb(nx, neck + 0.6f * u, nx - 2.6f * u, neck + (1f + arm * push) * u, 0.85f); limb(nx, neck + 0.6f * u, nx + 2.6f * u, neck + (1f - arm * push) * u, 0.85f)
        for (i in 1..scarf) point(nx - i * 0.9f * u, neck - 0.3f * u + 0.5f * u * sin(i * 1.1f + (t * 1.3).frac() * TAU), 0.95f, 4)
    }
}

// ---------------------------------------------------------------------------------------------- CASSETTE

internal class TapeFaceScene(cols: Int, rows: Int, seed: Int) : FxScene(cols, rows, seed) {
    private var turn = 0.0
    private val freckle = rnd.next(); private val lines = 1 + rnd.int(2)

    /** The tape's wobble in ms at X: slow wow and fast flutter, the engine's own sum. */
    fun wobble(x: Float) = (0.2f + 1.0f * x) * osc(0.9f) + 0.15f * x * osc(9f)
    /** The engine's saturation: the mouth is a sine through it. */
    fun shout(v: Float, y: Float): Float { val g = 1f + 5f * y; return soft(v * g) / soft(g) }
    private fun soft(v: Float): Float { val x = v.coerceIn(-3f, 3f); return x * (27f + x * x) / (27f + 9f * x * x) }
    /** Is the tape dropping out? Only past 55 % age, as often as the engine (up to 2.6 a second). */
    fun dropout(x: Float): Boolean { if (x <= 0.55f) return false; val s = t * 8.0; return hash01(floor(s).toInt(), 21) < (x - 0.55f) * 5.76f / 8f && s.frac() < 0.75f }

    override fun draw(inp: SceneInput) {
        val age = if (on) sx else 0.05f; val drive = if (on) sy else 0.05f
        val wob = if (on && !still) wobble(sx) else 0f
        val gone = on && !still && dropout(inp.x)
        turn += dt * (inp.bpm / 60f) * 0.5f * (if (on) 1f + 0.35f * age * osc(0.9f) else 0f)
        val bh = rows - 4.6f * u; val bw = min(cols - 6f, bh * 1.85f)
        val cx = cols / 2f + wob * 0.9f * u; val top = 0.6f * u + abs(wob) * 0.3f * u; val slump = age * 0.8f * u
        val k = if (gone) 0.45f else 1f
        val x0 = cx - bw / 2f; val x1 = cx + bw / 2f; val bot = top + bh
        // the shell: it sags a little with the years
        line(x0 + u, top, x1 - u, top, 0.85f * k, 3); line(x0, top + u, x0 - slump * 0.4f, bot - u, 0.85f * k, 3); line(x1, top + u, x1 + slump * 0.4f, bot - u, 0.85f * k, 3)
        val seg = max(24, bw.toInt()); for (i in 0..seg) { val q = i / seg.toFloat(); point(x0 + u + (bw - 2f * u) * q, bot + slump * sin(q * PI.toFloat()), 0.85f * k, 3) }
        // the label, fading as the top end goes
        for (i in 0 until lines) line(x0 + bw * 0.12f, top + (1.4f + i * 1.1f) * u, x0 + bw * (0.5f + 0.35f * freckle), top + (1.4f + i * 1.1f) * u, (0.6f - 0.5f * age) * k, 2)
        // the reels are its eyes; age brings the lids down, a dropout shuts them
        val er = min(bh * 0.23f, bw * 0.14f); val ey = top + bh * 0.42f; val lid = if (gone) 1f else (age * 0.62f).coerceIn(0f, 1f)
        for (s in -1..1 step 2) {
            val ex = cx + s * bw * 0.23f; val cutY = ey - er + 2f * er * lid
            val m = max(14, (er * 7f).toInt())
            for (i in 0 until m) { val a = i * TAU / m; val yy = ey + sin(a) * er; if (yy >= cutY - 0.2f) point(ex + cos(a) * er, yy, k, 0) }
            if (lid > 0.02f) { val hw = er * sqrt(max(0f, 1f - sq(1f - 2f * lid))); line(ex - max(hw, if (gone) er else 0f), if (gone) ey else cutY, ex + max(hw, if (gone) er else 0f), if (gone) ey else cutY, 0.9f * k) }
            if (!gone) for (j in 0 until 3) { val a = (turn * 1.0).frac() * TAU + j * TAU / 3f; var q = 0.25f; while (q < 0.8f) { val yy = ey + sin(a) * er * q; if (yy > cutY + 0.4f) point(ex + cos(a) * er * q, yy, 0.9f, 4); q += 0.25f } }
            for (w in 0 until (age * 3.4f).toInt()) line(ex - er * 0.8f, ey - er - (0.9f + w * 0.9f) * u, ex + er * 0.8f, ey - er - (1.1f + w * 0.9f) * u, 0.4f * k, 1)      // worry lines
        }
        // the mouth sings a sine; drive squares it off
        val my = top + bh * 0.82f; val mw = bw * 0.2f; val amp = bh * (0.04f + 0.035f * drive); val mp = if (on) (clk * 0.5).frac() * TAU * 2f else 0.6f
        val m = max(8, (mw * 3f).toInt())
        var py = 0f
        for (i in 0..m) {
            val q = i / m.toFloat(); val yy = my - amp * shout(sin(q * TAU * 1.5f + mp), drive); val xx = cx - mw + 2f * mw * q
            if (i > 0 && abs(yy - py) > 1f) line(xx, py, xx, yy, 0.95f * k, 4) else point(xx, yy, k, 4)
            if (drive > 0.6f) point(xx, yy + 1f, 0.7f * k, 4)
            py = yy
        }
        // and with age the tape comes out
        val spill = ((age - 0.12f) * 1.15f).coerceIn(0f, 1f); val pts = (spill * 70f).toInt()
        for (i in 0 until pts) {
            val q = i / 70f; val sway = if (on) osc(0.9f) * 0.4f else 0f
            val a = q * 20f + sway
            point(cx + bw * 0.22f + q * min(bw * 0.55f, cols * 0.3f) + cos(a) * 1.7f * u, min(rows - 1f, bot + 0.9f * u + q * 1.4f * u + sin(a) * 1.3f * u), 0.85f * k, 2)
        }
    }
}

// --------------------------------------------------------------------------------------------- TAPE STOP

internal class TreadmillScene(cols: Int, rows: Int, seed: Int) : FxScene(cols, rows, seed) {
    /** The tape's speed (1 = playing, 0 = stopped, −3 = flat out backwards) and, for the backspin, what's left of the sound. */
    var speed = 1.0; private set
    var left = 1f; private set
    private var spin = false
    private var stride = 0.0; private var belt = 0.0; private var off = 0f
    private val band = rnd.next() < 0.5f

    override fun engaged(inp: SceneInput) { spin = inp.x >= 0.5f; speed = 1.0; left = 1f }        // picked where you land, like the engine

    override fun draw(inp: SceneInput) {
        val time = 0.08f + 1.9f * inp.y * inp.y                             // the engine's 80 ms … 2 s
        if (still) { spin = inp.x >= 0.5f; speed = if (!on) 1.0 else if (spin) -1.5 else 0.12; left = 0.7f; off = if (on && spin) -0.2f else 0f; stride = 0.1 }
        else if (on) {
            // exact over the frame: the speed falls in a straight line, so the distance is its average
            val was = speed
            speed = if (spin) max(-3.0, speed - 16.0 * dt / time) else max(0.0, speed - dt / time)
            if (spin) left = max(0f, left - dt / time)
            val v = (was + speed) / 2; stride += v * dt * inp.bpm / 60.0; belt += v * dt
            if (spin) off = max(-1.3f, off + (min(0.0, v) * dt * 0.42 / max(0.25f, time)).toFloat())
        } else {
            val k = 1f - exp(-dt / 0.09f)
            speed += (1.0 - speed) * k; left += (1f - left) * k; off += (0f - off) * (1f - exp(-dt / 0.16f))
            stride += speed * dt * inp.bpm / 60.0; belt += speed * dt
        }
        val fl = rows - 3.6f * u; val cx = cols * 0.48f; val half = min(cols * 0.42f, 24f * u)
        // the machine: a loop of tape round two reels, and a console that shows the speed
        val slide = ((belt * 22.0 * u) % 6.0).toFloat()
        line(cx - half, fl, cx + half, fl, 0.8f, 3); line(cx - half, fl + 2.8f * u, cx + half, fl + 2.8f * u, 0.5f, 2)
        var c = -half; while (c < half) { val x = cx + c - slide; val xx = if (x < cx - half) x + 6f * ceil((cx - half - x) / 6f) else x; if (xx <= cx + half) dot(xx.toInt(), (fl + 1f).toInt(), 0.9f, 4); c += 6f }
        for (s in -1..1 step 2) { val rx = cx + s * half; ring(rx, fl + 1.5f * u, 1.6f * u, 0.8f, 3); val a = ((-belt * 1.6).frac()) * TAU; point(rx + cos(a) * 0.8f * u, fl + 1.5f * u + sin(a) * 0.8f * u, 1f, 4) }
        val px = cx + half - 1f * u; line(px, fl - 1f, px + 1.6f * u, fl - 9f * u, 0.5f, 2); line(px + 1.6f * u, fl - 9f * u, px - 1.2f * u, fl - 9.6f * u, 0.7f, 3)
        val lights = if (on) (abs(speed) * 5.0 + 0.4).toInt().coerceAtMost(5) else 5
        for (i in 0 until 5) dot((px + 2.9f * u).toInt(), (fl - (3f + i * 1.5f) * u).toInt(), if (i < lights) 0.95f else 0.25f, if (speed < 0) 4 else if (i < lights) 3 else 1)

        // the runner
        val v = speed.toFloat(); val rx = cx + off * cols * 0.6f; val fade = if (spin && on) 0.25f + 0.75f * left else 1f
        // thrown off the back: all that's left is a shoe, going round
        if (spin && on && off < -0.75f) { val q = (belt * -0.45).frac(); val sx0 = cx + half - 2f * half * q; val sy0 = fl - 1.2f - abs(sin(q * 14f)) * 1.8f * u; bar(sx0 - 1.3f * u, sy0 - 0.4f * u, sx0 + 1.4f * u, sy0, 0.95f); bar(sx0 - 1.3f * u, sy0 - 1.5f * u, sx0 - 0.4f * u, sy0, 0.95f); return }
        if (rx < -6f * u) return
        val tired = if (on && !spin) smooth((0.3f - v) / 0.3f) else 0f; val drag = if (spin && on) smooth(-v / 1.5f) else 0f
        val ph = stride.frac() * TAU
        val bounce = if (abs(v) > 0.05f) abs(sin(ph)) * 1.1f * u * min(1f, abs(v)) else 0f
        val breath = if (tired > 0.5f && !still) 0.35f * u * osc(1.1f) else 0f
        val hipY = fl - 5.5f * u - bounce + tired * 0.7f * u; val lean = (0.24f * min(1f, abs(v)) + 0.95f * tired - 1.0f * drag)
        val shX = rx + sin(lean) * 4.4f * u; val shY = hipY - cos(lean) * 4.4f * u + breath
        limb(rx, hipY, shX, shY, fade)
        val hdX = shX + sin(lean + 0.25f * tired) * 1.9f * u; val hdY = shY - cos(lean + 0.5f * tired) * 1.9f * u
        blob(hdX, hdY, 1.25f * u, fade)
        if (band) { val fl2 = if (v < 0f) 1f else -1f; for (i in 1..3) point(hdX + fl2 * (1f + i * 0.8f) * u, hdY - 0.3f * u + 0.4f * u * sin(i + ph * 2f), 0.9f * fade, 4) }
        val go = min(1f, abs(v)) * (1f - tired)
        leg(rx, hipY, fl, ph, go, drag, fade); leg(rx, hipY, fl, ph + PI.toFloat(), go, drag, fade * 0.75f)
        // arms pump, then hang on the knees; dragged backwards they just reach
        for (s in 0..1) {
            val sw = sin(ph + s * PI.toFloat()) * go
            val hx = lerp(shX + (0.8f + 2.2f * sw) * u, rx + 1.7f * u, tired) ; val hy = lerp(shY + (2.4f - 0.9f * abs(sw)) * u, fl - 2.4f * u, tired)
            limb(shX, shY + 0.4f * u, lerp(hx, shX + 3.4f * u, drag), lerp(hy, shY - (0.4f + s * 1.2f) * u, drag), fade * (0.9f - 0.2f * s))
        }
        // sweat while he's pulling up, dust while he's going backwards
        if (on && !still) {
            if (!spin && tired > 0.2f) for (i in 0 until 2) { val a = (t * 0.9 + i * 0.5).frac(); point(hdX + (1.4f + a * 1.5f) * u, hdY + (a * a * 6f - 0.5f) * u, 1f - a, 3) }
            if (spin && left > 0f) for (i in 0 until 5) { val a = (t * 3.0 + i / 5.0).frac(); point(rx + (2f + a * 8f) * u, fl - 1f - a * (1f + i % 3) * u, (1f - a) * left, 3) }
        }
    }

    private fun leg(x: Float, hip: Float, fl: Float, ph: Float, go: Float, drag: Float, v: Float) {
        // thigh swings, the shin follows with a lag; standing still both are straight down
        val th = sin(ph) * 0.95f * go + 0.7f * drag; val kn = th - max(0f, cos(ph)) * 1.25f * go - (1f - go) * 0.12f + 0.3f * drag
        val kx = x + sin(th) * 2.8f * u; val ky = hip + cos(th) * 2.8f * u
        val fx = kx + sin(kn) * 2.8f * u; val fy = min(fl - 1f, ky + cos(kn) * 2.8f * u)
        limb(x, hip, kx, ky, v); limb(kx, ky, fx, fy, v); point(fx + 0.9f * u, fy, v)
    }
}

/** Mirrors of MasterFx.h (and FxMaps.kt), kept here so the scenes stay pure and testable; FxScenesTest checks them against FxMaps. */
internal val LOOP_BEATS = floatArrayOf(1f, 0.5f, 1f / 3f, 0.25f, 1f / 6f, 0.125f, 1f / 12f)
internal val ECHO_BEATS = floatArrayOf(0.25f, 1f / 3f, 0.5f, 0.75f, 1f, 1.5f, 2f)
internal val SLICES = intArrayOf(0xFFFF, 0x5555, 0x6DB6, 0x4925, 0x7777, 0x3333, 0x1111, 0xEDB7)
