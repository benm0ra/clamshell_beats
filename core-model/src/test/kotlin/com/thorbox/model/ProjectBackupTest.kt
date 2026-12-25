// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class ProjectBackupTest {
    private val synths = FactoryPresets.synth.take(3).map { it.copy(user = true) }
    private val kits = FactoryPresets.kits.take(2).map { it.copy(user = true) }

    @Test fun aSoundYouHaveUnderAnotherNameIsntNew() {
        val mine = synths.map { it.copy(name = it.name + " 2", patch = it.patch.copy(name = it.name + " 2")) }
        assertEquals(emptyList(), BackupMatch.newSynths(mine, PresetCodec.decodeSynth(PresetCodec.encodeSynth(synths))))
        assertEquals(emptyList(), BackupMatch.newKits(kits.map { it.copy(name = "X", kit = it.kit.copy(name = "X")) }, PresetCodec.decodeKits(PresetCodec.encodeKits(kits))))
        assertEquals(synths, BackupMatch.newSynths(emptyList(), synths)); assertEquals(kits, BackupMatch.newKits(emptyList(), kits))
    }

    @Test fun aChangedSoundIsNew() {
        val p = synths[0].let { it.copy(patch = it.patch.copy(cutoffHz = it.patch.cutoffHz + 1f)) }
        assertEquals(listOf(p), BackupMatch.newSynths(synths, listOf(p, synths[1], p)))
        val twin = synths[0].copy(name = "TWIN")
        assertEquals(listOf(synths[0], twin), BackupMatch.newSynths(emptyList(), listOf(synths[0], twin)))
    }

    @Test fun theSameMusicHasTheSameMark() {
        val p = DemoSong.project(); val mark = BackupMatch.mark(p)
        assertEquals(mark, BackupMatch.mark(p.copy(name = "Else", savedAt = 5, version = 2, focus = FocusDto(1, 2, 3, 4))))
        assertEquals(mark, BackupMatch.mark((ProjectCodec.read(ProjectCodec.encodeFile(p)) as ProjectRead.Ok).project))
        assertNotEquals(mark, BackupMatch.mark(p.copy(masterDb = p.masterDb - 1f)))
        assertNotEquals(mark, BackupMatch.mark(p.copy(clips = p.clips.map { it.copy(notes = it.notes.drop(1)) })))
    }
}
