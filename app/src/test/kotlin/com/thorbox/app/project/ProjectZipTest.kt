// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.project

import com.thorbox.model.FactoryPresets
import com.thorbox.model.ProjectCodec
import com.thorbox.model.ProjectFile
import com.thorbox.model.SamplerDto
import com.thorbox.model.StemsDto
import com.thorbox.model.TrackInfo
import com.thorbox.model.TrackKind
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ProjectZipTest {
    private val tmp = Files.createTempDirectory("zip").toFile()
    private val store = ProjectStore(File(tmp, "projects").apply { mkdirs() }, File(tmp, "trash").apply { mkdirs() })
    @AfterTest fun clean() { tmp.deleteRecursively() }

    private val wav = "RIFF....WAVEfmt ".toByteArray() + ByteArray(5000) { (it * 7).toByte() }
    private val beat = ProjectFile(name = "Mine", tracks = listOf(TrackInfo(TrackKind.SAMPLER, "S")), samplers = mapOf(0 to SamplerDto(file = "a.wav")))
    private fun zip(vararg e: Pair<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { o -> ZipOutputStream(o).use { z -> for ((n, b) in e) { z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } } }.toByteArray()
    private fun json(p: ProjectFile = beat) = ProjectCodec.encodeFile(p).toByteArray()
    private fun take(b: ByteArray, l: ProjectZip.Limits = ProjectZip.Limits(), free: Long = Long.MAX_VALUE) = ProjectZip.import(b.inputStream(), store, l, free)
    private fun refused(b: ByteArray, l: ProjectZip.Limits = ProjectZip.Limits(), free: Long = Long.MAX_VALUE): String {
        val m = assertFailsWith<ProjectZip.Refused> { take(b, l, free) }.message!!
        assertEquals(emptyList(), store.root.list()!!.toList(), "left something behind")
        assertEquals(setOf("projects", "trash"), tmp.list()!!.toSet(), "wrote outside")
        return m
    }

    @Test fun thereAndBack() {
        val src = File(tmp, "a.wav").apply { writeBytes(wav) }
        val o = ByteArrayOutputStream(); ProjectZip.exportProject(beat, { src }, o); src.delete()
        val r = assertIs<ProjectZip.Imported.Project>(ProjectZip.import(o.toByteArray().inputStream(), store, rename = { "$it 2" }))
        assertEquals("Mine 2" to 0, r.name to r.missing)
        val p = assertIs<ProjectStore.Opened.Ok>(store.open(r.id)).project
        assertEquals(beat.samplers, p.samplers); assertTrue(wav.contentEquals(store.sample(r.id, "a.wav")!!.readBytes()))
    }

    @Test fun aSplitTravelsWithItsOriginal() {
        val p0 = beat.copy(samplers = mapOf(0 to SamplerDto(file = "a.wav", stems = StemsDto(original = "song.wav", names = listOf("drums"), uris = listOf("content://media/external_primary/audio/media/7")))))
        val o = ByteArrayOutputStream(); val f = File(tmp, "x.wav").apply { writeBytes(wav) }
        ProjectZip.exportProject(p0, { f }, o); f.delete()
        val r = assertIs<ProjectZip.Imported.Project>(take(o.toByteArray()))
        assertEquals(0, r.missing); assertTrue(store.sample(r.id, "song.wav") != null)
        val evil = p0.copy(samplers = mapOf(0 to SamplerDto(file = "a.wav", stems = StemsDto(original = "../../song.wav"))))
        val e = assertIs<ProjectZip.Imported.Project>(take(zip("project.json" to json(evil), "samples/a.wav" to wav)))
        assertEquals(null, assertIs<ProjectStore.Opened.Ok>(store.open(e.id)).project.samplers[0]!!.stems!!.original)
    }

    @Test fun soundsThereAndBack() {
        val s = FactoryPresets.synth.take(3); val k = FactoryPresets.kits.take(2)
        val o = ByteArrayOutputStream(); ProjectZip.exportSounds(s, k, o)
        val r = assertIs<ProjectZip.Imported.Sounds>(take(o.toByteArray()))
        assertEquals(s, r.synths); assertEquals(k, r.kits); assertEquals(0, store.root.list()!!.size)
    }

    @Test fun pathsThatPointOutsideRefuseTheFile() {
        for (n in listOf("../evil.wav", "samples/../../evil.wav", "/etc/evil", "samples\\..\\evil", "C:evil", "samples/./x.wav", "samples/sub/x.wav", "samples/.hidden", "samples/", "samples/a\nb.wav").filter { it != "samples/" })
            refused(zip("project.json" to json(), "samples/a.wav" to wav, n to wav))
    }

    @Test fun otherBadFiles() {
        assertTrue("isn't audio" in refused(zip("project.json" to json(), "samples/a.wav" to "#!/bin/sh\nrm -rf /\n".toByteArray())))
        assertTrue("twice" in refused(zip("project.json" to json(), "samples/a.wav" to wav, "samples/A.wav" to wav)))
        assertTrue("isn't a Clamshell" in refused(zip("notes.txt" to "hi".toByteArray())))
        assertTrue("isn't a Clamshell" in refused("not a zip at all".toByteArray()))
        assertTrue("damaged" in refused(zip("project.json" to json().copyOf(200))))
        assertTrue("newer" in refused(zip("project.json" to """{"version":9,"minReader":9}""".toByteArray())))
        assertTrue("no project" in refused(zip("project.json" to "{}".toByteArray())))
        refused(zip("project.json" to json(), "samples/a.wav" to wav).let { it.copyOf(it.size / 2) })
        assertTrue("no sounds" in refused(zip("synths.json" to "[]".toByteArray())))
    }

    @Test fun aBombIsCountedAsItComesOut() {
        val big = "RIFF".toByteArray() + ByteArray(4 shl 20)                   // 4 MB of nothing: a few KB in the zip
        val b = zip("project.json" to json(), "samples/a.wav" to big)
        assertTrue(b.size < 100_000)
        assertTrue("too big" in refused(b, ProjectZip.Limits(sampleBytes = 1 shl 20)))
        assertTrue("room" in refused(b, free = 1L shl 20))
        assertTrue("too big" in refused(zip("project.json" to ByteArray(2 shl 20) { ' '.code.toByte() }), ProjectZip.Limits(jsonBytes = 1 shl 20)))
        refused(zip(*Array(300) { "junk$it" to ByteArray(0) }))
    }

    @Test fun aMissingSampleIsSaidAndStraysAreDropped() {
        val r = assertIs<ProjectZip.Imported.Project>(take(zip("samples/stray.wav" to wav, "project.json" to json(), "__MACOSX/._x" to ByteArray(3))))
        assertEquals(1, r.missing); assertEquals(0, store.samples(r.id).list()!!.size)
    }
}
