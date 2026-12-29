// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.input

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import com.thorbox.app.AppState
import com.thorbox.app.TopView
import kotlin.math.abs
import kotlin.math.sign

/**
 * One place that maps the Thor's physical controls to actions. Every window (Activity,
 * Presentation, fallback second Activity) forwards input here: Android sends key events only to
 * the focused display, which is whichever screen you touched last.
 *
 * The map itself (what the SELECT-hold cheat sheet shows) lives in [Bindings]; keep the two in step.
 *   SELECT = SHIFT. Tapped on its own (released within [TAP_MS]) = REC. Held = the cheat sheet.
 *   NAV (SHIFT + A): a cursor over every control on both screens, see [Nav].
 *   Playing: the face buttons drive [playContext] (the instrument on top, or the deck under your thumbs).
 *   L2 / R2 analog = filter / stutter punch-in, except in NAV and with SELECT held (those use them as buttons).
 *   LIVE has its own map (LiveInput). There a tap of SELECT is REC JAM.
 *
 * Anything a button holds goes through [held]: the press writes down its release, and [onKey] runs it before it
 * looks at NAV, LIVE or the screen. So a new hold is always `held.press(code) { let go }`, never an `up` branch.
 *
 * Some handhelds report the D-pad as a hat axis instead of keys; that's turned into D-pad keys here.
 */
class InputRouter(private val state: AppState) {

    private val axes = FloatArray(4)          // LX, LY, RX, RY after deadzone
    /** A stick is held over: it goes on turning things without sending events. */
    val leaning get() = axes[0] != 0f || axes[1] != 0f || axes[2] != 0f || axes[3] != 0f
    /** What the buttons that are down are holding. */
    internal val held = HeldButtons()
    private var l1DownAt = 0L
    private var l1Tap = false                 // L1 went down in NAV: let go quickly, it jumps to the top screen

    // ================= NAV cursor: reach every on-screen control without touching =================
    /** NAV mode: D-pad moves a ring over every control on both screens, A presses, B exits. See [Nav]. */
    val navMode get() = Nav.on
    /** 0 = top screen, 1 = bottom screen. */
    val navScreen get() = Nav.screen

    fun setNav(on: Boolean) {
        if (!on) Nav.reset()
        val was = Nav.on.value
        // the buttons mean something else from here on, so what they hold lets go now (a note, a DROP, a ROLL, ERASE, a pad)
        if (on != was) held.releaseAll()
        if (on && !was && state.stage.on.value) state.stage.letGo()
        Nav.on.value = on
        if (on && Nav.cur() == null) {
            land()
            // at launch nothing is laid out yet: land on the top screen once it is
            if (Nav.cur() == null) handler.postDelayed({ if (Nav.on.value && Nav.cur() == null) Nav.land(0) }, 700)
        }
        state.lastInput.value = if (on) "NAV ON" else "NAV OFF"
        if (was != on) com.thorbox.app.ui.Info.toast(if (on) "NAV" else "PLAY",
            if (on) "the buttons move the cursor · SELECT + A to play" else "the buttons play the instrument · SELECT + A for the cursor")
    }
    private val handler by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
    /** The button holding a pad (0 = none): one at a time, the last one pressed. */
    private var padKey = 0
    /** Make sure something on the current screen has the cursor. */
    private fun land() { Nav.land(Nav.screen.intValue) }
    private fun navKey(e: KeyEvent, first: Boolean, up: Boolean): Boolean {
        val down = e.action == KeyEvent.ACTION_DOWN
        when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> if (down) {
                val dir = when (e.keyCode) {
                    KeyEvent.KEYCODE_DPAD_UP -> NavDir.UP; KeyEvent.KEYCODE_DPAD_DOWN -> NavDir.DOWN
                    KeyEvent.KEYCODE_DPAD_LEFT -> NavDir.LEFT; else -> NavDir.RIGHT
                }
                // grabbed knob: auto-repeat turns it; grid / cursor: one step per press (repeats too, past the first)
                if (!Nav.dpad(dir) && Nav.cur() == null) land()
            }
            // A: press / hold / grab a knob / enter a grid (see Nav.aDown)
            KeyEvent.KEYCODE_BUTTON_A -> if (first) Nav.aDown() else if (up) { if (e.isCanceled) Nav.letGo() else Nav.aUp() }
            // B: let go of a knob / leave a grid → close the top sheet → back out of a jump → leave NAV.
            KeyEvent.KEYCODE_BUTTON_B -> if (first) {
                if (state.stage.on.value) { if (!Nav.back() && !Nav.closeTop() && !closeMap()) setNav(false) }   // (LIVE hides the screens: they stay as they are)
                else if (!Nav.back() && !Nav.closeTop() && !backOverlay() && !state.goBack(linksOnly = true)) setNav(false)
            }
            // L1 hold: note repeat while you play pads / keys with A. L1 tap: jump to the top screen
            // (on release, and only if nothing repeated: [l1Up]). R1: jump to the bottom screen.
            KeyEvent.KEYCODE_BUTTON_L1 -> if (first) { l1DownAt = e.eventTime; l1Tap = true; state.groove.repeatUsed = false; holdRepeat(e.keyCode) }
            KeyEvent.KEYCODE_BUTTON_R1 -> if (first) {
                Nav.back(); Nav.back()
                Nav.land(1, androidx.compose.ui.geometry.Offset.Zero)
            }
            // L2 / R2: previous / next top view (this track's sound · STEPS · SONG · MIXER · DUCK · VISUAL). Not on stage.
            KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2 -> if (first && !state.stage.on.value) {
                state.stepView(if (e.keyCode == KeyEvent.KEYCODE_BUTTON_R2) 1 else -1)
                if (navScreen.intValue == 0) land()
            }
            // X: reset the grabbed knob / the grid's second action (latch); otherwise X / Y = previous / next deck.
            KeyEvent.KEYCODE_BUTTON_X -> if (first && !Nav.x()) switchDeck(-1)
            KeyEvent.KEYCODE_BUTTON_Y -> if (first) switchDeck(+1)
            KeyEvent.KEYCODE_BUTTON_START -> if (first) state.groove.togglePlay()
            else -> Unit
        }
        return true
    }

    /** L1 is note repeat for as long as it's down, wherever it was pressed and wherever you go meanwhile. */
    private fun holdRepeat(code: Int) { state.groove.setRepeatHeld(true); held.press(code) { state.groove.setRepeatHeld(false) } }
    private fun l1Up(e: KeyEvent) {
        val tap = l1Tap && navMode.value && !e.isCanceled && !state.groove.repeatUsed && e.eventTime - l1DownAt < 400
        l1Tap = false
        if (!tap) return
        Nav.back(); Nav.back()
        Nav.land(0, androidx.compose.ui.geometry.Offset(0f, Nav.screenSize[0].height))
    }

    private fun switchDeck(d: Int) {
        Nav.back(); Nav.back()
        if (state.stage.on.value) { state.stage.show(cycle(com.thorbox.app.live.LivePage.entries, state.stage.page.value, d)); return }
        state.stepDeck(d, DECKS)
        if (navScreen.intValue == 1) land()
    }

    // Left stick in NAV: moves the cursor like the D-pad, with auto-repeat. Right stick: turns the focused control.
    private var stickDir = 0
    private var stickNext = 0L
    private fun navSticks(dt: Float) {
        val x = axes[0]; val y = axes[1]
        val dir = when {
            kotlin.math.max(abs(x), abs(y)) < 0.55f -> 0
            abs(x) > abs(y) -> if (x > 0) 4 else 3
            else -> if (y > 0) 2 else 1
        }
        val now = android.os.SystemClock.uptimeMillis()
        if (dir != 0 && (dir != stickDir || now >= stickNext)) {
            if (!Nav.dpad(when (dir) { 1 -> NavDir.UP; 2 -> NavDir.DOWN; 3 -> NavDir.LEFT; else -> NavDir.RIGHT }) && Nav.cur() == null) land()
            stickNext = now + if (dir != stickDir) 280L else 120L
        }
        stickDir = dir
        if (!Nav.canAdjust()) return
        val d = (axes[2] - axes[3])                       // right stick: right / up = more (also while grabbed)
        if (d != 0f) Nav.adjust(d * abs(d) * dt * 0.8f)
    }

    /** SELECT is held (the on-screen control map shows after a short hold). */
    val shiftHeld = androidx.compose.runtime.mutableStateOf(false)
    private var shiftUsed = false             // a combo fired, so releasing SELECT doesn't toggle record
    private var shiftDownAt = 0L

    private fun <T> cycle(values: List<T>, current: T, d: Int): T =
        values[(values.indexOf(current).coerceAtLeast(0) + d + values.size) % values.size]

    // SELECT + L3, the selected track's tile (see [AppState.tapTrack])
    private var tileDown = false
    private val tileHold = Runnable { if (tileDown) { tileDown = false; state.toggleTrackMute(state.selectedTrack) } }
    private fun tileUp(cancelled: Boolean): Boolean {
        if (!tileDown) return false
        tileDown = false; handler.removeCallbacks(tileHold)
        if (!cancelled) state.tapTrack(state.selectedTrack)
        return true
    }

    // ================= hands off =================
    /** The controllers we've heard from (their Android ids). */
    private val heardFrom = HashSet<Int>()
    /** Controller [id] is gone (unplugged, flat, asleep). Its buttons come up by themselves; its sticks and triggers don't. */
    fun controllerGone(id: Int) { if (heardFrom.remove(id)) letGo() }

    /**
     * Every button, stick and trigger lets go, as if you'd taken your hands off: the controller went away, the app
     * stopped, or neither of our windows has the input any more. Nothing counts as a press on the way.
     */
    fun letGo() {
        held.releaseAll(); l1Tap = false
        axes.fill(0f); hatX = 0; hatY = 0; stickDir = 0
        flickArmedX = true; flickArmedY = true; rowArmed = true
        triggers(0f, 0f, android.os.SystemClock.uptimeMillis())
        offRecord()
        if (state.stage.on.value) state.stage.input.reset()
        Nav.letGo()
        shiftHeld.value = false; shiftUsed = true
        tileUp(cancelled = true)
    }

    /** SHIFT combos. Returns true when the key was a navigation key (consumed either way). */
    private fun shiftKey(e: KeyEvent, down: Boolean, first: Boolean): Boolean {
        val g = state.groove
        when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> if (first) {
                state.stepView(if (e.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1)
            }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> if (first)
                state.stepDeck(if (e.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) 1 else -1, DECKS)
            KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1 -> if (first) state.stepTrack(if (e.keyCode == KeyEvent.KEYCODE_BUTTON_R1) 1 else -1)
            KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2 -> if (down) {
                g.nudgeBpm(if (e.keyCode == KeyEvent.KEYCODE_BUTTON_R2) 1f else -1f)
                com.thorbox.app.ui.Info.toast("TEMPO", String.format(java.util.Locale.US, "%.1f BPM", g.groove.value.bpm))
            }
            KeyEvent.KEYCODE_BUTTON_A -> if (first) setNav(!navMode.value)
            KeyEvent.KEYCODE_BUTTON_B -> if (first) state.undoLast()
            KeyEvent.KEYCODE_BUTTON_X -> if (first) g.tapTempo(android.os.SystemClock.uptimeMillis())
            KeyEvent.KEYCODE_BUTTON_Y -> if (first) g.toggleMetronome()
            KeyEvent.KEYCODE_BUTTON_START -> if (first) {
                // PLAY START: from bar 1 whether or not it's running (play always starts at the top)
                if (g.playing.value) g.togglePlay()
                g.togglePlay()
                com.thorbox.app.ui.Info.toast("PLAY", "from bar 1")
            }
            KeyEvent.KEYCODE_BUTTON_THUMBR -> if (first) state.stage.enter()
            // L3 is the selected track's tile: a press goes between its sound and its steps, a hold mutes it
            KeyEvent.KEYCODE_BUTTON_THUMBL -> if (first) { tileDown = true; handler.postDelayed(tileHold, Nav.LONG_MS) }
            else -> return false
        }
        if (down) shiftUsed = true
        return true
    }

    /** B: close whatever is layered on top (a sheet first), else back to the screen before. Never quits the app mid-set. */
    private fun back() { if (!Nav.closeTop() && !backOverlay()) state.goBack() }

    private var backTaken = false
    private var leaveAskedAt = -10_000L
    /**
     * Android's Back (the gesture, or a Back key) takes the same steps as B, except that it never switches NAV off:
     * that's a button mode, and Back belongs to touch too. With nowhere left to go it leaves the app, like any app;
     * while the beat plays or records it asks for a second press first, so a stray swipe can't end a set.
     */
    private fun systemBack(now: Long): Boolean {
        // in LIVE it steps back to the pads, then out of LIVE: never through the hidden screens, never out of the app
        if (state.stage.on.value) { if (!Nav.back() && !Nav.closeTop() && !closeMap()) state.stage.back(); return true }
        if (Nav.back() || Nav.closeTop() || backOverlay()) return true
        if (state.topView.value == TopView.VIZ) { state.exitViz(); return true }
        if (state.goBack()) return true
        if (!(state.groove.playing.value || state.groove.recording.value) || now - leaveAskedAt < 2500L) return false
        leaveAskedAt = now
        com.thorbox.app.ui.Info.toast("LEAVE?", "Press Back again to leave. The beat stops.")
        return true
    }

    /** Layers that aren't sheets: the pinned control map, the visualizer. */
    private fun closeMap(): Boolean = state.showControllerMap.value.also { state.showControllerMap.value = false }
    private fun backOverlay(): Boolean = when {
        closeMap() -> true
        state.groove.heldStep.intValue >= 0 -> { state.groove.closeStep(); true }
        // STEPS: close EDIT, then zoom out from one track to ALL
        state.topView.value == TopView.SEQ && state.groove.stepsEdit.value -> { state.groove.stepsEdit.value = false; true }
        state.topView.value == TopView.SEQ && !state.groove.stepsAll.value && state.groove.usedTracks().size > 1 -> { state.groove.stepsAll.value = true; true }
        state.topView.value == TopView.VIZ && !navMode.value -> { state.exitViz(); true }
        else -> false
    }

    /** Sampler pad cursor on the MPC-style grid (pad 1 bottom-left, index = row * 4 + column). */
    private fun movePad(keyCode: Int) {
        val sm = state.sampler
        val i = sm.selected.intValue
        val col = i % 4; val row = i / 4
        sm.selected.intValue = when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> row * 4 + (col + 3) % 4
            KeyEvent.KEYCODE_DPAD_RIGHT -> row * 4 + (col + 1) % 4
            KeyEvent.KEYCODE_DPAD_UP -> ((row + 1) % 4) * 4 + col
            else -> ((row + 3) % 4) * 4 + col
        }
    }

    fun onKey(e: KeyEvent): Boolean {
        state.stir()
        // EXPORT running: nothing may play into the bounce. B / BACK cancels it; every other key is swallowed.
        if (state.exporter.active.value) {
            if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0 && (e.keyCode == KeyEvent.KEYCODE_BUTTON_B || e.keyCode == KeyEvent.KEYCODE_BACK)) state.exporter.cancel()
            return true
        }
        val down = e.action == KeyEvent.ACTION_DOWN
        val first = down && e.repeatCount == 0
        val up = e.action == KeyEvent.ACTION_UP
        if (first) {
            heardFrom += e.deviceId
            state.lastInput.value = KeyEvent.keyCodeToString(e.keyCode).removePrefix("KEYCODE_")
        }
        if (e.keyCode == KeyEvent.KEYCODE_BACK) {
            if (first) backTaken = systemBack(e.eventTime)
            return backTaken                                       // its release goes where its press went
        }
        val synth = playContext(state) == PlayCtx.SYNTH
        val g = state.groove

        // SELECT = SHIFT (tap alone = record, on release; in LIVE that's REC JAM)
        if (e.keyCode == KeyEvent.KEYCODE_BUTTON_SELECT) {
            if (first) { shiftHeld.value = true; shiftUsed = false; shiftDownAt = e.eventTime }
            else if (up) {
                shiftHeld.value = false
                // only a real tap records: holding to read the cheat sheet and letting go must not
                if (!shiftUsed && !e.isCanceled && e.eventTime - shiftDownAt < TAP_MS) {
                    if (state.stage.on.value) state.stage.jamTap(e.eventTime) else g.toggleRecord()
                }
            }
            return true
        }
        if (first) {
            if (shiftHeld.value) shiftUsed = true                  // SELECT was a modifier, whether or not this key has a use for it
            held.release(e.keyCode)                                // (a second press: the release in between was lost)
        }
        // What a button holds always lets go with it, whatever screen, deck, track, NAV or LIVE page you've moved to since.
        if (up && held.release(e.keyCode)) { if (e.keyCode == KeyEvent.KEYCODE_BUTTON_L1) l1Up(e); return true }
        // LIVE takes the buttons over: PLAY is guarded, BACK steps out of LIVE, and nothing reaches an editor
        if (state.stage.on.value) {
            if (shiftHeld.value && down && state.stage.input.shiftKey(e.keyCode, first)) return true
            if (state.stage.input.always(e.keyCode, first)) return true
        }
        // Only key-downs go through SHIFT, so a key that was already held (a pad, L1 repeat) still
        // gets its release when SELECT is pressed in between.
        if (shiftHeld.value && down && shiftKey(e, down, first)) return true
        if (up && e.keyCode == KeyEvent.KEYCODE_BUTTON_THUMBL && tileUp(e.isCanceled)) return true
        if (navMode.value) return navKey(e, first, up)

        if (playContext(state) == PlayCtx.LIVE || playContext(state) == PlayCtx.LIVE_SCRATCH) return state.stage.input.key(e.keyCode, down, first)
        // on LIVE's FX page B goes back to its pads
        if (state.stage.on.value && e.keyCode == KeyEvent.KEYCODE_BUTTON_B) { if (first) state.stage.back(); return true }
        // Global keys
        val songCtx = playContext(state) == PlayCtx.SONG
        when (e.keyCode) {
            KeyEvent.KEYCODE_BUTTON_START -> { if (first) g.togglePlay(); return true }
            // on SONG with a part picked, B removes that part (below); otherwise B is back
            KeyEvent.KEYCODE_BUTTON_B -> if (!(songCtx && state.songPart.intValue >= 0)) { if (first) back(); return true }
            // on SONG, L1 picks parts (below); elsewhere it holds note repeat
            KeyEvent.KEYCODE_BUTTON_L1 -> if (!songCtx) { if (first) holdRepeat(e.keyCode); return true }
        }

        val ctx = playContext(state)
        if (ctx == PlayCtx.FX) return fxKey(e, first)

        if (ctx == PlayCtx.DRUM) {
            val dc = state.drums
            val track = state.drums.track
            val steps = com.thorbox.app.groove.Steps.count(g.clips.value[track].lengthTicks)
            val slots = com.thorbox.model.DRUM_SLOTS
            when (e.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> if (down) g.cursor.intValue = (g.cursor.intValue - 1 + steps) % steps
                KeyEvent.KEYCODE_DPAD_RIGHT -> if (down) g.cursor.intValue = (g.cursor.intValue + 1) % steps
                KeyEvent.KEYCODE_DPAD_UP -> if (down) dc.selected.intValue = (dc.selected.intValue - 1 + slots) % slots
                KeyEvent.KEYCODE_DPAD_DOWN -> if (down) dc.selected.intValue = (dc.selected.intValue + 1) % slots
                KeyEvent.KEYCODE_BUTTON_A -> if (first) g.drumToggle(g.cursor.intValue % steps, dc.selected.intValue)
                KeyEvent.KEYCODE_BUTTON_R1 -> if (first) { val slot = dc.selected.intValue; dc.hit(slot, 0.9f); held.press(e.keyCode) { dc.release(slot) } }
                KeyEvent.KEYCODE_BUTTON_X -> if (first) g.diceNotes(g.drumT)
                KeyEvent.KEYCODE_BUTTON_Y -> if (first) g.undo(track)
                KeyEvent.KEYCODE_BUTTON_THUMBL -> if (first) dc.stepKit(+1)
                KeyEvent.KEYCODE_BUTTON_THUMBR -> if (first) dc.diceKit()
                KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2 -> Unit
                else -> return false
            }
            return true
        }

        if (ctx == PlayCtx.SEQ) {
            val tr = g.seqTrack.intValue
            val steps = com.thorbox.app.groove.Steps.count(g.clips.value[tr].lengthTicks)
            // ERASE, on either view: hold R1 while it plays (its release always lets go)
            if (e.keyCode == KeyEvent.KEYCODE_BUTTON_R1) { if (first) { g.holdErase(true); held.press(e.keyCode) { g.holdErase(false) } }; return true }
            // STEPS → ALL: up / down is the track, X opens it, Y mutes it
            if (g.stepsAll.value && state.topView.value == TopView.SEQ) when (e.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                    val used = g.usedTracks()
                    if (down && used.isNotEmpty()) state.selectTrackForSteps(used[Math.floorMod(used.indexOf(tr) + (if (e.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) 1 else -1), used.size)])
                    return true
                }
                KeyEvent.KEYCODE_BUTTON_A -> { if (first) { val s = g.cursor.intValue % steps; g.newStroke(); g.paintStep(tr, s, !g.stepOn(tr, s)) }; return true }
                KeyEvent.KEYCODE_BUTTON_X -> { if (first) g.stepsAll.value = false; return true }
                KeyEvent.KEYCODE_BUTTON_Y -> {
                    if (first) com.thorbox.app.ui.setTrackKey(state, com.thorbox.app.ui.PAINT_MUTE, tr, !com.thorbox.app.ui.trackKeyOn(state, com.thorbox.app.ui.PAINT_MUTE, tr))
                    return true
                }
            }
            when (e.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> if (down) g.cursor.intValue = (g.cursor.intValue - 1 + steps) % steps
                KeyEvent.KEYCODE_DPAD_RIGHT -> if (down) g.cursor.intValue = (g.cursor.intValue + 1) % steps
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> if (down) {
                    val c = g.clips.value[tr]
                    if (first) g.newStroke()
                    val ev = com.thorbox.app.groove.Steps.byStep(g.visibleNotes(tr), c.lengthTicks).getOrNull(g.cursor.intValue)
                    if (ev != null) {
                        val stepSize = if (g.lane.value == com.thorbox.app.groove.Lane.NOTE) 1f / 14f else 1f / 16f
                        val d = if (e.keyCode == KeyEvent.KEYCODE_DPAD_UP) stepSize else -stepSize
                        g.stepEdit(tr, g.cursor.intValue, g.lane.value, (g.laneValue(tr, ev, g.lane.value) + d).coerceIn(0f, 1f))
                    }
                }
                KeyEvent.KEYCODE_BUTTON_A -> if (first) g.stepTap(tr, g.cursor.intValue % steps)
                KeyEvent.KEYCODE_BUTTON_X -> if (first) g.diceNotes(tr)
                KeyEvent.KEYCODE_BUTTON_Y -> if (first) g.undo(tr)
                KeyEvent.KEYCODE_BUTTON_THUMBL -> if (first) state.tapTrack(tr)          // its sound (B comes back)
                KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2,
                KeyEvent.KEYCODE_BUTTON_THUMBR -> Unit
                else -> return false
            }
            return true
        }

        if (ctx == PlayCtx.SONG) {
            val cur = state.songCursor
            val part = state.songPart
            val parts = g.song.value
            // L1 / R1 pick a part of the song (past either end: none). With one picked: ◀ ▶ move it, ▲ ▼ change
            // its repeats, B removes it. With none, the D-pad moves over the 16 patterns as before.
            fun pick(i: Int) {
                part.intValue = i
                if (i >= 0) parts.getOrNull(i)?.let { st -> com.thorbox.app.ui.Info.toast("PART ${i + 1}", "pattern ${st.pattern + 1} × ${if (st.bars > 0) "${st.bars} bars" else "${st.repeats}"} · ◀ ▶ move · ▲ ▼ repeats · B remove") }
            }
            if (part.intValue >= parts.size) part.intValue = -1
            val p = part.intValue
            if (parts.isNotEmpty()) when (e.keyCode) {
                KeyEvent.KEYCODE_BUTTON_L1 -> { if (first) pick(if (p < 0) parts.size - 1 else p - 1); return true }
                KeyEvent.KEYCODE_BUTTON_R1 -> { if (first) pick(if (p < 0) 0 else if (p + 1 >= parts.size) -1 else p + 1); return true }
            }
            if (p >= 0) when (e.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (first) { val d = if (e.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1
                        if (p + d in parts.indices) { g.moveSongStep(p, d); pick(p + d) } }
                    return true
                }
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (down) { g.setRepeats(p, (if (parts[p].bars > 0) parts[p].bars else parts[p].repeats) + (if (e.keyCode == KeyEvent.KEYCODE_DPAD_UP) 1 else -1)); pick(p) }
                    return true
                }
                KeyEvent.KEYCODE_BUTTON_B -> {
                    if (first) { g.removeSongStep(p); val n = g.song.value.size; pick(if (n == 0) -1 else p.coerceAtMost(n - 1)) }
                    return true
                }
            }
            when (e.keyCode) {
                KeyEvent.KEYCODE_BUTTON_L1 -> Unit
                KeyEvent.KEYCODE_DPAD_LEFT -> if (first) cur.intValue = (cur.intValue + 15) % 16
                KeyEvent.KEYCODE_DPAD_RIGHT -> if (first) cur.intValue = (cur.intValue + 1) % 16
                KeyEvent.KEYCODE_DPAD_UP -> if (first) cur.intValue = (cur.intValue + 12) % 16
                KeyEvent.KEYCODE_DPAD_DOWN -> if (first) cur.intValue = (cur.intValue + 4) % 16
                KeyEvent.KEYCODE_BUTTON_A -> if (first) { val pad = cur.intValue; state.stage.pick(pad); held.press(e.keyCode) { state.stage.padUp(pad) } }
                KeyEvent.KEYCODE_BUTTON_X -> if (first) com.thorbox.app.ui.addToSong(state, cur.intValue)
                KeyEvent.KEYCODE_BUTTON_Y -> if (first) g.setSongMode(!g.songMode.value)
                KeyEvent.KEYCODE_BUTTON_THUMBL -> if (first) com.thorbox.app.ui.duplicatePattern(state)
                KeyEvent.KEYCODE_BUTTON_THUMBR -> if (first) state.setLockAll(!state.lockAll.value)
                KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2 -> Unit
                else -> return false
            }
            return true
        }

        if (ctx == PlayCtx.DUCK) {
            val presets = com.thorbox.model.DuckPresets.all
            when (e.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> if (first) {
                    val i = presets.indexOfFirst { it.name == g.duck.value.preset }
                    val n = ((if (i < 0) 0 else i) + (if (e.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1) + presets.size) % presets.size
                    g.setDuck { it.withPreset(presets[n]) }
                    com.thorbox.app.ui.Info.toast(presets[n].name, presets[n].blurb)
                }
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> if (down) {
                    val d = if (e.keyCode == KeyEvent.KEYCODE_DPAD_UP) 0.05f else -0.05f
                    g.setDuck { it.copy(mix = it.mix + d, preset = "") }
                }
                KeyEvent.KEYCODE_BUTTON_A -> if (first) state.auditionDuckKey()
                KeyEvent.KEYCODE_BUTTON_X -> if (first) {
                    // next key: each real track in turn, then the BEAT, then off
                    val order = state.tracks.value.indices.filter { state.trackKind(it) != com.thorbox.model.TrackKind.EMPTY } +
                        com.thorbox.model.DuckSettings.BEAT + -1
                    val i = order.indexOf(g.duck.value.source)
                    val nxt = order[(i + 1) % order.size]
                    g.setDuck { d -> d.copy(source = nxt, sourceSlot = if (nxt in state.tracks.value.indices && state.trackKind(nxt) == com.thorbox.model.TrackKind.DRUMS) 0 else -1)
                        .let { if (nxt >= 0 && nxt < 64) it.withTarget(nxt, false) else it } }
                }
                KeyEvent.KEYCODE_BUTTON_Y -> if (first) state.toggleDuck()
                KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_BUTTON_L2,
                KeyEvent.KEYCODE_BUTTON_R2, KeyEvent.KEYCODE_BUTTON_THUMBL, KeyEvent.KEYCODE_BUTTON_THUMBR -> Unit
                else -> return false
            }
            return true
        }

        if (ctx == PlayCtx.MIX) {
            val sel = g.mixSelected.intValue          // 0 sampler, 1 synth, 2 drums, 3 = master
            val master = com.thorbox.app.ui.MASTER_STRIP
            when (e.keyCode) {
                // Only real tracks + master are selectable (empty slots are skipped).
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> if (first) {
                    val order = state.tracks.value.indices.filter { state.trackKind(it) != com.thorbox.model.TrackKind.EMPTY } + master
                    val i = order.indexOf(sel).coerceAtLeast(0)
                    state.pickStrip(order[(i + (if (e.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1) + order.size) % order.size])
                }
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> if (down) {
                    val d = if (e.keyCode == KeyEvent.KEYCODE_DPAD_UP) 1f else -1f
                    if (sel == master) g.setMaster(g.masterDb.floatValue + d) else g.setChannel(sel) { it.copy(volumeDb = it.volumeDb + d) }
                }
                KeyEvent.KEYCODE_BUTTON_A -> if (first && sel < master) g.setChannel(sel) { it.copy(mute = !it.mute) }
                KeyEvent.KEYCODE_BUTTON_X -> if (first && sel < master) state.selectTrack(sel)            // open the selected track
                KeyEvent.KEYCODE_BUTTON_Y -> if (first && sel < master) g.setChannel(sel) { it.copy(solo = !it.solo) }
                KeyEvent.KEYCODE_BUTTON_THUMBL -> if (first && sel < master) state.openSteps(sel)         // its steps (B comes back)
                KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_BUTTON_L2,
                KeyEvent.KEYCODE_BUTTON_R2, KeyEvent.KEYCODE_BUTTON_THUMBR -> Unit
                else -> return false
            }
            return true
        }

        if (synth && chordButtons(state) && chordKey(e, first)) return true

        when (e.keyCode) {
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_R1 -> if (first) {
                if (synth) { val n = state.notesForKey(0); state.keyDown(n, 0.85f); held.press(e.keyCode) { state.keyUp(n) } }
                else {
                    val code = e.keyCode
                    if (padKey != 0) held.release(padKey)
                    padKey = code; state.buttonPadDown(0.9f)
                    held.press(code) { if (padKey == code) { padKey = 0; state.buttonPadUp() } }
                }
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> if (synth) { if (first) state.cyclePage(-1) } else if (down) movePad(e.keyCode)
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (synth) { if (first) state.cyclePage(+1) } else if (down) movePad(e.keyCode)
            KeyEvent.KEYCODE_DPAD_UP -> if (synth) { if (first) state.shiftOctave(+1) } else if (down) movePad(e.keyCode)
            KeyEvent.KEYCODE_DPAD_DOWN -> if (synth) { if (first) state.shiftOctave(-1) } else if (down) movePad(e.keyCode)
            KeyEvent.KEYCODE_BUTTON_X -> if (first) { if (synth) state.chordMode.value = !state.chordMode.value else state.cyclePlayMode() }
            KeyEvent.KEYCODE_BUTTON_Y -> if (first) { if (synth) state.resetPage(state.synthPage.value) else state.resetPitch() }
            KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2 -> Unit
            // Stick clicks: synth L3 = next preset, R3 = DICE a new sound; sampler L3 = PAD EDIT, R3 = stop the sound.
            KeyEvent.KEYCODE_BUTTON_THUMBL -> if (first) { if (synth) state.stepSynthPreset(+1) else state.showPadEdit.value = !state.showPadEdit.value }
            KeyEvent.KEYCODE_BUTTON_THUMBR -> if (first) { if (synth) state.diceSynth() else state.sampler.stopAll() }
            else -> return false
        }
        return true
    }

    /**
     * The CHORDS map ([Bindings.chords]): seven buttons play the seven chords of the song's key
     * (A · X · Y = I · IV · V, the D-pad ii · iii · vi · vii), R1 held adds each chord's 7th, L3 steps
     * the play style and R3 turns the bass on and off. False for keys it doesn't use.
     */
    private fun chordKey(e: KeyEvent, first: Boolean): Boolean {
        val cp = state.chords
        val degree = when (e.keyCode) {
            KeyEvent.KEYCODE_BUTTON_A -> 0
            KeyEvent.KEYCODE_DPAD_LEFT -> 1
            KeyEvent.KEYCODE_DPAD_UP -> 2
            KeyEvent.KEYCODE_BUTTON_X -> 3
            KeyEvent.KEYCODE_BUTTON_Y -> 4
            KeyEvent.KEYCODE_DPAD_RIGHT -> 5
            KeyEvent.KEYCODE_DPAD_DOWN -> 6
            else -> -1
        }
        if (degree >= 0) {
            if (first) {
                val root = com.thorbox.app.groove.Chords.rootOf(state.lockKey(), degree)
                cp.press(root, 0.85f)
                held.press(e.keyCode) { cp.release(root) }
            }
            return true
        }
        when (e.keyCode) {
            KeyEvent.KEYCODE_BUTTON_R1 -> {
                val seventh = com.thorbox.app.groove.ChordExt.MIN7
                if (first && seventh !in cp.exts.value) { cp.setExts(cp.exts.value + seventh); held.press(e.keyCode) { cp.setExts(cp.exts.value - seventh) } }
            }
            KeyEvent.KEYCODE_BUTTON_THUMBL -> if (first) {
                val next = cycle(com.thorbox.app.groove.PlayStyle.entries.toList(), cp.style.value, +1)
                cp.setStyle(next)
                com.thorbox.app.ui.Info.toast("PLAY: ${next.label}", next.hint)
            }
            KeyEvent.KEYCODE_BUTTON_THUMBR -> if (first) {
                cp.setBass(!cp.bass.value)
                com.thorbox.app.ui.Info.toast(if (cp.bass.value) "BASS ON" else "BASS OFF", "the root, low, under each chord")
            }
            else -> return false
        }
        return true
    }

    private var lastL2 = 0f
    private var lastR2 = 0f

    fun onGenericMotion(e: MotionEvent): Boolean {
        if (e.source and InputDevice.SOURCE_JOYSTICK != InputDevice.SOURCE_JOYSTICK) return false
        state.stir()
        if (state.exporter.active.value) return true
        heardFrom += e.deviceId
        hat(e)
        axes[0] = deadzone(e.getAxisValue(MotionEvent.AXIS_X))
        axes[1] = deadzone(e.getAxisValue(MotionEvent.AXIS_Y))
        axes[2] = deadzone(e.getAxisValue(MotionEvent.AXIS_Z))
        axes[3] = deadzone(e.getAxisValue(MotionEvent.AXIS_RZ))
        val l2 = maxOf(e.getAxisValue(MotionEvent.AXIS_LTRIGGER), e.getAxisValue(MotionEvent.AXIS_BRAKE))
        val r2 = maxOf(e.getAxisValue(MotionEvent.AXIS_RTRIGGER), e.getAxisValue(MotionEvent.AXIS_GAS))
        if (abs(l2 - lastL2) > 0.02f || abs(r2 - lastR2) > 0.02f) {
            triggers(l2, r2, e.eventTime)
            state.lastInput.value = "L2 %.2f  R2 %.2f".format(l2, r2)
        }
        if (!navMode.value) when (playContext(state)) {
            PlayCtx.SAMPLER -> flicks()
            PlayCtx.SEQ -> if (!state.scratching) rowFlick()
            else -> Unit
        }
        if (state.scratching && !navMode.value) {
            // SCRATCH: every stick sample (the batched historical ones too) turns the record, with its own time
            for (h in 0 until e.historySize)
                scratchStick(deadzone(e.getHistoricalAxisValue(MotionEvent.AXIS_Z, h)), deadzone(e.getHistoricalAxisValue(MotionEvent.AXIS_RZ, h)), e.getHistoricalEventTime(h))
            scratchStick(axes[2], axes[3], e.eventTime)
        } else offRecord(e.eventTime)
        return true
    }

    // ---- D-pad reported as a hat axis → the same D-pad keys ----
    private var hatX = 0; private var hatY = 0
    private fun hat(e: MotionEvent) {
        val x = e.getAxisValue(MotionEvent.AXIS_HAT_X).let { if (it > 0.5f) 1 else if (it < -0.5f) -1 else 0 }
        val y = e.getAxisValue(MotionEvent.AXIS_HAT_Y).let { if (it > 0.5f) 1 else if (it < -0.5f) -1 else 0 }
        if (x != hatX) {
            if (hatX != 0) synthKey(if (hatX < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.ACTION_UP)
            if (x != 0) synthKey(if (x < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.ACTION_DOWN)
            hatX = x
        }
        if (y != hatY) {
            if (hatY != 0) synthKey(if (hatY < 0) KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.ACTION_UP)
            if (y != 0) synthKey(if (y < 0) KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.ACTION_DOWN)
            hatY = y
        }
    }
    private fun synthKey(code: Int, action: Int) { onKey(KeyEvent(action, code)) }

    // ---- Left-stick flicks (sampler pitch): fire past 60 % tilt, re-arm below 30 % ----
    private var flickArmedX = true; private var flickArmedY = true
    private fun flicks() {
        val x = axes[0]; val y = axes[1]
        if (flickArmedX && abs(x) > 0.6f) { state.nudgeSemis(if (x > 0) 1 else -1); flickArmedX = false }
        else if (abs(x) < 0.3f) flickArmedX = true
        if (flickArmedY && abs(y) > 0.6f) { state.nudgeSemis(if (y < 0) 12 else -12); flickArmedY = false }
        else if (abs(y) < 0.3f) flickArmedY = true
    }

    // ---- STEPS: a right-stick flick ▲▼ picks the row (the pad or drum the D-pad and A edit) ----
    private var rowArmed = true
    private fun rowFlick() {
        val y = axes[3]
        if (abs(y) < 0.3f) { rowArmed = true; return }
        if (!rowArmed || abs(y) < 0.6f) return
        rowArmed = false
        val t = state.selectedTrack
        val row = when (state.trackKind(t)) {
            com.thorbox.model.TrackKind.DRUMS -> state.drumsFor(t).selected
            com.thorbox.model.TrackKind.SAMPLER -> state.samplerFor(t).selected
            else -> return
        }
        row.intValue = (row.intValue + (if (y > 0) 1 else -1)).mod(16)           // rows run down the grid
        com.thorbox.app.ui.Info.toast("ROW", com.thorbox.app.ui.padRowName(state, t, row.intValue))
    }

    // ---- the triggers: each thing one can hold starts on a fresh pull and always ends with it (see [TriggerHold]) ----
    private val filterPull = TriggerHold(ENGAGE)
    private val looperPull = TriggerHold(ENGAGE)
    private val faderPull = TriggerHold(ENGAGE)

    /**
     * L2 = filter, R2 = stutter; in SCRATCH R2 is the fader hand (past half way it flips the fader, like the CUT key).
     * In LIVE, L2 is BUILD by hand and R2 is ROLL. In NAV and with SELECT held they're buttons (view, tempo): nothing
     * new starts then, but what a trigger already holds still follows it and lets go with it.
     */
    private fun triggers(l2: Float, r2: Float, timeMs: Long) {
        val g = state.groove
        val ctx = playContext(state)
        val live = ctx == PlayCtx.LIVE || ctx == PlayCtx.LIVE_SCRATCH
        val scratch = state.scratching
        val may = !navMode.value && !shiftHeld.value
        if (shiftHeld.value && ((lastL2 < ENGAGE && l2 >= ENGAGE) || (lastR2 < ENGAGE && r2 >= ENGAGE))) shiftUsed = true
        lastL2 = l2; lastR2 = r2
        if (state.stage.on.value) state.stage.input.triggers(l2, r2, build = live && may, roll = ctx == PlayCtx.LIVE && may)
        punch(filterPull, com.thorbox.engine.NativeEngine.Fx.FILTER, l2, may && !live, 0.5f - 0.5f * l2)                  // deeper low-pass
        punch(looperPull, com.thorbox.engine.NativeEngine.Fx.LOOPER, r2, may && !live && !scratch, 0.15f + 0.85f * r2)    // shorter slices
        val fader = faderPull.pull(r2, may && scratch)
        if (fader != TriggerHold.Does.NOTHING) {
            g.scratchTrigger = if (fader == TriggerHold.Does.UP) 0f else r2
            if (scratch) g.pushScratchFader(timeMs / 1000.0)      // (closed meanwhile: SCRATCH sends its fader again when it opens)
        }
    }
    /** Trigger → punch-in: engages past 8% travel, the pressure sets X, and release snaps back. */
    private fun punch(hold: TriggerHold, id: Int, v: Float, may: Boolean, x: Float) {
        val g = state.groove
        when (hold.pull(v, may)) {
            TriggerHold.Does.DOWN -> g.fxDown(id, x, 0.5f)
            TriggerHold.Does.MOVE -> g.fxMove(id, x, 0.5f)
            TriggerHold.Does.UP -> g.fxUp(id)
            TriggerHold.Does.NOTHING -> Unit
        }
    }

    // ---- SCRATCH: circle the right stick to turn the record (one circle = one turn); let it go and it spins up ----
    private var stickOnRecord = false
    private var stickLast = 0f
    private var stickTurned = 0.0
    private fun scratchStick(x: Float, y: Float, timeMs: Long) {
        val g = state.groove
        val t = timeMs / 1000.0
        val mag = kotlin.math.hypot(x, y)
        val a = kotlin.math.atan2(y, x)                    // y down, like the screen: clockwise = forwards
        if (!stickOnRecord && mag > 0.6f) {
            stickOnRecord = true; stickLast = a; stickTurned = 0.0
            com.thorbox.engine.NativeEngine.scratchTouchAt(true, t); com.thorbox.engine.NativeEngine.scratchPositionAt(0.0, t)
            g.scratchTouching.value = true
        } else if (stickOnRecord && mag < 0.4f) {
            stickOnRecord = false
            com.thorbox.engine.NativeEngine.scratchTouchAt(false, t)
            g.scratchTouching.value = false
        } else if (stickOnRecord) {
            var d = a - stickLast
            if (d > Math.PI) d -= (2 * Math.PI).toFloat() else if (d < -Math.PI) d += (2 * Math.PI).toFloat()
            stickLast = a; stickTurned += d; g.scratchSpin[0] += d
            com.thorbox.engine.NativeEngine.scratchPositionAt(stickTurned / (2 * Math.PI) * com.thorbox.app.groove.GrooveController.SCRATCH_TURN_S, t)
        }
    }

    /** The stick lets go of the record: it came back, or SCRATCH isn't what it plays any more. */
    private fun offRecord(timeMs: Long = android.os.SystemClock.uptimeMillis()) { if (stickOnRecord) scratchStick(0f, 0f, timeMs) }

    /** Called once per frame while the synth view is up. Sticks act like relative encoders:
     *  full deflection sweeps a whole knob in about 1.2 s, and the curve is squared for fine control near centre. */
    fun applySticks(dt: Float) {
        if (dt <= 0f) return
        val scratch = state.scratching
        if (navMode.value || !scratch) offRecord()
        if (navMode.value) { navSticks(dt); return }
        // SCRATCH: the right stick is the record, from its motion events (onGenericMotion). In LIVE the left one is still the filter
        if (scratch) { if (state.stage.on.value) state.stage.input.sticks(axes[0], axes[1], 0f, 0f); return }
        if (state.stage.on.value && playContext(state) == PlayCtx.LIVE) { state.stage.input.sticks(axes[0], axes[1], axes[2], axes[3]); return }
        if (playContext(state) == PlayCtx.FX) { fxSticks(dt); return }
        if (state.topView.value == TopView.MIX) {
            val g = state.groove; val sel = g.mixSelected.intValue
            val vol = -axes[1] * abs(axes[1]) * dt * 30f            // dB per second at full tilt
            val pan = axes[2] * abs(axes[2]) * dt * 1.5f
            val master = com.thorbox.app.ui.MASTER_STRIP
            if (vol != 0f) { if (sel == master) g.setMaster(g.masterDb.floatValue + vol) else g.setChannel(sel) { it.copy(volumeDb = it.volumeDb + vol) } }
            if (pan != 0f && sel < master) g.setChannel(sel) { it.copy(pan = it.pan + pan) }
            return
        }
        if (state.topView.value == TopView.DUCK) {
            // sticks = four of the knobs: L ◀▶ WEIGHT, L ▲▼ SQUASH, R ◀▶ SNAP, R ▲▼ BOUNCE (stick up = more)
            val dirs = floatArrayOfAxes()
            val knobs = com.thorbox.app.ui.DuckKnob.entries
            for (i in 0 until 4) {
                val a = dirs[i]
                if (a != 0f) { val k = knobs[i]; state.groove.setDuck { k.set(it, k.norm(it) + a * abs(a) * dt * 0.85f).copy(preset = "") } }
            }
            return
        }
        if (state.topView.value == TopView.DRUM) {
            val dirs = floatArrayOfAxes()
            for (i in 0 until 4) { val a = dirs[i]; if (a != 0f) state.drums.nudgeKnob(i, a * abs(a) * dt * 0.85f) }
            return
        }
        if (state.topView.value != TopView.SYNTH) return
        val page = state.synthPage.value
        // Stick up = increase, so Y axes are inverted.
        val dirs = floatArrayOfAxes()
        for (i in 0 until 4) {
            val a = dirs[i]
            if (a != 0f) state.nudgeKnob(page, i, a * abs(a) * dt * 0.85f)
        }
    }

    private val scratch = FloatArray(4)
    private fun floatArrayOfAxes(): FloatArray {
        scratch[0] = axes[0]; scratch[1] = -axes[1]; scratch[2] = axes[2]; scratch[3] = -axes[3]
        return scratch
    }

    private fun deadzone(v: Float): Float {
        val a = abs(v)
        return if (a < DEADZONE) 0f else sign(v) * (a - DEADZONE) / (1f - DEADZONE)
    }

    // ================= FX deck from the buttons =================
    // D-pad picks a tile on the 3 × 4 grid, A / R1 held = punch it in, X = latch, Y = ALL DRY.
    // Sticks: with a punch held they sweep its X/Y; otherwise they steer every latched effect at once.
    private val fxXY = FloatArray(com.thorbox.engine.NativeEngine.Fx.COUNT * 2) { 0.5f }
    private var fxHeld = -1
    private var fxHeldBy = 0
    private val latchXY = floatArrayOf(0.5f, 0.5f)

    private fun fxKey(e: KeyEvent, first: Boolean): Boolean {
        val g = state.groove
        val grid = com.thorbox.app.ui.FX_GRID
        val cols = 3; val rows = grid.size / cols
        val k = state.fxCursor.intValue.coerceIn(0, grid.size - 1)
        val id = grid[k]
        fun moveTo(n: Int) {
            state.fxCursor.intValue = n; state.fxCursorShown.value = true
            com.thorbox.app.groove.FX_INFO[grid[n]]?.let { com.thorbox.app.ui.Info.toast(it.name, "↔ ${it.xLabel}  ↕ ${it.yLabel}") }
        }
        when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> if (e.action == KeyEvent.ACTION_DOWN) moveTo(k / cols * cols + (k % cols + cols - 1) % cols)
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (e.action == KeyEvent.ACTION_DOWN) moveTo(k / cols * cols + (k % cols + 1) % cols)
            KeyEvent.KEYCODE_DPAD_UP -> if (e.action == KeyEvent.ACTION_DOWN) moveTo(((k / cols + rows - 1) % rows) * cols + k % cols)
            KeyEvent.KEYCODE_DPAD_DOWN -> if (e.action == KeyEvent.ACTION_DOWN) moveTo(((k / cols + 1) % rows) * cols + k % cols)
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_R1 -> if (first && fxHeld < 0) {
                val code = e.keyCode
                fxHeld = id; fxHeldBy = code; state.fxCursorShown.value = true; g.fxDown(id, fxXY[2 * id], fxXY[2 * id + 1])
                held.press(code) { if (fxHeld >= 0 && fxHeldBy == code) { g.fxUp(fxHeld); fxHeld = -1 } }
            }
            KeyEvent.KEYCODE_BUTTON_X -> if (first) { g.toggleLatch(id, fxXY[2 * id], fxXY[2 * id + 1]); state.fxCursorShown.value = true }
            KeyEvent.KEYCODE_BUTTON_Y -> if (first) { if (fxHeld >= 0) fxHeld = -1; g.stopAll() }
            // R3: the effect under the cursor moves to its next track (ALL → each track → ALL), like TO + a tap.
            // Not while SCRATCH is open: you circle that stick to scratch.
            KeyEvent.KEYCODE_BUTTON_THUMBR -> if (first && !state.scratching) { g.cycleFxTarget(id); state.fxCursorShown.value = true }
            KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2, KeyEvent.KEYCODE_BUTTON_THUMBL -> Unit
            else -> return false
        }
        return true
    }

    private fun fxSticks(dt: Float) {
        val g = state.groove
        val dx = (axes[0] + axes[2]).coerceIn(-1f, 1f)
        val dy = -(axes[1] + axes[3]).coerceIn(-1f, 1f)
        if (dx == 0f && dy == 0f) return
        val rate = dt * 0.9f                                  // full tilt crosses the pad in ~1.1 s
        val h = fxHeld
        if (h >= 0) {
            fxXY[2 * h] = (fxXY[2 * h] + dx * abs(dx) * rate).coerceIn(0f, 1f)
            fxXY[2 * h + 1] = (fxXY[2 * h + 1] + dy * abs(dy) * rate).coerceIn(0f, 1f)
            g.fxMove(h, fxXY[2 * h], fxXY[2 * h + 1])
        } else if (g.fxLatched.intValue != 0) {
            latchXY[0] = (latchXY[0] + dx * abs(dx) * rate).coerceIn(0f, 1f)
            latchXY[1] = (latchXY[1] + dy * abs(dy) * rate).coerceIn(0f, 1f)
            g.fxMoveLatched(latchXY[0], latchXY[1])
        }
    }

    companion object {
        private const val DEADZONE = 0.15f; private const val ENGAGE = 0.08f
        private val DECKS = listOf(com.thorbox.model.Deck.PADS, com.thorbox.model.Deck.KEYS, com.thorbox.model.Deck.DRUMS, com.thorbox.model.Deck.STEP, com.thorbox.model.Deck.FX)
        /** SELECT released sooner than this (and with no combo) is a tap = REC. Matches the cheat sheet's delay. */
        const val TAP_MS = 280L
    }
}
