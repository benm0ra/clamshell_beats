// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import com.thorbox.app.project.ProjectStore
import com.thorbox.model.ProjectMeta
import kotlin.test.Test
import kotlin.test.assertEquals

class ProjectOrderTest {
    private fun e(name: String, at: Long, bpm: Float, key: String = "", star: Boolean = false) = ProjectStore.Entry(ProjectMeta(name, name, at, 1, bpm, key = key), star)
    private val all = listOf(e("night bus", 1, 140f, "C minor"), e("Crates", 3, 90f, "F major", star = true), e("Attic", 2, 90f, "C minor"))
    private fun names(q: String = "", s: ProjectsUi.Sort = ProjectsUi.Sort.RECENT, star: Boolean = false) = ProjectOrder.shown(all, q, s, star).map { it.meta.name }

    @Test fun sorts() {
        assertEquals(listOf("Crates", "Attic", "night bus"), names())
        assertEquals(listOf("Attic", "Crates", "night bus"), names(s = ProjectsUi.Sort.NAME))
        assertEquals(listOf("Attic", "Crates", "night bus"), names(s = ProjectsUi.Sort.TEMPO))
    }
    @Test fun findsByNameKeyAndTempo() {
        assertEquals(listOf("night bus"), names("NIGHT")); assertEquals(listOf("Attic", "night bus"), names("c minor"))
        assertEquals(listOf("Attic"), names("minor 90")); assertEquals(emptyList(), names("zzz")); assertEquals(listOf("Crates"), names(star = true))
    }
}
