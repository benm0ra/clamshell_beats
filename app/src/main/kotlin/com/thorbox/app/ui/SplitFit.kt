// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * SPLIT on a phone: as wide as the Thor's top screen, but about 70 dp shorter. True inside both panes there, and the screens
 * then use their short layouts. Never true on the Thor, nor in SPLIT on anything 440 dp tall or more.
 */
val LocalShortSplit = staticCompositionLocalOf { false }

/** How SPLIT shares one screen between the two panes, in dp. Pure, so it's unit-tested. */
object SplitFit {
    /** Under this height SPLIT is short of room downwards (a phone held flat is 360 to 412 dp). */
    const val SHORT = 440f
    /** The deck at the width it has in SPLIT at 1920 × 1080, 360 dpi: every deck is drawn to fit it. */
    const val DECK = 308f
    /** The track bar between the panes. */
    const val BAR = 40f

    /** Under this height STEPS can't stack the pattern, the lane strip and the dice: the keys beside the pattern would be slivers. */
    const val STEPS = 364f

    fun short(height: Float) = height < SHORT

    /** STEPS' own height, [height], is too little for everything at once (a phone's SHAPE page; never the Thor's top screen). */
    fun shortSteps(height: Float) = height < STEPS

    /**
     * The deck's width on a short screen [width] wide. It gets what it needs and the screens get the rest, the same on every
     * screen (MIXER has no track bar, but the pads don't move for that). In [live] the deck is what you play and the other
     * side is only looked at, so the deck gets the bigger half and its keys stay finger-sized.
     */
    fun deck(width: Float, live: Boolean): Float = if (live) width * 0.58f else minOf((width - BAR) / 2.65f, DECK)
}
