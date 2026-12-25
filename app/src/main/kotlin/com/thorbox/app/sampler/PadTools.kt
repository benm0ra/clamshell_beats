// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.sampler

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import com.thorbox.app.AppState
import com.thorbox.app.levels.LevelMode
import com.thorbox.app.ui.Info

/** What the next pad you hit is for, instead of playing. */
enum class PadTool { NONE, COPY, SWAP, MUTE, CUTS }

/**
 * COPY, SWAP and MUTE right on the pads (and CUTS, from the SAMPLE screen's MUTE page): press the key, then hit pads.
 * COPY and SWAP take one pad and are done; MUTE and CUTS stay until you press them again.
 */
class PadTools(private val app: AppState) {
    val tool = mutableStateOf(PadTool.NONE)
    /** The pad COPY / SWAP / CUTS works from: the one that was selected when it was pressed. */
    val from = mutableIntStateOf(0)

    fun toggle(t: PadTool) {
        if (tool.value == t) { tool.value = PadTool.NONE; return }
        val sm = app.sampler
        val p = sm.selected.intValue
        if (t == PadTool.COPY && sm.regionOf(p) == null) { Info.toast("COPY", "Pad ${p + 1} is empty. Pick the pad to copy first."); return }
        if (app.levelMode.value != LevelMode.OFF) app.setLevels(LevelMode.OFF)       // the pads are pads again
        if (app.deck.value != com.thorbox.model.Deck.PADS) app.selectDeck(com.thorbox.model.Deck.PADS)      // (CUTS is on the other screen)
        from.intValue = p; tool.value = t
        when (t) {
            PadTool.COPY -> Info.toast("COPY PAD ${p + 1}", "Hit the pad it goes to.")
            PadTool.SWAP -> Info.toast("SWAP PAD ${p + 1}", "Hit the pad to trade places with.")
            PadTool.MUTE -> Info.toast("MUTE", "Hit pads to mute or unmute them. Press MUTE again to play.")
            PadTool.CUTS -> Info.toast("PAD ${p + 1} CUTS", "Hit up to two pads that stop when this one plays. Press CUTS again when done.")
            PadTool.NONE -> Unit
        }
    }
    fun clear() { tool.value = PadTool.NONE }

    /** A pad was hit. True if the tool used it (so it doesn't play). */
    fun hit(pad: Int): Boolean {
        val sm = app.sampler
        val src = from.intValue
        when (tool.value) {
            PadTool.NONE -> return false
            PadTool.COPY -> { clear(); if (sm.copyPad(src, pad)) { sm.selected.intValue = pad; Info.toast("COPIED", "Pad ${src + 1} is on pad ${pad + 1} too. UNDO takes it back.") } }
            PadTool.SWAP -> { clear(); if (sm.swapPads(src, pad)) { sm.selected.intValue = pad; Info.toast("SWAPPED", "Pads ${src + 1} and ${pad + 1} traded places. UNDO takes it back.") } }
            PadTool.MUTE -> sm.toggleMute(pad)
            PadTool.CUTS -> if (pad != src) sm.updatePad(src) { PadOps.toggleCut(it, pad) }
        }
        return true
    }
}
