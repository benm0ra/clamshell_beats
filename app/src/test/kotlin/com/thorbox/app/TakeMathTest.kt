// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app

import kotlin.test.Test
import kotlin.test.assertEquals

class TakeMathTest {
    @Test fun aWholeTakeIsKeptWhole() {
        assertEquals(96_000L, TakeMath.usableBytes(96_000, 96_000, 48000, 1))
        assertEquals(192_000L, TakeMath.usableBytes(192_000, 192_000, 48000, 2))
    }
    @Test fun aFullStorageKeepsWhatReachedTheDisk() {
        assertEquals(65_536L, TakeMath.usableBytes(200_000, 65_536, 48000, 1))
    }
    @Test fun onlyWholeFramesCount() {
        assertEquals(65_536L, TakeMath.usableBytes(200_000, 65_537, 48000, 1))
        assertEquals(65_536L, TakeMath.usableBytes(200_000, 65_539, 48000, 2))
    }
    @Test fun tooShortIsNothing() {
        assertEquals(0L, TakeMath.usableBytes(4_800, 4_800, 48000, 1))
        assertEquals(4_802L, TakeMath.usableBytes(4_802, 4_802, 48000, 1))
        assertEquals(0L, TakeMath.usableBytes(9_600, 9_600, 48000, 2))
        assertEquals(0L, TakeMath.usableBytes(500_000, 0, 48000, 1))
    }
}
