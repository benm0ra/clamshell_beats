// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** backup.json, first in a backup file: what's in it, so a second import can tell what's here already. */
@Serializable data class BackupList(val v: Int = 1, val projects: List<BackupItem> = emptyList(), val templates: List<BackupItem> = emptyList())
/** [file]: the entry's name in the backup, "projects/<the project's id>.clamshell.zip". [name] and [savedAt] are the project's own. */
@Serializable data class BackupItem(val file: String, val name: String, val savedAt: Long, val starred: Boolean = false)

object BackupCodec {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    fun encode(b: BackupList): String = json.encodeToString(b)
    fun decode(s: String): BackupList? = runCatching { json.decodeFromString<BackupList>(s) }.getOrNull()
}

/** Telling what's here already from what isn't, when a backup or a set of sounds comes in. */
object BackupMatch {
    /**
     * A fingerprint of the music in a project: the same after a rename, another save of the same thing, and a trip through a
     * backup. Which track you were looking at and where a finger left an XY pad don't count.
     */
    fun mark(p: ProjectFile): String {
        val c = ProjectClean.clean(p).let { it.copy(version = 0, minReader = 1, name = "", savedAt = 0, focus = FocusDto(), fx = it.fx?.copy(x = emptyList(), y = emptyList())) }
        return java.security.MessageDigest.getInstance("SHA-256").digest(ProjectCodec.encode(c).toByteArray()).joinToString("") { "%02x".format(it) }
    }

    private fun sound(p: SynthPatch) = p.copy(id = PatchId(""), name = "")
    private fun sound(k: DrumKit) = k.copy(name = "")
    /** The sounds of [theirs] that [mine] doesn't have under any name. Two of theirs that sound alike both count: they were both saved. */
    fun newSynths(mine: List<SynthPreset>, theirs: List<SynthPreset>): List<SynthPreset> {
        val have = mine.mapTo(HashSet()) { sound(it.patch) }
        return theirs.filter { sound(it.patch) !in have }.distinctBy { it.name to sound(it.patch) }
    }
    fun newKits(mine: List<KitPreset>, theirs: List<KitPreset>): List<KitPreset> {
        val have = mine.mapTo(HashSet()) { sound(it.kit) }
        return theirs.filter { sound(it.kit) !in have }.distinctBy { it.name to sound(it.kit) }
    }
}
