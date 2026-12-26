// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.input

/**
 * What each button that's down is holding, and how to let go of it. A press writes down its own release, so the
 * release does the right thing whatever has changed since: NAV, LIVE, another screen, deck, track or pad.
 * Main thread only, and no Android in it (HeldButtonsTest).
 */
class HeldButtons {
    private val holds = LinkedHashMap<Int, () -> Unit>()

    /** Button [key] went down and holds something; [letGo] ends it. (If its last release was lost, that one ends first.) */
    fun press(key: Int, letGo: () -> Unit) { release(key); holds[key] = letGo }

    /** Button [key] came up. False when it wasn't holding anything. */
    fun release(key: Int): Boolean {
        val letGo = holds.remove(key) ?: return false
        letGo()
        return true
    }

    /** Everything lets go, in the order it was pressed. The releases that come later find nothing to do. */
    fun releaseAll() { while (holds.isNotEmpty()) release(holds.keys.first()) }

    operator fun contains(key: Int) = key in holds
}

/**
 * One thing a trigger holds once it's pulled past [at]. It only starts on a fresh pull, when it [may][pull]; once
 * started it follows the trigger and ends with it, whatever is on the screen by then.
 */
class TriggerHold(private val at: Float) {
    enum class Does { NOTHING, DOWN, MOVE, UP }
    var on = false; private set
    private var last = 0f

    /** It ends now, with the trigger still pulled: it takes a fresh pull to start again. */
    fun letGo() { on = false }

    fun pull(v: Float, may: Boolean): Does {
        val fresh = last < at && v >= at
        last = v
        return when {
            on && v >= at -> Does.MOVE
            on -> { on = false; Does.UP }
            fresh && may -> { on = true; Does.DOWN }
            else -> Does.NOTHING
        }
    }
}

/** Which of our windows (one per screen) has the input focus: when none has, the controller plays another app. */
class FocusedWindows {
    private val on = ArrayList<Any>()
    val none: Boolean get() = on.isEmpty()
    fun set(window: Any, has: Boolean) { on.removeAll { it === window }; if (has) on += window }
    fun clear() = on.clear()
}
