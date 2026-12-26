// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.project

import com.thorbox.model.BackupCodec
import com.thorbox.model.BackupItem
import com.thorbox.model.BackupList
import com.thorbox.model.BackupMatch
import com.thorbox.model.KitPreset
import com.thorbox.model.PresetCodec
import com.thorbox.model.ProjectClean
import com.thorbox.model.ProjectCodec
import com.thorbox.model.ProjectDigest
import com.thorbox.model.ProjectFile
import com.thorbox.model.ProjectRead
import com.thorbox.model.SynthPreset
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileNotFoundException
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * One file to pass on: "<name>.clamshell.zip". Either a project (clamshell.txt, project.json, samples/…), a set of
 * sounds (clamshell.txt, synths.json, kits.json), or a backup of everything (clamshell.txt, backup.json, and a file like
 * those for the sounds, each template and each project). An ordinary zip, so its samples can be pulled out on a computer.
 *
 * Reading one trusts nothing: only those names are looked at, a path that points anywhere else refuses the whole file,
 * sizes are counted as the bytes come out (not as the zip claims), samples must start like audio, and the project goes
 * through [ProjectClean]. It's built out of sight and appears only when all of it is good.
 *
 * A backup is the player's own work, so nothing in it is refused for its size: the room on the device is the limit, and
 * how far it may unpack ([Meter]). A bad sample or version is left out and counted, and the project still comes.
 */
object ProjectZip {
    const val EXT = ".clamshell.zip"
    const val MIME = "application/zip"
    private const val MARK = "clamshell.txt"

    enum class Why { BAD, NEWER, ROOM }
    /** Why a file was refused, in words for the player. */
    class Refused(message: String, val why: Why = Why.BAD) : IOException(message)
    class Limits(val sampleBytes: Long = 1L shl 30, val totalBytes: Long = 2L shl 30, val entries: Int = 200, val jsonBytes: Int = 32 shl 20)
    /** What a project may be in a backup. [exportBackup] checks the same numbers, so what it writes can be read. */
    private val IN_BACKUP = Limits(Long.MAX_VALUE, Long.MAX_VALUE, entries = 50_000, jsonBytes = ProjectStore.MAX_JSON.toInt())

    sealed interface Imported {
        /** [missing]: samples the project names that weren't in the file (or weren't audio). [badVersions]: kept versions that couldn't be read. */
        class Project(val id: String, val name: String, val missing: Int, val badVersions: Int = 0) : Imported
        class Sounds(val synths: List<SynthPreset>, val kits: List<KitPreset>) : Imported
        /** It's on this device, whole. */
        data object Already : Imported
    }

    fun exportProject(p: ProjectFile, sample: (String) -> File?, out: OutputStream) {
        val files = p.samplers.values.flatMap { it.files() }.distinct()
        for (n in files) if (sample(n) == null) throw Refused("a sample of this project is missing: $n")
        write(ProjectCodec.encodeFile(p).toByteArray().inputStream(), emptyList(), files, sample, out, lenient = false)
    }

    /** [lenient]: a sample that's gone, isn't audio or can't be read is left out instead of failing. Returns how many were. */
    private fun write(project: InputStream, versions: List<Pair<String, () -> InputStream>>, files: List<String>, sample: (String) -> File?, out: OutputStream, lenient: Boolean): Int {
        var lost = 0
        ZipOutputStream(out.buffered(1 shl 16)).use { z ->
            z.setLevel(Deflater.BEST_SPEED)
            z.text(MARK, "Clamshell Beats project. Open it in the app with PROJECTS, IMPORT.\n")
            fun put(name: String, from: InputStream) { z.putNextEntry(ZipEntry(name)); from.use { it.copyTo(z, 1 shl 16) }; z.closeEntry() }
            put(ProjectStore.MAIN, project)
            for ((n, t) in versions) put("versions/$n", t())
            for (n in files) {
                val from = opened { sample(n) }
                if (from == null) { if (lenient) { lost++; continue } else throw Refused("a sample of this project is missing: $n") }
                from.use { i ->
                    if (!lenient) { z.putNextEntry(ZipEntry("samples/$n")); i.copyTo(z, 1 shl 16); z.closeEntry(); return@use }
                    val b = ByteArray(1 shl 16)
                    // a file the device can't read (any more) mustn't cost the rest of the backup; failing to write still does
                    fun more(at: Int, max: Int) = try { i.read(b, at, max) } catch (e: IOException) { -2 }
                    var got = 0
                    while (got < HEAD) { val k = more(got, HEAD - got); if (k < 0) break; got += k }
                    if (!couldBeAudio(b, got)) { lost++; return@use }
                    z.putNextEntry(ZipEntry("samples/$n"))
                    while (got >= 0) { z.write(b, 0, got); got = more(0, b.size) }
                    if (got == -2) lost++
                    z.closeEntry()
                }
            }
        }
        return lost
    }

    /** The file [where] says, open. It can move (its project is deleted) between looking and opening, so look twice. */
    private fun opened(where: () -> File?): InputStream? {
        repeat(2) { val f = where() ?: return null; try { return f.inputStream() } catch (e: FileNotFoundException) { /* look again */ } }
        return null
    }

    fun exportSounds(synths: List<SynthPreset>, kits: List<KitPreset>, out: OutputStream) = ZipOutputStream(out.buffered()).use { z ->
        z.text(MARK, "Clamshell Beats sounds. Open them in the app with PROJECTS, IMPORT.\n")
        z.text("synths.json", PresetCodec.encodeSynth(synths))
        z.text("kits.json", PresetCodec.encodeKits(kits))
    }

    private fun ZipOutputStream.text(name: String, s: String) { putNextEntry(ZipEntry(name)); write(s.toByteArray()); closeEntry() }

    /** Read [input] into [store]. [free]: the bytes there's room for. [rename] gives the project its name here (no two alike). */
    fun import(input: InputStream, store: ProjectStore, limits: Limits = Limits(), free: Long = Long.MAX_VALUE, now: Long = System.currentTimeMillis(), rename: (String) -> String = { it }): Imported =
        read(input, store, limits, { free }, now, null, rename)

    /** What's different for a project out of a backup. [id]: its id where the backup was made. [same]: see [Here.like]. */
    private class FromBackup(val id: String, val starred: Boolean, val meter: Meter, val same: (ProjectFile, Set<String>) -> List<Set<String>>)

    /**
     * One layer of zip holds at most 1032 times what it weighs, and long silence in a real sample gets there. A backup squeezes
     * once, so past [FREELY] (more than the read buffers can hide) anything over [RATIO] is a zip in a zip made to fill the
     * device. Below that, the room there is ([sampleTo]) is the limit.
     */
    internal class Meter(private val freely: Long = FREELY, private val read: () -> Long) {
        private val from = read(); private var out = 0L
        fun add(n: Int) { out += n; if (out > freely && out - freely > RATIO * (read() - from)) throw Bomb() }
    }
    internal class Bomb : IOException("it unpacks to far more than it holds")

    private fun read(input: InputStream, store: ProjectStore, limits: Limits, free: () -> Long, now: Long, backup: FromBackup?, rename: (String) -> String): Imported {
        var json: String? = null; var synths: String? = null; var kits: String? = null
        var missing = 0; var name = ""; var badVersions = 0
        var budget = minOf(limits.totalBytes, free())
        val count: (Int) -> Unit = { backup?.meter?.add(it) }
        var result: Imported? = null
        // the samples come out into the new project's hidden folder; the project itself is written last (ProjectStore.create)
        try {
            val id = store.createFrom { part ->
                val samples = part.samples
                val seen = HashSet<String>()
                val versions = HashSet<String>(); val older = HashSet<String>()           // the kept versions that are in, and the samples they name
                var project: ProjectFile? = null
                var here: List<Set<String>>? = null
                /** Reads the project once its text is there, and looks whether it's on this device. True: it is, whole. */
                fun known(): Boolean {
                    val text = json ?: return false
                    val p = project ?: run {
                        val r = ProjectCodec.read(text)
                        if (r is ProjectRead.Newer) throw Refused("it was made with a newer version of the app. Update to open it", Why.NEWER)
                        val p = (r as? ProjectRead.Ok)?.project ?: throw Refused("the project in it is damaged")
                        if (p.tracks.isEmpty()) throw Refused("there's no project in it")
                        ProjectClean.clean(p).also { project = it }
                    }
                    val h = here ?: backup?.same?.invoke(p, versions).orEmpty().also { here = it }
                    return h.any { it.isEmpty() }
                }
                val z = ZipInputStream(input.buffered(1 shl 16))
                while (true) {
                    val e = z.nextEntry ?: break
                    if (seen.size >= limits.entries) throw Refused("it holds too many files")
                    val n = e.name
                    if (n.startsWith("/") || n.contains('\\') || n.contains('\u0000') || n.contains(':') || n.split('/').any { it == ".." || it == "." })
                        throw Refused("it has a file that points outside the project")
                    if (!seen.add(if (backup != null) n else n.lowercase())) throw Refused("it holds the same file twice")
                    if (e.isDirectory) continue
                    fun text(): String? = z.text(limits.jsonBytes, count)
                    fun whole(): String = text() ?: throw Refused("it's too big to be a project")
                    when {
                        n == ProjectStore.MAIN -> json = whole()
                        n == "synths.json" -> synths = whole()
                        n == "kits.json" -> kits = whole()
                        n.startsWith("samples/") -> {
                            // a backup's project comes before its samples: if it's here already, they needn't be unpacked
                            if (backup != null && known()) { result = Imported.Already; return@createFrom null }
                            val f = n.removePrefix("samples/")
                            if (!ProjectClean.safeFile(f)) throw Refused("a sample in it has a name this app can't use")
                            budget -= z.sampleTo(File(samples, f), minOf(limits.sampleBytes, budget), budget < limits.sampleBytes && budget < limits.totalBytes, backup != null, free, count)
                        }
                        // the player's kept versions: only from a backup, where they're his own
                        backup != null && n.startsWith("versions/") && ProjectStore.keptVersion(n.removePrefix("versions/")) -> {
                            val t = text()
                            val p = (t?.let(ProjectCodec::read) as? ProjectRead.Ok)?.project?.let(ProjectClean::clean)
                            if (p == null) { badVersions++; continue }
                            val clean = ProjectCodec.encodeFile(p)
                            budget -= clean.length
                            if (budget < 0) throw noRoom()
                            part.version(n.removePrefix("versions/"), clean)
                            versions += n.removePrefix("versions/")
                            p.samplers.values.forEach { older += it.files() }
                        }
                        // anything else (a note, a folder a computer added) is left alone
                    }
                }
                if (json == null) {
                    if (synths == null && kits == null) throw Refused("it isn't a Clamshell Beats file")
                    val most = if (backup != null) Int.MAX_VALUE else MAX_SOUNDS
                    val s = PresetCodec.decodeSynth(synths ?: "[]").take(most); val k = PresetCodec.decodeKits(kits ?: "[]").take(most)
                    if (s.isEmpty() && k.isEmpty()) throw Refused("there are no sounds in it")
                    result = Imported.Sounds(s, k)
                    return@createFrom null
                }
                val whole = known()
                val c = project ?: throw Refused("the project in it is damaged")
                val wanted = c.samplers.values.flatMap { it.files() }.toSet()
                (samples.listFiles() ?: emptyArray()).forEach { if (it.name !in wanted && it.name !in older) it.delete() }
                // the one here lacks samples, and this file doesn't have them either: nothing to mend
                if (whole || here.orEmpty().any { lacks -> lacks.none { File(samples, it).isFile } }) { result = Imported.Already; return@createFrom null }
                missing = (if (backup != null) wanted + older else wanted).count { !File(samples, it).isFile }
                name = rename(c.name)
                if (backup != null) { if (backup.starred) part.star(); part.origin(ProjectStore.Origin(backup.id, c.savedAt)) }
                c.copy(name = name, savedAt = if (backup != null && c.savedAt in 1..now) c.savedAt else now)
            }
            return result ?: Imported.Project(id ?: throw Refused("it isn't a Clamshell Beats file"), name, missing, badVersions)
        } catch (e: ZipException) { throw Refused("the file is damaged") }
        catch (e: EOFException) { throw Refused("the file is cut short") }
        catch (e: IllegalArgumentException) { throw Refused("the file is damaged") }      // a name that isn't text
    }

    private fun noRoom() = Refused("there isn't room for it on this device", Why.ROOM)

    /** Null when it's over [max] bytes. [count] hears of every byte that comes out. */
    private fun InputStream.text(max: Int, count: (Int) -> Unit = {}): String? {
        val o = ByteArrayOutputStream(); val b = ByteArray(1 shl 16)
        while (true) { val n = read(b); if (n < 0) break; count(n); o.write(b, 0, n); if (o.size() > max) return null }
        return o.toString("UTF-8")
    }

    /** [own]: from the player's own backup, so what doesn't look like audio is skipped (0 bytes), and only when it surely isn't. */
    private fun InputStream.sampleTo(f: File, max: Long, tight: Boolean, own: Boolean, free: () -> Long, count: (Int) -> Unit): Long {
        val b = ByteArray(1 shl 16)
        // the first bytes say what it is
        var got = 0
        while (got < HEAD) { val n = read(b, got, HEAD - got); if (n < 0) break; got += n }
        count(got)
        if (own) { if (!couldBeAudio(b, got)) return 0 } else if (!looksLikeAudio(b, got)) throw Refused("a sample in it isn't audio")
        fun check(total: Long) { if (total > max) throw if (tight) noRoom() else Refused("a sample in it is too big") }
        var total = got.toLong(); var looked = 0L
        check(total)
        f.outputStream().use { o ->
            o.write(b, 0, got)
            while (true) {
                val n = read(b); if (n < 0) break
                count(n); total += n
                check(total)
                // something else (a recording, a save) may be filling the device meanwhile
                if (total - looked >= LOOK_EVERY) { looked = total; if (free() <= 0) throw noRoom() }
                o.write(b, 0, n)
            }
            o.flush(); o.fd.sync()
        }
        return total
    }

    /** The start of a WAV, AIFF, FLAC, Ogg, MP3, AAC or MP4/M4A file. */
    internal fun looksLikeAudio(b: ByteArray, n: Int): Boolean {
        if (n < 4) return false
        val b0 = b[0].toInt() and 0xFF; val b1 = b[1].toInt() and 0xFF
        return b.has(n, 0, "RIFF") || b.has(n, 0, "RF64") || b.has(n, 0, "RIFX") || b.has(n, 0, "FORM") || b.has(n, 0, "fLaC") || b.has(n, 0, "OggS") || b.has(n, 0, "ID3") || b.has(n, 4, "ftyp") ||
            b.has(n, 0, "caff") || b.has(n, 0, "wvpk") || b.has(n, 0, "#!AMR") || (b0 == 0x1A && b1 == 0x45) || (b0 == 0xFF && (b1 and 0xE0) == 0xE0)
    }
    private fun ByteArray.has(n: Int, o: Int, s: String) = n >= o + s.length && s.indices.all { this[o + it] == s[it].code.toByte() }

    /**
     * For the player's own samples: Android plays more kinds of file than [looksLikeAudio] knows (an MP3 with padding in front, for
     * one), so only what surely isn't audio is out: a stub too short to be a sound, a program, a zip, a page or a picture.
     */
    internal fun couldBeAudio(b: ByteArray, n: Int): Boolean =
        n >= HEAD && (looksLikeAudio(b, n) || listOf("#!", "PK\u0003\u0004", "\u007fELF", "dex\n", "%PDF", "<", "{", "\u0089PNG").none { b.has(n, 0, it) })

    private const val HEAD = 16
    private const val MAX_SOUNDS = 2000
    private const val LOOK_EVERY = 16L shl 20
    private const val FREELY = 256L shl 20
    private const val RATIO = 1040L

    // ================= everything at once =================

    /**
     * What a backup holds, or what came back from one. [left]: what isn't in it (or didn't come back), by name; of those, a newer
     * app made [newer] and there was no room for [noRoom]. [already]: projects and templates that were here. [older]: projects whose last save is
     * damaged, so an older one went in. [lacking]: projects with samples missing, [missing] in all. [badVersions]: kept versions
     * that couldn't be read. [stopped]: why reading ended before the end of the file, with [unread] still to come.
     */
    class Report(val projects: Int, val templates: Int, val sounds: Int, val left: List<String> = emptyList(), val already: Int = 0, val bank: Imported.Sounds? = null,
                 val newer: List<String> = emptyList(), val noRoom: List<String> = emptyList(), val older: List<String> = emptyList(), val lacking: List<String> = emptyList(), val missing: Int = 0,
                 val badVersions: Int = 0, val stopped: String? = null, val unread: Int = 0) {
        private fun things(sounds: Int) = listOfNotNull(if (projects > 0) count(projects, "project") else null, if (templates > 0) count(templates, "template") else null, if (sounds > 0) count(sounds, "sound") else null)
        private fun named(l: List<String>) = if (l.size <= 5) l.joinToString(", ") else l.take(4).joinToString(", ") + " and ${l.size - 4} more"
        private fun List<String?>.text() = filterNotNull().joinToString(" ")
        private val bad get() = left.toMutableList().apply { (newer + noRoom).forEach { remove(it) } }
        private fun gaps() = listOf(
            if (older.isNotEmpty()) "The last save of ${named(older)} is damaged, so an older one is in it." else null,
            if (missing > 0) "${count(missing, "sample")} missing in ${named(lacking)}." else null,
            if (badVersions > 0) "${count(badVersions, "kept version")} couldn't be read." else null)

        /** After BACK UP: what the player has to know about the file, or null when everything is in it. */
        fun problems(): String? = (listOf(
            if (bad.isNotEmpty()) "Not in it, because they can't be read: ${named(bad)}." else null,
            if (newer.isNotEmpty()) "Not in it, because a newer version of the app made them: ${named(newer)}." else null) + gaps()).text().ifEmpty { null }
        fun made() = things(sounds).ifEmpty { listOf("nothing yet") }.joinToString(", ")

        /** After IMPORT. [added]: how many of its sounds were new here. */
        fun cameBack(added: Int): String {
            val back = things(added); val same = already + (sounds - added)
            return (listOf(
                stopped?.let { "Stopped early: $it." + if (unread > 0) " ${count(unread, "project or template", "projects or templates")} not read." else "" },
                if (back.isNotEmpty()) "Back: ${back.joinToString(", ")}." else if (stopped != null || left.isNotEmpty()) "Nothing came back." else "Nothing new in that backup.",
                if (same > 0) "$same ${if (same == 1) "was" else "were"} here already." else null,
                if (bad.isNotEmpty()) "Damaged, so left out: ${named(bad)}." else null,
                if (newer.isNotEmpty()) "Made by a newer version of the app, so update it first: ${named(newer)}." else null,
                if (noRoom.isNotEmpty()) "No room on this device for: ${named(noRoom)}." else null) + gaps()).text()
        }
        private fun count(n: Int, one: String, many: String = one + "s") = "$n ${if (n == 1) one else many}"
    }

    /** An inner file is written or read without closing the one around it. */
    private class Inner(val o: OutputStream) : OutputStream() {
        override fun write(b: Int) = o.write(b)
        override fun write(b: ByteArray, off: Int, len: Int) = o.write(b, off, len)
        override fun close() = o.flush()
    }

    private fun packed(b: ByteArray): ByteArray = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()
    private fun unpacked(b: ByteArray): InputStream = GZIPInputStream(b.inputStream())

    /**
     * Every project of [store] with its samples and kept versions, every template, and the player's own sounds. Whatever
     * [importBackup] couldn't take is named in the report, not put in and forgotten.
     *
     * The stores belong to the save thread, so each look at them goes through [onSaver], one project at a time; saves run in
     * between and while the samples are copied (see [ProjectStore.pin]). The file holds each project as it was at that look.
     */
    fun exportBackup(store: ProjectStore, templates: ProjectStore, synths: List<SynthPreset>, kits: List<KitPreset>, out: OutputStream, onSaver: (() -> Unit) -> Unit = { it() }): Report {
        val left = ArrayList<String>(); val newer = ArrayList<String>(); val older = ArrayList<String>(); val lacking = ArrayList<String>()
        var missing = 0; var badVersions = 0
        /** A project as it was, squeezed: they wait in memory until their turn. */
        class One(val from: ProjectStore, val id: String, val item: BackupItem, val project: ByteArray, val versions: List<Pair<String, ByteArray>>, val files: List<String>)
        val pins = ArrayList<() -> Unit>()
        fun look(from: ProjectStore, e: ProjectStore.Entry, folder: String): One? {
            val pin = from.pin(e.meta.id, kept = true).also { pins += it.letGo }
            if (pin.opened is ProjectStore.Opened.NewerApp) { left += e.meta.name; newer += e.meta.name; return null }
            val o = pin.opened as? ProjectStore.Opened.Ok
            val text = o?.let { ProjectCodec.encodeFile(it.project).toByteArray() }
            // (no tracks: what's left of a damaged file. The import would refuse it)
            if (o == null || text == null || text.size > IN_BACKUP.jsonBytes || o.project.tracks.isEmpty()) { left += e.meta.name; return null }
            val p = o.project
            val versions = pin.versions.map { (n, t) -> n to t.toByteArray() }.filter { it.second.size <= IN_BACKUP.jsonBytes }
            val files = pin.files.toList()
            if (versions.size + files.size + 2 > IN_BACKUP.entries) { left += p.name; return null }
            if (o.from != null) older += p.name
            badVersions += pin.badVersions + pin.versions.size - versions.size
            return One(from, e.meta.id, BackupItem("$folder/${e.meta.id}$EXT", p.name, p.savedAt, e.starred), packed(text), versions.map { it.first to packed(it.second) }, files)
        }
        fun all(from: ProjectStore, folder: String): List<One> {
            var list = emptyList<ProjectStore.Entry>(); onSaver { list = from.list() }
            val found = ArrayList<One>()
            for (e in list.sortedByDescending { it.meta.savedAt }) onSaver { look(from, e, folder)?.let { found += it } }
            return found
        }
        try {
            val ps = all(store, "projects"); val ts = all(templates, "templates")
            ZipOutputStream(out.buffered(1 shl 16)).use { z ->
                z.setLevel(Deflater.NO_COMPRESSION)                         // (what goes in is compressed already)
                z.text(MARK, "Clamshell Beats backup: every project, template and sound. Open it in the app with PROJECTS, NEW, IMPORT.\n")
                z.text(BACKUP, BackupCodec.encode(BackupList(projects = ps.map { it.item }, templates = ts.map { it.item })))
                // the small things first: they're there even if the file is cut short later
                if (synths.isNotEmpty() || kits.isNotEmpty()) { z.putNextEntry(ZipEntry(SOUNDS)); exportSounds(synths, kits, Inner(z)); z.closeEntry() }
                for (o in ts + ps) {
                    z.putNextEntry(ZipEntry(o.item.file))
                    val lost = write(unpacked(o.project), o.versions.map { (n, t) -> n to { unpacked(t) } }, o.files, { o.from.pinnedSample(o.id, it) }, Inner(z), lenient = true)
                    if (lost > 0) { missing += lost; lacking += o.item.name }
                    z.closeEntry()
                }
            }
            return Report(ps.size, ts.size, synths.size + kits.size, left, newer = newer, older = older, lacking = lacking, missing = missing, badVersions = badVersions)
        } finally { pins.forEach { it() } }
    }

    /** Is this file a backup? Looks only as far as it has to. */
    fun isBackup(input: InputStream): Boolean = runCatching {
        val z = ZipInputStream(input.buffered(1 shl 16))
        while (true) { val n = (z.nextEntry ?: return false).name; if (n == BACKUP) return true; if (n == ProjectStore.MAIN || n == "synths.json" || n.startsWith("samples/")) return false }
        @Suppress("UNREACHABLE_CODE") false
    }.getOrDefault(false)

    /** Counts what's read of the file itself, before anything is unpacked. */
    private class Counted(i: InputStream) : FilterInputStream(i) {
        var bytes = 0L; private set
        override fun read(): Int = super.read().also { if (it >= 0) bytes++ }
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) bytes += it }
        override fun skip(n: Long): Long = super.skip(n).also { bytes += it }
    }

    /**
     * What [store] has, to tell whether a project in a backup is here already. It is when one here
     *  - came from that very project of a backup, saved at that moment, whatever was done to it since ([ProjectStore.origin]), or
     *  - is that project (the same id), and still what the backup has, under any name, or
     *  - holds exactly the same music, with the same name or time, and every kept version (an app before [ProjectStore.origin] brought it back).
     * One that was changed since the backup was made is something else: the backup's comes back beside it, once.
     */
    private class Here(val store: ProjectStore, val onSaver: (() -> Unit) -> Unit) {
        private class One(val id: String, val name: String, val savedAt: Long, val bpm: Float, val kinds: List<String>, val origin: ProjectStore.Origin?) { var mark: String? = null }
        private val all = ArrayList<One>()
        val names = ArrayList<String>()
        init { onSaver { for (e in store.list()) { all += One(e.meta.id, e.meta.name, e.meta.savedAt, e.meta.bpm, e.meta.kinds, store.origin(e.meta.id)); names += e.meta.name } } }

        /** For each project here that is [p]: the samples it lacks (none = it's whole). One that doesn't open doesn't count. */
        fun like(p: ProjectFile, origin: ProjectStore.Origin, versions: Set<String>): List<Set<String>> {
            val card = ProjectDigest.meta("", p); val mark by lazy { BackupMatch.mark(p) }
            val found = ArrayList<Set<String>>()
            for (o in all) {
                val came = o.origin == origin
                val own = o.id == origin.id
                val alike = o.bpm == card.bpm && o.kinds == card.kinds && (o.savedAt == p.savedAt || o.name == ProjectClean.name(p.name))
                if (!came && !own && !alike) continue
                onSaver {
                    val r = store.open(o.id) as? ProjectStore.Opened.Ok
                    if (r != null && r.from == null) {
                        fun same() = (o.mark ?: BackupMatch.mark(r.project).also { o.mark = it }) == mark
                        if (came || (own && ((p.savedAt > 0 && r.project.savedAt == p.savedAt) || same())) || (alike && same() && store.keptNames(o.id).containsAll(versions)))
                            found += r.project.samplers.values.flatMap { it.files() }.filterTo(HashSet()) { store.sample(o.id, it) == null }
                    }
                }
            }
            return found
        }
    }

    /**
     * Bring back what a backup holds and isn't here yet ([Here]). Each one goes through [read], so one that's damaged is
     * left out (and named) and the rest still come. When the file ends early or the device fills up, what came back stays,
     * and the report says so. [onSaver]: as in [exportBackup]. [free]: the room there is now.
     */
    fun importBackup(input: InputStream, store: ProjectStore, templates: ProjectStore, free: () -> Long = { Long.MAX_VALUE }, onSaver: (() -> Unit) -> Unit = { it() }): Report {
        val here = HashMap<ProjectStore, Here>()
        var projects = 0; var temps = 0; var already = 0; var bank: Imported.Sounds? = null
        val left = ArrayList<String>(); val newer = ArrayList<String>(); val noRoom = ArrayList<String>(); val lacking = ArrayList<String>()
        var missing = 0; var badVersions = 0; var stopped: String? = null
        var items = emptyMap<String, BackupItem>(); val met = HashSet<String>(); var entries = 0
        var last: String? = null                                             // the entry just refused as damaged: the end of a file cut short looks the same
        val raw = Counted(input)
        val z = ZipInputStream(raw.buffered(1 shl 16))
        try {
            while (true) {
                val n = (z.nextEntry ?: break).name
                last = null
                if (++entries > MAX_IN_BACKUP) { stopped = "it holds too many files"; break }
                if (n == BACKUP) {
                    // without its list a backup still has everything but the stars
                    items = z.text(IN_BACKUP.jsonBytes)?.let(BackupCodec::decode)?.let { l -> (l.projects + l.templates).associateBy { it.file } }.orEmpty()
                    continue
                }
                val into = if (n.startsWith("projects/")) store else if (n.startsWith("templates/")) templates else null
                if (!n.endsWith(EXT) || (into == null && n != SOUNDS)) continue
                val item = items[n]; met += n
                val name = if (into == null) "your sounds" else item?.name?.let(ProjectClean::name) ?: "a file in it"
                try {
                    val h = into?.let { here.getOrPut(it) { Here(it, onSaver) } }
                    val id = n.substringAfter('/').removeSuffix(EXT)
                    val from = FromBackup(id, item?.starred == true, Meter { raw.bytes }) { p, versions -> h?.like(p, ProjectStore.Origin(id, p.savedAt), versions).orEmpty() }
                    when (val i = read(z, into ?: store, IN_BACKUP, free, System.currentTimeMillis(), from) { w -> ProjectStore.freeName(w, h?.names.orEmpty()) }) {
                        is Imported.Project -> {
                            h?.names?.add(i.name)
                            if (into === store) projects++ else temps++
                            if (i.missing > 0) { missing += i.missing; lacking += i.name }
                            badVersions += i.badVersions
                        }
                        is Imported.Sounds -> bank = i
                        Imported.Already -> already++
                    }
                } catch (e: Refused) { left += name; if (e.why == Why.BAD && n in items) last = n; if (e.why == Why.NEWER) newer += name; if (e.why == Why.ROOM) noRoom += name }
            }
        } catch (e: Exception) {
            stopped = when {
                e is EOFException -> "the file is cut short"
                e is ZipException || e is IllegalArgumentException || e is Bomb -> "the file is damaged"
                full(e) -> "this device's storage is full"
                else -> "it couldn't be read or written"
            }
            last?.let { met -= it; left.removeAt(left.lastIndex) }            // not a damaged project: one the file ends in
        }
        if (entries == 0) throw Refused("the file is damaged")
        val unread = items.keys.count { it !in met }
        if (unread > 0 && stopped == null) stopped = "the file is cut short"
        return Report(projects, temps, (bank?.synths?.size ?: 0) + (bank?.kits?.size ?: 0), left, already, bank, newer, noRoom, lacking = lacking, missing = missing, badVersions = badVersions, stopped = stopped, unread = unread)
    }
    private fun full(e: Throwable) = e.message?.let { "ENOSPC" in it || "No space" in it } == true
    private const val BACKUP = "backup.json"
    private const val SOUNDS = "sounds$EXT"
    private const val MAX_IN_BACKUP = 100_000
}
