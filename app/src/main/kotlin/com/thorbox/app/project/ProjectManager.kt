// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.project

import com.thorbox.app.groove.toDto
import android.app.Application
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import com.thorbox.app.AppState
import com.thorbox.app.stems.WavWriter
import com.thorbox.app.ui.Info
import com.thorbox.engine.NativeEngine
import com.thorbox.model.AutoPointDto
import com.thorbox.model.Carry
import com.thorbox.model.ChannelDto
import com.thorbox.model.FeelDto
import com.thorbox.model.FocusDto
import com.thorbox.model.PadDto
import com.thorbox.model.ProjectClean
import com.thorbox.model.ProjectCodec
import com.thorbox.model.ProjectFile
import com.thorbox.model.ProjectMeta
import com.thorbox.model.ProjectTemplates
import com.thorbox.model.SamplerDto
import com.thorbox.model.ScaleDto
import com.thorbox.model.TrackKind
import com.thorbox.model.TransportDto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Projects: the live session and the disk. [ProjectStore] has the files (what's written, in what order, and what opens
 * when something went wrong); this decides when, and turns the session into a [ProjectFile] and back.
 *
 * SAVING. There is always a current project and it saves itself: [AUTOSAVE_QUIET_MS] after you stop changing things,
 * or every [AUTOSAVE_MAX_MS] while you don't. The main thread only takes a picture of the session (plain immutable
 * values); encoding, copying samples and writing happen on one low-priority thread, in order. The audio thread is never
 * involved, so the transport keeps going. Leaving the app saves at once and waits a moment for the disk.
 *
 * LEAVING A PROJECT. Opening another one waits until this one is on disk. If it can't be saved, nothing is closed:
 * [blocked] says why and offers the choice.
 *
 * SAMPLES are copied into the project, so it opens after the original is moved or deleted. If the original is already
 * gone when the project is first saved, the audio is written out from memory.
 */
class ProjectManager(private val app: AppState, private val ctx: Application, private val scope: CoroutineScope) {
    private val store = ProjectStore(File(ctx.filesDir, "projects"), File(ctx.filesDir, "projects-deleted"))
    private val templates = ProjectStore(File(ctx.filesDir, "templates"), File(ctx.filesDir, "templates-deleted"))
    private val prefs = ctx.getSharedPreferences("projects", android.content.Context.MODE_PRIVATE)
    private val saver = Executors.newSingleThreadExecutor { r ->
        Thread({ android.os.Process.setThreadPriority(4); r.run() }, "clamshell-saves")
    }.asCoroutineDispatcher()

    enum class Save { NEW, SAVED, UNSAVED, SAVING, FAILED, OFF }

    // Never point autosave at the previous session until it has actually loaded.
    val currentId = mutableStateOf<String?>(null)
    val currentName = mutableStateOf(prefs.getString("currentName", null) ?: "Untitled")
    /** Is what you hear on disk? Always true to the session, a second behind at most. */
    val saveState = mutableStateOf(Save.NEW)
    val savedAt = mutableLongStateOf(0L)
    /** Why the last save failed, in words ("" when it didn't). */
    val failure = mutableStateOf("")

    /** The PROJECTS page's list; null until it's read once. */
    val list = mutableStateOf<List<ProjectStore.Entry>?>(null)
    val deleted = mutableStateOf<List<ProjectStore.Entry>>(emptyList())
    val myTemplates = mutableStateOf<List<ProjectMeta>>(emptyList())
    /** The project just deleted (its UNDO), and the one just made or imported (the page selects it). */
    val justDeleted = mutableStateOf<ProjectMeta?>(null)
    val justMade = mutableStateOf<String?>(null)
    /** Something slow is running ("Reading the file"); null when nothing is. */
    val busy = mutableStateOf<String?>(null)
    /** Where the last SHARE put its file. */
    val lastFile = mutableStateOf<String?>(null)

    /** Leaving [name] would lose work, because it can't be saved. [go]: leave it anyway. */
    class Blocked(val name: String, val next: String, val go: () -> Unit)
    val blocked = mutableStateOf<Blocked?>(null)

    /** Something the player has to know (a damaged save, a missing sample): said once on any screen, and it stays on PROJECTS until OK. */
    val notice = mutableStateOf<String?>(null)
    internal fun tell(text: String) { notice.value = text; Info.toast("PROJECTS", text) }

    /** MainActivity opens the file picker (a second screen's window can't). */
    val importRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** The session at one moment: what would be saved, and which file each sampler track's audio is. */
    private class Live(val snap: ProjectFile, val sources: Map<Int, String>) {
        /** What counts as a change: not which track you're looking at, nor where a finger last left an XY pad. Those are saved with the next real one. */
        val core = snap.copy(focus = FocusDto(), fx = snap.fx?.copy(x = emptyList(), y = emptyList()))
        fun same(o: Live?) = o != null && core == o.core && sources == o.sources
    }
    private var saved: Live? = null              // what's on disk
    private var base: Live? = null               // a new session as it began
    private var seen: Live? = null
    private var changedAt = 0L; private var dirtySince = 0L; private var retryAt = 0L
    private var epoch = 0L                       // counts sessions: a save that ends after a switch belongs to the old one
    private var inFlight = 0
    private var pendingId: String? = null        // the folder a new session gets with its first save
    private var copyId: String? = null           // SAVE AS is being written: every save goes there, never over the original
    private var carry: Carry? = null             // fields a newer app put in this project
    private val copied = HashMap<String, String>()     // saver thread: samples already brought in, "<id>/<engine id>" → file
    private var lost: List<Int> = emptyList()          // tracks already said to have no audio left
    private var openGeneration = 0L
    private var opened = 0                             // projects opened since the app started
    private fun openTries() = OpenTries(prefs.getString("openTriesOf", null), prefs.getInt("openTries", 0))
    private var autosaveJob: Job? = null
    private var scratch = false

    private fun live(): Live {
        val src = HashMap<Int, String>()
        for (t in 0 until com.thorbox.model.TRACK_COUNT) if (app.trackKind(t) == TrackKind.SAMPLER) app.samplerFor(t).sourceUri?.let { src[t] = it.toString() }
        return Live(snapshot(currentName.value), src)
    }
    private fun clockNow() = android.os.SystemClock.elapsedRealtime()

    /** Is there anything here worth a project? A tempo or key you tried isn't; a sound, a kit or a mix you made is. */
    private fun worthSaving(l: Live): Boolean = !isEmptySession(l.snap) || (base?.let { b ->
        l.core.synths != b.core.synths || l.core.kits != b.core.kits || l.core.channels != b.core.channels || l.core.masterBus != b.core.masterBus ||
            l.core.duck != b.core.duck || l.core.samplers != b.core.samplers || l.core.tracks != b.core.tracks
    } ?: false)

    // ================= startup / autosave =================

    /** Reopen the last project (once per launch), unless opening it is what crashed the app the last two times. */
    fun restoreLastSession() {
        if (scratch) return
        scope.launch(saver) { runCatching { store.tidy(); templates.tidy() } }
        val id = prefs.getString("current", null) ?: run {
            settle(null)
            refreshList()
            // the very first launch opens the demo song, so there's music the moment the app starts
            if (!prefs.getBoolean("demoSeeded", false)) { prefs.edit().putBoolean("demoSeeded", true).apply(); openDemo(quiet = true) }
            return
        }
        if (openTries().tooMany(id)) {
            prefs.edit().putInt("openTries", 0).remove("current").apply()
            tell("The app closed twice while opening ${currentName.value}, so this is a new project. Yours is safe: SET, PROJECTS, then its VERSIONS.")
            currentName.value = defaultName(); settle(null); refreshList(); return
        }
        open(id, quiet = true)
    }

    /**
     * Scratch session (debug screenshot / demo tours): the current project is saved, then a blank
     * session runs with saving switched off, so nothing the tour does touches your projects. The
     * next launch reopens your project as usual.
     */
    fun enterScratch() {
        openGeneration++
        if (scratch) return
        flush(wait = false)
        scratch = true
        stopAutosave()
        epoch++
        app.applyProject(blank()) { null }
        saveState.value = Save.OFF
    }

    fun startAutosave() {
        if (scratch) return
        if (autosaveJob?.isActive == true) return
        autosaveJob = scope.launch {
            while (isActive) { delay(TICK_MS); tick() }
        }
    }
    fun stopAutosave() { autosaveJob?.cancel(); autosaveJob = null }

    private fun tick() {
        if (scratch || app.exporter.active.value) return
        val l = live()
        if (l.same(saved)) {
            seen = l; dirtySince = 0
            if (inFlight == 0) saveState.value = if (currentId.value == null) Save.NEW else Save.SAVED
            return
        }
        if (currentId.value == null && !worthSaving(l)) { saveState.value = Save.NEW; return }       // nothing made yet: no empty projects
        val now = clockNow()
        if (!l.same(seen)) { seen = l; changedAt = now }
        if (dirtySince == 0L) dirtySince = now
        if (inFlight > 0) return
        if (saveState.value == Save.FAILED) { if (now >= retryAt) begin(l); return }
        saveState.value = Save.UNSAVED
        if (now - changedAt >= AUTOSAVE_QUIET_MS || now - dirtySince >= AUTOSAVE_MAX_MS) begin(l)
    }

    private fun needsSaving(l: Live = live()) = !scratch && !l.same(saved) && (currentId.value != null || worthSaving(l))

    /**
     * Save now if there's anything to save. [wait]: the app is being left and may be killed at any moment, so hold on until it's
     * on disk ([FLUSH_WAIT_MS] at most; a long sample still finishes after that if the app lives).
     */
    fun flush(wait: Boolean) {
        if (scratch || app.exporter.active.value) return        // an export has soloed tracks and cut the song; it saved before it did
        val l = live()
        // leaving: which track you were on is worth writing too
        val w = if (needsSaving(l) || (wait && currentId.value != null && l.snap.copy(savedAt = 0) != saved?.snap)) begin(l) else null
        if (wait && w != null) runBlocking { withTimeoutOrNull(FLUSH_WAIT_MS) { w.join() } }
    }

    // ================= one save =================

    private class Source(val track: Int, val uri: Uri, val engineId: Int, val frames: Long, val rate: Int)
    /** [files]: each track's sample in the project. [lost]: tracks whose audio couldn't be found anywhere. */
    private class Written(val files: Map<Int, String>, val lost: List<Int>, val number: Int, val originals: Map<Int, String> = emptyMap())

    /** Send the session to the disk. Everything after the snapshot happens on the save thread, one save after another. */
    private fun begin(l0: Live, keep: Boolean = false, asId: String? = null, done: (Result<Written>) -> Unit = {}): Deferred<Result<Written>> {
        var l = l0
        if (asId == null && copyId == null && currentId.value == null && pendingId == null) freeName(l0.snap.name).let { n ->       // its first save: no two projects alike
            if (n != l0.snap.name) { currentName.value = n; l = Live(l0.snap.copy(name = n), l0.sources) }
        }
        val id = asId ?: copyId ?: currentId.value ?: pendingId ?: UUID.randomUUID().toString().take(13).also { pendingId = it }
        val mine = epoch
        val extras = carry
        val at = System.currentTimeMillis()
        val sources = l.sources.map { (t, u) -> app.samplerFor(t).let { Source(t, Uri.parse(u), it.originalId, it.originalFrames, it.info?.sampleRate ?: 0) } }
        // the samples that splits were made from: saved too, whatever their track plays right now
        val originals = app.stems.originals()
        val inUse = originals.values.mapNotNullTo(HashSet()) { u -> u.takeIf { it.scheme == "file" }?.lastPathSegment }
        inFlight++
        saveState.value = Save.SAVING
        val job = scope.async(saver) { runCatching { persist(id, l.snap.copy(savedAt = at), extras, sources, originals, keep, inUse) } }
        scope.launch {
            val r = job.await()
            inFlight--
            if (epoch == mine) finish(id, l, at, r, originals)
            done(r)
        }
        return job
    }

    private fun persist(id: String, snap: ProjectFile, extras: Carry?, sources: List<Source>, originals: Map<Int, Uri>, keep: Boolean, inUse: Set<String>): Written {
        val dir = store.samples(id)
        if (!dir.isDirectory && !dir.mkdirs()) throw java.io.IOException("can't make a folder")
        val files = HashMap<Int, String>(); val lost = ArrayList<Int>()
        for (s in sources) {
            val own = s.uri.path?.let(::File)?.takeIf { s.uri.scheme == "file" && it.parentFile?.canonicalPath == dir.canonicalPath && it.isFile }
            val before = copied["$id/${s.engineId}"]?.takeIf { s.engineId != 0 && File(dir, it).isFile }
            val name = own?.name ?: before ?: bringIn(s, dir)
            if (name == null) { lost += s.track; continue }
            files[s.track] = name
            if (s.engineId != 0) copied["$id/${s.engineId}"] = name
        }
        val first = HashMap<Int, String>()
        for ((t, u) in originals) {
            val own = u.path?.let(::File)?.takeIf { u.scheme == "file" && it.parentFile?.canonicalPath == dir.canonicalPath && it.isFile }
            val same = sources.firstOrNull { it.track == t && it.uri == u }?.let { files[t] }
            (own?.name ?: same ?: bringIn(Source(t, u, 0, 0, 0), dir))?.let { first[t] = it }
        }
        // a track whose sample is missing keeps its chops, and the name of the file it wants
        val p = snap.copy(samplers = snap.samplers.mapValues { (t, sd) ->
            sd.copy(file = files[t] ?: sd.file, stems = sd.stems?.let { x -> x.copy(original = first[t] ?: x.original) })
        })
        return Written(files, lost, store.save(id, p, extras, keep, inUse), first)
    }

    /** The sample's file copied into the project; or, when that's gone, its audio from the engine as a WAV. Null when neither works. */
    private fun bringIn(s: Source, dir: File): String? {
        val raw = (s.uri.lastPathSegment ?: "sample").substringAfterLast('/').substringAfterLast(':')
        val ext = raw.substringAfterLast('.', "").lowercase().takeIf { it.length in 2..5 && it.all { c -> c in 'a'..'z' || c in '0'..'9' } } ?: "wav"
        val base = raw.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9 _.-]"), "_").take(40).ifEmpty { "sample" }
        fun name(e: String) = "t${s.track + 1}-$base-${UUID.randomUUID().toString().take(8)}.$e"
        val fs = SafeFiles()
        val copy = File(dir, name(ext))
        try {
            // a sample of another project or a template never changes, so it can be shared instead of copied
            val file = s.uri.path?.let(::File)?.takeIf { s.uri.scheme == "file" && it.isFile }
            if (file != null && file.parentFile?.name == "samples" && file.canonicalPath.startsWith(ctx.filesDir.canonicalPath)) { fs.share(file, copy); return copy.name }
            val input = ctx.contentResolver.openInputStream(s.uri)
            if (input != null) { input.use { fs.copy(it, copy) }; return copy.name }
        } catch (e: Exception) {
            if (outOfRoom()) throw e
            Log.w(TAG, "track ${s.track + 1}: the sample's file can't be read any more, writing it from memory")
        }
        if (s.engineId == 0 || s.frames <= 0 || s.rate <= 0) return null
        val out = File(dir, name("wav"))
        fs.write(out) { os ->
            val n = 4096; val buf = FloatArray(n * 2); val l = FloatArray(n); val r = FloatArray(n)
            val w = WavWriter(object : java.io.FilterOutputStream(os) {            // SafeFiles closes the file itself, after forcing it out
                override fun write(b: ByteArray, off: Int, len: Int) = os.write(b, off, len)
                override fun close() = flush()
            }, s.rate, s.frames)
            var at = 0L
            while (at < s.frames) {
                val got = NativeEngine.readStereo(s.engineId, at, buf).toInt()
                if (got <= 0) throw java.io.IOException("the sample was unloaded")
                val c = minOf(got.toLong(), s.frames - at).toInt()
                for (i in 0 until c) { l[i] = buf[2 * i]; r[i] = buf[2 * i + 1] }
                w.write(l, r, c); at += c
            }
            w.close()
        }
        return out.name
    }

    private fun finish(id: String, l: Live, at: Long, r: Result<Written>, originals: Map<Int, Uri>) {
        r.onSuccess { w ->
            // later saves see the project's own copies and don't copy again
            for ((t, file) in w.files) {
                val sm = app.samplerFor(t)
                if (sm.sourceUri?.toString() == l.sources[t]) {
                    val now = Uri.fromFile(File(store.samples(id), file))
                    sm.sourceUri?.let { app.stems.moved(t, it, now) }          // the same sample at a new address: its split still counts
                    sm.sourceUri = now
                }
            }
            for ((t, file) in w.originals) originals[t]?.let { app.stems.originalMoved(t, it, Uri.fromFile(File(store.samples(id), file))) }
            saved = Live(l.snap.copy(savedAt = 0), l.sources.mapValues { (t, u) -> w.files[t]?.let { Uri.fromFile(File(store.samples(id), it)).toString() } ?: u })
            dirtySince = 0; failure.value = ""; blocked.value = null
            currentId.value = id; pendingId = null
            savedAt.longValue = at
            prefs.edit().putString("current", id).putString("currentName", l.snap.name).apply()
            saveState.value = if (inFlight > 0) Save.SAVING else Save.SAVED
            if (w.lost.isNotEmpty() && w.lost != lost) tell("The sample on track ${w.lost.joinToString(", ") { "${it + 1}" }} is gone from the device, so only its chops are saved. Load it there again to get it back.")
            lost = w.lost
            refreshList()
        }.onFailure {
            Log.e(TAG, "save failed", it)
            val first = failure.value.isEmpty()
            failure.value = why(it)
            saveState.value = Save.FAILED
            retryAt = clockNow() + RETRY_MS
            // said once, never in the way; the SET key stays red and it keeps trying
            if (first) Info.toast("NOT SAVED", "${failure.value} It keeps trying.")
        }
    }

    private fun outOfRoom() = ctx.filesDir.usableSpace < 8L * 1024 * 1024
    private fun why(e: Throwable): String = when {
        e is ProjectStore.Newer -> "A newer version of the app saved this project. Update the app to change it."
        e is ProjectZip.Refused -> e.message.orEmpty().replaceFirstChar { it.uppercase() } + "."
        outOfRoom() || e.message?.contains("ENOSPC") == true || e.message?.contains("No space") == true -> "This device's storage is full. Free some space."
        else -> "The storage gave an error."
    }

    // ================= user actions =================

    /** SAVE: now, whatever autosave is up to. */
    fun save() { if (off()) return; begin(live()) }

    /** KEEP VERSION: the project as it is now, kept as v1, v2 … for good. Playing goes on. */
    fun keepVersion() {
        if (off()) return
        val l = live()
        if (currentId.value == null && !worthSaving(l)) { Info.toast("KEEP VERSION", "Nothing to keep yet. Make something first."); return }
        begin(l, keep = true) { r ->
            r.onSuccess { Info.toast("V${it.number} KEPT", "${l.snap.name}, as it was just now. Get it back in SET, PROJECTS.") }
            r.onFailure { Info.toast("NOT KEPT", why(it)) }
        }
    }

    /** SAVE AS: this session as a new project; the old one stays as it was last saved. */
    fun saveAs(name: String) {
        if (off()) return
        val before = currentName.value
        val n = freeName(name)
        val id = UUID.randomUUID().toString().take(13)
        currentName.value = n
        copyId = id
        begin(live(), asId = id) { r ->
            if (copyId == id) copyId = null
            r.onSuccess { justMade.value = id; Info.toast("SAVED AS", "You're in $n now.") }
            r.onFailure { currentName.value = before }
        }
    }
    private fun off(): Boolean { if (scratch) Info.toast("NOT SAVED", "This is a demo tour. Nothing in it is saved."); return scratch }

    /** Do [go] once the present project is safely on disk. If it can't be saved, stay, and ask ([blocked]). */
    private fun leave(next: String, go: suspend () -> Unit) {
        val generation = ++openGeneration
        blocked.value = null
        scope.launch {
            var tries = 0
            while (needsSaving()) {
                val r = begin(live()).await()
                if (generation != openGeneration) return@launch
                if (r.isFailure || ++tries >= 3) {
                    if (r.isFailure) { blocked.value = Blocked(currentName.value, next) { blocked.value = null; openGeneration++; scope.launch { go() } }
                        app.settingsTab.intValue = 0; app.showSettings.value = true          // where the choice is
                        return@launch }
                    break
                }
                kotlinx.coroutines.yield()                    // let finish() note what's saved
            }
            go()
        }
    }
    fun stay() { blocked.value = null; openGeneration++ }
    /** TRY AGAIN, under a save that failed. */
    fun retry() { if (!scratch) begin(live()) }

    /** The session just changed as a whole: start counting changes from here. */
    private fun settle(id: String?, unknown: Carry? = null) {
        val l = live()
        base = l; seen = l; dirtySince = 0; retryAt = 0; failure.value = ""
        carry = unknown; pendingId = null; copyId = null; lost = emptyList(); currentId.value = id
        saved = l
        saveState.value = if (id == null) Save.NEW else Save.SAVED
    }
    /** AppState: track [t]'s sample has landed after opening, pads and all. The same project, so not a change. */
    fun restored(t: Int) {
        val s = saved ?: return
        val now = live()
        if (s.sources[t] == null || s.sources[t] != now.sources[t]) return
        fun with(l: Live) = Live(l.snap.copy(samplers = now.snap.samplers[t]?.let { l.snap.samplers + (t to it) } ?: l.snap.samplers), l.sources)
        saved = with(s); base = base?.let(::with)
    }

    /**
     * The demo song ([com.thorbox.model.DemoSong], 8 tracks of boom bap) as a new project. The current one is
     * saved first. It isn't written to PROJECTS until you change something, so opening it again adds nothing.
     */
    fun openDemo(quiet: Boolean = false, then: (() -> Unit)? = null) = leave("the demo song") {
        val generation = openGeneration
        val brk = withContext(Dispatchers.IO) { runCatching { com.thorbox.app.sampler.DemoBreak.write(ctx.cacheDir) }.getOrNull() }
        // the VOX kits the song uses: unpacked from the app, and their pads' regions filled in
        val kits = com.thorbox.app.sampler.VoxKits.all.associateBy { it.fileName }
        val song = withContext(Dispatchers.Default) { com.thorbox.model.DemoSong.project() }   // pure data: off the main thread at first launch
        val voxFiles = withContext(Dispatchers.IO) {
            song.samplers.values.mapNotNull { sd -> kits[sd.file] }.distinct().mapNotNull { k -> app.voxFile(k)?.let { k.fileName to it } }.toMap()
        }
        if (generation != openGeneration) return@leave
        val p = song.copy(samplers = song.samplers.mapValues { (_, sd) ->
            kits[sd.file]?.takeIf { sd.regions.isEmpty() }?.let { k -> sd.copy(regions = k.regions.toList()) } ?: sd
        })
        startNew(p, quiet = true) { name -> if (name == com.thorbox.model.DemoSong.BREAK_FILE) brk else voxFiles[name] }
        if (!quiet) app.postInfo("DEMO SONG", "${p.name}: 8 tracks of boom bap at ${p.transport.bpm.toInt()} BPM. Press PLAY. It saves as a project once you change something.")
        if (then != null) {
            delay(2500)
            if (generation == openGeneration) then()
        }
    }

    /** NEW: blank, one of the built-in starting points, or one of yours. The current project is saved first. */
    fun newProject() = leave("a new project") { startNew(blank()) { null } }
    /** [then]: runs once the new project is open (never if it couldn't be, or you stayed). */
    fun newFrom(t: ProjectTemplates.Template, then: () -> Unit = {}) = leave("a new project") { if (startNew(ProjectTemplates.project(t, defaultName())) { null }) then() }
    fun newFromMine(id: String) = leave("a new project") {
        when (val o = withContext(saver) { templates.open(id) }) {
            is ProjectStore.Opened.Ok -> startNew(o.project.copy(name = defaultName()), o.carry) { templates.sample(id, it) }
            else -> tell("That template can't be read any more. Save it again from a project.")
        }
    }
    private fun startNew(p: ProjectFile, extras: Carry? = null, quiet: Boolean = false, file: (String) -> File?): Boolean {
        epoch++
        runCatching { app.applyProject(p, file) }.onFailure { failedOpen(p.name, it); return false }
        currentName.value = p.name
        settle(null, extras)
        prefs.edit().remove("current").putString("currentName", p.name).apply()
        if (!quiet) Info.toast("NEW PROJECT", "It saves itself as soon as you make something.")
        return true
    }

    @android.annotation.SuppressLint("ApplySharedPref")   // the crash guard below must be on disk first
    fun open(id: String, quiet: Boolean = false) = leave(nameOf(id)) {
        val generation = openGeneration
        val o = withContext(saver) { store.open(id) }
        if (generation != openGeneration) return@leave
        when (o) {
            is ProjectStore.Opened.NewerApp -> { tell("${nameOf(id)} was saved by a newer version of the app. Update the app to open it. The project is untouched."); if (quiet) startNew(blank(), quiet = true) { null } }
            ProjectStore.Opened.Lost -> { tell("${nameOf(id)} can't be read, and there's no older version of it on this device."); if (quiet) startNew(blank(), quiet = true) { null } }
            is ProjectStore.Opened.Ok -> {
                val p = o.project
                // counted until the project has been open a while. commit(), not apply(): it must be on disk
                // before applyProject runs, or a crash while opening would leave no trace to skip it next launch.
                val opening = ++opened
                openTries().opening(id, first = opening == 1).let { prefs.edit().putInt("openTries", it.count).putString("openTriesOf", it.id).commit() }
                epoch++
                val missing = try { app.applyProject(p) { store.sample(id, it) } } catch (e: Exception) { failedOpen(p.name, e); return@leave }
                currentName.value = p.name
                settle(id, o.carry)
                savedAt.longValue = p.savedAt
                prefs.edit().putString("current", id).putString("currentName", p.name).apply()
                scope.launch { delay(OPEN_SAFE_MS); if (opening == opened) prefs.edit().putInt("openTries", 0).apply() }
                val latched = p.fx?.latched.orEmpty().size
                when {
                    o.from != null -> tell("The last save of ${p.name} was damaged. This is the one from ${whenSaved(o.from)}.")
                    missing.isNotEmpty() -> tell("Missing sample: ${missing.joinToString(", ") { t -> (p.samplers[t]?.sampleName ?: "a sample") + " on track ${t + 1}" }}. Load it there again and its chops come back. The rest is as you left it.")
                    !quiet -> Info.toast("OPENED", p.name + if (latched > 0) ". $latched latched effect${if (latched > 1) "s are" else " is"} on, as you left ${if (latched > 1) "them" else "it"}." else "")
                }
                refreshList()
            }
        }
    }

    private fun failedOpen(name: String, cause: Throwable) {
        // applyProject may already have replaced tracks: what's on screen belongs to no project now.
        Log.e(TAG, "Applying project failed", cause)
        currentName.value = "Recovered session"
        settle(null)
        prefs.edit().putInt("openTries", 0).remove("current").remove("currentName").apply()
        tell("$name only opened in part. It's untouched on this device. Anything you save from here is a separate project.")
        refreshList()
    }

    // ================= the list =================

    private fun nameOf(id: String) = list.value?.firstOrNull { it.meta.id == id }?.meta?.name ?: currentName.value
    private fun names() = list.value.orEmpty().map { it.meta.name }
    private fun freeName(wanted: String) = ProjectStore.freeName(wanted, names())

    fun refreshList() {
        scope.launch {
            val r = withContext(saver) { runCatching { Triple(store.list(), store.deleted(), templates.list().map { it.meta }) }.getOrNull() } ?: return@launch
            list.value = r.first; deleted.value = r.second.sortedByDescending { it.deletedAt }; myTemplates.value = r.third.sortedBy { it.name.lowercase() }
        }
    }

    /** Run [work] on the save thread, then [done] here; say what went wrong as "Couldn't [action]". */
    private fun <T> onDisk(action: String, work: () -> T, done: (T) -> Unit = {}) {
        scope.launch {
            val r = withContext(saver) { runCatching(work) }
            r.onSuccess(done).onFailure { Log.e(TAG, "$action failed", it); tell("Couldn't $action. ${why(it)}") }
            refreshList()
        }
    }

    fun rename(id: String, name: String) {
        val n = ProjectClean.name(name)
        if (name.isBlank() || n == nameOf(id)) return
        val free = ProjectStore.freeName(n, list.value.orEmpty().filter { it.meta.id != id }.map { it.meta.name })
        if (id == currentId.value) { currentName.value = free; begin(live()) }
        else onDisk("rename it", { store.rename(id, free) })
    }
    fun renameCurrent(name: String) { currentId.value?.let { rename(it, name) } ?: run { if (name.isNotBlank()) currentName.value = freeName(name) } }

    fun duplicate(id: String) { val n = freeName(nameOf(id) + " copy"); withCurrentSaved(id) { onDisk("copy it", { store.duplicate(id, n) }) { justMade.value = it } } }
    fun star(id: String, on: Boolean) = onDisk("star it", { store.star(id, on) })

    /** [id] as it is now, not as it was at the last autosave. */
    private fun withCurrentSaved(id: String, then: () -> Unit) {
        if (id != currentId.value || !needsSaving()) { then(); return }
        begin(live()) { r -> if (r.isSuccess) then() else tell("Couldn't save ${currentName.value} first. ${failure.value}") }
    }

    /** Out of the list, with UNDO; really gone after [ProjectStore.TRASH_DAYS] days. The current project can't be deleted. */
    fun delete(id: String) {
        if (id == currentId.value) return
        val m = list.value.orEmpty().firstOrNull { it.meta.id == id }?.meta ?: return
        onDisk("delete it", { store.delete(id) }) { justDeleted.value = m }
    }
    fun undelete(id: String) = onDisk("bring it back", { store.undelete(id) }) { justDeleted.value = null; justMade.value = id }
    /** Gone for good (from the deleted list). */
    fun purge(id: String) = onDisk("delete it", { store.purge(id) }) { if (justDeleted.value?.id == id) justDeleted.value = null }

    // ---- versions ----
    fun versions(id: String, done: (List<ProjectStore.Version>) -> Unit) {
        scope.launch { done(withContext(saver) { runCatching { store.versions(id) }.getOrDefault(emptyList()) }) }
    }
    /** Go back to [version]. The project as it is now is kept as a version too, so this can be taken back the same way. */
    fun restoreVersion(id: String, version: String) {
        val back = {
            scope.launch {
                val r = withContext(saver) { runCatching { store.restore(id, version) } }
                r.onFailure { tell("Couldn't go back to that version. ${why(it)}") }
                if (r.isSuccess) { if (currentId.value == id) saved = live(); open(id) }          // on disk already: don't save the session over it
            }
        }
        if (currentId.value == id && needsSaving()) withCurrentSaved(id) { back() } else back()
    }
    fun versionToProject(id: String, version: String) { val n = freeName(nameOf(id)); onDisk("copy that version", { store.duplicate(id, n, version) }) { justMade.value = it } }

    // ---- templates ----
    fun saveAsTemplate(id: String) {
        val n = ProjectStore.freeName(nameOf(id), myTemplates.value.map { it.name })
        withCurrentSaved(id) { onDisk("save the template", { store.duplicate(id, n, into = templates) }) { Info.toast("TEMPLATE SAVED", "$n is under NEW now.") } }
    }
    fun deleteTemplate(id: String) = onDisk("delete the template", { templates.delete(id) })

    // ================= share and import =================

    /** SHARE: the project and its samples as one file in Downloads, then Android's share sheet. */
    fun share(id: String) = withCurrentSaved(id) {
        toDownloads(nameOf(id)) { out ->
            onSaver { store.pin(id) }.use { pin ->
                when (val o = pin.opened) {
                    is ProjectStore.Opened.Ok -> ProjectZip.exportProject(o.project, { store.pinnedSample(id, it) }, out)
                    is ProjectStore.Opened.NewerApp -> throw ProjectStore.Newer(o.format)
                    ProjectStore.Opened.Lost -> throw ProjectZip.Refused("the project can't be read")
                }
            }
        }
    }
    /** From a background thread: [work] on the save thread, where the stores belong, and wait for it. Never from the main thread. */
    private fun <T> onSaver(work: () -> T): T = runBlocking { withContext(saver) { work() } }
    /** SHARE MY SOUNDS: every synth sound and drum kit you saved, as one file. */
    fun shareSounds() {
        val s = app.presets.userSynth.value; val k = app.presets.userKits.value
        if (s.isEmpty() && k.isEmpty()) { Info.toast("NO SOUNDS OF YOURS YET", "Save a synth sound or a drum kit first."); return }
        toDownloads("My sounds") { ProjectZip.exportSounds(s, k, it) }
    }

    /**
     * BACK UP: every project with its samples and kept versions, your templates and your sounds, in one file. For a new
     * device, or before the app is uninstalled (which deletes them). IMPORT brings back what isn't there.
     */
    fun backUp() {
        if (off()) return
        val go = {
            var r: ProjectZip.Report? = null
            val s = app.presets.userSynth.value; val k = app.presets.userKits.value
            val day = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
            toDownloads("Backup $day", done = {
                r?.let { b -> lastBackup = b
                    val gaps = b.problems()
                    if (gaps != null) tell("The backup is made: ${b.made()}. $gaps") else Info.toast("BACKED UP", "Everything: ${b.made()}.") }
            }) { r = ProjectZip.exportBackup(store, templates, s, k, it) { look -> onSaver(look) } }
        }
        if (needsSaving()) begin(live()) { r -> if (r.isSuccess) go() else tell("Couldn't save ${currentName.value} first. ${failure.value}") } else go()
    }
    internal var lastBackup: ProjectZip.Report? = null

    private fun toDownloads(name: String, done: () -> Unit = {}, write: (java.io.OutputStream) -> Unit) {
        if (busy.value != null) return
        busy.value = "Making the file"; lastFile.value = null
        scope.launch {
            val file = name.replace(Regex("[^\\p{L}\\p{N} ._-]"), "_").trim(' ', '.').ifEmpty { "Project" } + ProjectZip.EXT
            val r = withContext(Dispatchers.IO) {
                val cr = ctx.contentResolver
                var uri: Uri? = null
                runCatching {
                    val v = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, file); put(MediaStore.Downloads.MIME_TYPE, ProjectZip.MIME)
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Clamshell Beats"); put(MediaStore.Downloads.IS_PENDING, 1)
                    }
                    val u = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: throw java.io.IOException("can't make a file")
                    uri = u
                    (cr.openOutputStream(u) ?: throw java.io.IOException("can't write the file")).use(write)
                    v.clear(); v.put(MediaStore.Downloads.IS_PENDING, 0); cr.update(u, v, null, null)
                    u
                }.onFailure { uri?.let { u -> runCatching { cr.delete(u, null, null) } } }          // no half files left in Downloads
            }
            busy.value = null
            r.onFailure { Log.e(TAG, "share failed", it); tell("Couldn't make the file. ${why(it)}") }
            r.onSuccess { uri ->
                lastFile.value = "Downloads/Clamshell Beats/$file"; lastUri = uri
                done()
                val send = Intent(Intent.ACTION_SEND).setType(ProjectZip.MIME).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                send.clipData = android.content.ClipData.newRawUri(file, uri)
                if (!quietShare) runCatching { ctx.startActivity(Intent.createChooser(send, "Share $file").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
            }
        }
    }
    /** CI: make the file but don't open the share sheet. */
    internal var quietShare = false
    internal var lastUri: Uri? = null

    fun requestImport() { importRequests.tryEmit(Unit) }

    /** IMPORT: a .clamshell.zip from anywhere. It joins the list; what you're playing isn't touched. */
    fun import(uri: Uri) {
        if (busy.value != null) return
        busy.value = "Reading the file"
        val taken = names()
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    fun file() = ctx.contentResolver.openInputStream(uri) ?: throw ProjectZip.Refused("it can't be opened")
                    if (file().use(ProjectZip::isBackup)) return@runCatching file().use { ProjectZip.importBackup(it, store, templates, free = { ctx.filesDir.usableSpace - 64L * 1024 * 1024 }) { look -> onSaver(look) } }
                    file().use {
                        ProjectZip.import(it, store, free = ctx.filesDir.usableSpace - 64L * 1024 * 1024, rename = { n -> ProjectStore.freeName(n, taken) })
                    }
                }
            }
            busy.value = null
            r.onFailure { Log.e(TAG, "import failed", it); tell("That file wasn't imported. ${why(it)}") }
            r.onSuccess { i ->
                when (i) {
                    is ProjectZip.Report -> {
                        val added = i.bank?.let { b -> app.presets.addAll(b.synths, b.kits) } ?: 0
                        lastBackup = i; tell(i.cameBack(added))
                    }
                    is ProjectZip.Imported.Project -> { justMade.value = i.id
                        if (i.missing > 0) tell("${i.name} is imported, but ${i.missing} of its samples weren't in the file. Their tracks keep their chops.")
                        else Info.toast("IMPORTED", "${i.name} is in PROJECTS.") }
                    is ProjectZip.Imported.Sounds -> {
                        val added = app.presets.addAll(i.synths, i.kits)
                        Info.toast("IMPORTED", if (added == 0) "Nothing new: you have these sounds already." else "$added new sound${if (added == 1) "" else "s"}. Find ${if (added == 1) "it" else "them"} under YOURS.")
                    }
                }
            }
            refreshList()
        }
    }

    // ================= snapshot ⇄ session =================

    /** The live session as a ProjectFile (sampler files are filled in by [persist]). Main thread. */
    fun snapshot(name: String): ProjectFile {
        val g = app.groove
        val gv = g.groove.value; val sc = g.scale.value
        val tracks = app.tracks.value
        val samplers = HashMap<Int, SamplerDto>()
        val synths = HashMap<Int, com.thorbox.model.SynthPatch>()
        val kits = HashMap<Int, com.thorbox.model.DrumKit>()
        tracks.forEachIndexed { t, info ->
            when (info.kind) {
                TrackKind.SYNTH -> synths[t] = app.sounds.patchBeforePreview(t) ?: app.synthPatchFor(t)
                TrackKind.DRUMS -> kits[t] = app.drumsFor(t).kit.value
                TrackKind.SAMPLER -> {
                    val sm = app.samplerFor(t)
                    sm.restoring?.let { samplers[t] = it; return@forEachIndexed }
                    if (sm.originalId == 0 && sm.sourceUri == null) return@forEachIndexed
                    samplers[t] = SamplerDto(
                        file = null, sampleName = sm.info?.name,
                        regions = sm.regions.value.flatMap { listOf(it.start, it.end) },
                        pads = sm.pads.value.map {
                            PadDto(it.pitch, it.fine, it.mode.name, it.gainDb, it.warp, it.pan, it.attackMs, it.decayMs, it.releaseMs,
                                it.cutoff, it.reso, it.reverse, it.muteGroup, it.muteA, it.muteB, it.poly, it.velSens,
                                it.loopStart, it.loopEnd, it.loopXfade, it.loopDir.name, it.latch, it.loopTail, it.formant, it.mute, it.slice, it.speed)
                        },
                        chopMode = sm.chopMode.value.name, sensitivity = sm.sensitivity.floatValue, equalCount = sm.equalCount.intValue,
                        keyMatch = sm.keyMatch.value, bpmSync = sm.bpmSync, stretch = sm.stretch.value.name, fitBars = sm.fitBars.intValue,
                        chokeAll = sm.chokeAll.value, transpose = sm.transpose.intValue, algo = sm.algo.value.name, keysPad = sm.keysPad.intValue,
                        info = sm.info?.let { com.thorbox.model.SampleInfoDto(it.key?.root?.name, (it.key?.mode ?: com.thorbox.model.ScaleMode.MINOR).name, it.keyConfidence, it.bpm, it.bpmConfidence) },
                        origin = app.sampleSource.getOrElse(t) { 0 }, keyMatchByLock = sm.keyMatchByLock, stems = app.stems.dto(t),
                        shift = sm.shift.intValue, detune = sm.detune.intValue, speed = sm.speed.floatValue, link = sm.link.value, runOn = sm.runOn.value)
                }
                TrackKind.EMPTY -> Unit
            }
        }
        return ProjectFile(
            name = name,
            transport = TransportDto(gv.bpm, gv.swing, gv.swing16, gv.quantize, gv.repeatRate.name, gv.metronome),
            scale = ScaleDto(sc.root.name, sc.mode.name, sc.followSample, app.keyLock.value, app.lockAll.value),
            masterDb = g.masterDb.floatValue,
            masterBus = g.masterBus.value.toDto(),
            tracks = tracks,
            clips = g.clips.value,
            channels = g.channels.value.map { ChannelDto(it.name, it.volumeDb, it.pan, it.mute, it.solo, it.scSource, it.scAmount, it.eq.toDto()) },
            feels = g.feels.value.map { FeelDto(it.template.name, it.amount) },
            automation = g.auto.lanes.value.mapValues { (_, pts) -> pts.map { AutoPointDto(it.tick, it.value) } },
            synths = synths, kits = kits, samplers = samplers,
            focus = FocusDto(app.samplerTrack.intValue, app.synthTrack.intValue, app.drumTrack.intValue, g.seqTrack.intValue),
            duck = g.duck.value,
            patterns = g.patternSlots(), currentPattern = g.patternIdx.intValue,
            song = g.song.value, songMode = g.songMode.value, songLoop = g.songLoop.value,
            fxTargets = g.fxTarget.value.toList(),
            scratch = com.thorbox.model.ScratchDto(g.scratchTrack.intValue, g.scratchSource.intValue, g.scratchCurve.intValue >= com.thorbox.app.groove.ScratchMixer.SHARP, g.scratchReverse.value,
                g.scratchFaderPos.floatValue, g.scratchCueNow.value, g.scratchAuto.intValue, g.scratchCurve.intValue, g.scratchTorque.intValue),
            chords = app.chords.toDto(),
            live = app.stage.toDto(),
            fx = com.thorbox.model.FxDto((0 until com.thorbox.engine.NativeEngine.Fx.COUNT).filter { g.fxLatched.intValue and (1 shl it) != 0 }, g.fxX.toList(), g.fxY.toList(), g.fxXyMode.value),
            keysDeck = com.thorbox.model.KeysDeckDto(app.keyOctave.intValue, app.chordMode.value),
        )
    }

    private fun blank() = ProjectFile(
        name = defaultName(),
        tracks = listOf(
            com.thorbox.model.TrackInfo(TrackKind.SAMPLER, "SAMPLER"), com.thorbox.model.TrackInfo(TrackKind.SYNTH, "SYNTH"),
            com.thorbox.model.TrackInfo(TrackKind.DRUMS, "DRUMS"),
        ),
        transport = app.startDefaults()?.let { TransportDto(bpm = it.bpm, swing = it.swing, metronome = it.click) } ?: TransportDto(),
        scale = app.startDefaults()?.let { ScaleDto(it.root.name, it.mode.name, it.follow) } ?: ScaleDto(),
        kits = mapOf(2 to com.thorbox.model.DrumKit(name = "808", voices = com.thorbox.model.FactoryPresets.kits.first().kit.voices)),
    )

    private fun defaultName() = freeName("Beat " + SimpleDateFormat("MMM d", Locale.US).format(Date()))

    /** A short fingerprint of everything a save holds, for the smoke test: the same before a kill and after reopening. */
    internal fun fingerprint(): String {
        val l = live()
        val files = l.sources.mapValues { it.value.substringAfterLast('/') }
        val crc = java.util.zip.CRC32().apply { update((ProjectCodec.encode(l.core.copy(savedAt = 0)) + files.toSortedMap()).toByteArray()) }
        return "${crc.value.toString(16)} id=${currentId.value} state=${saveState.value} name=${currentName.value}"
    }

    companion object {
        private const val TAG = "ClamshellProjects"
        private const val TICK_MS = 1000L
        const val AUTOSAVE_QUIET_MS = 2000L
        const val AUTOSAVE_MAX_MS = 15_000L
        private const val RETRY_MS = 20_000L
        private const val FLUSH_WAIT_MS = 1500L
        private const val OPEN_SAFE_MS = 8000L

        /** "10:42" today, "Dec 3, 10:42" before that. */
        fun whenSaved(t: Long, now: Long = System.currentTimeMillis()): String {
            val day = SimpleDateFormat("yyyyMMdd", Locale.US)
            return SimpleDateFormat(if (day.format(Date(t)) == day.format(Date(now))) "HH:mm" else "MMM d, HH:mm", Locale.US).format(Date(t))
        }
    }
}
