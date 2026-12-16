// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class BandLayoutTest {
    @Test fun compactAndWideLayouts() {
        assertEquals(listOf(1, 1, 2, 3, 2, 3, 3, 4, 4), (0..8).map { bandColumns(it, false) })
        assertEquals(listOf(1, 1, 2, 3, 4, 3, 3, 4, 4), (0..8).map { bandColumns(it, true) })
    }
}
