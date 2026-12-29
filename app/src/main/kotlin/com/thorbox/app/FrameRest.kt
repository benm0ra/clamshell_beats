// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app

/**
 * When the drawing may rest. Meters, playheads and step grids redraw with every frame while something sounds or somebody
 * is at the controls. [AFTER] seconds after the last of that they've all settled, so ten times a second is plenty: whatever
 * changes without a touch (a saved setting, a MIDI knob) still shows at once to the eye. The first busy frame is drawn.
 */
class FrameRest {
    private var quiet = 0f
    private var owed = 0f
    var resting = false; private set

    /** Somebody touched a screen, a button or a stick. */
    fun stir() { quiet = 0f }

    /** Once per vsync, [dt] seconds after the last: is this frame one to draw? */
    fun draw(busy: Boolean, dt: Float): Boolean {
        quiet = if (busy) 0f else quiet + dt
        resting = quiet >= AFTER
        owed += dt
        if (resting && owed < EVERY) return false
        owed = 0f
        return true
    }

    companion object {
        /** Longer than any meter's fall, afterglow or the landscape's sinking takes. */
        const val AFTER = 5f
        const val EVERY = 0.1f
    }
}
