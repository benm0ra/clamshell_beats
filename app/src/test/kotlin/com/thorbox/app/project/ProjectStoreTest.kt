// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.project

import com.thorbox.model.DemoSong
import com.thorbox.model.ProjectCodec
import com.thorbox.model.ProjectFile
import com.thorbox.model.ProjectRead
import com.thorbox.model.SamplerDto
import com.thorbox.model.StemsDto
import com.thorbox.model.TrackInfo
import com.thorbox.model.TrackKind
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProjectStoreTest {
    private class PowerCut : Error()
    private val tmp = Files.createTempDirectory("projects").toFile()
    private var clock = 1_800_000_000_000L
    private var cutAt = -1; private var steps = 0
    private val log = ArrayList<String>()
    private val store = ProjectStore(File(tmp, "projects").apply { mkdirs() }, File(tmp, "trash").apply { mkdirs() }, SafeFiles { s -> log += s; if (steps++ == cutAt) throw PowerCut() }) { clock }
    @AfterTest fun clean() { tmp.deleteRecursively() }

    private fun beat(name: String, vararg samples: String) = ProjectFile(name = name, savedAt = clock, tracks = samples.map { TrackInfo(TrackKind.SAMPLER, it) }.ifEmpty { listOf(TrackInfo(TrackKind.SYNTH, "S")) },
        samplers = samples.withIndex().associate { (i, n) -> i to SamplerDto(file = n) })
    private fun wav(id: String, name: String) = File(store.samples(id).apply { mkdirs() }, name).writeText("RIFF$name")
    private fun save(id: String, p: ProjectFile, keep: Boolean = false, inUse: Set<String> = emptySet()) = store.save(id, p, keep = keep, inUse = inUse)
    private fun opened(id: String) = assertIs<ProjectStore.Opened.Ok>(store.open(id))
    private fun main(id: String) = File(store.dir(id), ProjectStore.MAIN)
    private fun samples(id: String) = store.samples(id).list()!!.toSet()
    private fun fixture(n: String) = javaClass.getResource("/projects/$n")!!.readText()

    @Test fun savesAndOpens() {
        val id = store.newId(); wav(id, "a.wav")
        save(id, beat("One", "a.wav"))
        assertEquals("One", opened(id).project.name); assertNull(opened(id).from)
        assertEquals(listOf("One"), store.list().map { it.meta.name })
    }

    /** The power goes at every single step of a save: what opens is the old beat or the new one, whole, with its samples; and the next save works. */
    @Test fun powerCutAtEveryStep() {
        var k = 0
        while (true) {
            val id = store.newId(); cutAt = -1
            wav(id, "a.wav"); save(id, beat("Old", "a.wav"))
            clock += 10 * 60_000                                              // long enough ago that the old save also becomes a version
            wav(id, "b.wav"); steps = 0; cutAt = k
            val done = try { save(id, beat("New", "b.wav"), keep = true); true } catch (e: PowerCut) { false }
            cutAt = -1
            val o = opened(id)
            assertTrue(o.project.name in setOf("Old", "New"), "step $k: ${o.project.name}")
            assertTrue(o.project.samplers.values.all { store.sample(id, it.file!!) != null }, "step $k lost a sample")
            assertTrue(store.list().any { it.meta.id == id && !it.damaged }, "step $k: gone from the list")
            clock += 1000; save(id, beat("Next", "b.wav"))
            assertEquals("Next", opened(id).project.name)
            if (done) { assertTrue(k > 10, "only $k steps?"); return }
            k++
        }
    }

    @Test fun aFullDiskKeepsTheOldSave() {
        val full = ProjectStore(store.root, File(tmp, "trash"), SafeFiles { if (it.startsWith("sync ") && !it.startsWith("sync folder")) throw IOException("No space left on device") }) { clock }
        val id = store.newId(); save(id, beat("Old"))
        assertFailsWith<IOException> { full.save(id, beat("New")) }
        assertEquals("Old", opened(id).project.name)
        assertTrue(store.dir(id).walk().none { it.name.endsWith(".tmp") }, "left half a file behind")
    }

    @Test fun aDamagedSaveFallsBackAndIsKept() {
        val id = store.newId(); save(id, beat("One")); clock += 1000; save(id, beat("Two"))
        main(id).writeText(main(id).readText().dropLast(40))
        val o = opened(id)
        assertEquals("One", o.project.name); assertEquals(clock - 1000, o.from)
        // saving again puts the harmed file aside and doesn't let it replace the good one
        clock += 1000; save(id, beat("Three"))
        assertEquals("Three", opened(id).project.name)
        assertTrue(store.dir(id).list()!!.any { it.startsWith("damaged-") })
        assertEquals("One", assertIs<ProjectRead.Ok>(ProjectCodec.read(File(store.dir(id), ProjectStore.PREVIOUS).readText())).project.name)
    }

    @Test fun aMissingSaveFallsBackToAVersion() {
        val id = store.newId(); save(id, beat("One"), keep = true); main(id).delete()
        assertEquals("One", opened(id).project.name)
        main(id).delete(); File(store.dir(id), "versions").deleteRecursively()
        assertIs<ProjectStore.Opened.Lost>(store.open(id)); assertIs<ProjectStore.Opened.Lost>(store.open("nothing"))
    }

    @Test fun aNewerAppsFileIsNeverTouched() {
        val id = store.newId(); save(id, beat("One")); clock += 1000; save(id, beat("Two"))
        val future = """{"version":9,"minReader":9,"name":"Future"}"""; main(id).writeText(future)
        assertEquals(9, assertIs<ProjectStore.Opened.NewerApp>(store.open(id)).format)
        assertFailsWith<ProjectStore.Newer> { save(id, beat("Three")) }
        assertFailsWith<ProjectStore.Newer> { store.rename(id, "Mine") }
        assertEquals(future, main(id).readText())
        File(store.dir(id), ProjectStore.META).delete()
        assertTrue(store.list().single().newer)
    }

    @Test fun oldProjectsOpenAsTheyWere() {
        val d = File(store.root, "a1b2c3d4-e5f").apply { mkdirs() }
        File(d, ProjectStore.MAIN).writeText(fixture("project-v1.json")); File(d, ProjectStore.META).writeText(fixture("meta-v1.json"))
        wav(d.name, "t1-break.wav")
        val o = opened(d.name)
        assertEquals(ProjectCodec.decode(fixture("project-v1.json")), o.project); assertNull(o.carry)
        assertEquals("CLASSIC", o.project.samplers[0]?.algo); assertNull(o.project.fx); assertEquals(87.5f, o.project.transport.bpm)
        // its card gets its picture the first time it's listed
        val card = store.list().single().meta
        assertEquals("Night Drive", card.name); assertEquals(1_795_000_000_000, card.savedAt); assertEquals(1, card.beat.size)
        // the first save by this app keeps the file as the old app left it
        clock += 1; save(d.name, o.project.copy(name = "Changed", savedAt = clock))
        assertEquals("Night Drive", store.versions(d.name).single().meta?.name)
    }

    @Test fun versionsRollAndKeptOnesStay() {
        val id = store.newId()
        save(id, beat("v")); clock += 1000
        assertEquals(1, save(id, beat("kept"), keep = true)); assertEquals(1, store.versions(id).count { it.number == 0 })
        clock += 1000; save(id, beat("soon after"))                           // 2 s after the last one: no new automatic version
        assertEquals(1, store.versions(id).count { it.number == 0 })
        repeat(200) { clock += 3 * 3_600_000L; save(id, beat("s$it")) }       // 25 days, every 3 hours
        val auto = store.versions(id).filter { it.number == 0 }
        assertTrue(auto.size in ProjectStore.KEEP_RECENT..ProjectStore.KEEP_RECENT + ProjectStore.KEEP_DAYS, "${auto.size}")
        assertTrue(auto.last().time < clock - 5 * ProjectStore.DAY_MS, "nothing left from last week")
        assertEquals("kept", store.versions(id).single { it.number == 1 }.meta?.name)
        assertEquals(2, save(id, beat("again"), keep = true))
    }

    @Test fun restoringAVersionCanBeTakenBack() {
        val id = store.newId(); save(id, beat("Song").copy(masterDb = -1f), keep = true); clock += 1000; save(id, beat("Song").copy(masterDb = -9f)); clock += 1000
        store.restore(id, store.versions(id).single { it.number == 1 }.file)
        assertEquals(-1f, opened(id).project.masterDb)
        val back = store.versions(id).first { it.number == 0 && (File(store.dir(id), "versions/${it.file}").readText().contains("-9.0")) }
        clock += 1000; store.restore(id, back.file)
        assertEquals(-9f, opened(id).project.masterDb)
        assertFailsWith<IOException> { store.restore(id, "../../x.json") }
    }

    @Test fun sweepingNeverTakesASampleAVersionUses() {
        val id = store.newId()
        wav(id, "one.wav"); save(id, beat("1", "one.wav"), keep = true)
        clock += 1000; wav(id, "two.wav"); save(id, beat("2", "two.wav"))
        clock += 1000; wav(id, "three.wav"); save(id, beat("3", "three.wav"), inUse = setOf("stem.wav"))
        assertEquals(setOf("one.wav", "two.wav", "three.wav"), samples(id))   // kept version, the save before, now
        wav(id, "stem.wav"); wav(id, "orphan.wav"); clock += 1000; save(id, beat("4", "three.wav"), inUse = setOf("stem.wav"))
        assertFalse("orphan.wav" in samples(id)); assertTrue("stem.wav" in samples(id))
        for (v in store.versions(id)) v.meta?.let { store.restore(id, v.file); assertTrue(opened(id).project.samplers.values.all { s -> store.sample(id, s.file!!) != null }) }
    }

    @Test fun aSplitKeepsTheSampleItCameFrom() {
        fun split(name: String) = beat(name, "drums.wav").let { p -> p.copy(samplers = p.samplers.mapValues { (_, s) -> s.copy(stems = StemsDto(original = "song.wav", names = listOf("drums"), playing = 0)) }) }
        val id = store.newId(); wav(id, "drums.wav"); wav(id, "song.wav")
        repeat(4) { save(id, split("$it")); clock += 1000 }
        assertEquals(setOf("drums.wav", "song.wav"), samples(id))
        assertEquals("song.wav", opened(id).project.samplers[0]!!.stems!!.original)
        val copy = store.duplicate(id, "copy"); store.delete(id); store.purge(id)
        assertEquals("RIFFsong.wav", store.sample(copy, "song.wav")!!.readText())
    }

    @Test fun anUnreadableVersionStopsTheSweep() {
        val id = store.newId(); wav(id, "a.wav"); save(id, beat("1", "a.wav"), keep = true)
        File(store.dir(id), "versions/${store.versions(id).first().file}").writeText("{\"vers")
        wav(id, "b.wav"); clock += 1000; save(id, beat("2", "b.wav")); clock += 1000; save(id, beat("3", "b.wav"))
        assertTrue("a.wav" in samples(id))
    }

    @Test fun aSaveReadsNoVersionsWhenEverySampleIsUsed() {
        val id = store.newId(); wav(id, "a.wav"); wav(id, "stem.wav")
        repeat(6) { save(id, beat("$it", "a.wav"), keep = true, inUse = setOf("stem.wav")); clock += 10 * 60_000 }
        var before = store.reads; save(id, beat("last", "a.wav"), inUse = setOf("stem.wav")); assertEquals(before, store.reads)
        // a sample nobody has claimed: now it has to look, and only an unused one goes
        wav(id, "b.wav"); clock += 1000; save(id, beat("b", "b.wav")); before = store.reads
        clock += 1000; save(id, beat("b2", "b.wav")); assertTrue(store.reads > before)
        assertEquals(setOf("a.wav", "b.wav"), samples(id))
        assertEquals(emptyList(), store.sweep(id))
    }

    @Test fun aPinnedProjectKeepsItsSamplesThroughSaves() {
        val id = store.newId(); wav(id, "a.wav"); save(id, beat("1", "a.wav"))
        val pin = store.pin(id)
        fun later(n: Int) { wav(id, "b.wav"); repeat(n) { clock += 1; save(id, beat("b$it", "b.wav")) }
            store.versions(id).forEach { File(store.dir(id), "versions/${it.file}").delete() }; clock += 1; save(id, beat("b", "b.wav")) }
        later(3); assertEquals(setOf("a.wav", "b.wav"), samples(id)); assertNotNull(store.pinnedSample(id, "a.wav"))
        store.delete(id); assertNotNull(store.pinnedSample(id, "a.wav")); assertNull(store.pinnedSample(id, "../project.json")); store.undelete(id)
        pin.close(); clock += 1; save(id, beat("c", "b.wav")); assertEquals(setOf("b.wav"), samples(id))
    }

    @Test fun onlyTheSameProjectCountsAsClosingTheAppTwice() {
        var t = OpenTries(null, 0)
        fun open(id: String, first: Boolean) { t = t.opening(id, first) }
        // two different ones, then the same one twice, all in one session: nothing crashed
        open("a", true); open("b", false); assertFalse(t.tooMany("a") || t.tooMany("b"))
        open("a", false); open("a", false); assertFalse(t.tooMany("a"))
        // the app closed while a was opening, and again
        open("a", true); assertTrue(t.tooMany("a")); assertFalse(t.tooMany("b"))
        open("b", true); assertFalse(t.tooMany("a") || t.tooMany("b"))
        // what an older version of the app had counted still counts
        assertTrue(OpenTries(null, 2).tooMany("a")); assertEquals(2, OpenTries(null, 1).opening("a", true).count)
    }

    @Test fun duplicatesStandAlone() {
        val id = store.newId(); wav(id, "a.wav"); save(id, beat("1", "a.wav"))
        val copy = store.duplicate(id, "1 copy")
        assertEquals(setOf("1", "1 copy"), store.list().map { it.meta.name }.toSet())
        store.delete(id); store.purge(id)
        assertEquals("RIFFa.wav", store.sample(copy, "a.wav")!!.readText())
    }

    @Test fun halfACopyNeverShows() {
        val id = store.newId(); wav(id, "a.wav"); save(id, beat("1", "a.wav"))
        for (k in 0..20) { steps = 0; cutAt = k; val ok = try { store.duplicate(id, "copy"); true } catch (e: PowerCut) { false }; cutAt = -1
            if (ok) break
            assertTrue(store.list().all { it.meta.name == "1" || opened(it.meta.id).project.samplers.values.all { s -> store.sample(it.meta.id, s.file!!) != null } })
        }
        store.tidy(); assertTrue(store.root.list()!!.none { it.startsWith(".part") })
    }

    @Test fun deletedComesBackWithEverything() {
        val id = store.newId(); wav(id, "a.wav"); save(id, beat("1", "a.wav"), keep = true); store.star(id, true)
        store.delete(id)
        assertTrue(store.list().isEmpty()); assertEquals("1", store.deleted().single().meta.name)
        store.tidy(); store.undelete(id)
        val e = store.list().single(); assertTrue(e.starred); assertEquals(1, e.kept); assertEquals(setOf("a.wav"), samples(id))
        store.delete(id); clock += 31 * ProjectStore.DAY_MS; store.tidy(); assertTrue(store.deleted().isEmpty())
    }

    @Test fun aSampleNameCantLeaveTheFolder() {
        val id = store.newId(); save(id, beat("1")); File(tmp, "secret").writeText("x")
        for (n in listOf("../../../secret", "/etc/passwd", "..", ".", "a/b.wav", "")) assertNull(store.sample(id, n))
        assertFailsWith<IllegalArgumentException> { store.dir("../trash") }
    }

    @Test fun namesNeverClash() {
        assertEquals("Beat", ProjectStore.freeName(" Beat ", emptyList())); assertEquals("Beat 2", ProjectStore.freeName("beat", listOf("Beat")).replaceFirstChar { it.uppercase() })
        assertEquals("Beat 4", ProjectStore.freeName("Beat 2", listOf("Beat", "Beat 2", "Beat 3"))); assertEquals("Untitled", ProjectStore.freeName("\n", emptyList()))
    }

    @Test fun aListWithoutCardsIsRebuilt() {
        val id = store.newId(); save(id, DemoSong.project()); File(store.dir(id), ProjectStore.META).writeText("garbage")
        assertEquals(DemoSong.NAME, store.list().single().meta.name)
        assertNotNull(ProjectCodec.decodeMeta(File(store.dir(id), ProjectStore.META).readText()))
        File(store.root, "leftover").mkdirs(); assertEquals(1, store.list().size)
    }
}
