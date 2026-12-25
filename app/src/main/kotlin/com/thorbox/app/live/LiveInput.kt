// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.live

import android.view.KeyEvent
import com.thorbox.app.AppState
import com.thorbox.app.input.TriggerHold
import com.thorbox.app.ui.Info
import com.thorbox.engine.NativeEngine.Fx
import com.thorbox.model.TrackKind
import kotlin.math.abs

/**
 * LIVE from the buttons. [com.thorbox.app.input.InputRouter] hands everything over while LIVE is on; the map as
 * text is in Bindings ([com.thorbox.app.input.PlayCtx.LIVE], its LIVE_SCRATCH and Bindings.liveShift): change them together.
 *   L2 BUILD by hand · R2 ROLL · R1 DROP · L1 patterns ↔ tracks · A launch / mute (hold = for as long as you hold)
 *   X FILL · Y BUILD · B back · left stick the filter · right stick up ECHO, down REVERB · L3 SCRATCH · R3 ALL IN
 * On the SCRATCH page it's the same, except what the record needs: the right stick is the record, R2 the fader, L3 goes
 * back, and R3 does nothing (it's easily clicked while you circle that stick).
 */
class LiveInput(private val app: AppState, private val live: LiveController) {
    private val handPull = TriggerHold(PULL)     // L2 is a BUILD by hand
    private val rollPull = TriggerHold(PULL)     // R2 is a ROLL
    private val stick = BooleanArray(3)      // FILTER, ECHO, REVERB held by a stick

    /** SELECT held. True when LIVE has its own meaning for the key; false leaves tempo and the rest as they are. */
    fun shiftKey(code: Int, first: Boolean): Boolean {
        when (code) {
            KeyEvent.KEYCODE_BUTTON_THUMBR -> if (first) live.exit()
            KeyEvent.KEYCODE_BUTTON_B -> if (first) live.clean()
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> if (first) {
                val all = LivePage.entries
                val to = all[(live.page.value.ordinal + (if (code == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else all.size - 1)) % all.size]
                live.show(to)
            }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> if (first) {
                live.patternQuant.value = live.patternQuant.value.next()
                Info.toast("PATTERNS CHANGE", live.patternQuant.value.says)
            }
            // would change the track being edited, or start the song again: not on stage
            KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_BUTTON_THUMBL -> Unit
            else -> return false
        }
        return true
    }

    /** The keys LIVE keeps on every page and in NAV too: PLAY is guarded and BACK steps out of LIVE, never the app. */
    fun always(code: Int, first: Boolean): Boolean {
        when (code) {
            KeyEvent.KEYCODE_BUTTON_START -> if (first) { live.play(true); hold(code) { live.play(false) } }
            KeyEvent.KEYCODE_BACK -> if (first) live.back()
            else -> return false
        }
        return true
    }

    /** Whatever [code] holds lets go when it comes up, wherever you are by then (see InputRouter.held). */
    private fun hold(code: Int, letGo: () -> Unit) = app.input.held.press(code, letGo)

    /** The cursor goes to cell [c]. SCRATCH covers the pads, so there it says where it is. */
    private fun point(c: Int) {
        live.cursorShown.value = true; live.cursor.intValue = c
        if (!app.scratching) return
        if (c < 16) Info.toast(app.groove.patternName(c), if (app.groove.hasNotes(c)) "A launches it" else "Empty")
        else (c - 16).let { t ->
            if (app.trackKind(t) == TrackKind.EMPTY) Info.toast("TRACK ${t + 1}", "Empty")
            else Info.toast(app.tracks.value[t].name.ifBlank { "TRACK ${t + 1}" }, if (live.want.value.audible(t)) "A mutes it" else "A brings it back")
        }
    }

    /** The pads and SCRATCH pages in PLAY mode. (Releases are in what each press hands to [hold].) */
    fun key(code: Int, down: Boolean, first: Boolean): Boolean {
        val c = live.cursor.intValue
        fun go(dx: Int, dy: Int) { if (down) point(LiveCursor.move(c, dx, dy)) }
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> go(-1, 0)
            KeyEvent.KEYCODE_DPAD_RIGHT -> go(1, 0)
            KeyEvent.KEYCODE_DPAD_UP -> go(0, -1)
            KeyEvent.KEYCODE_DPAD_DOWN -> go(0, 1)
            KeyEvent.KEYCODE_BUTTON_A -> if (first) {
                live.cursorShown.value = true
                if (c < 16) live.padDown(c) else live.trackDown(c - 16)
                hold(code) { if (c < 16) live.padUp(c) else live.trackUp(c - 16) }
            }
            KeyEvent.KEYCODE_BUTTON_B -> if (first) live.back()
            KeyEvent.KEYCODE_BUTTON_X -> if (first) { live.fill(true); hold(code) { live.fill(false) } }
            KeyEvent.KEYCODE_BUTTON_Y -> if (first) live.build()
            KeyEvent.KEYCODE_BUTTON_L1 -> if (first) point(LiveCursor.hop(c))
            KeyEvent.KEYCODE_BUTTON_R1 -> if (first) { live.drop(true); hold(code) { live.drop(false) } }
            KeyEvent.KEYCODE_BUTTON_THUMBL -> if (first) live.show(if (app.scratching) LivePage.PADS else LivePage.SCRATCH)
            KeyEvent.KEYCODE_BUTTON_THUMBR -> if (first && !app.scratching) live.allIn()
            KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2 -> Unit          // the analog pull plays them
            else -> return false
        }
        return true
    }

    /**
     * L2 0..1: how far a BUILD is in, by hand. R2: ROLL, shorter the further you pull. Unless they may ([build],
     * [roll]: not with SELECT held, when they're the tempo, and no ROLL in SCRATCH) nothing starts, but what a trigger
     * already holds still follows it and lets go with it.
     */
    fun triggers(l2: Float, r2: Float, build: Boolean, roll: Boolean) {
        when (handPull.pull(l2, build)) {
            TriggerHold.Does.DOWN, TriggerHold.Does.MOVE -> live.buildHand(l2)
            TriggerHold.Does.UP -> live.buildHand(0f)
            TriggerHold.Does.NOTHING -> Unit
        }
        when (rollPull.pull(r2, roll)) {
            TriggerHold.Does.DOWN, TriggerHold.Does.MOVE -> live.rollOnly(rollFromTrigger(r2))
            TriggerHold.Does.UP -> live.rollOnly(0)
            TriggerHold.Does.NOTHING -> Unit
        }
    }

    /** Sticks spring: the effect is there while you push, and gone when you let go. */
    fun sticks(lx: Float, ly: Float, rx: Float, ry: Float) {
        val g = app.groove
        fun hold(i: Int, id: Int, on: Boolean, x: Float, y: Float) {
            if (on) { if (stick[i]) g.fxMove(id, x, y) else { stick[i] = true; g.fxDown(id, x, y) } }
            else if (stick[i]) { stick[i] = false; g.fxUp(id) }
        }
        // left ◀ low-pass, ▶ high-pass; up adds resonance
        hold(0, Fx.FILTER, abs(lx) > 0.02f, 0.5f + 0.48f * lx, 0.35f + 0.13f * (-ly).coerceIn(0f, 1f))
        // right ▲ echo (sideways picks its time), ▼ reverb
        hold(1, Fx.ECHO, ry < -0.12f, 0.5f + 0.45f * rx, 0.25f + 0.5f * (-ry).coerceIn(0f, 1f))
        hold(2, Fx.REVERB, ry > 0.12f, 0.45f + 0.5f * ry.coerceIn(0f, 1f), 0.6f)
    }

    /** Everything a button, trigger or stick holds lets go. */
    fun reset() {
        val g = app.groove
        app.input.held.releaseAll()
        if (handPull.on) { handPull.letGo(); live.buildHand(0f) }
        if (rollPull.on) { rollPull.letGo(); live.rollOnly(0) }
        for ((i, id) in listOf(Fx.FILTER, Fx.ECHO, Fx.REVERB).withIndex()) if (stick[i]) { stick[i] = false; g.fxUp(id) }
    }

    private companion object { const val PULL = 0.08f }
}
