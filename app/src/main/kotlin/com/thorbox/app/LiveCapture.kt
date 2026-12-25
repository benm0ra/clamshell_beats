// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app

import android.net.Uri
import androidx.compose.runtime.mutableStateOf
import com.thorbox.app.take.SetRecorder
import com.thorbox.engine.NativeEngine
import com.thorbox.model.TrackKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer

/** What you play, kept: CATCH saves the bars just gone by, REC JAM the whole set. Master audio only, no microphone. */
class LiveCapture(private val state: AppState, private val scope: CoroutineScope) {
    val saving = mutableStateOf(false)
    /** How long REC JAM has been running. */
    val seconds = androidx.compose.runtime.mutableIntStateOf(0)
    val jam = mutableStateOf(false)
    private var recorder: SetRecorder? = null
    /** The last set's files (one, unless the audio device changed on the way), for SHARE. */
    val set = mutableStateOf(emptyList<SetRecorder.File>())
    val last = mutableStateOf<Pair<Uri, String>?>(null)
    val order = mutableStateOf(emptyList<com.thorbox.model.SongStep>())
    private var recordingOrder = com.thorbox.app.groove.JamOrder()
    private val duration: (Int) -> Int = { state.groove.patternTicks(it) }
    private var floor = 0L
    private var session = 0

    init {
        // a set the app was closed in the middle of
        scope.launch {
            val secs = withContext(Dispatchers.IO) { SetRecorder.rescue(state.appContext) }
            if (secs > 0) android.util.Log.i("ClamshellSmoke", "set rescued: ${"%.1f".format(java.util.Locale.US, secs)} s")
            if (secs >= 0.5) state.postInfo("SET RESCUED", "${clock(secs)} of a recording that was cut off is in Music/Clamshell Beats/Sets.")
        }
    }

    /** Another project opens. A set goes on recording through it; its arrangement starts over, since patterns are the project's. */
    fun reset() {
        recordingOrder = com.thorbox.app.groove.JamOrder()
        order.value = emptyList()
        session++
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
        // the engine's own word on what's sounding: mixer, LIVE's mutes, a song part's and DROP
        val p = g.patternIdx.intValue
        val silent = (state.stage.audible.inv() and 0xFF) and g.tracksIn(p)
        recordingOrder.observe(p, g.loopTick, g.transport[1] != 0.0, silent, duration)
        recorder?.let { val n = it.seconds.toInt(); if (seconds.intValue != n) seconds.intValue = n }
    }

    fun appendJam() {
        val g = state.groove
        if (order.value.isEmpty() || jam.value) return
        // a track that never played in the take is the mixer's business; the rest is written into the parts
        val (parts, never) = com.thorbox.app.groove.JamOrder.liftCommon(order.value)
        if (parts.size > 64) return state.setError("${parts.size} parts, and a song holds 64. Record a shorter take, or change patterns and mutes on the bar.")
        val missing = g.song.value.size + parts.size - 64
        if (missing > 0) return state.setError("Free $missing more song slots for this jam.")
        val first = g.song.value.size
        g.song.value = g.song.value + parts
        state.songPart.intValue = first
        order.value = emptyList()
        // the parts carry the mutes now: a track still muted from the end of the take would be missing from all of it
        if (parts.any { it.mutes != 0 }) for (t in g.channels.value.indices)
            g.setChannel(t) { it.copy(mute = if (never and (1 shl t) != 0) it.mute else false, solo = false) }
        state.postInfo("JAM", "Added ${parts.size} song parts, mutes included. FX, BUILD, ROLL and scratches are only in the recording.")
    }

    /** REC JAM: everything you hear goes into a file from now, and what you launch and mute into an arrangement. Again: keep both. */
    fun toggleJam() {
        if (jam.value) {
            order.value = recordingOrder.freeze()
            jam.value = false
            saving.value = true
            recorder?.stop()
            return
        }
        if (saving.value) return
        val rate = NativeEngine.stats()?.sampleRate ?: 0
        if (rate <= 0) return state.setError("Start the audio engine first.")
        recordingOrder = com.thorbox.app.groove.JamOrder()
        order.value = emptyList()
        set.value = emptyList(); seconds.intValue = 0
        jam.value = true
        val name = state.projects.currentName.value.replace(Regex("[^\\p{L}\\p{N} ._-]"), "_").trim(' ', '.').take(40)
        val at = java.text.SimpleDateFormat("yyyy-MM-dd HHmm", java.util.Locale.US).format(java.util.Date())
        recorder = SetRecorder(state.appContext, scope, NativeEngine.liveCursor(), rate, "Set $name $at".replace("  ", " "), ::setEnded)
        followJam()
        val hours = SetRecorder.room() / (rate * 4L) / 3600
        state.postInfo("REC JAM", "Recording everything you hear until you press KEEP." + if (hours < 3) " There's room for about ${if (hours < 1) "${SetRecorder.room() / (rate * 4L) / 60} minutes" else "$hours h"}." else "")
    }

    private fun setEnded(files: List<SetRecorder.File>, why: String?) {
        recorder = null
        if (jam.value) { order.value = recordingOrder.freeze(); jam.value = false }          // it stopped by itself
        saving.value = false
        set.value = files
        files.lastOrNull()?.let { last.value = it.uri to "${it.name}.wav" }
        val got = if (files.isEmpty()) "" else "${clock(files.sumOf { it.seconds })} saved in Music/Clamshell Beats/Sets."
        when {
            why != null -> state.setError("$why $got".trim())
            files.isEmpty() -> state.setError("Nothing was recorded. Let the engine play before you press KEEP.")
            else -> state.postInfo("SET SAVED", got)
        }
    }

    /** The last set, to another app: a message, a drive, a video editor. */
    fun shareSet() {
        val uris = ArrayList(set.value.map { it.uri }); if (uris.isEmpty()) return
        val send = if (uris.size == 1) android.content.Intent(android.content.Intent.ACTION_SEND).putExtra(android.content.Intent.EXTRA_STREAM, uris[0])
            else android.content.Intent(android.content.Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(android.content.Intent.EXTRA_STREAM, uris)
        send.setType("audio/*").addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { state.appContext.startActivity(android.content.Intent.createChooser(send, "Share your set")
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
    }

    /** The key that keeps it: how long it's been going, in as much room as it needs. */
    fun keepLabel(): String = seconds.intValue.let { if (it < 3600) "KEEP ${clock(it.toDouble())}" else clock(it.toDouble()) }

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
