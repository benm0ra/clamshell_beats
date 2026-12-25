// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** backup.json, first in a backup file: what's in it, so a second import can tell what's here already. */
@Serializable data class BackupList(val v: Int = 1, val projects: List<BackupItem> = emptyList(), val templates: List<BackupItem> = emptyList())
/** [file]: the entry's name in the backup. [name] and [savedAt] are the project's own. */
@Serializable data class BackupItem(val file: String, val name: String, val savedAt: Long, val starred: Boolean = false)

object BackupCodec {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    fun encode(b: BackupList): String = json.encodeToString(b)
    fun decode(s: String): BackupList? = runCatching { json.decodeFromString<BackupList>(s) }.getOrNull()
}
