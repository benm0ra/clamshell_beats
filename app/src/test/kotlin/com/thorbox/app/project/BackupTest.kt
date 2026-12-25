// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.project

import com.thorbox.model.BackupCodec
import com.thorbox.model.BackupItem
import com.thorbox.model.BackupList
import com.thorbox.model.FactoryPresets
import com.thorbox.model.ProjectCodec
import com.thorbox.model.ProjectFile
import com.thorbox.model.SamplerDto
import com.thorbox.model.TrackInfo
import com.thorbox.model.TrackKind
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** "Back up everything" and its way back: nothing is lost without a word, and nothing comes twice. */
class BackupTest {
    private class PowerCut : Error()
    private val tmp = Files.createTempDirectory("backup").toFile()
    @AfterTest fun clean() { tmp.deleteRecursively() }

    private inner class Device(val name: String, fs: SafeFiles = SafeFiles()) {
        fun at(n: String, fs: SafeFiles) = ProjectStore(File(tmp, "$name-$n").apply { mkdirs() }, File(tmp, "$name-$n-trash").apply { mkdirs() }, fs) { clock }
        val store = at("p", fs); val templates = at("t", fs)
        fun put(p: ProjectFile, id: String = store.newId(), keep: Boolean = false, st: ProjectStore = store): String {
            for (f in p.samplers.values.flatMap { it.files() }) File(st.samples(id).apply { mkdirs() }, f).let { if (!it.exists()) it.writeBytes(sound(f)) }
            clock += 1000; st.save(id, p.copy(savedAt = clock), keep = keep); return id
        }
        fun edit(id: String, change: (ProjectFile) -> ProjectFile) = put(change(open(id)), id)
        fun open(id: String) = assertIs<ProjectStore.Opened.Ok>(store.open(id)).project
        fun backup(onSaver: (() -> Unit) -> Unit = { it() }): ByteArray = ByteArrayOutputStream().also { report = ProjectZip.exportBackup(store, templates, emptyList(), emptyList(), it, onSaver) }.toByteArray()
        lateinit var report: ProjectZip.Report
        fun import(b: ByteArray, free: () -> Long = { Long.MAX_VALUE }) = ProjectZip.importBackup(b.inputStream(), store, templates, free)
        fun names() = store.list().map { it.meta.name }.sorted()
        fun named(n: String) = store.list().single { it.meta.name == n }.meta.id
        /** Everything there opens, with every sample its versions need too. */
        fun whole() = store.list().forEach { e -> store.pin(e.meta.id, kept = true).use { p -> assertNull(assertIs<ProjectStore.Opened.Ok>(p.opened).from)
            for (f in p.files) assertTrue(sound(f).contentEquals(assertNotNull(store.sample(e.meta.id, f), "${e.meta.name} lacks $f").readBytes())) } }
    }
    private var clock = 1_700_000_000_000L
    private val padded = "PADDED"
    private fun sound(name: String) = (if (padded in name) ByteArray(40) else "RIFF....WAVEfmt ".toByteArray()) + ByteArray(3000) { (it * 7 + name.hashCode()).toByte() }
    private fun beat(name: String, vararg s: String, db: Float = 0f) = ProjectFile(name = name, masterDb = db, tracks = listOf(TrackInfo(TrackKind.SAMPLER, "S")), samplers = s.withIndex().associate { (i, f) -> i to SamplerDto(file = f) })
    private fun zip(vararg e: Pair<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { o -> ZipOutputStream(o).use { z -> for ((n, b) in e) { z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } } }.toByteArray()
    private fun entries(b: ByteArray) = ZipInputStream(b.inputStream()).let { z -> generateSequence { z.nextEntry }.map { it.name to z.readBytes() }.toList() }
    private fun counts(r: ProjectZip.Report) = listOf(r.projects, r.templates, r.already)

    @Test fun threeTimesIsOnce() {
        val a = Device("a"); val x = a.put(beat("Beat", "a.wav"), keep = true); a.edit(x) { it.copy(masterDb = -2f) }; a.put(beat("Other", "b.wav")); a.put(beat("Start", "k.wav"), st = a.templates)
        val b = a.backup()
        val n = Device("new")
        n.put(beat("Beat", "mine.wav"))                                       // another beat under the same name
        assertEquals(listOf(2, 1, 0), counts(n.import(b))); assertEquals(listOf("Beat", "Beat 2", "Other"), n.names())
        repeat(2) { assertEquals(listOf(0, 0, 3), counts(n.import(b))) }
        // renamed and changed since: still that project
        n.store.rename(n.named("Beat 2"), "My beat"); assertEquals(3, n.import(b).already)
        n.edit(n.named("My beat")) { it.copy(masterDb = -9f) }; n.edit(n.named("Other")) { it.copy(name = "Something") }
        repeat(2) { assertEquals(listOf(0, 0, 3), counts(n.import(b))) }
        n.whole(); assertEquals(listOf("Beat", "My beat", "Something"), n.names())
        // gone (deleted here) isn't here
        n.store.delete(n.named("My beat")); assertEquals(listOf(1, 0, 2), counts(n.import(b)))
    }

    @Test fun ontoTheDeviceItCameFrom() {
        val a = Device("a"); val x = a.put(beat("One", "a.wav")); val y = a.put(beat("Two", "b.wav")); val w = a.put(beat("Three", "c.wav"))
        val b = a.backup()
        assertEquals(listOf(0, 0, 3), counts(a.import(b)))
        a.store.rename(x, "Uno"); a.edit(y) { it.copy(name = "Dos", focus = it.focus.copy(seqTrack = 3)) }       // renamed: the open project saves again, a closed one doesn't
        assertEquals(listOf(0, 0, 3), counts(a.import(b)))
        // changed since: what the backup has is something else, and comes back beside it. Once.
        a.edit(w) { it.copy(masterDb = -6f) }
        assertEquals(listOf(1, 0, 2), counts(a.import(b))); repeat(2) { assertEquals(listOf(0, 0, 3), counts(a.import(b))) }
        assertEquals(listOf("Dos", "Three", "Three 2", "Uno"), a.names()); assertEquals(0f, a.open(a.named("Three 2")).masterDb); a.whole()
    }

    @Test fun projectsThatAreAlikeButNotTheSameAllComeBack() {
        val a = Device("a"); val x = a.put(beat("Beat", "a.wav")); clock += 5; a.store.duplicate(x, "Beat copy"); a.put(beat("Late", "a.wav", db = -1f))
        val b = a.backup(); val n = Device("n")
        assertEquals(3, n.import(b).projects); assertEquals(listOf("Beat", "Beat copy", "Late"), n.names()); assertEquals(3, n.import(b).already)
    }

    @Test fun aSaveLandingDuringTheBackup() {
        val a = Device("a"); val x = a.put(beat("Live", "a.wav")); val y = a.put(beat("Gone", "g.wav"))
        /** Saves until not even an older version names the first sample: without the pin it's swept away. */
        fun replaced(db: Float) { repeat(2) { a.put(beat("Live", "new.wav", db = db - it), x) }; File(a.store.dir(x), "versions").deleteRecursively(); a.put(beat("Live", "new.wav", db = db), x) }
        // after every look: new saves that no longer use the sample still to be copied, and a project deleted
        var looks = 0; var out = 0
        val o = object : OutputStream() { val b = ByteArrayOutputStream()
            override fun write(v: Int) = b.write(v)
            override fun write(v: ByteArray, off: Int, len: Int) { if (out++ == 0) { replaced(-1f); a.store.delete(y) }; b.write(v, off, len) } }
        val r = ProjectZip.exportBackup(a.store, a.templates, emptyList(), emptyList(), o) { looks++; it() }
        assertEquals(listOf(2, 0), listOf(r.projects, r.missing)); assertNull(r.problems()); assertEquals(4, looks)
        val b = o.b.toByteArray(); val n = Device("n")
        // the list and the project tell the same moment
        val list = BackupCodec.decode(String(entries(b).single { it.first == "backup.json" }.second))!!
        n.import(b); n.whole(); assertEquals(listOf("Gone", "Live"), n.names())
        assertEquals(list.projects.associate { it.name to it.savedAt }, n.store.list().associate { it.meta.name to it.meta.savedAt }); assertEquals(2, n.import(b).already)
        assertNotNull(a.store.sample(x, "a.wav")); replaced(-5f); assertNull(a.store.sample(x, "a.wav"), "still held after the backup")
    }

    @Test fun aBackupMadeByTheFirstVersionOfThis() {
        val b = javaClass.getResource("/projects/backup-v1.clamshell.zip")!!.readBytes()
        val n = Device("n"); val r = n.import(b)
        assertEquals(listOf(2, 1, 0), counts(r)); assertNull(r.stopped); assertEquals(emptyList(), r.left); assertEquals(3, r.sounds)
        assertEquals(listOf("Night", "Night Drive"), n.names()); val e = n.store.list().single { it.meta.name == "Night" }; assertTrue(e.starred); assertEquals(1, e.kept)
        assertEquals(3, n.import(b).already)
        // brought back by the app that made it, which left no origin: known by its music, whatever it's called now
        n.store.list().forEach { File(n.store.dir(it.meta.id), "origin").delete() }; n.store.rename(n.named("Night"), "Day")
        assertEquals(3, n.import(b).already)
        // that app's list could be a save behind the project itself
        val late = entries(b).map { (f, c) -> f to if (f == "backup.json") BackupCodec.encode(BackupCodec.decode(String(c))!!.let { l -> l.copy(projects = l.projects.map { it.copy(savedAt = it.savedAt - 5000) }) }).toByteArray() else c }
        val m = Device("m"); assertEquals(2, m.import(zip(*late.toTypedArray())).projects); repeat(2) { assertEquals(3, m.import(zip(*late.toTypedArray())).already) }
        // and it could lose a project's kept versions when it was stopped: they come back
        val id = n.named("Day"); File(n.store.dir(id), "versions").deleteRecursively(); assertEquals(listOf(1, 0, 2), counts(n.import(b)))
        assertEquals(1, n.store.list().single { it.meta.name == "Night" }.kept); assertEquals(3, n.import(b).already)
    }

    @Test fun cutOffAnywhereThenAgain() {
        val a = Device("a"); val x = a.put(beat("Beat", "a.wav"), keep = true); a.edit(x) { beat("Beat", "b.wav") }; a.store.star(x, true)
        val b = a.backup(); var k = 0
        while (true) {
            var steps = 0; var on = true
            val n = Device("n$k", SafeFiles { if (on && steps++ == k) throw PowerCut() })
            val done = try { n.import(b); true } catch (e: PowerCut) { false }
            on = false
            n.store.tidy(); n.import(b)
            val e = n.store.list().single(); assertTrue(e.starred, "step $k lost the star"); assertEquals(1, e.kept, "step $k lost the version"); n.whole()
            if (done) { assertTrue(k > 5, "only $k steps?"); return }
            k++
        }
    }

    @Test fun damagedOnesAreMended() {
        val a = Device("a"); val x = a.put(beat("Text", "a.wav")); val y = a.put(beat("Sample", "b.wav")); a.put(beat("Fine", "c.wav")); val b = a.backup()
        File(a.store.dir(x), "project.json").writeText("{oops"); a.store.sample(y, "b.wav")!!.delete()
        val r = a.import(b); assertEquals(listOf(2, 0, 1), counts(r))
        assertEquals("a.wav", a.open(a.named("Text 2")).samplers[0]!!.file); assertNotNull(a.store.sample(a.named("Sample 2"), "b.wav"))
        repeat(2) { assertEquals(listOf(0, 0, 3), counts(a.import(b))) }
        // the backup lacks the sample as well: there's nothing to mend it with, and it doesn't pile up
        val c = Device("c"); val z = c.put(beat("Lost", "z.wav")); c.store.sample(z, "z.wav")!!.delete(); val cb = c.backup()
        assertEquals(1, c.report.missing); assertEquals(listOf(0, 0, 1), counts(c.import(cb)))
        val n = Device("n"); assertEquals(1, n.import(cb).missing); repeat(2) { assertEquals(listOf(0, 0, 1), counts(n.import(cb))) }
    }

    @Test fun anOddSampleComesBackAndAStubIsCounted() {
        val a = Device("a"); val x = a.put(beat("Odd", "$padded.mp3", "ok.wav", "stub.wav", "script.wav"))
        a.store.sample(x, "stub.wav")!!.writeText("RIFF"); a.store.sample(x, "script.wav")!!.writeText("#!/bin/sh\necho this is not a sound\n")
        val b = a.backup(); assertEquals(2, a.report.missing); assertEquals(emptyList(), a.report.left); assertEquals("2 samples missing in Odd.", a.report.problems())
        val n = Device("n"); val r = n.import(b); assertEquals(listOf(1, 2), listOf(r.projects, r.missing))
        val id = n.named("Odd"); assertTrue(sound("$padded.mp3").contentEquals(n.store.sample(id, "$padded.mp3")!!.readBytes())); assertNotNull(n.store.sample(id, "ok.wav")); assertEquals(1, n.import(b).already)
    }

    @Test fun moreFilesThanASharedProjectMayHave() {
        val a = Device("a"); val x = a.store.newId()
        repeat(210) { a.put(beat("Long", "s$it.wav"), x, keep = true) }
        val b = a.backup(); val n = Device("n"); assertEquals(1, n.import(b).projects); assertEquals(210, n.store.list().single().kept); n.whole()
    }

    @Test fun whatCantComeBackIsNamedWhenItsMade() {
        val a = Device("a"); a.put(beat("Good", "a.wav"))
        val future = a.put(beat("Future")); File(a.store.dir(future), "project.json").writeText("""{"version":9,"minReader":9}""")
        val lost = a.put(beat("Lost")); File(a.store.dir(lost), "project.json").writeText("{oops")
        a.put(beat("Empty").copy(tracks = emptyList()))
        val old = a.put(beat("Old", db = -1f), keep = true); a.edit(old) { it.copy(masterDb = -2f) }; File(a.store.dir(old), "project.json").writeText("{oops")
        val ver = a.put(beat("Ver"), keep = true); File(a.store.dir(ver), "versions").listFiles()!!.single { "-v1" in it.name }.writeText("{oops")
        val b = a.backup(); val r = a.report
        assertEquals(setOf("Future", "Lost", "Empty"), r.left.toSet()); assertEquals(listOf("Future"), r.newer); assertEquals(listOf("Old"), r.older); assertEquals(1, r.badVersions)
        val said = r.problems()!!
        assertTrue("can't be read: Empty, Lost." in said && "newer version of the app made them: Future." in said && "last save of Old is damaged" in said && "1 kept version couldn't be read." in said, said)
        val n = Device("n"); val i = n.import(b); assertEquals(emptyList(), i.left); assertEquals(listOf("Good", "Old", "Ver"), n.names()); assertEquals(-1f, n.open(n.named("Old")).masterDb)
    }

    @Test fun aNewerProjectSaysUpdate() {
        val b = zip("backup.json" to BackupCodec.encode(BackupList(projects = listOf(BackupItem("projects/x.clamshell.zip", "Next", 1)))).toByteArray(),
            "projects/x.clamshell.zip" to zip("project.json" to """{"version":9,"minReader":9}""".toByteArray()))
        val r = Device("n").import(b); assertEquals(listOf("Next"), r.newer)
        assertEquals("Nothing came back. Made by a newer version of the app, so update it first: Next.", r.cameBack(0))
    }

    @Test fun aFileCutShortKeepsWhatCame() {
        val a = Device("a"); repeat(3) { a.put(beat("P$it", "a$it.wav")) }; a.put(beat("T", "t.wav"), st = a.templates)
        val o = ByteArrayOutputStream(); ProjectZip.exportBackup(a.store, a.templates, FactoryPresets.synth.take(2), FactoryPresets.kits.take(1), o); val b = o.toByteArray()
        val listed = String(b, Charsets.ISO_8859_1).indexOf("sounds.clamshell.zip")
        var cut = listed; var k = 0; var most = 0
        while (cut < b.size * 9 / 10) {
            val n = Device("n${k++}"); val r = n.import(b.copyOf(cut))
            assertNotNull(r.stopped, "cut at $cut said nothing"); assertTrue(r.cameBack(r.sounds).startsWith("Stopped early: the file is cut short."), r.cameBack(0))
            assertEquals(r.projects, n.store.list().size); assertEquals(4, r.projects + r.templates + r.unread); assertTrue(r.left.all { it == "your sounds" }, "${r.left}"); n.whole(); most = maxOf(most, r.projects)
            if (r.templates > 0) assertEquals(3, r.sounds)                      // the small things are first
            val all = n.import(b); assertEquals(4, all.projects + all.templates + all.already); assertEquals(3, n.store.list().size)
            cut += 997
        }
        assertTrue(most >= 1 && k > 5)
        assertFailsWith<ProjectZip.Refused> { Device("z").import(ByteArray(0)) }
    }

    @Test fun aFullDeviceKeepsWhatCame() {
        val a = Device("a"); repeat(3) { a.put(beat("P$it", "a$it.wav")) }; val b = a.backup()
        var moves = 0
        val n = Device("n", SafeFiles { if (it.startsWith("move ") && ++moves == 2) throw IOException("write failed: ENOSPC (No space left on device)") }); val r = n.import(b)
        assertEquals(listOf(1, 1), listOf(r.projects, r.unread)); assertEquals("Stopped early: this device's storage is full. 1 project or template not read. Back: 1 project.", r.cameBack(0))
        assertEquals(1, n.store.root.list()!!.size, "left something behind")
        var room = 5000L; val m = Device("m"); val s = m.import(b) { room.also { room = 100 } }
        assertEquals(1, s.projects); assertEquals(listOf("P1", "P0"), s.noRoom); assertTrue("No room on this device for: P1, P0." in s.cameBack(0)); assertNull(s.stopped)
    }

    @Test fun aBombStopsAndSilenceDoesnt() {
        var read = 0L
        val m = ProjectZip.Meter(freely = 1 shl 20) { read }
        repeat(5000) { read += 64; m.add(1 shl 16) }                             // 1024 to 1: long silence, squeezed
        assertFailsWith<ProjectZip.Bomb> { repeat(5000) { read += 1; m.add(1 shl 16) } }
        // the real thing: 400 MB of nothing, squeezed twice. It stops, and what came before it stays
        val zeros = ByteArray(1 shl 20)
        val inner = ByteArrayOutputStream().also { o -> ZipOutputStream(o).use { z -> z.putNextEntry(ZipEntry("project.json")); z.write(ProjectCodec.encodeFile(beat("Bomb", "a.wav")).toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("samples/a.wav")); repeat(400) { z.write(zeros) }; z.closeEntry() } }.toByteArray()
        val n = Device("n"); val r = n.import(zip("backup.json" to ByteArray(0), "projects/ok.clamshell.zip" to zip("project.json" to ProjectCodec.encodeFile(beat("Ok")).toByteArray()), "projects/x.clamshell.zip" to inner))
        assertEquals(1, r.projects); assertEquals("the file is damaged", r.stopped); assertEquals(1, n.store.root.list()!!.size)
    }

    @Test fun wordsForThePlayer() {
        fun r(p: Int = 0, s: Int = 0, already: Int = 0, left: List<String> = emptyList()) = ProjectZip.Report(p, 0, s, left, already)
        assertEquals("Nothing new in that backup. 3 were here already.", r(s = 3).cameBack(0))
        assertEquals("Back: 1 project, 1 sound. 3 were here already.", r(p = 1, s = 3, already = 1).cameBack(1))
        assertEquals("Nothing came back. 1 was here already. Damaged, so left out: A, B, C, D and 2 more.", r(already = 1, left = listOf("A", "B", "C", "D", "E", "F")).cameBack(0))
        assertNull(r(p = 1).problems()); assertEquals("nothing yet", r().made())
    }
}
