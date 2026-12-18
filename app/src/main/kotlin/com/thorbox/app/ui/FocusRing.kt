// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.unit.dp

/**
 * The app-wide click indication (installed in ThorboxTheme): a quick flash on press, and a bold
 * ring when the NAV cursor (gamepad focus) is on the control. Every clickable gets it for free,
 * so the whole UI is drivable from the buttons without per-screen work.
 *
 * Press feedback is the same on every button: the flash follows the key's rounded corners, lasts at
 * least [MIN_FLASH_MS] (a quick tap used to end before a frame drew it), and a finger press ticks the
 * haptics ([com.thorbox.app.io.Haptics.key]). Only touches make press interactions, so the NAV cursor's
 * A press never vibrates.
 */
object FocusRingIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = RingNode(interactionSource)
    override fun equals(other: Any?) = other === this
    override fun hashCode() = 7
}

private class RingNode(private val src: InteractionSource) : Modifier.Node(), DrawModifierNode {
    private var focused = false
    private var pressed = 0
    private var pressedAt = 0L

    override fun onAttach() {
        coroutineScope.launch {
            src.interactions.collect { i ->
                when (i) {
                    is FocusInteraction.Focus -> focused = true
                    is FocusInteraction.Unfocus -> focused = false
                    is PressInteraction.Press -> { pressed++; pressedAt = android.os.SystemClock.uptimeMillis(); com.thorbox.app.io.Haptics.key() }
                    is PressInteraction.Release, is PressInteraction.Cancel -> {
                        // hold the flash for a beat on a quick tap, so every press is seen
                        val wait = MIN_FLASH_MS - (android.os.SystemClock.uptimeMillis() - pressedAt)
                        if (wait > 0) {
                            launch { delay(wait); pressed = (pressed - 1).coerceAtLeast(0); invalidateDraw() }
                        } else {
                            pressed = (pressed - 1).coerceAtLeast(0)
                        }
                    }
                }
                invalidateDraw()
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        if (pressed > 0) drawRoundRect(Tb.Text.copy(alpha = 0.12f), cornerRadius = CornerRadius(PRESS_CORNER.toPx()))
        // Android's own focus (it wanders onto a button after a hardware key) is not drawn: the NAV
        // cursor is the only cursor, so there are never two.
    }
}

/** Shortest visible press flash, and its corner (the dot keys' 8 dp). */
private const val MIN_FLASH_MS = 70L
private val PRESS_CORNER = 8.dp
