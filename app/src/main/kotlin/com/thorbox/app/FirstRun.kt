// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app

/**
 * The first minute (QUICK START, ui/Welcome.kt): whether it shows, what it says for the screens you have,
 * its pages, and the one-tap ways to the fun parts. Pure Kotlin (no Android), so it's unit-tested
 * (FirstRunTest), including that every line fits the card.
 */
object FirstRun {
    /** How the two halves (SHAPE: the top screen, PLAY: the deck) are laid out on this device. */
    enum class Setup { TWO_SCREENS, SPLIT, PAGES }

    /** [layout] is SET → LOOK → LAYOUT (AUTO / PAGES / SPLIT), used when there's only one screen. */
    fun setup(twoScreens: Boolean, layout: String, phone: Boolean): Setup = when {
        twoScreens -> Setup.TWO_SCREENS
        layout == "PAGES" -> Setup.PAGES
        layout == "SPLIT" -> Setup.SPLIT
        phone -> Setup.PAGES
        else -> Setup.SPLIT
    }

    /** The very first launch, and never in a scratch session (CI tours, demo kiosks). */
    fun shouldShow(welcomed: Boolean, scratch: Boolean): Boolean = !welcomed && !scratch

    /** Where the deck (pads, keys, FX) is, in words that end a hint: "Tap a pad on the bottom screen." */
    fun deckPlace(setup: Setup, swapped: Boolean): String = when (setup) {
        Setup.TWO_SCREENS -> if (swapped) "on this screen" else "on the bottom screen"
        Setup.SPLIT -> "on the right"
        Setup.PAGES -> "on the PLAY page"
    }

    /** One line on the two halves, for the screens you have. */
    fun screensLine(setup: Setup, swapped: Boolean): String = when (setup) {
        Setup.TWO_SCREENS -> if (swapped) "The other screen picks and shapes sounds. This one plays them."
            else "The top screen picks and shapes sounds. The bottom one plays them."
        Setup.SPLIT -> "The left side picks and shapes sounds. The right side plays them."
        Setup.PAGES -> "SHAPE picks and shapes sounds, PLAY plays them: the rail on the right."
    }

    /** The card's headline and the line under it, for the project that's open. */
    fun headline(projectName: String, demoName: String): Pair<String, String> =
        if (projectName.equals(demoName, ignoreCase = true))
            "${demoName.uppercase()} IS LOADED" to "The demo song: eight tracks of boom bap. Hear it, then try a part."
        else "${projectName.uppercase().take(MAX_NAME)} IS OPEN" to "Your project. Hear it, then try a part."

    /** The one-tap ways in: each starts the music, opens its deck and leaves a hint on it. */
    enum class Try(val label: String, val coach: String) {
        PADS("PADS", "TAP A PAD"),
        CHORDS("CHORDS", "HOLD A CHORD"),
        SCRATCH("SCRATCH", "DRAG THE RECORD"),
        FX_XY("FX XY", "SLIDE ROUND THE SQUARE"),
    }

    /** The longer hint a TRY shows in the info strip. */
    fun tryHint(t: Try, place: String): String = when (t) {
        Try.PADS -> "Tap the pads $place. Each one is a chop of the sample."
        Try.CHORDS -> "Hold a chord button $place. Every one is in the song's key."
        Try.SCRATCH -> "Drag the record $place back and forth. Let go and it plays on."
        Try.FX_XY -> "Slide a finger round the square $place: filter and echo move."
    }

    /** The way to a beat of your own: a new project with a kit and sounds loaded, and the pads under your thumbs. */
    const val BEAT = "MAKE A BEAT"
    /** How to record, in the deck's status line. PAGES keeps REC on the other page; its deck is as wide as the screen, so the line may be longer. */
    fun beatCoach(setup: Setup): String = if (setup == Setup.PAGES) "TAP REC ON SHAPE, THEN PLAY THESE PADS" else "TAP REC, HIT PADS"
    /** The same in the info strip, with the button for it. */
    fun beatHint(setup: Setup, swapped: Boolean): String =
        if (setup == Setup.PAGES) "Tap REC on SHAPE (or press SELECT), then play these pads. It loops."
        else "Tap REC (or press SELECT), then play the pads ${deckPlace(setup, swapped)}. It loops."

    /** One page of the tour after QUICK START. */
    data class Card(val title: String, val lines: List<String>)

    val TOUR = listOf(
        Card("SCREENS AND BUTTONS", listOf(
            "Keys on the left pick a screen. Tiles on the right pick a track; hold one to mute.",
            "The tabs over the deck pick what you play: PADS, KEYS, DRUMS, STEP, FX.",
            "START plays. SELECT + A swaps the buttons between the cursor and playing.",
        )),
        Card("TOUCH ANYTHING TO LEARN IT", listOf(
            "Every button explains itself in the strip at the bottom. ? turns it off.",
            "Hold SELECT to see what every button does right now.",
            "B closes things. SELECT + B undoes the last change.",
        )),
        Card("MAKE YOUR OWN", listOf(
            "DRUMS → DICE BEAT rolls a new beat. ↶ takes it back.",
            "Press REC, then play pads or keys: it's written into the pattern.",
            "SET → PROJECTS → NEW starts blank. Your work saves itself.",
        )),
    )

    /** QUICK START plus the tour. */
    val PAGES = 1 + TOUR.size
    val LAST = PAGES - 1
    fun next(page: Int): Int = (page + 1).coerceIn(0, LAST)
    fun back(page: Int): Int = (page - 1).coerceIn(0, LAST)
    /** The forward button's label on [page]. */
    fun forwardLabel(page: Int): String = when (page) { 0 -> "TOUR"; LAST -> "DONE"; else -> "NEXT" }

    /** On the last page: how to get back here. */
    const val AGAIN = "See this again: hold ? or SET → CONTROLS → QUICK START."

    /** Longest line the card takes at its smallest (the Thor's split screen): two lines of 13 sp. */
    const val MAX_LINE = 84
    /** Coach lines go in the deck's status strip beside the track name. */
    const val MAX_COACH = 24
    /** The same where the deck has the whole width (PAGES). */
    const val MAX_COACH_WIDE = 40
    private const val MAX_NAME = 20
}
