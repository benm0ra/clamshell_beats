// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.live

import android.os.SystemClock
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import com.thorbox.app.AppState
import com.thorbox.app.ui.Info
import com.thorbox.engine.NativeEngine
import com.thorbox.engine.NativeEngine.BuildPart
import com.thorbox.engine.NativeEngine.Launch
import com.thorbox.engine.NativeEngine.Line
import com.thorbox.engine.NativeEngine.LiveTel
import com.thorbox.model.DrumModel
import com.thorbox.model.LiveDto
import com.thorbox.model.LiveMixDto
import com.thorbox.model.PPQN
import com.thorbox.model.TRACK_COUNT
import com.thorbox.model.TrackKind

/** What the LIVE deck shows: the pads, tracks and moves; or FX, SCRATCH or the setup in their place. */
enum class LivePage { PADS, FX, SCRATCH, SETUP }

/**
 * LIVE: the performance mode. While it's [on] it takes both screens (LiveTop, LiveDeck) and the buttons
 * (LiveInput). This class holds what the performer has asked for and tells the engine; the engine decides the
 * exact sample and reports back, and [onFrame] follows it. Main thread only.
 *
 * Everything in time shares two rules: it lands on the line its quantise says (or on the drop, while a BUILD is
 * running), and a tap stays while a hold goes back ([HoldRule]).
 */
class LiveController(private val app: AppState) {
    private val g get() = app.groove
    val on = mutableStateOf(false)
    val page = mutableStateOf(LivePage.PADS)
    val input = LiveInput(app, this)

    // ---- setup (saved with the project) ----
    val patternQuant = mutableStateOf(Quant.END)
    val trackQuant = mutableStateOf(Quant.BAR)
    /** Tracks that play through DROP (bitmask). */
    val keep = mutableIntStateOf(0)
    val buildBars = mutableIntStateOf(4)
    val buildParts = mutableIntStateOf(BuildPart.ALL)
    /** How long a stored mix takes to come in: 0 = it jumps on the line, else over this many bars. */
    val mixBars = mutableIntStateOf(0)
    val mixes = mutableStateOf(List(MIXES) { LiveMixDto() })

    // ---- what the engine says, as state that only changes when it does ----
    private val tel = DoubleArray(LiveTel.COUNT).also { it[LiveTel.AUDIBLE] = 255.0; it[LiveTel.MIX_AT] = -1.0; it[LiveTel.DROP_AT] = -1.0; it[LiveTel.BUILD_AT] = -1.0 }
    /** What you've asked for: the mixer as it will be once anything waiting has landed. */
    val want = mutableStateOf(MixWant(0, 0))
    val mixWaiting = mutableStateOf(false)
    val dropHeld = mutableStateOf(false)
    /** The cut is on (from the press until it has slammed back in). */
    val dropped = mutableStateOf(false)
    val fillHeld = mutableStateOf(false)
    val building = mutableStateOf(false)
    val rolling = mutableIntStateOf(0)
    val solo = mutableStateOf(false)
    val lastMix = mutableIntStateOf(-1)
    val cursor = mutableIntStateOf(0)
    val cursorShown = mutableStateOf(false)
    /** 0..1 while STOP is being held. */
    val stopHold = mutableFloatStateOf(0f)

    /** Tracks you can hear right now (bitmask), whatever silences the others. */
    val audible: Int get() = tel[LiveTel.AUDIBLE].toInt()
    // read in draw lambdas, every frame
    val tick: Double get() = tel[LiveTel.TICK]
    val buildAmount: Float get() = tel[LiveTel.BUILD_AMOUNT].toFloat()
    /** Ticks until … (-1: nothing coming). */
    fun toMix(): Double = left(tel[LiveTel.MIX_AT])
    fun toDrop(): Double = left(tel[LiveTel.BUILD_AT])
    fun toReturn(): Double = if (!dropHeld.value) left(tel[LiveTel.DROP_AT]) else -1.0
    fun toLaunch(): Double = if (g.queuedPattern.intValue >= 0 && g.transport[4] >= 0) left(g.transport[5]) else -1.0
    private fun left(at: Double) = if (at < 0.0) -1.0 else (at - tick).coerceAtLeast(0.0)
    /** Counts every time the mix slams back in (DROP let go, a BUILD's drop): the stage view's one big moment. */
    var slams = 0; private set

    // ================= in and out =================
    private var navBefore = false
    private var pageBefore = 0
    private var home = LiveMixDto()

    fun toggle() { if (on.value) exit() else enter() }

    fun enter() {
        if (on.value || app.exporter.active.value) return
        app.input.held.releaseAll()                            // (note repeat too: L1 is another button in here)
        app.releaseAllKeys(); app.padUp()
        // nothing may cover the stage, and nothing you play may land in a pattern
        app.showSettings.value = false; app.showKeySheet.value = false; app.exporter.showSheet.value = false; app.exporter.showResample.value = false
        app.showControllerMap.value = false; app.showWelcome.value = false; app.showMic.value = false; app.showPadEdit.value = false
        app.groove.closeStep()
        if (g.stepRec.value) g.toggleStepRec()
        val rec = g.recording.value
        g.recordOff()
        g.scratchMode.value = false; g.fxXyMode.value = false
        NativeEngine.live(tel); g.channels.value.let { c -> want.value = MixWant(bits(c.map { it.mute }), bits(c.map { it.solo })) }
        home = capture()
        navBefore = app.input.navMode.value
        pageBefore = app.singlePage.value; app.singlePage.value = 1
        cursor.intValue = g.patternIdx.intValue; cursorShown.value = false
        solo.value = false; lastMix.intValue = -1
        page.value = LivePage.PADS
        on.value = true
        if (navBefore) app.input.setNav(false)                 // the buttons perform; SELECT + A still brings the cursor
        // said once: the deck's status line has the rest, and a hint would lie over the tracks on the stage
        if (rec) Info.toast("LIVE", "REC is off here: nothing you do changes a pattern")
        else if (!told) Info.toast("LIVE", "Nothing here changes a pattern. Hold SELECT for the buttons")
        told = true
    }

    private var told = false

    fun exit() {
        if (!on.value) return
        if (Info.title.value == "LIVE") Info.body.value = null       // its hint doesn't follow you out
        letGo()
        g.scratchMode.value = false                                // (opened from the FX page it isn't the SCRATCH page)
        g.releaseHeldFx()
        page.value = LivePage.PADS
        on.value = false
        app.singlePage.value = pageBefore
        if (navBefore != app.input.navMode.value) app.input.setNav(navBefore)
    }

    /** Everything held by a finger or a button lets go (the buttons or the page went away under it). */
    fun letGo() {
        stopHoldFrom = 0L; stopHold.floatValue = 0f
        input.reset()
        rolls.clear(); roll()
        fill(false)
        if (dropHeld.value) drop(false)
        pressedPad = -1; trackAt.fill(0L)
    }

    /** FX, SCRATCH or the setup, one press away; the same press (or BACK) returns to the pads as you left them. */
    fun show(p: LivePage) {
        val to = if (p == page.value) LivePage.PADS else p
        if (to == page.value) return
        letGo()
        if (page.value == LivePage.FX) g.releaseHeldFx()
        page.value = to
        g.fxXyMode.value = false
        g.scratchMode.value = to == LivePage.SCRATCH
    }
    /** One step back: to the pads, then out. */
    fun back() { if (page.value != LivePage.PADS) show(LivePage.PADS) else exit() }

    // ================= patterns =================
    private var pressedPad = -1
    private var padAt = 0L
    private var cameFrom = -1
    private var inPlace = false

    /** While a BUILD runs, everything lands on its drop. */
    private fun line(q: Quant): Int = if (tel[LiveTel.BUILD_AT] >= 0) Line.DROP else q.line(g.patternTicks(g.patternIdx.intValue))

    fun padDown(p: Int) {
        val cur = g.patternIdx.intValue; val queued = g.queuedPattern.intValue
        cursor.intValue = p
        when {
            queued == p || (p == cur && queued >= 0) -> { g.cancelLaunch(); return }        // tap it again, or the one playing: stay here
            p == cur -> return
            !g.hasNotes(p) -> { Info.toast(g.patternName(p), "Empty: launching it would be silence. DROP does that on purpose"); return }
        }
        val q = patternQuant.value
        val drop = tel[LiveTel.BUILD_AT] >= 0
        inPlace = !drop && (q == Quant.NOW || q == Quant.BEAT)
        pressedPad = p; padAt = SystemClock.uptimeMillis(); cameFrom = cur
        g.launch(p, line(q), if (inPlace) Launch.IN_PLACE else Launch.MOMENT)
    }
    /** SONG's pads: the same launch while it plays; an empty pattern, or any while stopped, is simply the one you're on. */
    fun pick(p: Int) {
        app.songCursor.intValue = p; app.songPart.intValue = -1
        if (g.playing.value && g.hasNotes(p)) {
            if (g.songMode.value) Info.toast("LEFT THE SONG", "${g.patternName(p)} loops now. PLAY SONG goes back to it")
            padDown(p)
        } else g.selectPattern(p)
    }
    fun padUp(p: Int) {
        if (pressedPad != p) return
        pressedPad = -1
        val landed = g.patternIdx.intValue == p && g.queuedPattern.intValue < 0
        if (g.playing.value && cameFrom >= 0 && cameFrom != p && HoldRule.putsBack(SystemClock.uptimeMillis() - padAt, landed)) {
            // back to where the old one would have been by now; the end of a pattern you're only visiting is a bar
            g.launch(cameFrom, line(if (patternQuant.value == Quant.END) Quant.BAR else patternQuant.value), if (inPlace) Launch.IN_PLACE else Launch.SLIP)
        }
    }

    // ================= tracks =================
    private val trackAt = LongArray(TRACK_COUNT)
    private var askedAt = 0L
    private var landedThen = 0.0

    private fun ask(w: MixWant, at: Int, levels: Boolean = false) {
        want.value = w; mixWaiting.value = true; askedAt = SystemClock.uptimeMillis(); landedThen = tel[LiveTel.LANDED]
        NativeEngine.queueMix(at, w.mutes, w.solos, levels)
    }
    /** False when that took back a change still waiting, so there's nothing left to land. */
    private fun flip(t: Int): Boolean {
        val w = if (solo.value) want.value.toggleSolo(t) else want.value.toggleMute(t)
        val r = recall
        if (r != null) { recall = r.copy(mutes = w.mutes, solos = w.solos); ask(w, line(trackQuant.value), levels = true); return true }   // a stored mix is on its way: this goes with it
        if (w.mutes == tel[LiveTel.MUTES].toInt() && w.solos == tel[LiveTel.SOLOS].toInt() && mixWaiting.value) {
            want.value = w; mixWaiting.value = false; NativeEngine.queueMix(Line.CANCEL, 0, 0)
            return false
        }
        ask(w, line(trackQuant.value))
        return true
    }
    /** The engine already has track [t] the way you asked for. */
    private fun landed(t: Int): Boolean =
        ((tel[LiveTel.MUTES].toInt() xor want.value.mutes) or (tel[LiveTel.SOLOS].toInt() xor want.value.solos)) and (1 shl t) == 0

    fun trackDown(t: Int) {
        if (app.trackKind(t) == TrackKind.EMPTY) return
        cursor.intValue = 16 + t
        morph = null                                            // your hand on a track ends a mix that's still gliding
        trackAt[t] = if (flip(t)) SystemClock.uptimeMillis() else 0L
    }
    fun trackUp(t: Int) {
        val at = trackAt[t]
        if (at == 0L) return
        trackAt[t] = 0L
        if (HoldRule.putsBack(SystemClock.uptimeMillis() - at, landed(t))) flip(t)
    }
    /** ALL IN: every track plays, no solos. */
    fun allIn() { stopMorph(); solo.value = false; ask(MixWant(0, 0), line(trackQuant.value)) }

    // ================= DROP, BUILD, ROLL, FILL =================
    /** Held: everything but the kept tracks is gone, now. Let go: it slams back in on the next one (or the BUILD's drop). */
    fun drop(held: Boolean) {
        if (held == dropHeld.value) return
        dropHeld.value = held
        if (held) { dropped.value = true; NativeEngine.liveDrop(dropCut(keep.intValue), Line.NOW) }
        else NativeEngine.liveDrop(0, if (tel[LiveTel.BUILD_AT] >= 0) Line.DROP else Line.BAR, DROP_GRACE)
    }
    fun toggleKeep(t: Int) { keep.intValue = keep.intValue xor (1 shl t); if (dropHeld.value) NativeEngine.liveDrop(dropCut(keep.intValue), Line.NOW) }

    /** Starts a BUILD, or calls off the one running. */
    fun build() {
        when {
            !g.playing.value -> Info.toast("BUILD", "Press PLAY first: a BUILD needs a bar to drop on")
            building.value -> NativeEngine.liveBuild(0, 0)
            else -> NativeEngine.liveBuild(buildBars.intValue, buildParts.intValue)
        }
    }
    /** BUILD by hand: the trigger is how far in it is; let go and it drops on the next beat. */
    fun buildHand(v: Float) { if (g.playing.value || v == 0f) NativeEngine.liveBuildHand(v, buildParts.intValue) }

    private val rolls = ArrayList<Int>()
    private var rollSent = 0
    private fun roll() { val t = rolls.lastOrNull() ?: 0; if (t != rollSent) { rollSent = t; NativeEngine.liveRoll(t) } }
    /** Keys held for a ROLL: the last one pressed wins, and letting it go falls back to the one before. */
    fun roll(ticks: Int, held: Boolean) { rolls.remove(ticks); if (held) rolls += ticks; roll() }
    /** The trigger's ROLL (0 = let go). */
    fun rollOnly(ticks: Int) { rolls.clear(); if (ticks > 0) rolls += ticks; roll() }

    fun fill(held: Boolean) {
        if (held == fillHeld.value) return
        fillHeld.value = held
        var drums = 0; var track = -1; var note = -1
        if (held) for (t in 0 until TRACK_COUNT) if (app.trackKind(t) == TrackKind.DRUMS) {
            drums = drums or (1 shl t)
            if (track < 0 && audible and (1 shl t) != 0) {
                val v = app.drumsFor(t).kit.value.voices
                for (m in listOf(DrumModel.SNARE, DrumModel.CLAP, DrumModel.RIM)) if (note < 0) note = v.indexOfFirst { it.model == m }
                if (note >= 0) track = t
            }
        }
        NativeEngine.liveFill(held, drums, track, note)
    }

    // ================= stored mixes =================
    private var recall: LiveMixDto? = null
    private var morph: Morph? = null

    /** The mix as it is (as asked for): levels, pans, mutes, solos and the latched effects. */
    fun capture(): LiveMixDto {
        val c = g.channels.value
        return LiveMixDto(true, c.map { it.volumeDb }, c.map { it.pan }, want.value.mutes, want.value.solos,
            g.fxLatched.intValue, g.fxX.toList(), g.fxY.toList())
    }
    fun store(i: Int) {
        mixes.value = mixes.value.toMutableList().also { it[i] = capture() }
        lastMix.intValue = i
        Info.toast("MIX ${'A' + i} STORED", "Levels, pans, mutes, solos and latched effects")
    }
    fun mixPress(i: Int) {
        val m = mixes.value[i]
        if (!m.set) { store(i); return }                       // an empty key takes what you hear
        lastMix.intValue = i
        if (mixBars.intValue == 0 || !g.playing.value) jump(m, line(trackQuant.value)) else glide(m, mixBars.intValue)
    }
    private fun jump(m: LiveMixDto, at: Int) {
        stopMorph()
        for (t in 0 until TRACK_COUNT) NativeEngine.stageLevel(t, m.volDb.getOrElse(t) { 0f }, m.pan.getOrElse(t) { 0f })
        recall = m
        ask(MixWant(m.mutes, m.solos), at, levels = true)
    }
    private fun glide(m: LiveMixDto, bars: Int) {
        stopMorph()
        val origin = g.transport[16]; val now = tick
        val bar = 4.0 * PPQN
        // it arrives on a bar line, and takes at least most of the bars you asked for
        val end = origin + (Math.round((now - origin) / bar) + bars) * bar
        val mo = Morph(capture(), m, now, end)
        morph = mo
        // open what the move needs, with its level already at zero, so nothing jumps
        for (t in 0 until TRACK_COUNT) if (mo.open and (1 shl t) != 0) NativeEngine.stageLevel(t, mo.volDb(t, 0f), mo.pan(t, 0f))
            else NativeEngine.stageLevel(t, g.channels.value[t].volumeDb, g.channels.value[t].pan)
        recall = null
        ask(MixWant(mo.open.inv() and 0xFF, 0), Line.NOW, levels = true)
    }
    private fun stopMorph() { morph = null; recall = null }
    val gliding: Boolean get() = morph != null
    val glideAmount: Float get() = morph?.progress(tick) ?: 0f

    private fun applyFx(m: LiveMixDto) {
        val old = g.fxLatched.intValue
        for (id in 0 until NativeEngine.Fx.COUNT) {
            val bit = 1 shl id
            val x = m.fxX.getOrElse(id) { 0.5f }; val y = m.fxY.getOrElse(id) { 0.5f }
            if ((old xor m.fx) and bit != 0) g.toggleLatch(id, x, y) else if (m.fx and bit != 0) g.fxMove(id, x, y)
        }
    }

    // ================= CLEAN: back to a state you know =================
    /**
     * Everything you've thrown at the mix lets go at once, and the mixer goes back to how it was when you came
     * into LIVE, on the next bar. Pressed again before that, or stopped: now.
     */
    fun clean() {
        val again = mixWaiting.value && cleaning
        letGo()
        g.stopAll()
        NativeEngine.liveBuild(0, 0)
        if (dropped.value) NativeEngine.liveDrop(0, if (again) Line.NOW else Line.BAR, DROP_GRACE)
        g.cancelLaunch()
        solo.value = false; lastMix.intValue = -1
        jump(home, if (again) Line.NOW else Line.BAR)
        cleaning = true
        Info.toast("CLEAN", "Effects off. The mix you came in with is back on the next bar")
    }
    private var cleaning = false

    // ================= REC JAM from the buttons =================
    private val jamTaps = JamTap()
    /** SELECT, tapped on its own: REC JAM. To end it takes a second tap: a hold is the map of the buttons already. */
    fun jamTap(now: Long) {
        val take = app.live
        when (jamTaps.tap(now, take.jam.value, take.saving.value)) {
            JamTap.Does.START -> take.toggleJam()                       // (it says so itself, and how much room there is)
            JamTap.Does.ASK -> Info.toast("STILL RECORDING", "Tap SELECT again to stop and keep it")
            JamTap.Does.KEEP -> { Info.toast("KEEP", "Recording stopped. Saving your set"); take.toggleJam() }
            JamTap.Does.WAIT -> Info.toast("SAVING", "One moment: your last set is still being saved")
        }
    }

    // ================= PLAY / STOP, guarded =================
    private var stopHoldFrom = 0L
    /** PLAY starts it. While it plays, stopping takes a held press, so a stray thumb can't end the set. */
    fun play(down: Boolean) {
        if (down) { if (!g.playing.value) g.togglePlay() else stopHoldFrom = SystemClock.uptimeMillis() }
        else {
            if (stopHoldFrom != 0L) Info.toast("STILL PLAYING", "Hold it to stop")
            stopHoldFrom = 0L; stopHold.floatValue = 0f
        }
    }

    // ================= per frame =================
    fun onFrame(dt: Float) {
        NativeEngine.live(tel)
        val mutes = tel[LiveTel.MUTES].toInt(); val solos = tel[LiveTel.SOLOS].toInt()
        val w = want.value
        val settled = tel[LiveTel.MIX_AT] < 0
        if (mixWaiting.value) {
            val late = SystemClock.uptimeMillis() - askedAt > 400L           // (the audio thread answers a block later)
            if (settled && (late || (mutes == w.mutes && solos == w.solos && tel[LiveTel.LANDED] != landedThen))) {
                mixWaiting.value = false; cleaning = false
                val r = recall; recall = null
                g.adoptMix(mutes, solos, r)
                if (r != null) applyFx(r)
                want.value = MixWant(mutes, solos)
            }
        } else if (w.mutes != mutes || w.solos != solos) want.value = MixWant(mutes, solos)      // the MIXER, a project, a song

        morph?.let { m ->
            val p = m.progress(tick)
            val back = g.playing.value.not()
            for (t in 0 until TRACK_COUNT) if (m.open and (1 shl t) != 0) g.setChannel(t, fromAutomation = true) { it.copy(volumeDb = m.volDb(t, p), pan = m.pan(t, p)) }
            val latched = g.fxLatched.intValue
            for (id in 0 until NativeEngine.Fx.COUNT) if (latched and m.to.fx and (1 shl id) != 0)
                g.fxMove(id, m.fx({ it.fxX }, id, p), m.fx({ it.fxY }, id, p))
            if (p >= 1f || back) { morph = null; jump(m.to, Line.NOW) }
        }

        val b = tel[LiveTel.BUILD].toInt()
        val now = b == 1 || b == 2
        if (building.value != now) {
            // it was running and its drop has gone by (not called off: that fades out as state 3)
            if (building.value && b == 0 && g.playing.value) slams++
            building.value = now
        }
        val cut = tel[LiveTel.DROP_CUT].toInt()
        if (dropped.value && !dropHeld.value && cut == 0 && tel[LiveTel.DROP_AT] < 0) { dropped.value = false; if (g.playing.value) slams++ }
        val r = tel[LiveTel.ROLL].toInt()
        if (rolling.intValue != r) rolling.intValue = r

        if (stopHoldFrom != 0L) {
            val f = (SystemClock.uptimeMillis() - stopHoldFrom) / STOP_MS
            stopHold.floatValue = f.coerceAtMost(1f)
            if (f >= 1f) { stopHoldFrom = 0L; stopHold.floatValue = 0f; if (g.playing.value) g.togglePlay() }
        }
    }

    // ================= the project =================
    fun toDto() = LiveDto(patternQuant.value.name, trackQuant.value.name, keep.intValue, buildBars.intValue, buildParts.intValue, mixBars.intValue, mixes.value)
    fun restore(d: LiveDto) {
        exit()
        patternQuant.value = Quant.parse(d.patterns, Quant.END)
        trackQuant.value = Quant.parse(d.tracks, Quant.BAR).takeIf { it in Quant.forTracks } ?: Quant.BAR
        keep.intValue = d.keep and 0xFF
        buildBars.intValue = d.buildBars.takeIf { it in BUILD_BARS } ?: 4
        buildParts.intValue = d.buildParts and BuildPart.ALL
        mixBars.intValue = d.mixBars.takeIf { it in MIX_BARS } ?: 0
        mixes.value = List(MIXES) { d.mixes.getOrNull(it) ?: LiveMixDto() }
        recall = null; morph = null; mixWaiting.value = false; lastMix.intValue = -1
    }

    /** EXPORT renders the song, not the stage, nor anything still held on a controller or a keyboard. */
    fun quiet() {
        app.input.letGo(); app.midi.allNotesOff()
        exit(); recall = null; morph = null; mixWaiting.value = false
        NativeEngine.liveBuild(0, 0); NativeEngine.liveRoll(0); NativeEngine.liveFill(false, 0, -1, -1); NativeEngine.liveDrop(0, Line.NOW)
        NativeEngine.queueMix(Line.CANCEL, 0, 0)
    }

    private fun bits(l: List<Boolean>): Int { var m = 0; l.forEachIndexed { i, on -> if (on) m = m or (1 shl i) }; return m }

    companion object {
        const val MIXES = 4
        const val STOP_MS = 700f
        /** Ticks after the one that still count as on it when DROP is let go (a 1/32). */
        const val DROP_GRACE = 120
        val BUILD_BARS = listOf(1, 2, 4, 8)
        val MIX_BARS = listOf(0, 1, 2, 4, 8)
    }
}
