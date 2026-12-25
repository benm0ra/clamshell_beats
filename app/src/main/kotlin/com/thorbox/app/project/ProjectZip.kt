// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.project

import com.thorbox.model.KitPreset
import com.thorbox.model.PresetCodec
import com.thorbox.model.ProjectClean
import com.thorbox.model.ProjectCodec
import com.thorbox.model.ProjectFile
import com.thorbox.model.ProjectRead
import com.thorbox.model.SynthPreset
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * One file to pass on: "<name>.clamshell.zip". Either a project (clamshell.txt, project.json, samples/…) or a set of
 * sounds (clamshell.txt, synths.json, kits.json). An ordinary zip, so its samples can be pulled out on a computer.
 *
 * Reading one trusts nothing: only those names are looked at, a path that points anywhere else refuses the whole file,
 * sizes are counted as the bytes come out (not as the zip claims), samples must start like audio, and the project goes
 * through [ProjectClean]. It's built out of sight and appears only when all of it is good.
 */
object ProjectZip {
    const val EXT = ".clamshell.zip"
    const val MIME = "application/zip"
    private const val MARK = "clamshell.txt"

    /** Why a file was refused, in words for the player. */
    class Refused(message: String) : IOException(message)
    class Limits(val sampleBytes: Long = 1L shl 30, val totalBytes: Long = 2L shl 30, val entries: Int = 200, val jsonBytes: Int = 32 shl 20)

    sealed interface Imported {
        /** [missing]: samples the project names that weren't in the file. */
        class Project(val id: String, val name: String, val missing: Int) : Imported
        class Sounds(val synths: List<SynthPreset>, val kits: List<KitPreset>) : Imported
    }

    fun exportProject(p: ProjectFile, sample: (String) -> File?, out: OutputStream) {
        val files = p.samplers.values.flatMap { it.files() }.distinct().map { it to (sample(it) ?: throw Refused("a sample of this project is missing: $it")) }
        ZipOutputStream(out.buffered(1 shl 16)).use { z ->
            z.setLevel(Deflater.BEST_SPEED)
            z.text(MARK, "Clamshell Beats project. Open it in the app with PROJECTS, IMPORT.\n")
            z.text(ProjectStore.MAIN, ProjectCodec.encodeFile(p))
            for ((n, f) in files) { z.putNextEntry(ZipEntry("samples/$n")); f.inputStream().use { it.copyTo(z, 1 shl 16) }; z.closeEntry() }
        }
    }

    fun exportSounds(synths: List<SynthPreset>, kits: List<KitPreset>, out: OutputStream) = ZipOutputStream(out.buffered()).use { z ->
        z.text(MARK, "Clamshell Beats sounds. Open them in the app with PROJECTS, IMPORT.\n")
        z.text("synths.json", PresetCodec.encodeSynth(synths))
        z.text("kits.json", PresetCodec.encodeKits(kits))
    }

    private fun ZipOutputStream.text(name: String, s: String) { putNextEntry(ZipEntry(name)); write(s.toByteArray()); closeEntry() }

    /** Read [input] into [store]. [free]: the bytes there's room for. [rename] gives the project its name here (no two alike). */
    fun import(input: InputStream, store: ProjectStore, limits: Limits = Limits(), free: Long = Long.MAX_VALUE, now: Long = System.currentTimeMillis(),
               rename: (String) -> String = { it }): Imported {
        var json: String? = null; var synths: String? = null; var kits: String? = null
        var missing = 0; var name = ""
        var budget = minOf(limits.totalBytes, free)
        var result: Imported? = null
        // the samples come out into the new project's hidden folder; the project itself is written last (ProjectStore.create)
        try {
            val id = store.createFrom { samples ->
                val seen = HashSet<String>()
                val z = ZipInputStream(input.buffered(1 shl 16))
                while (true) {
                    val e = z.nextEntry ?: break
                    if (seen.size >= limits.entries) throw Refused("it holds too many files")
                    val n = e.name
                    if (n.startsWith("/") || n.contains('\\') || n.contains('\u0000') || n.contains(':') || n.split('/').any { it == ".." || it == "." })
                        throw Refused("it has a file that points outside the project")
                    if (!seen.add(n.lowercase())) throw Refused("it holds the same file twice")
                    if (e.isDirectory) continue
                    when {
                        n == ProjectStore.MAIN -> json = z.text(limits.jsonBytes)
                        n == "synths.json" -> synths = z.text(limits.jsonBytes)
                        n == "kits.json" -> kits = z.text(limits.jsonBytes)
                        n.startsWith("samples/") -> {
                            val f = n.removePrefix("samples/")
                            if (!ProjectClean.safeFile(f)) throw Refused("a sample in it has a name this app can't use")
                            budget -= z.sampleTo(File(samples, f), minOf(limits.sampleBytes, budget), budget < limits.sampleBytes && budget < limits.totalBytes)
                        }
                        // anything else (a note, a folder a computer added) is left alone
                    }
                }
                val text = json
                if (text == null) {
                    if (synths == null && kits == null) throw Refused("it isn't a Clamshell Beats file")
                    val s = PresetCodec.decodeSynth(synths ?: "[]").take(MAX_SOUNDS); val k = PresetCodec.decodeKits(kits ?: "[]").take(MAX_SOUNDS)
                    if (s.isEmpty() && k.isEmpty()) throw Refused("there are no sounds in it")
                    result = Imported.Sounds(s, k)
                    return@createFrom null
                }
                val r = ProjectCodec.read(text)
                if (r is ProjectRead.Newer) throw Refused("it was made with a newer version of the app. Update to open it")
                val p = (r as? ProjectRead.Ok)?.project ?: throw Refused("the project in it is damaged")
                if (p.tracks.isEmpty()) throw Refused("there's no project in it")
                val c = ProjectClean.clean(p)
                val wanted = c.samplers.values.flatMap { it.files() }.toSet()
                (samples.listFiles() ?: emptyArray()).forEach { if (it.name !in wanted) it.delete() }
                missing = wanted.count { !File(samples, it).isFile }
                name = rename(c.name)
                c.copy(name = name, savedAt = now)
            }
            return result ?: Imported.Project(id ?: throw Refused("it isn't a Clamshell Beats file"), name, missing)
        } catch (e: ZipException) { throw Refused("the file is damaged") }
        catch (e: java.io.EOFException) { throw Refused("the file is cut short") }
        catch (e: IllegalArgumentException) { throw Refused("the file is damaged") }      // a name that isn't text
    }

    private fun InputStream.text(max: Int): String {
        val o = ByteArrayOutputStream(); val b = ByteArray(1 shl 16)
        while (true) { val n = read(b); if (n < 0) break; o.write(b, 0, n); if (o.size() > max) throw Refused("it's too big to be a project") }
        return o.toString("UTF-8")
    }

    private fun InputStream.sampleTo(f: File, max: Long, tight: Boolean): Long {
        var total = 0L
        f.outputStream().use { o ->
            val b = ByteArray(1 shl 16)
            // the first bytes say what it is
            var got = 0
            while (got < 16) { val n = read(b, got, 16 - got); if (n < 0) break; got += n }
            if (!looksLikeAudio(b, got)) throw Refused("a sample in it isn't audio")
            o.write(b, 0, got); total = got.toLong()
            while (true) {
                val n = read(b); if (n < 0) break
                total += n
                if (total > max) throw Refused(if (tight) "there isn't room for it on this device" else "a sample in it is too big")
                o.write(b, 0, n)
            }
            o.flush(); o.fd.sync()
        }
        return total
    }

    /** The start of a WAV, AIFF, FLAC, Ogg, MP3, AAC or MP4/M4A file. */
    internal fun looksLikeAudio(b: ByteArray, n: Int): Boolean {
        if (n < 4) return false
        fun at(o: Int, s: String) = n >= o + s.length && s.indices.all { b[o + it] == s[it].code.toByte() }
        val b0 = b[0].toInt() and 0xFF; val b1 = b[1].toInt() and 0xFF
        return at(0, "RIFF") || at(0, "RF64") || at(0, "RIFX") || at(0, "FORM") || at(0, "fLaC") || at(0, "OggS") || at(0, "ID3") || at(4, "ftyp") ||
            at(0, "caff") || at(0, "wvpk") || at(0, "#!AMR") || (b0 == 0x1A && b1 == 0x45) || (b0 == 0xFF && (b1 and 0xE0) == 0xE0)
    }

    private const val MAX_SOUNDS = 2000
}
