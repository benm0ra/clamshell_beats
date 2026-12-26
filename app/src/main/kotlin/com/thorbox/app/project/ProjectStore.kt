// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.project

import com.thorbox.model.Carry
import com.thorbox.model.ProjectClean
import com.thorbox.model.ProjectCodec
import com.thorbox.model.ProjectDigest
import com.thorbox.model.ProjectFile
import com.thorbox.model.ProjectMeta
import com.thorbox.model.ProjectRead
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * Projects on disk (plain java.io, no Android, so the tests can crash it anywhere):
 *
 *   <root>/<id>/project.json     the project as last saved
 *   <root>/<id>/previous.json    the save before that
 *   <root>/<id>/meta.json        what its card shows (can always be worked out again from project.json)
 *   <root>/<id>/samples/…        every sample any of its versions uses, once
 *   <root>/<id>/versions/…       older versions: <time>-auto.json, and <time>-v<n>.json for the ones the player kept
 *   <root>/<id>/star             there = a favourite
 *   <root>/<id>/origin           came from a backup: which project it was there and when that was saved ("<id> <time>")
 *   <trash>/<id>/…               deleted, kept for [TRASH_DAYS] days
 *
 * Versions name samples, they don't hold copies, so ten versions of a beat cost ten small text files. A sample goes
 * only when nothing names it any more, and if any version can't be read, nothing goes at all.
 *
 * Not thread-safe: ProjectManager runs every call on its one save thread. Two things may happen elsewhere: reading the
 * samples of a [pin], and [createFrom], which works in a folder of its own until the last move.
 */
class ProjectStore(val root: File, private val trash: File, private val fs: SafeFiles = SafeFiles(), private val now: () -> Long = System::currentTimeMillis) {
    class Newer(val format: Int) : IOException("made by a newer version")

    sealed interface Opened {
        /** [from]: null when the last save opened; else the time of the older version that had to stand in for it. */
        class Ok(val project: ProjectFile, val carry: Carry?, val from: Long?) : Opened
        class NewerApp(val format: Int) : Opened
        data object Lost : Opened
    }

    /** One older version of a project. [number]: the kept ones count v1, v2 …; 0 = an automatic one. */
    class Version(val file: String, val time: Long, val number: Int, val meta: ProjectMeta?)

    /** A project in the list. [problem]: why it can't be opened normally ("" when it can). */
    data class Entry(val meta: ProjectMeta, val starred: Boolean = false, val kept: Int = 0, val newer: Boolean = false, val damaged: Boolean = false, val deletedAt: Long = 0)

    fun dir(id: String): File { require(safeId(id)) { "bad project id" }; return File(root, id) }
    fun samples(id: String) = File(dir(id), "samples")
    fun exists(id: String) = safeId(id) && File(root, id).isDirectory
    fun sample(id: String, name: String): File? = name.takeIf(ProjectClean::safeFile)?.let { File(samples(id), it) }?.takeIf { it.isFile }
    fun newId(): String { while (true) { val id = UUID.randomUUID().toString().take(13); if (!File(root, id).exists() && !File(trash, id).exists()) return id } }

    // ================= save =================

    /**
     * Save [p] as project [id]. Its samples must be in [samples] already. The save it replaces becomes previous.json and,
     * if the last automatic version is over [VERSION_EVERY_MS] old, a version. [keep]: also keep this one as v<n>, for good.
     * [inUse]: sample files something live still points at (a stem's original). Returns the number it was kept under, or 0.
     */
    fun save(id: String, p: ProjectFile, carry: Carry? = null, keep: Boolean = false, inUse: Set<String> = emptySet()): Int {
        val d = dir(id)
        val main = File(d, MAIN)
        val text = ProjectCodec.encodeFile(p, carry)
        if (main.isFile) {
            val old = runCatching { main.readText() }.getOrNull()
            when (val r = old?.let(ProjectCodec::read)) {
                is ProjectRead.Newer -> throw Newer(r.format)         // never write over what this app can't read
                is ProjectRead.Ok -> {
                    shelve(d, old, r.project.savedAt)
                    fs.write(File(d, PREVIOUS), old)
                }
                // something harmed the last save: keep it for a rescue, and leave previous.json (the good one) alone
                else -> if (old != null) fs.write(File(d, "damaged-${now()}.json"), old)
            }
        }
        fs.write(main, text)
        // from here on the project is saved: a failure below only costs tidiness
        runCatching { fs.write(File(d, META), ProjectCodec.encodeMeta(ProjectDigest.meta(id, p))) }.onFailure { if (it !is IOException) throw it }
        val number = if (keep) keepText(d, text, p.savedAt) else 0
        runCatching { rotate(d); sweep(id, inUse, p) }.onFailure { if (it !is IOException) throw it }
        return number
    }

    private fun shelve(d: File, text: String, savedAt: Long, force: Boolean = false) {
        val at = if (savedAt > 0) savedAt else now()
        val last = files(d).filter { it.number == 0 }.maxOfOrNull { it.time }
        if (!force && last != null && at - last in 0 until VERSION_EVERY_MS) return
        val f = File(versionsDir(d), "$at-auto.json")
        if (!f.exists()) fs.write(f, text)
    }

    private fun keepText(d: File, text: String, savedAt: Long): Int {
        val all = files(d)
        val n = (all.maxOfOrNull { it.number } ?: 0) + 1
        fs.write(File(versionsDir(d), "$savedAt-v$n.json"), text)
        return n
    }

    // ================= open =================

    /**
     * The project as last saved; or, if that file is harmed or gone, the newest one that isn't. A file from a newer app is
     * never skipped over for an older version: that would quietly throw away what the newer app did.
     */
    fun open(id: String): Opened {
        if (!exists(id)) return Opened.Lost
        val d = dir(id)
        var fallback: ProjectFile? = null
        when (val r = read(File(d, MAIN))) {
            is ProjectRead.Ok -> return Opened.Ok(r.project, r.carry, null)
            is ProjectRead.Newer -> return Opened.NewerApp(r.format)
            is ProjectRead.Damaged -> fallback = r.project
            null -> Unit
        }
        val older = listOf(File(d, "$MAIN${SafeFiles.TMP}"), File(d, PREVIOUS)) + files(d).sortedByDescending { it.time }.map { File(versionsDir(d), it.file) }
        for (f in older) (read(f) as? ProjectRead.Ok)?.let { return Opened.Ok(it.project, it.carry, it.project.savedAt.takeIf { t -> t > 0 } ?: f.lastModified()) }
        // only the checksum is wrong and nothing older is left: better most of a beat than none
        return fallback?.let { Opened.Ok(it, null, it.savedAt) } ?: Opened.Lost
    }

    /** Project files read back so far (the tests look: a save mustn't read every version). */
    internal var reads = 0; private set
    private fun read(f: File): ProjectRead? = if (!f.isFile || f.length() > MAX_JSON) null else runCatching { reads++; ProjectCodec.read(f.readText()) }.getOrNull()

    // ================= versions =================

    private class VFile(val file: String, val time: Long, val number: Int)
    private fun versionsDir(d: File) = File(d, "versions")
    private fun files(d: File): List<VFile> = (versionsDir(d).list() ?: emptyArray()).mapNotNull { n ->
        VERSION.matchEntire(n)?.let { m -> VFile(n, m.groupValues[1].toLongOrNull() ?: return@mapNotNull null, m.groupValues[3].toIntOrNull() ?: 0) }
    }

    /** Older versions, newest first. */
    fun versions(id: String): List<Version> {
        val d = dir(id)
        return files(d).sortedWith(compareByDescending<VFile> { it.time }.thenByDescending { it.number }).map { v ->
            Version(v.file, v.time, v.number, (read(File(versionsDir(d), v.file)) as? ProjectRead.Ok)?.let { ProjectDigest.meta(id, it.project) })
        }
    }

    /** Make [version] the project again. What it was until now becomes a version first, so this can be taken back. */
    fun restore(id: String, version: String) {
        val d = dir(id)
        val text = versionText(id, version)
        val main = File(d, MAIN)
        runCatching { main.readText() }.getOrNull()?.let { cur ->
            when (val r = ProjectCodec.read(cur)) {
                is ProjectRead.Newer -> throw Newer(r.format)
                is ProjectRead.Ok -> { shelve(d, cur, r.project.savedAt, force = true); fs.write(File(d, PREVIOUS), cur) }
                is ProjectRead.Damaged -> fs.write(File(d, "damaged-${now()}.json"), cur)
            }
        }
        val r = ProjectCodec.read(text) as ProjectRead.Ok
        // it keeps the project's present name, and counts as saved now
        val name = (runCatching { ProjectCodec.decodeMeta(File(d, META).readText()) }.getOrNull())?.name ?: r.project.name
        val p = r.project.copy(name = name, savedAt = now())
        fs.write(main, ProjectCodec.encodeFile(p, r.carry))
        fs.write(File(d, META), ProjectCodec.encodeMeta(ProjectDigest.meta(id, p)))
    }

    private fun versionText(id: String, version: String): String {
        if (!VERSION.matches(version)) throw IOException("no such version")
        val text = File(versionsDir(dir(id)), version).readText()
        if (ProjectCodec.read(text) !is ProjectRead.Ok) throw IOException("that version can't be read")
        return text
    }

    /**
     * A project held still while it's written into a file: what it was at this moment. Saves go on meanwhile, but no sample it
     * names is swept away until it's closed ([letGo]). [versions]: the ones the player kept, file name to text; [badVersions] couldn't
     * be read. [files]: every sample it and they name.
     */
    class Pin(val opened: Opened, val versions: List<Pair<String, String>>, val badVersions: Int, val files: Set<String>, val letGo: () -> Unit) : AutoCloseable { override fun close() = letGo() }
    private val held = java.util.concurrent.ConcurrentHashMap<Any, Pair<String, Set<String>>>()

    /** See [Pin]. On the save thread, like everything else here; closing it can happen anywhere. */
    fun pin(id: String, kept: Boolean = false): Pin {
        val o = open(id)
        val names = LinkedHashSet<String>(); var bad = 0
        (o as? Opened.Ok)?.project?.samplers?.values?.forEach { names += it.files() }
        val versions = (if (kept) files(dir(id)) else emptyList()).filter { it.number > 0 }.sortedBy { it.number }.mapNotNull { v ->
            val f = File(versionsDir(dir(id)), v.file)
            val text = if (f.length() > MAX_JSON) null else runCatching { f.readText() }.getOrNull()
            val p = (text?.let(ProjectCodec::read) as? ProjectRead.Ok)?.project
            if (p == null) { bad++; null } else { p.samplers.values.forEach { names += it.files() }; v.file to text }
        }
        val key = Any()
        held[key] = id to names
        return Pin(o, versions, bad, names) { held.remove(key) }
    }
    /** A sample of a [pin]ned project, also when the project was deleted meanwhile. */
    fun pinnedSample(id: String, name: String): File? = sample(id, name) ?: name.takeIf(ProjectClean::safeFile)?.let { File(trash, "$id/samples/$it") }?.takeIf { it.isFile }

    /** The file names of the versions the player kept. */
    fun keptNames(id: String): Set<String> = files(dir(id)).filter { it.number > 0 }.mapTo(HashSet()) { it.file }

    /** Where a project from a backup came from: its id there, and when it had been saved. */
    data class Origin(val id: String, val savedAt: Long)
    fun origin(id: String): Origin? = runCatching { File(dir(id), ORIGIN).readText().trim().split(' ').let { Origin(it[0], it[1].toLong()) } }.getOrNull()

    /** Which automatic versions stay: the newest [KEEP_RECENT], then the last one of each earlier day for [KEEP_DAYS] days. Kept ones always stay. */
    private fun rotate(d: File) {
        val auto = files(d).filter { it.number == 0 }.sortedByDescending { it.time }
        val stay = HashSet<String>()
        auto.take(KEEP_RECENT).forEach { stay += it.file }
        auto.groupBy { it.time / DAY_MS }.entries.sortedByDescending { it.key }.take(KEEP_DAYS).forEach { (_, v) -> stay += v.first().file }
        for (v in auto) if (v.file !in stay) fs.delete(File(versionsDir(d), v.file))
        (d.listFiles { f -> f.name.startsWith("damaged-") } ?: emptyArray()).sortedByDescending { it.name }.drop(2).forEach { fs.delete(it) }
    }

    /**
     * Delete samples nothing names: not the project, not the save before, not any version, not [inUse], not a [pin]. If one of
     * those can't be read, delete nothing. [saved]: the project just written, so it needn't be read back. This runs after every
     * autosave and reading versions is slow, so it reads only while there's a file nobody has claimed yet: usually none at all.
     */
    fun sweep(id: String, inUse: Set<String> = emptySet(), saved: ProjectFile? = null): List<String> {
        val d = dir(id)
        val loose = (samples(id).listFiles() ?: emptyArray()).filter { it.isFile }.associateByTo(HashMap()) { it.name }
        loose -= inUse
        for ((of, names) in held.values) if (of == id) loose -= names
        fun claim(p: ProjectFile) = p.samplers.values.forEach { s -> s.files().forEach { loose.remove(it) } }
        saved?.let(::claim)
        val sources = (if (saved == null) listOf(File(d, MAIN)) else emptyList()) + File(d, PREVIOUS) + files(d).map { File(versionsDir(d), it.file) } +
            (d.listFiles { f -> f.name.startsWith("damaged-") } ?: emptyArray())
        for (f in sources) {
            if (loose.isEmpty()) return emptyList()
            if (!f.isFile) continue
            claim(when (val r = read(f)) { is ProjectRead.Ok -> r.project; is ProjectRead.Damaged -> r.project; else -> null } ?: return emptyList())
        }
        loose.values.forEach { fs.delete(it) }
        return loose.keys.toList()
    }

    // ================= the list =================

    fun list(): List<Entry> = entries(root)
    fun deleted(): List<Entry> = entries(trash)

    private fun entries(from: File): List<Entry> = (from.listFiles() ?: emptyArray()).filter { it.isDirectory && safeId(it.name) }.mapNotNull { d ->
        val saved = runCatching { ProjectCodec.decodeMeta(File(d, META).readText()) }.getOrNull()?.takeIf { it.id == d.name }
        val star = File(d, STAR).exists()
        val kept = files(d).count { it.number > 0 }
        val gone = File(d, DELETED).takeIf { it.exists() }?.lastModified() ?: 0L
        if (saved != null && saved.v >= ProjectDigest.VERSION && File(d, MAIN).isFile) return@mapNotNull Entry(saved, star, kept, deletedAt = gone)
        // an older app's card, or none: read the project once and write the card again
        when (val r = read(File(d, MAIN))) {
            is ProjectRead.Ok -> ProjectDigest.meta(d.name, r.project).let { m ->
                runCatching { fs.write(File(d, META), ProjectCodec.encodeMeta(m)) }
                Entry(m, star, kept, deletedAt = gone)
            }
            is ProjectRead.Newer -> Entry(saved ?: ProjectMeta(d.name, "Untitled", d.lastModified(), 0, 0f), star, kept, newer = true, deletedAt = gone)
            // not even the start of a save (a copy or an import that never finished): not a project
            null -> if (saved == null && files(d).isEmpty() && !File(d, PREVIOUS).isFile) null
                else Entry(saved ?: ProjectMeta(d.name, "Untitled", d.lastModified(), 0, 0f), star, kept, damaged = true, deletedAt = gone)
            is ProjectRead.Damaged -> Entry(saved ?: ProjectMeta(d.name, "Untitled", d.lastModified(), 0, 0f), star, kept, damaged = true, deletedAt = gone)
        }
    }

    fun star(id: String, on: Boolean) { val f = File(dir(id), STAR); if (on) f.writeText("") else f.delete() }

    fun rename(id: String, name: String) {
        val d = dir(id)
        val f = File(d, MAIN)
        val r = when (val x = read(f)) { is ProjectRead.Ok -> x; is ProjectRead.Newer -> throw Newer(x.format); else -> throw IOException("can't read that project") }
        val p = r.project.copy(name = name)
        fs.write(f, ProjectCodec.encodeFile(p, r.carry))
        fs.write(File(d, META), ProjectCodec.encodeMeta(ProjectDigest.meta(id, p)))
    }

    /** A new project from [id] (or one of its [version]s) in [into], with its own samples. It appears all at once or not at all. */
    fun duplicate(id: String, name: String, version: String? = null, into: ProjectStore = this): String {
        val r = if (version != null) ProjectCodec.read(versionText(id, version)) as ProjectRead.Ok
            else when (val o = open(id)) { is Opened.Ok -> ProjectRead.Ok(o.project, o.carry, true); is Opened.NewerApp -> throw Newer(o.format); Opened.Lost -> throw IOException("can't read that project") }
        return into.create(r.project.copy(name = name, savedAt = now()), r.carry) { to ->
            for (n in r.project.samplers.values.flatMap { it.files() }.distinct()) sample(id, n)?.let { fs.share(it, File(to, n)) }
        }
    }

    /** A new project folder built out of sight and then moved into place. [fill] puts its samples in. */
    fun create(p: ProjectFile, carry: Carry? = null, fill: (File) -> Unit): String = createFrom(carry) { fill(it.samples); p }!!

    /** A project being built out of sight. Everything it comes with goes in here, so it's there from the moment the project is. */
    inner class Part(private val dir: File) {
        val samples = File(dir, "samples")
        fun version(name: String, text: String) { if (keptVersion(name)) fs.write(File(versionsDir(dir), name), text) }
        fun star() = File(dir, STAR).writeText("")
        fun origin(o: Origin) { if (safeId(o.id)) fs.write(File(dir, ORIGIN), "${o.id} ${o.savedAt}") }
    }

    /** The same, when the project is only known once its samples are out ([fill] returns it; null = make nothing after all). */
    fun createFrom(carry: Carry? = null, fill: (Part) -> ProjectFile?): String? {
        val id = newId()
        val part = File(root, "$PART$id")
        try {
            val b = Part(part); if (!b.samples.mkdirs()) throw IOException("can't make a folder")
            val p = fill(b) ?: run { part.deleteRecursively(); return null }
            fs.write(File(part, MAIN), ProjectCodec.encodeFile(p, carry))
            fs.write(File(part, META), ProjectCodec.encodeMeta(ProjectDigest.meta(id, p)))
            fs.move(part, File(root, id))
        } catch (e: Exception) { part.deleteRecursively(); throw e }
        return id
    }

    // ================= delete, and undo it =================

    fun delete(id: String) {
        File(dir(id), DELETED).apply { writeText(""); setLastModified(now()) }
        fs.move(dir(id), File(trash, id))
    }
    fun undelete(id: String) {
        require(safeId(id))
        fs.move(File(trash, id), File(root, id))
        File(dir(id), DELETED).delete()
    }
    fun purge(id: String) { require(safeId(id)); if (!File(trash, id).deleteRecursively()) throw IOException("couldn't delete it") }

    /** Once per launch: half-made folders and long-deleted projects go. */
    fun tidy() {
        (root.listFiles() ?: emptyArray()).filter { it.name.startsWith(PART) }.forEach { it.deleteRecursively() }
        (trash.listFiles() ?: emptyArray()).forEach { d ->
            val at = File(d, DELETED).takeIf { it.exists() }?.lastModified() ?: return@forEach
            if (now() - at > TRASH_DAYS * DAY_MS) d.deleteRecursively()
        }
    }

    companion object {
        const val MAIN = "project.json"
        const val PREVIOUS = "previous.json"
        const val META = "meta.json"
        private const val STAR = "star"
        private const val ORIGIN = "origin"
        private const val DELETED = "deleted"
        private const val PART = ".part-"
        const val DAY_MS = 86_400_000L
        const val VERSION_EVERY_MS = 5 * 60_000L
        const val KEEP_RECENT = 8
        const val KEEP_DAYS = 7
        const val TRASH_DAYS = 30
        const val MAX_JSON = 64L * 1024 * 1024
        private val VERSION = Regex("""(\d{1,19})-(auto|v(\d{1,6}))\.json""")
        fun keptVersion(name: String) = (VERSION.matchEntire(name)?.groupValues?.get(3)?.toIntOrNull() ?: 0) > 0
        private fun safeId(id: String) = id.length in 1..60 && id.all { it.isLetterOrDigit() || it == '-' || it == '_' }

        /** "Beat", "Beat 2", "Beat 3" … : the first that isn't [taken]. A number already at the end counts on. */
        fun freeName(wanted: String, taken: Collection<String>): String {
            val used = taken.mapTo(HashSet()) { it.lowercase() }
            val w = ProjectClean.name(wanted)
            if (w.lowercase() !in used) return w
            val m = Regex("""^(.*\S) (\d{1,4})$""").find(w)
            val base = (m?.groupValues?.get(1) ?: w).take(35)
            var n = (m?.groupValues?.get(2)?.toInt() ?: 1) + 1
            while ("$base $n".lowercase() in used) n++
            return "$base $n"
        }
    }
}
