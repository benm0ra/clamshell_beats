// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app

/**
 * The license texts inside the app (SET → SYSTEM → LICENSES). The build copies them from the repository into
 * assets/[DIR] (app/build.gradle.kts, LicenseAssets), so what the app shows is what the repository says.
 */
object Licenses {
    const val DIR = "licenses"
    const val SOURCE = "github.com/benm0ra/clamshell_beats"

    /** One text: its [file] in the repository, what it covers, the license's name, and where it is in the app's assets. */
    data class Doc(val file: String, val title: String, val license: String, val asset: String = "$DIR/${file.substringAfterLast('/')}")

    private const val TEXTS = "third_party/licenses"
    val docs = listOf(
        Doc("LICENSE", "Clamshell Beats", "GNU General Public License, version 3 or later"),
        Doc("NOTICE", "Credits", "Everything the app is built with, and who made it"),
        Doc("app/src/main/assets/vox/LICENSE.txt", "VOX kits", "ElevenLabs' terms: use them in your music, not to train AI", asset = "vox/LICENSE.txt"),
        Doc("$TEXTS/GPL-2.0-or-later-AbletonLink.md", "Ableton Link", "GNU General Public License, version 2 or later"),
        Doc("$TEXTS/BSL-1.0-asio.txt", "asio", "Boost Software License 1.0"),
        Doc("$TEXTS/Apache-2.0.txt", "Oboe, AndroidX, Compose, Kotlin", "Apache License 2.0"),
        Doc("$TEXTS/Apache-2.0-LLVM-libcxx.txt", "LLVM libc++", "Apache License 2.0 with LLVM exceptions"),
        Doc("$TEXTS/OFL-1.1-Anton.txt", "Anton (font)", "SIL Open Font License 1.1"),
        Doc("$TEXTS/OFL-1.1-ArchivoBlack.txt", "Archivo Black (font)", "SIL Open Font License 1.1"),
        Doc("$TEXTS/OFL-1.1-Doto.txt", "Doto (font)", "SIL Open Font License 1.1"),
        Doc("$TEXTS/OFL-1.1-Inter.txt", "Inter (font)", "SIL Open Font License 1.1"),
        Doc("$TEXTS/OFL-1.1-JetBrainsMono.txt", "JetBrains Mono (font)", "SIL Open Font License 1.1"),
    )

    private val gap = Regex("\n[ \t]*(?:\n[ \t]*)*\n")

    /** The text in paragraphs, so a long license is laid out a piece at a time and its sentences wrap to the screen. */
    fun paragraphs(text: String): List<String> =
        text.replace("\r\n", "\n").replace('\u000c', '\n').split(gap).map { it.trim('\n').trimEnd() }.filter { it.isNotBlank() }.map(::unwrap)

    /** Joins lines that were only broken to fit 80 columns; short lines, headings, rules, links and lists keep their breaks. */
    private fun unwrap(paragraph: String): String {
        val lines = paragraph.lines().map { it.trimEnd() }
        return buildString {
            append(lines[0])
            for ((line, next) in lines.zipWithNext()) {
                val start = next.trimStart()
                val sameSentence = line.length >= WRAPPED && line.last() !in ".:>" && "://" !in line.substringAfterLast(' ') && line.any { it.isLetter() } &&
                    indent(next) <= indent(line) && start.first().isLetterOrDigit() && !start.startsWith("http")
                if (sameSentence) append(' ').append(start) else append('\n').append(next)
            }
        }
    }

    private fun indent(line: String) = line.length - line.trimStart().length

    /** A line this long was broken by the 80-column limit, not by its writer. */
    private const val WRAPPED = 55
}
