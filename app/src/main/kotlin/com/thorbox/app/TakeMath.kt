// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app

/** What's left of a mic take when the recording ends, however it ended. Pure, so it's unit-tested. */
internal object TakeMath {
    /**
     * The take's length in bytes: what was [written], but never more than is really [onDisk] (a full storage takes only
     * part of it), in whole frames of 16-bit [channels]. 0 when it's under a twentieth of a second, too short to keep.
     */
    fun usableBytes(written: Long, onDisk: Long, rate: Int, channels: Int): Long {
        val frame = 2L * channels
        val n = minOf(written, onDisk).coerceAtLeast(0L) / frame * frame
        return if (n > rate / 10L * channels) n else 0L
    }
}
