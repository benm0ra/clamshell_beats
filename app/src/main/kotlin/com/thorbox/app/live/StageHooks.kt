// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.live

import android.content.Intent
import android.os.SystemClock
import com.thorbox.app.AppState
import com.thorbox.app.ui.makeBeat
import com.thorbox.app.ui.scratchedTrack
import com.thorbox.engine.NativeEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos

/**
 * The smoke test's way to the stage and the first beat (debug builds only: MainActivity checks). Extras:
 *   scratchdemo true|false  a hand on the record: baby scratches with the fader chopping, until false (it needs LIVE's or the FX deck's SCRATCH
 *                           open; the top screen drawn on its own has no deck, so this puts the track on the record itself)
 *   scratchview true|false  the deck's VIEW key
 *   makebeat true           QUICK START's MAKE A BEAT
 */
internal object StageHooks {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var hand: Job? = null

    fun run(state: AppState, i: Intent?, phone: Boolean) {
        i ?: return
        if (i.hasExtra("scratchview")) state.groove.scratchOnTop.value = i.getBooleanExtra("scratchview", true)
        if (i.hasExtra("scratchdemo")) {
            hand?.cancel(); hand = null
            if (i.getBooleanExtra("scratchdemo", false)) hand = scope.launch { scratch(state) }
        }
        if (i.getBooleanExtra("makebeat", false)) makeBeat(state, phone)
    }

    private suspend fun scratch(state: AppState) {
        val g = state.groove
        delay(1000)                                              // a deck that leaves with this intent takes its record along: after that
        NativeEngine.scratchTrack(scratchedTrack(state))
        delay(1500)                                              // something on the record first
        val from = SystemClock.uptimeMillis() / 1000.0
        NativeEngine.scratchTouchAt(true, from); NativeEngine.scratchPositionAt(0.0, from)
        g.scratchTouching.value = true
        var last = 0.0
        try {
            while (scope.isActive) {
                delay(8)
                val now = SystemClock.uptimeMillis() / 1000.0; val t = now - from
                // half a second forwards and back, the second half of every other stroke cut short
                val at = 0.14 * (1.0 - cos(2 * PI * t / 0.5))
                NativeEngine.scratchPositionAt(at, now)
                NativeEngine.scratchFaderAt(if (t % 1.0 in 0.6..0.75) 0f else 1f, now)
                g.scratchSpin[0] += ((at - last) / com.thorbox.app.groove.GrooveController.SCRATCH_TURN_S * 2 * PI).toFloat(); last = at
            }
        } finally {
            NativeEngine.scratchFaderAt(1f, -1.0)
            NativeEngine.scratchTouchAt(false, SystemClock.uptimeMillis() / 1000.0)
            g.scratchTouching.value = false
        }
    }
}
