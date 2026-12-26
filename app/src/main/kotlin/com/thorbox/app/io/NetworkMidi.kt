// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.io

import android.content.Context
import android.net.ConnectivityManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import java.net.Inet4Address

/**
 * WI-FI MIDI: the app as a network MIDI device (RTP-MIDI, see RtpMidi.kt). While it's on, the app
 * advertises itself over Bonjour as "_apple-midi._udp", so it shows up in a Mac's Audio MIDI Setup →
 * MIDI Network Setup (Directory) and in rtpMIDI on Windows: select it there and press Connect.
 *
 * It then behaves like any other MIDI device in SET → MIDI ("WI-FI MIDI" in the lists): it can play
 * the app, drive SYNC IN and receive tracks' notes and CLOCK OUT. The session stays open while the app
 * is in the background (so the computer stays connected); messages are only acted on in the foreground.
 */
class NetworkMidi(ctx: Context, private val onMessage: (ByteArray, Int, Long) -> Unit, private val onChange: () -> Unit) {
    private val app = ctx.applicationContext
    private val prefs = app.getSharedPreferences("midi", Context.MODE_PRIVATE)
    private val nsd: NsdManager? = app.getSystemService(NsdManager::class.java)
    private val main = Handler(Looper.getMainLooper())

    /** WI-FI MIDI on (saved). */
    val on = mutableStateOf(prefs.getBoolean("wifi", false))
    /** The control port while on (0: off or couldn't start). */
    val port = mutableIntStateOf(0)
    /** Connected computers. */
    val peers = mutableStateOf<List<String>>(emptyList())
    /** Why it couldn't start, or "". */
    val error = mutableStateOf("")
    /** The name computers see. */
    val name: String = "Clamshell Beats (${Build.MODEL.ifBlank { "Android" }})".take(60)

    private var session: RtpMidiSession? = null
    private var reg: NsdManager.RegistrationListener? = null

    fun setOn(v: Boolean) { on.value = v; prefs.edit().putBoolean("wifi", v).apply(); apply() }

    /** Start or stop to match [on]. */
    fun apply() { if (on.value) open() else close() }

    /** Send complete MIDI messages to every connected computer (any thread). */
    fun send(b: ByteArray, off: Int, len: Int) { session?.send(b, off, len) }

    private fun open() {
        if (session != null) return
        val s = RtpMidiSession(name, object : RtpMidiSession.Listener {
            override fun onMidi(msg: ByteArray, len: Int, timeNs: Long) = onMessage(msg, len, timeNs)
            override fun onPeers(names: List<String>) { main.post { peers.value = names; onChange() } }
        })
        val p = try { s.start(5004) } catch (e: Exception) { error.value = "Couldn't open a network port (${e.message})."; on.value = false; return }
        session = s; port.intValue = p; error.value = ""
        advertise(p)
        onChange()
    }

    private fun close() {
        reg?.let { l -> runCatching { nsd?.unregisterService(l) } }; reg = null
        val s = session ?: return
        port.intValue = 0; peers.value = emptyList()
        onChange()                                                     // first: MIDI OUT ends its notes while the computers still hear it
        session = null
        Thread { s.stop() }.start()                                    // says BYE to each computer; don't block the UI
    }

    private fun advertise(p: Int) {
        val m = nsd ?: return
        val info = NsdServiceInfo().apply { serviceName = name; serviceType = "_apple-midi._udp"; port = p }
        val l = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(i: NsdServiceInfo) {}
            override fun onRegistrationFailed(i: NsdServiceInfo, code: Int) { main.post { error.value = "Not visible on the network (Bonjour error $code): add it on the computer by address." } }
            override fun onServiceUnregistered(i: NsdServiceInfo) {}
            override fun onUnregistrationFailed(i: NsdServiceInfo, code: Int) {}
        }
        runCatching { m.registerService(info, NsdManager.PROTOCOL_DNS_SD, l); reg = l }
    }

    /** This device's Wi-Fi address, for adding it by hand ("192.168.1.20"), or null. */
    fun address(): String? = runCatching {
        val cm = app.getSystemService(ConnectivityManager::class.java)
        cm.getLinkProperties(cm.activeNetwork)?.linkAddresses?.map { it.address }?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }?.hostAddress
    }.getOrNull()
}
