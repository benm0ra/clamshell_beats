// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.export

import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.Test

class ExportSizeTest {
    @Test fun wavIsSecondsTimesRateTimesChannelsTimesBytes() {
        // 10 s, no tail, one 24-bit 48 kHz file: 10 × 48000 × 2 × 3 + the 44-byte header
        assertEquals(2_880_044L, ExportSize.bytes(10.0, tail = false, files = 1, rate = 48000, bits = 24, flac = false))
    }

    @Test fun theTailAddsASecondAndStemsMultiply() {
        val one = ExportSize.bytes(41.0, tail = true, files = 1, rate = 48000, bits = 16, flac = false)
        assertEquals(42L * 48000 * 2 * 2 + 44, one)
        assertEquals(one * 4, ExportSize.bytes(41.0, tail = true, files = 4, rate = 48000, bits = 16, flac = false))
    }

    @Test fun flacIsAboutSixtyPercent() {
        val wav = ExportSize.bytes(60.0, false, 1, 44100, 24, flac = false)
        val flac = ExportSize.bytes(60.0, false, 1, 44100, 24, flac = true)
        assertTrue(flac in (wav * 0.55).toLong()..(wav * 0.65).toLong())
    }

    @Test fun labels() {
        assertEquals("~48 MB", ExportSize.label(48L * 1024 * 1024 + 1000))
        assertEquals("~2.7 MB", ExportSize.label(2_880_044L))
        assertEquals("~640 KB", ExportSize.label(640L * 1024))
    }
}
