// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The LICENSES screen shows every license text the repository has. (Gradle runs unit tests in the module's folder.) */
class LicensesTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "NOTICE").exists() }
    private val listed = Licenses.docs.map { it.file }

    @Test fun everyTextIsThere() {
        for (d in Licenses.docs) assertTrue(File(root, d.file).length() > 0, "${d.title}: no ${d.file}")
        assertEquals(Licenses.docs.size, Licenses.docs.map { it.asset }.toSet().size, "two texts share a name in the app")
    }
    @Test fun everyLicenseInTheRepositoryIsListed() {
        for (f in File(root, "third_party/licenses").list()!!) assertTrue("third_party/licenses/$f" in listed, "$f isn't on the LICENSES screen")
    }
    @Test fun everythingCreditedHasItsLicense() {
        val named = Regex("(?:third_party/licenses|app/src/main/assets)/\\S+\\.(?:txt|md)").findAll(File(root, "NOTICE").readText()).map { it.value }.toSet()
        assertTrue(named.size >= 9)
        for (f in named) assertTrue(f in listed, "NOTICE names $f, which isn't on the LICENSES screen")
    }
    @Test fun noWordIsLost() {
        fun words(s: String) = s.split(Regex("\\s+")).filter { it.isNotEmpty() }
        for (d in Licenses.docs) {
            val t = File(root, d.file).readText()
            val p = Licenses.paragraphs(t)
            assertEquals(words(t), p.flatMap(::words), d.file)
            assertTrue(p.all { it.length < 4000 }, "${d.file}: a paragraph too long to lay out in one piece")
        }
    }
    @Test fun sentencesWrapToTheScreen() {
        assertEquals(listOf("  The licenses for most software and other practical works are designed to take away your freedom."),
            Licenses.paragraphs("  The licenses for most software and other practical works are designed\nto take away your freedom.\n"))
        // a link, and an entry's details under its name, stay on lines of their own
        for (kept in listOf("  Oboe (com.google.oboe:oboe) - Copyright The Android Open Source Project\n    Licensed under the Apache License",
            "    Licensed under the Apache License, Version 2.0 - Apache-2.0.txt\n    https://github.com/google/oboe", "Preamble\nshort",
            "  Terms of Service:        https://elevenlabs.io/terms-of-use\n  Prohibited Use Policy:   https://elevenlabs.io/use-policy"))
            assertEquals(listOf(kept), Licenses.paragraphs(kept))
    }
}
