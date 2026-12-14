// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.io

import android.content.Context
import android.net.wifi.WifiManager
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import com.thorbox.app.AppState
import com.thorbox.engine.NativeEngine

/**
 * Ableton Link: play in time with other apps on the same Wi-Fi (Live, Bitwig, Logic, Koala, another
 * Thor…). The tempo is shared both ways and the bar phase is locked inside the engine (see
 * engine/src/main/cpp/LinkClock.h); with START/STOP SYNC, PLAY and STOP are shared too.
 *
 * Android drops multicast packets (how Link apps find each other) unless an app holds a multicast lock,
 * so one is held while Link is on, and only then. Link leaves the session while the app is in the
 * background (the engine stops there) and rejoins when it's back.
 */
class LinkController(private val ctx: Context, private val app: AppState) {
    private val prefs = ctx.getSharedPreferences("link", Context.MODE_PRIVATE)
    /** LINK on (saved). */
    val on = mutableStateOf(prefs.getBoolean("on", false))
    /** START/STOP SYNC on (saved). */
    val startStop = mutableStateOf(prefs.getBoolean("startStop", false))
    /** Other apps in the session; -1 while Link is off. */
    val peers = mutableIntStateOf(-1)
    /** PLAY is waiting for the session's next bar line. */
    val waiting = mutableStateOf(false)

    private var lock: WifiManager.MulticastLock? = null
    private var running = false
    private var lastLatency = 0L
    private var lastPeerPoll = 0L

    /** The engine is up (foreground): rejoin if LINK is on. */
    fun start() { running = true; apply() }
    /** The engine is going down (background): leave the session. */
    fun stop() { running = false; NativeEngine.linkEnable(false); multicast(false); peers.intValue = -1; waiting.value = false }

    fun setOn(v: Boolean) { on.value = v; save(); apply() }
    fun setStartStop(v: Boolean) { startStop.value = v; save(); NativeEngine.linkStartStop(v) }

    private fun apply() {
        if (!running) return
        NativeEngine.linkStartStop(startStop.value)
        NativeEngine.linkEnable(on.value)
        multicast(on.value)
        if (!on.value) { peers.intValue = -1; waiting.value = false }
    }

    private fun save() { prefs.edit().putBoolean("on", on.value).putBoolean("startStop", startStop.value).apply() }

    private fun multicast(want: Boolean) {
        try {
            if (want && lock == null) {
                val wifi = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
                lock = wifi.createMulticastLock("ClamshellBeats:Link").apply { setReferenceCounted(false); acquire() }
            } else if (!want) {
                lock?.let { if (it.isHeld) it.release() }; lock = null
            }
        } catch (_: RuntimeException) { lock = null }                  // no Wi-Fi service: Link still works on other links (USB tethering…)
    }

    /** Each frame, from the engine's transport readout ([21] peers, [22] session tempo, [23] waiting). */
    fun onFrame(t: DoubleArray) {
        if (!running || !on.value) return
        // [21..23] describe the source the engine follows ([24]); an outside MIDI clock (SYNC IN) wins over Link
        if (t[24].toInt() != 1) {
            val now = android.os.SystemClock.uptimeMillis()
            if (now - lastPeerPoll > 500L) { lastPeerPoll = now; peers.intValue = NativeEngine.linkPeers() }
            if (waiting.value) waiting.value = false
            return
        }
        val p = t[21].toInt()
        if (peers.intValue != p) peers.intValue = p
        val w = t[23] != 0.0
        if (waiting.value != w) waiting.value = w
        // the session's tempo is the song's tempo (inside the app's range; the engine follows it either way)
        val bpm = t[22].toFloat()
        val g = app.groove
        if (p >= 0 && bpm in 30f..300f && kotlin.math.abs(g.groove.value.bpm - bpm) >= 0.05f) g.followTempo(bpm)
        if (startStop.value && p >= 0) g.followEnginePlaying()
        // re-measure the output latency now and then (the route can change: headphones, USB, Bluetooth)
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastLatency > 2000L) { lastLatency = now; NativeEngine.linkRefreshLatency() }
    }
}
