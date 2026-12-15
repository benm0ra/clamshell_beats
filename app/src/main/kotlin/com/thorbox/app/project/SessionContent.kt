// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.project

import com.thorbox.model.ProjectFile

/** Switching to an empty pattern must never suppress the first autosave. */
internal fun isEmptySession(p: ProjectFile): Boolean =
    p.clips.all { it.notes.isEmpty() } && p.samplers.isEmpty() && p.automation.isEmpty() &&
        p.song.isEmpty() && p.patterns.all { slot ->
            slot.automation.isEmpty() && slot.clips.all { it.notes.isEmpty() }
        }
