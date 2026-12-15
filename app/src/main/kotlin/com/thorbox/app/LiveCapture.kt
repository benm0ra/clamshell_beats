// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app

import android.net.Uri
import androidx.compose.runtime.mutableStateOf
import com.thorbox.engine.NativeEngine
import com.thorbox.model.TrackKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer

/** Rolling master audio only. No microphone, project mutation or file until the player asks. */
class LiveCapture(private val state: AppState, private val scope: CoroutineScope) {
    val saving = mutableStateOf(false)
    val secondsLeft = androidx.compose.runtime.mutableIntStateOf(0)
    val jam = mutableStateOf(false)
    val last = mutableStateOf<Pair<Uri, String>?>(null)
    val order = mutableStateOf(emptyList<com.thorbox.model.SongStep>())
    private var recordingOrder = com.thorbox.app.groove.JamOrder()
    private val duration: (Int) -> Int = { state.groove.patternTicks(it) }
    private var floor = 0L
    private var mark = 0L
    private var rate = 0
    private var session = 0

    fun reset() {
        if (jam.value) toggleJam()
        order.value = emptyList()
        session++
        jam.value = false
        last.value = null
        floor = NativeEngine.liveCursor()
    }

    fun catchBars(bars: Int) {
        if (saving.value || jam.value) return
        val sr = NativeEngine.stats()?.sampleRate ?: return state.setError("Start the audio engine first.")
        val count = Math.round(bars * 240.0 * sr / state.groove.groove.value.bpm)
        keep("Catch", NativeEngine.liveCursor(), count, sr)
    }

    fun followJam() {
        if (!jam.value) return
        val g = state.groove
        recordingOrder.observe(g.patternIdx.intValue, g.loopTick, g.transport[1] != 0.0, duration)
    }

    fun appendJam() {
        val g = state.groove
        val parts = order.value
        if (parts.isEmpty() || jam.value) return
        if (parts.size > 64) return state.setError("Too many parts for one song. The WAV is separate.")
        val missing = g.song.value.size + parts.size - 64
        if (missing > 0) return state.setError("Free $missing more song slots for this jam.")
        val first = g.song.value.size
        g.song.value = g.song.value + parts
        state.songPart.intValue = first
        order.value = emptyList()
        state.postInfo("JAM", "Added ${parts.size} song parts. Live FX and scratches are in the WAV.")
    }

    fun toggleJam() {
        if (saving.value) return
        if (jam.value) {
            order.value = recordingOrder.freeze()
            jam.value = false
            val end = NativeEngine.liveCursor()
            val count = minOf(end - mark, limit())
            if (end - mark > (1 shl 21)) return state.setError("Audio stream changed or the take expired.")
            keep("Jam", mark + count, count, rate)
            return
        }
        rate = NativeEngine.stats()?.sampleRate ?: return state.setError("Start the audio engine first.")
        if (rate <= 0) return
        mark = NativeEngine.liveCursor()
        recordingOrder = com.thorbox.app.groove.JamOrder()
        order.value = emptyList()
        secondsLeft.intValue = ((limit() + rate - 1) / rate).toInt()
        jam.value = true
        followJam()
        val start = mark
        state.postInfo("JAM", "Recording the live mix. Tap KEEP JAM or it saves after ${secondsLeft.intValue}s.")
        scope.launch {
            while (jam.value && mark == start) {
                delay(100)
                if (!jam.value || mark != start) break
                val remaining = limit() - (NativeEngine.liveCursor() - start)
                if (remaining <= 0L) toggleJam()
                else secondsLeft.intValue = ((remaining + rate - 1) / rate).toInt()
            }
        }
    }

    private fun limit() = minOf(30L * rate, 1_800_000L)

    private fun keep(prefix: String, end: Long, count: Long, sr: Int) {
        if (count <= 0L) return state.setError("No audio yet. Let the engine play before saving.")
        if (count > 2_000_000L) return state.setError("Choose fewer bars at this tempo.")
        if (end - count < floor) return state.setError("Play a little longer before catching that much audio.")
        saving.value = true
        val token = session
        scope.launch {
            try {
                val data = ByteBuffer.allocateDirect(count.toInt() * 4)
                if (!NativeEngine.liveCopy(end, sr, data)) {
                    state.setError("Not enough recent audio. Play longer or choose fewer bars.")
                    return@launch
                }
                val name = "$prefix-${System.currentTimeMillis()}"
                val uri = withContext(Dispatchers.IO) { state.mic.saveMix(name, data, sr) }
                if (session != token) return@launch
                if (uri == null) state.setError("Couldn't save $prefix. Check free space.")
                else {
                    last.value = uri to "$name.wav"
                    state.postInfo("SAVED", "$name.wav · Music/Clamshell Beats/Field Recordings")
                }
            } catch (e: Exception) {
                state.setError("Couldn't capture audio: ${e.message}")
            } finally {
                saving.value = false
            }
        }
    }

    fun chopLast() {
        val (uri, name) = last.value ?: return
        val track = state.addTrack(TrackKind.SAMPLER)
        if (track < 0) return state.setError("Free a track to chop the saved WAV.")
        state.load(uri, name, track)
        last.value = null
    }
}
