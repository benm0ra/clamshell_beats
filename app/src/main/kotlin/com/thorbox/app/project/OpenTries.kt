// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.project

/**
 * How many launches in a row ended while project [id] was opening. Two means it's what closes the app, so the next launch
 * doesn't open it. [id] null: counted by an older version of the app, which didn't say which project.
 */
data class OpenTries(val id: String?, val count: Int) {
    private fun about(p: String) = id == null || id == p
    /** Project [p] is about to open. [first]: the first one since the app started; if it isn't, the one before it opened without a crash. */
    fun opening(p: String, first: Boolean) = OpenTries(p, if (first && about(p)) count + 1 else 1)
    fun tooMany(p: String) = count >= 2 && about(p)
}
