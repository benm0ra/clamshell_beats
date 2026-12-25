// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.groove

import androidx.compose.runtime.mutableIntStateOf

/**
 * The MIXER's strip in focus: the lit one, which the buttons move. It is the selected track ([selected]) until you
 * touch another strip's fader, pan, M or S, or the master. That moves only this focus, never the deck, so you can
 * ride a fader while you play another track. Selecting a track any other way brings it back ([follow]).
 */
class MixFocus(private val selected: () -> Int) {
    private val own = mutableIntStateOf(-1)
    var intValue: Int
        get() = if (own.intValue >= 0) own.intValue else selected()
        set(v) { own.intValue = if (v == selected()) -1 else v }
    fun follow() { own.intValue = -1 }
}
