// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.groove

import kotlin.test.Test
import kotlin.test.assertEquals

class AutomationTest {
    @Test fun constantLaneReturnsAfterManualOverride() {
        var now = 1000L
        val auto = Automation { now }
        val key = Automation.volKey(0)
        auto.lanes.value = mapOf(key to listOf(Automation.Point(0, -6f)))
        val output = mutableListOf<Float>()
        fun play() = auto.play(0.0, { 960 }) { _, value -> output.add(value) }
        play()
        auto.touch(key, false, 0.0, 960, -3f)
        now += 399
        play()
        assertEquals(listOf(-6f), output)
        now++
        play()
        play()
        assertEquals(listOf(-6f, -6f), output)
    }

    @Test fun newProjectDoesNotInheritTouchGrace() {
        val auto = Automation { 1000L }
        val key = Automation.fxYKey(2)
        auto.suspendLane(key)
        auto.clearAll()
        auto.lanes.value = mapOf(key to listOf(Automation.Point(0, 0.75f)))
        var result = 0f
        auto.play(0.0, { 960 }) { _, value -> result = value }
        assertEquals(0.75f, result)
    }
}
