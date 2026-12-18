// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.library

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LibraryTextTest {
    @Test fun dropsOnlyAudioExtensions() {
        assertEquals("Kick_808 01", LibraryText.displayName("Kick_808 01.wav"))
        assertEquals("Break 90", LibraryText.displayName("Break 90.AIFF"))
        assertEquals("notes.txt", LibraryText.displayName("notes.txt"))
        assertEquals("Demo break (90 BPM)", LibraryText.displayName("Demo break (90 BPM)"))
        assertEquals(".wav", LibraryText.displayName(".wav"))
    }

    @Test fun breakPointsAreInvisible() {
        val b = LibraryText.breakable("Kick_Hard-808.v2")
        assertEquals("Kick_Hard-808.v2", b.replace("\u200B", ""))
        assertEquals(3, b.count { it == '\u200B' })
        assertEquals("a_", LibraryText.breakable("a_"))    // nothing after the last character
    }

    @Test fun middleEllipsisKeepsTheNumberedEnd() {
        val n = "KSHMR_Kick_Hard_808_Long_Sub_Tail_01"
        assertEquals(n, LibraryText.middleEllipsis(n, n.length))
        for (keep in 2..n.length - 1) {
            val s = LibraryText.middleEllipsis(n, keep)
            assertTrue(s.length <= keep, "$keep: $s")
            assertTrue('…' in s, "$keep: $s")
        }
        assertTrue(LibraryText.middleEllipsis(n, 16).endsWith("Tail_01"))
        assertTrue(LibraryText.middleEllipsis(n, 16).startsWith("KSHMR"))
        assertEquals("…", LibraryText.middleEllipsis(n, 1))
    }

    @Test fun secondLines() {
        assertEquals("WAV · 176 KB", LibraryText.fileLine("kick.wav", 180_000))
        assertEquals("FLAC · 4.1 MB", LibraryText.fileLine("loop.flac", 4_300_000))
        assertEquals("MP3", LibraryText.fileLine("x.mp3", 0))
        assertEquals("2.41 s · 90 BPM · C MINOR", LibraryText.metaLine(2.414, 90f, "C minor"))
        assertEquals("12 s · 92.5 BPM", LibraryText.metaLine(12.3, 92.5f, null))
        assertEquals("0.50 s", LibraryText.metaLine(0.5, null, ""))
        assertEquals("Drums › Kicks › 808", LibraryText.breadcrumb("Drums/Kicks/808"))
    }

    @Test fun orderStarsFirstThenNameOrRecent() {
        val items = listOf("a", "b", "c", "d", "e")
        val stars = setOf("d")
        val recent = listOf("c", "e", "zz")
        assertEquals(listOf("d", "a", "b", "c", "e"), LibraryText.order(items, { it }, stars, recent, byRecent = false, pinnedOnly = false))
        assertEquals(listOf("d", "c", "e", "a", "b"), LibraryText.order(items, { it }, stars, recent, byRecent = true, pinnedOnly = false))
        assertEquals(listOf("d"), LibraryText.order(items, { it }, stars, recent, byRecent = true, pinnedOnly = true))
        // the star filter with nothing starred shows everything
        assertEquals(items, LibraryText.order(items, { it }, emptySet(), emptyList(), byRecent = false, pinnedOnly = true))
    }

    @Test fun storesRoundTrip() {
        val r = LibraryText.pushRecent(LibraryText.pushRecent(listOf("a", "b"), "b"), "c", cap = 2)
        assertEquals(listOf("c", "b"), r)
        assertEquals(r, LibraryText.decodeRecent(LibraryText.encodeRecent(r)))
        assertEquals(emptyList<String>(), LibraryText.decodeRecent(null))

        var m: Map<String, String> = emptyMap()
        m = LibraryText.putMeta(m, "content://x/1", "2.41 s · 90 BPM", cap = 2)
        m = LibraryText.putMeta(m, "content://x/2", "1.00 s", cap = 2)
        m = LibraryText.putMeta(m, "content://x/1", "2.41 s · 91 BPM", cap = 2)
        m = LibraryText.putMeta(m, "content://x/3", "3.00 s", cap = 2)
        assertEquals(listOf("content://x/1", "content://x/3"), m.keys.toList())   // the oldest (2) went
        assertEquals(m, LibraryText.decodeMeta(LibraryText.encodeMeta(m)))
        assertEquals(emptyMap<String, String>(), LibraryText.decodeMeta("garbage\n\tno key\nkey only\t"))
    }
}
