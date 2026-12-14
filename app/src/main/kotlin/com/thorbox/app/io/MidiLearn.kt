// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.io

import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateOf
import com.thorbox.app.AppState
import com.thorbox.app.synth.SynthPage
import com.thorbox.app.synth.SynthParams

/**
 * MIDI LEARN: your controller's knobs, faders and buttons on the app's controls.
 *
 * Turn LEARN on (SET → MIDI), touch a control in the app (a synth knob, a mixer fader or pan, the
 * tempo) or pick PLAY / STOP / REC, then move a knob or press a button on the controller: that CC (on
 * that channel) now drives it. Learn as many as you like; LEARN off when done. Mappings belong to the
 * controller, not the song, so they're saved with the app (not the project) and work in every project.
 *
 * Targets are kept as short keys so the saved list stays readable:
 *   knob:P:I  synth page P's knob I (on the synth track you're on)    vol:T / pan:T  track T's fader / pan
 *   master    the master fader     tempo   60–180 BPM     play / stop / rec   buttons (press = value ≥ 64)
 */
class MidiLearn(private val app: AppState, private val prefs: SharedPreferences) {
    /** (channel 0–15, CC 0–127) packed as ch * 128 + cc → target key. */
    val bindings = mutableStateOf(load())
    /** LEARN is on. */
    val learning = mutableStateOf(false)
    /** The target the next CC will be bound to (touched while learning), or null. */
    val armed = mutableStateOf<String?>(null)

    /** True while a CC is being applied (so the app's setters don't take it for a touch to learn). */
    var applying = false
        private set

    fun setLearning(on: Boolean) { learning.value = on; armed.value = null }

    /** Run [block] as MIDI input: the setters it calls aren't taken for touches to learn. */
    fun <T> fromMidi(block: () -> T): T { applying = true; try { return block() } finally { applying = false } }

    /** A control in the app was touched: while learning, it's the one the next CC goes to. */
    fun touched(key: String) {
        if (!learning.value || applying || armed.value == key) return
        armed.value = key
        com.thorbox.app.ui.Info.toast("MIDI LEARN", "${label(key)}: now move a knob or press a button on your controller")
    }

    /** A CC came in. Returns true when it was learned or drove a mapped target (the fixed CC map then skips it). */
    fun cc(ch: Int, cc: Int, v: Int): Boolean {
        val slot = ch * 128 + cc
        val a = armed.value
        if (learning.value && a != null) {
            bindings.value = bindings.value.toMutableMap().apply { put(slot, a) }
            save(); armed.value = null
            com.thorbox.app.ui.Info.toast("LEARNED", "CC $cc (ch ${ch + 1}) → ${label(a)}")
            return true
        }
        val key = bindings.value[slot] ?: return false
        applying = true
        try { apply(key, slot, v) } finally { applying = false }
        return true
    }

    fun unbind(slot: Int) { bindings.value = bindings.value - slot; save() }
    fun clearAll() { bindings.value = emptyMap(); save() }

    private val lastValue = HashMap<Int, Int>()

    private fun apply(key: String, slot: Int, v: Int) {
        val x = v / 127f
        val parts = key.split(':')
        val g = app.groove
        when (parts[0]) {
            "knob" -> {
                val page = parts.getOrNull(1)?.toIntOrNull()?.let { SynthPage.entries.getOrNull(it) } ?: return
                val i = parts.getOrNull(2)?.toIntOrNull() ?: return
                app.setKnob(page, i, x)
            }
            "vol" -> parts.getOrNull(1)?.toIntOrNull()?.let { t ->
                g.setChannel(t) { it.copy(volumeDb = if (v == 0) -60f else (40f * kotlin.math.log10(x)).coerceIn(-60f, 6f)) }
            }
            "pan" -> parts.getOrNull(1)?.toIntOrNull()?.let { t -> g.setChannel(t) { it.copy(pan = x * 2f - 1f) } }
            "master" -> g.setMaster(if (v == 0) -60f else (40f * kotlin.math.log10(x)).coerceIn(-60f, 6f))
            "tempo" -> g.setGroove(g.groove.value.copy(bpm = (60f + x * 120f).let { kotlin.math.round(it * 10f) / 10f }))
            "play", "stop", "rec" -> {
                // buttons: act on the press (value going to 64 or more), not on the release
                val was = lastValue[slot] ?: 0
                lastValue[slot] = v
                if (v < 64 || was >= 64) return
                when (parts[0]) {
                    "play" -> if (!g.playing.value) g.togglePlay()
                    "stop" -> if (g.playing.value) g.togglePlay()
                    "rec" -> g.toggleRecord()
                }
            }
        }
    }

    /** What a target is called in the app. */
    fun label(key: String): String {
        val parts = key.split(':')
        fun track(i: Int) = app.tracks.value.getOrNull(i)?.name ?: "TRACK ${i + 1}"
        return when (parts[0]) {
            "knob" -> {
                val page = parts.getOrNull(1)?.toIntOrNull()?.let { SynthPage.entries.getOrNull(it) }
                val i = parts.getOrNull(2)?.toIntOrNull() ?: -1
                val k = page?.let { SynthParams.knobs(it, app.patch.value).getOrNull(i) }
                if (k == null) "SYNTH KNOB" else "SYNTH ${k.label}"
            }
            "vol" -> "${track(parts.getOrNull(1)?.toIntOrNull() ?: 0)} VOLUME"
            "pan" -> "${track(parts.getOrNull(1)?.toIntOrNull() ?: 0)} PAN"
            "master" -> "MASTER VOLUME"
            "tempo" -> "TEMPO"
            "play" -> "PLAY"; "stop" -> "STOP"; "rec" -> "REC"
            else -> key.uppercase()
        }
    }

    private fun load(): Map<Int, String> =
        (prefs.getString("learn", "") ?: "").split(',').mapNotNull { e ->
            val i = e.indexOf('='); if (i <= 0) return@mapNotNull null
            val slot = e.substring(0, i).toIntOrNull()?.takeIf { it in 0 until 16 * 128 } ?: return@mapNotNull null
            slot to e.substring(i + 1)
        }.toMap()

    private fun save() { prefs.edit().putString("learn", bindings.value.entries.joinToString(",") { "${it.key}=${it.value}" }).apply() }

    companion object {
        fun knob(page: SynthPage, i: Int) = "knob:${page.ordinal}:$i"
        fun volume(t: Int) = "vol:$t"
        fun pan(t: Int) = "pan:$t"
        const val MASTER = "master"
        const val TEMPO = "tempo"
    }
}
