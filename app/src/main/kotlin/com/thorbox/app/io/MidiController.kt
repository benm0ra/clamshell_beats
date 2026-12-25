// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.io

import android.content.Context
import android.media.midi.MidiDevice
import android.media.midi.MidiDeviceInfo
import android.media.midi.MidiInputPort
import android.media.midi.MidiManager
import android.media.midi.MidiOutputPort
import android.media.midi.MidiReceiver
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import com.thorbox.app.AppState
import com.thorbox.engine.NativeEngine
import com.thorbox.model.TrackKind
import java.util.concurrent.locks.LockSupport

/**
 * SETTINGS → MIDI. USB and Bluetooth MIDI (anything Android's MIDI service sees).
 *
 *  IN   a keyboard or pad controller plays the app: notes go to the track you're on (OMNI) or to
 *       tracks 1–8 by channel; pads and drum slots from C1 (36); a few CCs move the synth and mixer;
 *       with SYNC IN, MIDI clock sets the tempo and START / STOP run the transport.
 *  OUT  a track can send its notes (sequenced and played) on a MIDI channel to play outboard gear,
 *       and CLOCK OUT sends clock + START / STOP so drum machines and DAWs follow.
 *  WI-FI MIDI (NetworkMidi.kt) is one more device in both lists: a computer on the same network.
 *
 * Output timing: the audio thread stamps every message with the frame it belongs to; a dedicated
 * thread turns frames into System.nanoTime with the engine's anchor (plus the output latency, so the
 * outboard lines up with what you hear) and sends each one when its time comes. Input is handed to
 * the main thread, the only one that talks to the engine.
 */
class MidiController(private val app: AppState, ctx: Context) {
    data class Dev(val id: Int, val name: String, val ins: Int, val outs: Int, val key: String)

    private val prefs = ctx.getSharedPreferences("midi", Context.MODE_PRIVATE)
    /** MIDI LEARN: controller CCs on the app's knobs, faders and buttons. */
    val learn = MidiLearn(app, prefs)
    /** Pitch-bend range of the wheel, in semitones each way (saved). */
    val bendRange = androidx.compose.runtime.mutableIntStateOf(prefs.getInt("bendRange", 2))
    fun setBendRange(st: Int) { bendRange.intValue = st.coerceIn(1, 12); prefs.edit().putInt("bendRange", bendRange.intValue).apply() }
    private val mm: MidiManager? = ctx.getSystemService(MidiManager::class.java)
    private val main = Handler.createAsync(Looper.getMainLooper())
    val available get() = mm != null

    val devices = mutableStateOf<List<Dev>>(emptyList())
    /** Which device plays the app: ALL, "" (none) or a device key. */
    val inKey = mutableStateOf(prefs.getString("in", ALL) ?: ALL)
    /** Which device the app sends to: "" (none) or a device key. */
    val outKey = mutableStateOf(prefs.getString("out", "") ?: "")
    /** false: OMNI → the track you're on. true: channels 1–8 → tracks 1–8. */
    val byChannel = mutableStateOf(prefs.getBoolean("byChannel", false))
    val syncIn = mutableStateOf(prefs.getBoolean("syncIn", false))
    val clockOut = mutableStateOf(prefs.getBoolean("clockOut", false))
    /** Each track's MIDI OUT channel (0..15) or -1. */
    val trackCh = mutableStateOf(List(com.thorbox.model.TRACK_COUNT) { prefs.getInt("ch$it", -1) })
    val offsetMs = mutableIntStateOf(prefs.getInt("offset", 0))
    /** For the activity lights: when a message last came in / went out (uptime ms), and what it was. */
    val lastIn = mutableLongStateOf(0L)
    val lastInText = mutableStateOf("")
    val externalBpm = mutableStateOf<Float?>(null)

    @Volatile var outLatencyMs = 0.0

    /** WI-FI MIDI: a computer on the same network, as one more device ([NET] in the lists). */
    val net = NetworkMidi(ctx, { msg, len, ts -> if (active && netIn) netReceiver.send(msg, 0, len, ts) }, { refresh(); reconnect() })
    @Volatile private var active = false                       // the app is in the foreground
    @Volatile private var netIn = false                        // WI-FI MIDI plays the app
    private val netSink = object : MidiReceiver() {
        override fun onSend(msg: ByteArray, offset: Int, count: Int, timestamp: Long) = net.send(msg, offset, count)
    }

    // ---------------------------------------------------------------- devices
    private val opened = HashMap<Int, MidiDevice>()
    private val inPorts = ArrayList<MidiOutputPort>()        // (Android names ports from the device's side)
    @Volatile private var outPort: MidiReceiver? = null         // a device's input port, or WI-FI MIDI
    private val cb = object : MidiManager.DeviceCallback() {
        override fun onDeviceAdded(device: MidiDeviceInfo) { refresh(); reconnect() }
        override fun onDeviceRemoved(device: MidiDeviceInfo) {
            if (device.id in opened) allNotesOff()
            refresh(); reconnect()
        }
    }

    fun start() {
        val m = mm ?: return
        m.registerDeviceCallback(MidiManager.TRANSPORT_MIDI_BYTE_STREAM, { main.post(it) }, cb)
        active = true
        net.apply()                                                  // (stays open in the background: the computer stays connected)
        refresh(); reconnect(); apply()
        NativeEngine.midiSyncEnable(syncIn.value)                   // a fresh engine starts with SYNC IN off
    }
    fun stop() {
        active = false
        runCatching { mm?.unregisterDeviceCallback(cb) }
        closeAll(); outThread?.quit(); outThread = null
    }

    private fun infos(): List<MidiDeviceInfo> = mm?.getDevicesForTransport(MidiManager.TRANSPORT_MIDI_BYTE_STREAM)?.toList().orEmpty()
    private fun nameOf(i: MidiDeviceInfo): String {
        val p = i.properties
        val raw = (p.getString(MidiDeviceInfo.PROPERTY_NAME) ?: p.getString(MidiDeviceInfo.PROPERTY_PRODUCT) ?: "MIDI device ${i.id}").trim()
        // Android's own USB MIDI gadget (USB mode set to MIDI): the cable to a computer, so the DAW sees the Thor
        return if (isComputerPort(raw)) COMPUTER else raw
    }
    private fun keyOf(i: MidiDeviceInfo) = "${i.type}|${nameOf(i)}"
    private fun refresh() {
        devices.value = infos().map { Dev(it.id, nameOf(it), it.inputPortCount, it.outputPortCount, keyOf(it)) } +
            (if (net.port.intValue > 0) listOf(Dev(-2, NET_NAME, 1, 1, NET)) else emptyList())
    }

    private fun closeAll() {
        connectionGeneration++
        inPorts.forEach { runCatching { it.close() } }; inPorts.clear()
        runCatching { (outPort as? MidiInputPort)?.close() }; outPort = null
        opened.values.forEach { runCatching { it.close() } }; opened.clear()
    }

    /** Open what the settings ask for (after a change or a plug / unplug). */
    private var connectionGeneration = 0
    fun reconnect() {
        val m = mm ?: return
        closeAll()
        if (!active) return
        val generation = connectionGeneration
        val netUp = net.port.intValue > 0
        netIn = netUp && (inKey.value == ALL || inKey.value == NET)
        if (netUp && outKey.value == NET) { outPort = netSink; ensureOutThread() }
        val all = infos()
        val wantIn = all.filter { it.outputPortCount > 0 && (inKey.value == ALL || keyOf(it) == inKey.value) }
        val wantOut = all.firstOrNull { it.inputPortCount > 0 && keyOf(it) == outKey.value }
        val need = (wantIn + listOfNotNull(wantOut)).distinctBy { it.id }
        for (info in need) m.openDevice(info, { dev ->
            if (dev == null) return@openDevice
            if (generation != connectionGeneration) { runCatching { dev.close() }; return@openDevice }
            opened[info.id] = dev
            if (wantIn.any { it.id == info.id }) for (p in 0 until info.outputPortCount) dev.openOutputPort(p)?.let { it.connect(InReceiver()); inPorts += it }
            if (wantOut?.id == info.id) { outPort = dev.openInputPort(0); ensureOutThread(); apply() }
        }, main)
        if (wantOut == null) apply()
    }

    fun chooseIn(key: String) { if (key != inKey.value) allNotesOff(); inKey.value = key; save(); reconnect() }
    fun chooseOut(key: String) { outKey.value = key; save(); reconnect() }
    fun setByChannel(on: Boolean) { if (on != byChannel.value) allNotesOff(); byChannel.value = on; save() }
    fun setSyncIn(on: Boolean) { syncIn.value = on; if (!on) externalBpm.value = null; NativeEngine.midiSyncEnable(on); save() }
    fun setClockOut(on: Boolean) { clockOut.value = on; save(); apply() }
    fun setTrackChannel(t: Int, ch: Int) { trackCh.value = trackCh.value.toMutableList().also { it[t] = ch.coerceIn(-1, 15) }; save(); apply() }
    fun setOffset(ms: Int) { offsetMs.intValue = ms.coerceIn(-100, 100); save() }
    private fun save() {
        val e = prefs.edit().putString("in", inKey.value).putString("out", outKey.value).putBoolean("byChannel", byChannel.value)
            .putBoolean("syncIn", syncIn.value).putBoolean("clockOut", clockOut.value).putInt("offset", offsetMs.intValue)
        trackCh.value.forEachIndexed { i, c -> e.putInt("ch$i", c) }
        e.apply()
    }

    /** Push the OUT settings to the engine (also after the kit changes: drum slots send their GM notes). */
    fun apply() {
        val sending = outPort != null
        NativeEngine.setMidiClock(sending && clockOut.value)
        trackCh.value.forEachIndexed { t, ch ->
            NativeEngine.setMidiOut(t, if (sending) ch else -1)
            if (sending && ch >= 0) for (n in 0 until 16) NativeEngine.setMidiMap(t, n, app.midiNote(t, n).coerceIn(0, 127))
        }
    }

    // ---------------------------------------------------------------- IN
    private val routes = MidiRoutes()
    private val netReceiver = InReceiver()                     // its own parser state: WI-FI MIDI arrives on its own thread
    private inner class InReceiver : MidiReceiver() {
        private var running = 0
        private var d1 = -1
        private var spp = -1                                                  // Song Position Pointer: -1 none, else bytes so far (0, 1)
        private var sppLsb = 0
        override fun onSend(msg: ByteArray, offset: Int, count: Int, timestamp: Long) {
            // the MIDI timestamp is on System.nanoTime's clock; some Bluetooth stacks send 0: then now
            val ts = if (timestamp > 0L) timestamp else System.nanoTime()
            for (k in offset until offset + count) {
                val b = msg[k].toInt() and 0xFF
                when {
                    b >= 0xF8 -> realtime(b, ts)
                    b == 0xF2 -> { running = 0; d1 = -1; spp = 0 }
                    b >= 0xF0 -> { running = 0; d1 = -1; spp = -1 }               // other system common / sysex: ignored
                    b < 0x80 && spp == 0 -> { sppLsb = b; spp = 1 }
                    b < 0x80 && spp == 1 -> { val pos = (b shl 7) or sppLsb; spp = -1; if (syncIn.value) main.post { NativeEngine.midiSyncSongPosition(pos) } }
                    b >= 0x80 -> { running = b; d1 = -1; spp = -1 }
                    running == 0 -> Unit
                    (running and 0xF0) == 0xC0 || (running and 0xF0) == 0xD0 -> post(running, b, 0)
                    d1 < 0 -> d1 = b
                    else -> { post(running, d1, b); d1 = -1 }
                }
            }
        }
    }
    @Volatile private var inputEpoch = 0
    private fun post(status: Int, a: Int, b: Int) {
        val epoch = inputEpoch
        main.post { if (active && epoch == inputEpoch) onMessage(status, a, b) }
    }

    // SYNC IN: the engine follows the clock itself (MidiClockSync.h: a phase-locked loop on the pulses' own
    // timestamps, so it plays beat for beat with the master, song position included). Everything goes
    // through the main thread to keep its order (the engine's command queue has one producer).
    private fun realtime(b: Int, ts: Long) {
        if (!syncIn.value) return
        when (b) {
            0xF8 -> main.post { NativeEngine.midiSyncPulse(ts) }
            0xFA -> main.post { NativeEngine.midiSyncTransport(1) }
            0xFB -> main.post { NativeEngine.midiSyncTransport(2) }
            0xFC -> main.post { NativeEngine.midiSyncTransport(3) }
        }
    }

    private var lastLatency = 0L
    /** Each frame: while the engine follows the clock ([24] = 2), the song's tempo and PLAY follow it too. */
    fun onFrame(t: DoubleArray) {
        val following = syncIn.value && t[24].toInt() == 2
        val bpm = if (following) (kotlin.math.round(t[22] * 10.0) / 10.0).toFloat() else null
        if (externalBpm.value != bpm && (bpm == null || externalBpm.value == null || kotlin.math.abs(externalBpm.value!! - bpm) >= 0.1f)) externalBpm.value = bpm
        if (!following) return
        // the output latency, so the beat we hear is the master's beat (re-measured now and then; the route can change)
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastLatency > 2000L) { lastLatency = now; NativeEngine.linkRefreshLatency() }
        val g = app.groove
        val exact = t[22].toFloat()
        if (exact in 30f..300f && kotlin.math.abs(g.groove.value.bpm - exact) >= 0.05f) g.followTempo(exact)
        g.followEnginePlaying()
    }

    private val held = HashSet<Long>()                          // (track, note) held from MIDI, released on all-notes-off
    private fun onMessage(status: Int, a: Int, b: Int) {
        lastIn.longValue = android.os.SystemClock.uptimeMillis()
        val ch = status and 0x0F
        val type = status and 0xF0
        lastInText.value = when (type) { 0x90 -> "note ${noteName(a)} ch ${ch + 1}"; 0x80 -> "note off ${noteName(a)}"; 0xB0 -> "CC $a = $b ch ${ch + 1}"; 0xE0 -> "pitch bend"; else -> "%02X".format(status) }
        val track = if (byChannel.value) { if (ch >= com.thorbox.model.TRACK_COUNT) return; ch } else app.groove.seqTrack.intValue
        when (type) {
            0x90, 0x80 -> routes.note(ch, a, track, type == 0x90 && b > 0) { target, on ->
                noteIn(target, a, if (on) b / 127f else 0f, on)
            }
            0xB0 -> if (!learn.cc(ch, a, b)) learn.fromMidi {
                if (a == 64) routes.pedal(ch, track, b >= 64, ::sustain) else cc(track, a, b)
            }
            0xE0 -> bend(track, ((b shl 7) or a) - 8192)
        }
    }

    // the sustain pedal (CC 64): synth notes released while it's down keep sounding until it comes up
    private val sustainDown = BooleanArray(com.thorbox.model.TRACK_COUNT)
    private val sustained = HashSet<Long>()
    private fun sustain(t: Int, down: Boolean) {
        if (t !in sustainDown.indices || sustainDown[t] == down) return
        sustainDown[t] = down
        if (down) return
        for (k in sustained.filter { (it shr 8).toInt() == t }) {
            sustained -= k
            if (k !in held) NativeEngine.synthNoteOff(t, (k and 0xFF).toInt())
        }
    }
    /** The pitch wheel: [v] −8192..8191, over ± [bendRange] semitones, on a synth track. */
    private fun bend(t: Int, v: Int) {
        if (app.trackKind(t) != TrackKind.SYNTH) return
        NativeEngine.synthBend(t, v / 8192f * bendRange.intValue)
    }

    private fun noteIn(t: Int, note: Int, vel: Float, on: Boolean) {
        val key = t.toLong() shl 8 or note.toLong()
        // sustain: a synth note-off while the pedal is down waits for the pedal (a new note-on plays it again)
        if (app.trackKind(t) == TrackKind.SYNTH && t in sustainDown.indices) {
            if (!on && sustainDown[t]) { held -= key; sustained += key; return }
            if (on) sustained -= key
        }
        when (app.trackKind(t)) {
            TrackKind.SAMPLER -> if (app.sampleKeys.track.intValue == t && com.thorbox.app.sampler.KeyNotes.isKey(note)) {
                // the KEYS deck is on this sampler: a keyboard plays its pad chromatically (C4 = as it is)
                if (on) NativeEngine.samplerKeyOn(t, note, vel) else NativeEngine.samplerKeyOff(t, note)
            } else { val pad = note - 36; if (pad !in 0..15) return
                if (on) app.samplerFor(t).padDown(pad, vel) else app.samplerFor(t).padUp(pad) }
            TrackKind.DRUMS -> { val slot = drumSlotFor(t, note) ?: return
                if (on) app.drumsFor(t).hit(slot, vel) else app.drumsFor(t).release(slot) }
            TrackKind.SYNTH -> if (on) NativeEngine.synthNoteOn(t, note, vel) else NativeEngine.synthNoteOff(t, note)
            else -> return
        }
        if (on) held += key else held -= key
    }
    /** A drum note: the slot whose GM note it is, else C1 + slot. */
    private fun drumSlotFor(t: Int, note: Int): Int? {
        for (s in 0 until 16) if (app.midiNote(t, s) == note) return s
        return (note - 36).takeIf { it in 0..15 }
    }

    private fun cc(t: Int, n: Int, v: Int) {
        val x = v / 127f
        when (n) {
            7 -> app.groove.setChannel(t) { it.copy(volumeDb = if (v == 0) -60f else (40f * kotlin.math.log10(x)).coerceIn(-60f, 0f)) }
            10 -> app.groove.setChannel(t) { it.copy(pan = x * 2f - 1f) }
            1 -> if (!app.synthDesk.wheel(t, x) && t == app.synthTrack.intValue) app.setKnob(com.thorbox.app.synth.SynthPage.LFO, 1, x)   // mod wheel → its matrix routes, else LFO depth
            74 -> if (t == app.synthTrack.intValue) app.setKnob(com.thorbox.app.synth.SynthPage.FILTER, 0, x)   // brightness → cutoff
            71 -> if (t == app.synthTrack.intValue) app.setKnob(com.thorbox.app.synth.SynthPage.FILTER, 1, x)   // resonance
            123, 120 -> allNotesOff()
        }
    }
    fun allNotesOff() {
        inputEpoch++
        routes.clear()
        sustainDown.fill(false)
        for (k in sustained.toList()) NativeEngine.synthNoteOff((k shr 8).toInt(), (k and 0xFF).toInt())
        sustained.clear()
        for (k in held.toList()) noteIn((k shr 8).toInt(), (k and 0xFF).toInt(), 0f, false)
        held.clear()
    }

    // ---------------------------------------------------------------- OUT
    private var outThread: OutThread? = null
    private fun ensureOutThread() { if (outThread == null) outThread = OutThread().also { it.start() } }

    private inner class OutThread : Thread("ThorboxMidiOut") {
        @Volatile private var running = true
        fun quit() { running = false; interrupt() }
        private val buf = LongArray(3 * 256)
        private val anchor = LongArray(3)
        // waiting messages: send time + bytes (a ring; nothing allocated per message)
        private val qTime = LongArray(4096); private val qMsg = IntArray(4096); private val qLen = IntArray(4096)
        private var head = 0; private var tail = 0
        private val bytes = ByteArray(3)
        override fun run() {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO)
            while (NativeEngine.pollMidi(buf) > 0) Unit          // anything queued before a port was open is stale
            while (running) {
                val n = NativeEngine.pollMidi(buf)
                if (n > 0) {
                    NativeEngine.midiAnchor(anchor)
                    val sr = anchor[2].coerceAtLeast(8000L).toDouble()
                    val shift = ((outLatencyMs + offsetMs.intValue) * 1e6).toLong()
                    for (i in 0 until n) {
                        if ((tail + 1) % qTime.size == head) break     // full: drop (can't happen at sane rates)
                        qTime[tail] = anchor[1] + ((buf[3 * i] - anchor[0]) * 1e9 / sr).toLong() + shift
                        qLen[tail] = buf[3 * i + 1].toInt(); qMsg[tail] = buf[3 * i + 2].toInt()
                        tail = (tail + 1) % qTime.size
                    }
                }
                val port = outPort
                val now = System.nanoTime()
                while (head != tail && qTime[head] <= now + 300_000L) {
                    if (port != null) {
                        val m = qMsg[head]; val len = qLen[head].coerceIn(1, 3)
                        bytes[0] = (m and 0xFF).toByte(); bytes[1] = (m shr 8 and 0xFF).toByte(); bytes[2] = (m shr 16 and 0xFF).toByte()
                        runCatching { port.send(bytes, 0, len) }
                    }
                    head = (head + 1) % qTime.size
                }
                LockSupport.parkNanos(400_000L)
            }
        }
    }

    companion object {
        const val ALL = "*"
        /** WI-FI MIDI's key and name in the device lists. */
        const val NET = "net"
        const val NET_NAME = "WI-FI MIDI"
        private val NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
        /** How the USB cable to a computer is listed (Android's "USB peripheral" MIDI port). */
        const val COMPUTER = "COMPUTER (USB CABLE)"
        fun isComputerPort(name: String) = name.contains("peripheral", ignoreCase = true)

        fun noteName(n: Int) = "${NAMES[n % 12]}${n / 12 - 1}"
    }
}
