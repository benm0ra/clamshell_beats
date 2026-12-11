// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.export

/**
 * EXPORT's size estimate, for the summary line before you press EXPORT (issue #11). WAV is exact apart from
 * the tail (counted as the 1 s the exporter allows for it); FLAC is "about" 60 % of that, since how well
 * music compresses depends on the music.
 */
object ExportSize {
    /** Bytes for [files] stereo files of [seconds] (plus a 1 s [tail]) at [rate] Hz and [bits] bits. */
    fun bytes(seconds: Double, tail: Boolean, files: Int, rate: Int, bits: Int, flac: Boolean): Long {
        val secs = seconds.coerceAtLeast(0.0) + (if (tail) 1.0 else 0.0)
        val pcm = secs * rate * 2 * (bits / 8.0)
        val each = if (flac) pcm * 0.6 else pcm + 44            // a WAV's header is 44 bytes
        return (each * files.coerceAtLeast(0)).toLong()
    }

    /** "~48 MB" / "~640 KB" (always rounded, always "about"). */
    fun label(bytes: Long): String = when {
        bytes >= 10L * 1024 * 1024 -> "~${(bytes / (1024.0 * 1024.0)).let { Math.round(it) }} MB"
        bytes >= 1024L * 1024 -> "~${String.format(java.util.Locale.US, "%.1f", bytes / (1024.0 * 1024.0))} MB"
        else -> "~${(bytes / 1024.0).let { Math.round(it).coerceAtLeast(1) }} KB"
    }
}
