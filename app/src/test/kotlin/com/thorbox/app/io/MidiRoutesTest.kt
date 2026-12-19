// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.io

import kotlin.test.Test
import kotlin.test.assertEquals

class MidiRoutesTest {
    private val routes = MidiRoutes()
    private val events = mutableListOf<Pair<Int, Boolean>>()
    private fun send(track: Int, on: Boolean) { events.add(track to on) }

    @Test fun focusChangeKeepsReleasesOnOriginalTrack() {
        routes.note(0, 60, 2, true, ::send)
        routes.pedal(0, 2, true, ::send)
        routes.note(0, 60, 4, false, ::send)
        routes.pedal(0, 4, false, ::send)
        assertEquals(listOf(2 to true, 2 to true, 2 to false, 2 to false), events)
    }

    @Test fun retriggerAndPanicDoNotStrandNotes() {
        routes.note(0, 60, 1, true, ::send)
        routes.note(0, 60, 3, true, ::send)
        routes.clear()
        routes.note(0, 60, 4, false, ::send)
        assertEquals(listOf(1 to true, 1 to false, 3 to true), events)
    }

    @Test fun sharedPitchWaitsForLastChannel() {
        routes.note(0, 60, 1, true, ::send)
        routes.note(1, 60, 1, true, ::send)
        routes.note(1, 60, 1, false, ::send)
        assertEquals(2, events.size)
        routes.note(0, 60, 1, false, ::send)
        assertEquals(1 to false, events.last())
    }
}
