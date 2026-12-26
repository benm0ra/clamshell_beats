// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.stems

import android.content.ContentValues
import android.net.Uri
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import com.thorbox.app.AppState
import com.thorbox.app.ui.Info
import com.thorbox.model.StemsDto
import com.thorbox.model.TrackKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * STEMS: split a sampler track's sample into drums, bass, other and vocals, on the device, then use them.
 * The stems are WAVs in Music/Clamshell Beats/Stems/<project>/, exactly as long as the sample, so every
 * way of using them keeps the track's chops, pads and settings:
 *
 *  - KEEP one stem: the track plays just the drums (or just the vocals...)
 *  - MIX: set each stem's level (MUTE / SOLO too), APPLY prints that balance and the track plays it
 *  - TO TRACKS: every stem you can hear gets its own sampler track, playing the same notes; the source
 *    track is muted
 *  - ORIGINAL: back to the sample you split
 */
class StemController(private val app: AppState) {
    enum class Stage(val label: String) { OPENING("loading the model"), SEPARATING("separating"), SAVING("saving") }

    class Job(val track: Int, val name: String, val seconds: Double, val slice: String? = null) {
        val progress = mutableFloatStateOf(0f)
        val stage = mutableStateOf(Stage.OPENING)
        val started = SystemClock.elapsedRealtime()
        @Volatile var cancel = false
    }

    /** One split: the original and its stems (in the model's order), and the MIX settings. */
    class StemSet(
        originalUri: Uri, val originalName: String, val base: String, val frames: Long, val rate: Int,
        val names: List<String>, val uris: List<Uri>,
        /** The slice that was separated (frames), or null for the whole sample; and how to say it. */
        val region: com.thorbox.app.sampler.Region? = null, val regionLabel: String? = null,
    ) {
        /** The sample that was split. It moves into the project when that's saved. */
        var originalUri = originalUri
            internal set
        val gains = mutableStateListOf(*Array(names.size) { 1f })
        val muted = mutableStateListOf(*Array(names.size) { false })
        val solo = mutableStateListOf(*Array(names.size) { false })
        /** Which of ours the track is playing: -1 the original, a stem index, or [MIX]. */
        val playing = mutableIntStateOf(-1)
        val made = ArrayList<Uri>()
        fun owns(u: Uri?) = u != null && (u == originalUri || u in uris || u in made)
        fun gainsNow() = stemGains(gains, muted, solo)
        companion object { const val MIX = 100; const val ORIGINAL_LISTEN = 101 }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val model: StemModelInfo? by lazy { StemModelInfo.load(app.appContext) }
    /** This build can split samples: it has a model. */
    val canSplit get() = model != null
    val job = mutableStateOf<Job?>(null)
    val sets = mutableStateMapOf<Int, StemSet>()
    /** The track whose STEMS sheet is open, or -1. */
    val sheet = mutableIntStateOf(-1)
    /** A MIX is being printed. */
    val busy = mutableStateOf(false)

    // ---------------------------------------------------------------- saved with the project
    /** Splits of the open project whose files haven't been checked, or aren't on this device: saved again as they are. */
    private class Waiting(val dto: StemsDto, var original: Uri?, var playing: Uri)
    private val waiting = HashMap<Int, Waiting>()

    /** Track [t] was removed: its split goes with it (the stems stay in Music). */
    fun forget(t: Int) { if (sheet.intValue == t) close(); sets.remove(t); waiting.remove(t) }

    /** Another project opens: none of these splits are its. */
    fun reset() { close(); sets.clear(); waiting.clear() }

    /** Track [t]'s split as the project keeps it ([StemsDto.original] is filled in as it's written), or null. */
    fun dto(t: Int): StemsDto? {
        val playing = app.samplerFor(t).sourceUri
        val s = sets[t]?.takeIf { it.owns(playing) } ?: return waiting[t]?.takeIf { it.playing == playing }?.dto
        return StemsDto(null, s.originalName, s.base, s.frames, s.rate, s.names, s.uris.map { it.toString() }, s.region?.start ?: -1, s.region?.end ?: -1, s.regionLabel,
            s.gains.toList(), s.muted.toList(), s.solo.toList(), s.playing.intValue)
    }

    /** By track: the sample each split was made from. */
    fun originals(): Map<Int, Uri> {
        val m = HashMap<Int, Uri>()
        for ((t, w) in waiting) if (w.playing == app.samplerFor(t).sourceUri) w.original?.let { m[t] = it }
        for ((t, s) in sets) if (s.owns(app.samplerFor(t).sourceUri)) m[t] = s.originalUri
        return m
    }

    /** A save copied what track [t] plays into the project, so it has a new address. */
    fun moved(t: Int, from: Uri, to: Uri) {
        waiting[t]?.let { if (it.playing == from) it.playing = to }
        sets[t]?.let { if (it.owns(from)) it.made += to }
        originalMoved(t, from, to)
    }
    fun originalMoved(t: Int, from: Uri, to: Uri) {
        waiting[t]?.let { if (it.original == from) it.original = to }
        sets[t]?.let { if (it.originalUri == from) it.originalUri = to }
    }

    /**
     * A project opened with a split on track [t], which plays [playing]. The stems are files in Music, so they may have been
     * deleted, or the project may have come from another device: the split is back once every stem is found and fits.
     */
    fun restore(t: Int, d: StemsDto, original: java.io.File?, playing: Uri) {
        // stored without its file name, like every save's snapshot, so opening a project isn't a change to it
        val w = Waiting(d.copy(original = null), original?.let(Uri::fromFile) ?: playing.takeIf { d.playing == -1 }, playing)
        waiting[t] = w
        scope.launch {
            val uris = withContext(Dispatchers.IO) { runCatching { d.uris.mapIndexed { i, u -> find(Uri.parse(u), "${d.base} - ${d.names[i]}", d) } }.getOrNull() }
            val from = w.original
            if (waiting[t] !== w || app.samplerFor(t).sourceUri != w.playing) return@launch            // another project, or another sample
            if (uris.isNullOrEmpty() || null in uris || from == null) { Log.i(TAG, "track ${t + 1}: the split's stems aren't on this device"); return@launch }
            waiting.remove(t)
            sets[t] = StemSet(from, d.name, d.base, d.frames, d.rate, d.names, uris.filterNotNull(),
                if (d.from >= 0) com.thorbox.app.sampler.Region(d.from, d.to) else null, d.part).apply {
                made += w.playing
                for (i in names.indices) { gains[i] = (d.gains.getOrNull(i) ?: 1f).coerceIn(0f, 4f); muted[i] = d.muted.getOrNull(i) ?: false; solo[i] = d.solo.getOrNull(i) ?: false }
                this.playing.intValue = if (d.playing == StemSet.MIX || d.playing in names.indices) d.playing else -1
            }
        }
    }

    /** [u] when it's still the stem called [name]: same name, length and rate. Another device's address could be any song. */
    private fun find(u: Uri, name: String, d: StemsDto): Uri? {
        if (u.scheme != "content" || u.authority != MediaStore.AUTHORITY) return null
        val cr = app.appContext.contentResolver
        val called = cr.query(u, arrayOf(MediaStore.Audio.Media.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: return null
        if (!called.startsWith(name)) return null
        return WavReader(cr.openInputStream(u) ?: return null).use { r -> u.takeIf { r.frames == d.frames && r.sampleRate == d.rate } }
    }

    fun open(track: Int) {
        sets[track]?.let { if (!it.owns(app.samplerFor(track).sourceUri)) sets.remove(track) }   // a different sample since
        sheet.intValue = track
    }
    fun close() { stopListen(); sheet.intValue = -1 }

    /** The stem being listened to from the sheet (-1 none, [StemSet.ORIGINAL_LISTEN] the original). */
    val listening = mutableIntStateOf(-1)
    private var listenJob: kotlinx.coroutines.Job? = null

    /**
     * ▶ in the sheet: the track switches to stem [s] (or the original, [StemSet.ORIGINAL_LISTEN]) and plays it from
     * the top, so you hear it without playing a pad. Tap again to stop. (USE alone only swapped the file, so
     * the sheet seemed silent.)
     */
    fun listen(t: Int, s: Int) {
        val set = sets[t] ?: return
        if (listening.intValue == s) { stopListen(); return }
        stopListen()
        val sm = app.samplerFor(t)
        val want = if (s == StemSet.ORIGINAL_LISTEN) set.originalName else "${set.originalName} (${set.names[s]})"
        val already = sm.info?.name == want
        if (!already) { if (s == StemSet.ORIGINAL_LISTEN) original(t) else keep(t, s) }
        listening.intValue = s
        listenJob = scope.launch {
            // the swap loads in the background: start once the track has the stem (up to 8 s)
            var waited = 0
            while (!already && sm.info?.name != want && waited < 8000) { kotlinx.coroutines.delay(50); waited += 50 }
            if (sm.info?.name != want) { listening.intValue = -1; Info.toast("STEMS", "Couldn't load $want"); return@launch }
            kotlinx.coroutines.delay(60)
            sm.togglePreview(true)
            val secs = sm.info?.seconds ?: 0.0
            kotlinx.coroutines.delay((secs * 1000).toLong().coerceIn(500, 600_000))
            listening.intValue = -1
        }
    }

    fun stopListen() {
        listenJob?.cancel(); listenJob = null
        if (listening.intValue != -1) { listening.intValue = -1; sheet.intValue.takeIf { it >= 0 }?.let { app.samplerFor(it).togglePreview(false) } }
    }

    /** Why [t] can't be split right now, or null. */
    fun blocked(t: Int): String? = when {
        model == null -> "This version can't split samples"
        app.trackKind(t) != TrackKind.SAMPLER -> "Stems split a sampler track's sample"
        app.samplerFor(t).info == null || app.samplerFor(t).originalId == 0 -> "Load a sample first"
        job.value != null -> "Already splitting ${job.value?.name}"
        else -> null
    }

    /** Track [t]'s selected pad and its slice, if it has one shorter than the whole sample. */
    fun slice(t: Int): Pair<Int, com.thorbox.app.sampler.Region>? {
        val sm = app.samplerFor(t)
        val p = sm.selected.intValue
        val r = sm.regionOf(p) ?: return null
        return if (r.length in 1 until sm.originalFrames) p to r else null
    }

    /** Back to the start of the sheet for a new split (on the original sample). */
    fun newSplit(t: Int) {
        val set = sets[t] ?: return
        if (set.playing.intValue != -1) original(t)
        sets.remove(t); waiting.remove(t)
    }

    /**
     * Separate track [t]'s sample (the original, before any stretch), or only [pad]'s slice of it. Runs in
     * the background, with progress.
     */
    fun split(t: Int, pad: Int = -1) {
        blocked(t)?.let { Info.toast("STEMS", it); return }
        val info = model ?: return
        val sm = app.samplerFor(t)
        val li = sm.info ?: return
        val id = sm.originalId
        val frames = sm.originalFrames
        val rate = li.sampleRate
        val origin = sm.sourceUri ?: return Info.toast("STEMS", "This sample has no file to go back to")
        val region = if (pad >= 0) sm.regionOf(pad)?.takeIf { it.length in 1 until frames } else null
        val label = region?.let { "pad ${pad + 1}" }
        val j = Job(t, li.name, if (region != null) region.length.toDouble() / rate else li.seconds, label)
        job.value = j
        val base = "${clean(li.name.substringBeforeLast('.'))}${label?.let { " $it" } ?: ""} - ${stamp()}"
        val folder = "Music/Clamshell Beats/Stems/${clean(app.projects.currentName.value).ifEmpty { "Untitled" }}"
        val energy = DoubleArray(info.stems.size)
        scope.launch {
            val made = ArrayList<Uri>()
            val result = withContext(Dispatchers.Default) {
                runCatching {
                    val uris = info.stems.map { st -> newFile(folder, "$base - $st.wav")?.also { made += it } ?: error("Can't create files in Music") }
                    val streams = uris.map { u -> app.appContext.contentResolver.openOutputStream(u, "w") ?: error("Can't write $u") }
                    val writers = streams.map { WavWriter(it, rate, frames) }
                    try {
                        val t0 = SystemClock.elapsedRealtime()
                        Log.i(TAG, "stems: opening the model (${info.bytes / 1_000_000} MB) for ${li.name}, $frames frames at $rate Hz")
                        OrtSeparator.open(app.appContext, info, THREADS).use { sep ->
                            Log.i(TAG, "stems: model ready in ${SystemClock.elapsedRealtime() - t0} ms")
                            j.stage.value = Stage.SEPARATING
                            val sink = StemSink { n, st ->
                                    for (s in writers.indices) {
                                        writers[s].write(st[2 * s], st[2 * s + 1], n)
                                        var e = 0.0; for (i in 0 until n) { val a = st[2 * s][i]; val b = st[2 * s + 1][i]; e += a * a + b * b }
                                        energy[s] += e
                                    }
                                }
                            val src = EnginePcm(id, frames)
                            val prog: (Float) -> Unit = { j.progress.floatValue = it }
                            val stop = { j.cancel || sm.originalId != id }
                            if (region != null) StemSplitter(sep).splitRegion(src, rate, region.start, region.end, sink, prog, stop)
                            else StemSplitter(sep).split(src, rate, sink, prog, stop)
                        }
                        j.stage.value = Stage.SAVING
                    } finally { writers.forEach { w -> runCatching { w.close() } } }
                    uris
                }
            }
            job.value = null
            result.onSuccess { uris ->
                uris.forEach(::publish)
                // an autosave during the split may have moved the sample into the project
                waiting.remove(t)
                sets[t] = StemSet(sm.sourceUri?.takeIf { sm.originalId == id } ?: origin, li.name, base, frames, rate, info.stems, uris, region, label)
                val took = (SystemClock.elapsedRealtime() - j.started) / 1000
                val tot = energy.sum().coerceAtLeast(1e-12)
                Log.i(TAG, "stems: done ${li.name} (${String.format(java.util.Locale.US, "%.1f", li.seconds)} s at $rate Hz) in $took s; energy " +
                    info.stems.indices.joinToString(" ") { "${info.stems[it]} ${(100 * energy[it] / tot).toInt()}%" })
                Info.toast("STEMS", "${li.name}: ${info.stems.joinToString(" · ")} in ${took / 60}:${String.format(java.util.Locale.US, "%02d", took % 60)}")
            }.onFailure { e ->
                made.forEach(::delete)
                val why = when {
                    e is StemSplitter.Cancelled && sm.originalId != id -> "stopped: the track's sample changed"
                    e is StemSplitter.Cancelled -> "cancelled"
                    e is OutOfMemoryError -> "not enough memory: close other apps and try again"
                    else -> e.message ?: e.javaClass.simpleName
                }
                Log.w(TAG, "split failed", e)
                Info.toast("STEMS", "${li.name}: $why")
            }
        }
    }

    fun cancel() { job.value?.cancel = true }

    /** The track plays stem [s] alone (chops kept). */
    fun keep(t: Int, s: Int) {
        val set = sets[t] ?: return
        swap(t, set.uris[s], "${set.originalName} (${set.names[s]})")
        set.playing.intValue = s
    }

    fun original(t: Int) {
        val set = sets[t] ?: return
        swap(t, set.originalUri, set.originalName)
        set.playing.intValue = -1
    }

    /** Print the MIX balance and play it (chops kept). All stems at 0 dB is the original, so that's what loads. */
    fun applyMix(t: Int) {
        val set = sets[t] ?: return
        val g = set.gainsNow()
        if (g.all { it == 1f }) { original(t); return }
        if (g.all { it == 0f }) { Info.toast("STEMS", "Every stem is off"); return }
        busy.value = true
        val folder = "Music/Clamshell Beats/Stems/${clean(app.projects.currentName.value).ifEmpty { "Untitled" }}"
        scope.launch {
            val uri = withContext(Dispatchers.IO) {
                runCatching {
                    val u = newFile(folder, "${set.base} - mix ${stamp()}.wav") ?: error("Can't create a file in Music")
                    try { mix(set, g, u); publish(u); u } catch (e: Throwable) { delete(u); throw e }
                }
            }
            busy.value = false
            uri.onSuccess { u ->
                // another project or another sample since: this mix has nowhere to go
                if (sets[t] !== set || !set.owns(app.samplerFor(t).sourceUri)) { withContext(Dispatchers.IO) { delete(u) }; return@launch }
                set.made += u
                swap(t, u, "${set.originalName} (mix)")
                set.playing.intValue = StemSet.MIX
            }.onFailure { e -> Log.w(TAG, "mix failed", e); Info.toast("STEMS", "Couldn't print the mix: ${e.message}") }
        }
    }

    /** Each stem you can hear → its own sampler track, same chops, same notes; the source track is muted. */
    fun toTracks(t: Int) {
        val set = sets[t] ?: return
        val g = set.gainsNow()
        val want = set.names.indices.filter { g[it] > 0f }
        if (want.isEmpty()) { Info.toast("STEMS", "Every stem is off"); return }
        val snap = app.samplerFor(t).snapshot()
        val analysis = app.samplerFor(t).info
        val strip = app.groove.channels.value[t]; val feel = app.groove.feels.value[t]
        val faders = HashMap<Int, Float>()
        val got = ArrayList<Pair<Int, String>>()
        for (s in want) {
            val nt = app.addTrack(TrackKind.SAMPLER)
            if (nt < 0) break
            val nm = set.names[s].uppercase()
            app.nameTrack(nt, nm)
            app.groove.copyTrackNotes(t, nt)
            app.samplerFor(nt).pendingRestore = snap
            app.load(set.uris[s], "${set.originalName} (${set.names[s]})", nt, keepAnalysis = analysis)
            app.groove.setFeel(nt, feel)
            faders[nt] = stemFader(strip.volumeDb, g[s])
            got += nt to nm
        }
        if (got.isEmpty()) { Info.toast("STEMS", "All 8 tracks are used: free one in the MIXER"); return }
        // on the source's strip as well as in its feel, or the beat wouldn't sound the same; the stem's level goes on top of its
        // fader. Put there whole: that's no undo step, and nothing for REC to write as a move.
        app.groove.restoreChannels(app.groove.channels.value.mapIndexed { i, c ->
            faders[i]?.let { c.copy(volumeDb = it, pan = strip.pan, eq = strip.eq) } ?: c })
        app.groove.setChannel(t) { it.copy(mute = true) }
        app.selectTrack(got.first().first)
        close()
        val missed = want.size - got.size
        Info.toast("STEMS → TRACKS", got.joinToString(", ") { "${it.second} on ${it.first + 1}" } + " · track ${t + 1} muted" +
            if (missed > 0) " · $missed didn't fit (8 tracks)" else "")
    }

    private fun swap(t: Int, uri: Uri, name: String) {
        val sm = app.samplerFor(t)
        val analysis = sm.info
        sm.pendingRestore = sm.snapshot()
        app.load(uri, name, t, keepAnalysis = analysis)
    }

    private fun mix(set: StemSet, g: FloatArray, to: Uri) {
        val cr = app.appContext.contentResolver
        val readers = set.uris.map { WavReader(cr.openInputStream(it) ?: error("Can't read a stem")) }
        try {
            cr.openOutputStream(to, "w")?.let { os ->
                WavWriter(os, set.rate, set.frames).use { w ->
                    val n = 4096
                    val l = FloatArray(n); val r = FloatArray(n); val al = FloatArray(n); val ar = FloatArray(n)
                    var left = set.frames
                    while (left > 0) {
                        al.fill(0f); ar.fill(0f)
                        var c = minOf(n.toLong(), left).toInt()
                        for ((s, rd) in readers.withIndex()) {
                            val k = rd.read(l, r, c)
                            if (k < c) c = k
                            if (g[s] != 0f) for (i in 0 until k) { al[i] += l[i] * g[s]; ar[i] += r[i] * g[s] }
                        }
                        if (c <= 0) break
                        w.write(al, ar, c)
                        left -= c
                    }
                }
            } ?: error("Can't write the mix")
        } finally { readers.forEach { runCatching { it.close() } } }
    }

    // ---------------------------------------------------------------- MediaStore
    private fun newFile(folder: String, name: String): Uri? = runCatching {
        val v = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, name)
            put(MediaStore.Audio.Media.MIME_TYPE, "audio/wav")
            put(MediaStore.Audio.Media.RELATIVE_PATH, "$folder/")
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        app.appContext.contentResolver.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v)
    }.getOrNull()
    private fun publish(uri: Uri) { runCatching { app.appContext.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null) } }
    private fun delete(uri: Uri) { runCatching { app.appContext.contentResolver.delete(uri, null, null) } }
    private fun clean(s: String) = s.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().take(60)
    private fun stamp() = java.text.SimpleDateFormat("HHmmss", java.util.Locale.US).format(java.util.Date())

    companion object {
        private const val TAG = "Stems"
        /** Leaves the big core and the audio thread's core free on the Thor's 8. */
        const val THREADS = 4
    }
}
