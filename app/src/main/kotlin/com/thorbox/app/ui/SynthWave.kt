// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import android.content.SharedPreferences
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import com.thorbox.app.synth.Harmonics
import com.thorbox.app.synth.SynthId
import com.thorbox.app.synth.SynthParams
import com.thorbox.app.synth.WaveChange
import com.thorbox.app.synth.WaveMath
import com.thorbox.app.synth.WavePart
import com.thorbox.engine.NativeEngine
import com.thorbox.model.SynthPatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * What the synth display shows, refreshed once per frame by AppState while a display is up: the newest note's wave as the
 * engine plays it, or, with nothing sounding, a preview of the patch rendered by the same synth on a worker thread.
 *
 * Composables read [tick] in their draw lambdas. It only moves while there is something to see move (a note, its tail, a
 * knob's highlight, a new preview), so a silent screen costs nothing. Steady state allocates nothing.
 */
class SynthWave {
    /** The picture on show; remembered between runs. */
    val view = mutableStateOf(ScopeView.WAVE)
    val tick = mutableLongStateOf(0L)
    /** What the corner says: the knob that just moved, or the note. First is the quiet word, second the value. */
    val caption = mutableStateOf("" to "")
    /** The system's Remove animations is on: pictures change a few times a second and nothing rolls, fades or trails. */
    var calm = false

    // ---- the picture ----
    val pre = FloatArray(NativeEngine.WAVE)
    val post = FloatArray(NativeEngine.WAVE)
    var hz = 0f; private set
    var cycles = 2f; private set
    /** Turns a sample into a share of the picture's half height: the loudest moment lately sets it, so envelopes show. */
    var scale = 1f; private set
    /** How brightly the sound burns, 0..1. Low for a preview. */
    var lift = PREVIEW_LIFT; private set
    var cutoffHz = 1000f; private set
    val harmPre = Harmonics(); val harmPost = Harmonics()
    var harmRef = 0f; private set
    /** True while the display shows the real sound rather than the preview. */
    var live = false; private set
    /** How strongly a part of the picture is lit because a knob just moved it, 0..1. */
    fun hot(part: WavePart) = if (hotPart == part || hotPart == WavePart.SOUND) hot else 0f
    val trailing get() = hot > 0f && !calm

    var landGain = 1f; private set
    var landScroll = 0f; private set
    var landLive = false; private set

    // ---- inner state ----
    private var watchers = 0
    private var tapped = false
    private val info = FloatArray(8)
    private val rows = Array(ROWS) { FloatArray(NativeEngine.WAVE_ROW) }
    private val rowOn = BooleanArray(ROWS)
    private var head = 0
    private var rowClock = 0f
    private var quiet = 99f            // seconds since the last live picture
    private var refPre = 0f; private var refPost = 0f; private var refHarm = 0f; private var landRef = 0f
    private var settle = 0f            // seconds still worth drawing after the last change (the afterglow)
    private var owed = 0f              // time since the last frame that was drawn
    private var hot = 0f; private var hotPart = WavePart.NONE; private var hotLeft = 0f
    private var knob: Pair<String, String>? = null
    private var note = DEFAULT_NOTE
    private var captionKey = -1
    private var patch: SynthPatch? = null
    private var params = FloatArray(SynthId.COUNT); private var before = FloatArray(SynthId.COUNT)
    private var follow = false
    private var clock = 0L
    private val livePre = FloatArray(NativeEngine.WAVE); private val livePost = FloatArray(NativeEngine.WAVE)

    // ---- the preview: one worker, three buffers handed round, so neither side ever waits ----
    private class Shot {
        val pre = FloatArray(NativeEngine.WAVE); val post = FloatArray(NativeEngine.WAVE)
        val flat = FloatArray(NativeEngine.WAVE_ROWS * NativeEngine.WAVE_ROW); val rows = Array(ROWS) { FloatArray(NativeEngine.WAVE_ROW) }
        val info = FloatArray(8)
        var peak = 1e-6f
    }
    private class Job(val params: FloatArray, val note: Int)
    private var front = Shot()
    private val ready = AtomicReference(Shot())
    private var back = Shot()                                    // the worker's
    private var held: Shot? = null                               // the one copied into [pre] / [post], if any
    private var askedNote = -1
    private val fresh = AtomicBoolean(false)
    private val job = AtomicReference<Job?>(null)
    private val worker by lazy { Executors.newSingleThreadExecutor { r -> Thread(r, "wave-preview").apply { isDaemon = true } } }

    /** SHAPE's lines, 0 = newest. Null: nothing sounded then. */
    val line: (Int) -> FloatArray? = { k -> if (landLive) { val i = (head - k + ROWS) % ROWS; if (rowOn[i]) rows[i] else null } else front.rows[ROWS - 1 - k] }

    private var prefs: SharedPreferences? = null
    fun remember(p: SharedPreferences) {
        prefs = p
        view.value = ScopeView.entries.firstOrNull { it.name == p.getString("synthView", null) } ?: ScopeView.WAVE
    }
    fun show(v: ScopeView) {
        if (view.value == v) return
        view.value = v; prefs?.edit()?.putString("synthView", v.name)?.apply()
        captionKey = -1; held = null; wake()
    }
    fun step(by: Int) { val n = ScopeView.entries.size; show(ScopeView.entries[(view.value.ordinal + by + n) % n]) }

    fun open() { watchers++; wake() }
    fun close() { watchers-- }
    /** Something on a picture changed: draw for a moment longer. */
    fun nudge() { wake() }
    private fun wake() { settle = SETTLE }

    /** The patch on screen. Works out what changed (that part lights up) and asks for a new preview. */
    fun patch(p: SynthPatch) {
        val old = patch
        if (old === p) return
        patch = p
        val was = before; before = params; params = was
        SynthParams.toEngine(p, params)
        follow = params[SynthId.VOX_LEVEL] > 0.5f || params[SynthId.CHORUS] > 0f
        val part = if (old == null) WavePart.NONE else WaveChange.between(before, params)
        if (part != WavePart.NONE || old == null) ask()
        if (part == WavePart.NONE || old == null) return
        hotPart = part; hot = if (part == WavePart.SOUND) 0.6f else 1f; hotLeft = HOT_SEC
        knob = WaveChange.knob(old, p)
        knob?.let { caption.value = it; captionKey = KNOB_KEY }
        wake()
    }
    private fun ask() {
        askedNote = note
        job.set(Job(params.copyOf(), note))
        worker.execute(::render)
    }
    private fun render() {
        val j = job.getAndSet(null) ?: return                    // a newer knob turn has already been drawn
        val s = back
        if (!NativeEngine.previewWave(j.params, j.note, 0.85f, s.pre, s.post, s.flat, s.info)) s.info[2] = 0f
        s.peak = 1e-6f
        for (r in 0 until ROWS) for (i in 0 until NativeEngine.WAVE_ROW) { val v = s.flat[r * NativeEngine.WAVE_ROW + i]; s.rows[r][i] = v; s.peak = max(s.peak, if (v < 0f) -v else v) }
        back = ready.getAndSet(s)
        fresh.set(true)
    }

    /** Once per vsync, on the main thread. [draw]: this vsync redraws the animations (the app halves them on fast panels). */
    fun frame(voices: Int, newest: Int, cutoff: Float, dt: Float, draw: Boolean) {
        if (watchers <= 0) { if (tapped) { NativeEngine.setWaveTap(false); tapped = false }; return }
        NativeEngine.setWaveTap(true); tapped = true             // every frame: the engine may have been restarted
        owed += dt
        if (!draw || (calm && owed < CALM_SEC)) return
        val t = owed; owed = 0f

        val got = voices > 0 && NativeEngine.synthWave(livePre, livePost, info, follow)
        quiet = if (got) 0f else quiet + t
        if (got && newest in 0..127) note = newest
        rollLand(got, t)
        val wasLive = live
        live = got || (live && quiet < HOLD_SEC)
        if (fresh.getAndSet(false)) { front = ready.getAndSet(front); wake() }
        if (live != wasLive) { wake(); if (!live && note != askedNote) ask() }   // the preview follows the last note played
        if (got || landLive) wake()

        if (hotLeft > 0f) {
            hotLeft -= t
            hot = if (calm) (if (hotLeft > 0f) 1f else 0f) else hot * exp(-t / 0.28f)
            if (hotLeft <= 0f) { hot = 0f; hotPart = WavePart.NONE; knob = null; captionKey = -1 }
            wake()
        }
        if (settle <= 0f) return
        settle -= t
        if (live) { if (got) takeLive(cutoff, t) else if (voices == 0) fadeLive(t) } else takePreview()
        caption()
        tick.longValue = ++clock
    }

    private fun takeLive(cutoff: Float, t: Float) {
        held = null
        System.arraycopy(livePre, 0, pre, 0, pre.size); System.arraycopy(livePost, 0, post, 0, post.size)
        hz = info[0]; cycles = info[1]; cutoffHz = cutoff
        val hold = exp(-t / 4f)                                  // the loudest moment is forgotten over a few seconds
        refPre = max(info[2], refPre * hold); refPost = max(info[3], refPost * hold)
        fit(refPre, refPost)
        lift = min(1f, 0.35f + 0.65f * info[3] / max(refPost, 1e-6f))
        spectra(refHarm * hold)
    }
    /** Between two notes: the last picture sinks to the line, then the preview takes over. */
    private fun fadeLive(t: Float) {
        val k = exp(-t / 0.06f)
        for (i in post.indices) { pre[i] *= k; post[i] *= k }
        for (i in harmPre.amp.indices) { harmPre.amp[i] *= k; harmPost.amp[i] *= k }
        lift *= k
    }
    private fun takePreview() {
        refPre = 0f; refPost = 0f; refHarm = 0f; lift = PREVIEW_LIFT
        if (held === front) return
        held = front
        System.arraycopy(front.pre, 0, pre, 0, pre.size); System.arraycopy(front.post, 0, post, 0, post.size)
        hz = front.info[0]; cycles = max(1f, front.info[1]); cutoffHz = max(20f, front.info[4])
        fit(front.info[2], front.info[3])
        spectra(0f)
    }
    private fun fit(peakPre: Float, peakPost: Float) {
        // the sound leads: a dark filter must not shrink it to a line, so the ghost of the oscillators may run off the edge
        scale = min(WaveMath.levelHeight(peakPost) / max(peakPost, 1e-5f), 2.5f / max(peakPre, 1e-5f))
    }
    private fun spectra(floor: Float) {
        if (view.value != ScopeView.SPECTRUM) return              // the one FFT pair of the frame, and only when it shows
        harmPre.analyze(pre); harmPost.analyze(post)
        var top = floor
        for (a in harmPre.amp) if (a > top) top = a
        refHarm = top; harmRef = top
    }

    /** SHAPE: a new line every [ROW_SEC], rolling back in between; when the last one has left, the preview's lines stand in. */
    private fun rollLand(got: Boolean, t: Float) {
        rowClock += t
        if (got || landLive) {
            if (!landLive) { landLive = true; rowOn.fill(false); rowClock = ROW_SEC; landRef = 0f }
            if (got) landRef = max(info[3], landRef * exp(-t / 4f))
            landGain = WaveMath.levelHeight(landRef) / max(landRef, 1e-5f)
            while (rowClock >= ROW_SEC) {
                rowClock -= ROW_SEC
                head = (head + 1) % ROWS; rowOn[head] = got
                if (got) thin(rows[head])
            }
            if (got) thin(rows[head].also { rowOn[head] = true })   // the front line is always now
            landScroll = if (calm) 0f else rowClock / ROW_SEC
            if (!got) { var any = false; for (b in rowOn) any = any || b; if (!any) landLive = false }
        } else {
            rowClock = 0f; landScroll = 0f
            landGain = WaveMath.levelHeight(front.peak) / front.peak
        }
    }
    private fun thin(row: FloatArray) {
        val d = livePost.size / row.size
        for (i in row.indices) { var a = 0f; for (k in 0 until d) a += livePost[i * d + k]; row[i] = a / d }
    }

    private fun caption() {
        if (knob != null) return
        val key = if (live) note else 1000 + note
        if (key == captionKey) return
        captionKey = key
        caption.value = if (live) "${WaveMath.noteHz(note.toFloat()).toInt()} Hz" to WaveMath.noteName(note) else "PREVIEW" to WaveMath.noteName(note)
    }

    companion object {
        const val ROWS = NativeEngine.WAVE_ROWS
        const val PREVIEW_LIFT = 0.35f
        private const val DEFAULT_NOTE = 48
        private const val KNOB_KEY = -2
        private const val ROW_SEC = 0.04f
        private const val HOT_SEC = 0.9f
        private const val HOLD_SEC = 0.6f
        private const val SETTLE = 0.7f
        private const val CALM_SEC = 0.15f
    }
}
