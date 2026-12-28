// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.dual

import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.thorbox.app.AppState

/**
 * SET → LOOK → 120 HZ, asked of the panel this [window] is on. Off: the animations step at 60 a second anyway, so a faster
 * panel (the Thor's top one) is asked to run at 60 too instead of showing every frame twice. On: the system's own choice.
 * It's a wish: a panel without a 60 Hz mode, or a system that knows better, keeps its rate.
 */
@Composable
internal fun ScreenRate(window: Window, state: AppState) {
    val full = state.fullRateAnim.value
    LaunchedEffect(window, full) {
        val a = window.attributes
        a.preferredRefreshRate = if (full) 0f else 60f
        window.attributes = a
    }
}
