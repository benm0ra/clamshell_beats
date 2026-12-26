// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.dual

import android.app.ActivityOptions
import android.content.Intent
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Display
import android.view.ViewTreeObserver
import android.view.WindowManager
import androidx.activity.ComponentActivity
import com.thorbox.app.AppState
import com.thorbox.app.DisplayProbe
import com.thorbox.app.ScreenRole
import com.thorbox.app.input.FocusedWindows
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.max
import kotlin.math.min

/**
 * Owns "what's on the other screen". Rules:
 *  - Roles come from GEOMETRY, not display IDs: the wide 16:9 panel shows the Session view and the
 *    near-square panel shows the Deck. So it works whichever panel the firmware calls "default".
 *  - Strategy 1: a Presentation on the other display (one Activity, one lifecycle, shared state).
 *  - Strategy 2: if the panel rejects Presentation windows (it isn't flagged FLAG_PRESENTATION,
 *    so the system throws InvalidDisplayException), launch SecondScreenActivity there with
 *    setLaunchDisplayId. State is process-scoped, so both strategies share it the same way.
 *  - Two panels of the same shape (a Retroid Pocket with the Dual Screen Add-On: both 16:9) can't be
 *    told apart by geometry: the app's own panel takes the Session and the other the Deck.
 *  - SWAP SCREENS (AppState.swapScreens) turns either rule around, and applies at once.
 *  - The UI is shown in onStart and hidden in onStop. Display add/remove/change (lid, panel off)
 *    triggers a re-evaluation. With no second panel, MainActivity shows a combined layout.
 */
class DualScreenController(
    private val activity: ComponentActivity,
    private val state: AppState,
) : DisplayManager.DisplayListener {

    private val dm = activity.getSystemService(DisplayManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var presentation: RolePresentation? = null
    private var activityHostDisplay: Int? = null
    private var started = false
    private val presentationRejected = mutableSetOf<Int>()

    private val _secondShowing = MutableStateFlow(false)
    val secondShowing = _secondShowing.asStateFlow()

    /** What the app's own panel shows: by shape, the Session on a tie, turned round by SWAP SCREENS. */
    fun activityRole(): ScreenRole {
        val here = activity.display ?: dm.getDisplay(Display.DEFAULT_DISPLAY)
        val swap = state.swapScreens.value                                    // (a Compose read: the layout follows a swap)
        val others = otherPanels(here.displayId)
        var r = roleOf(here)
        if (others.isNotEmpty() && others.all { roleOf(it) == r }) r = ScreenRole.SESSION
        if (swap && others.isNotEmpty()) r = if (r == ScreenRole.SESSION) ScreenRole.DECK else ScreenRole.SESSION
        return r
    }

    private fun otherPanels(here: Int): List<Display> = dm.displays.filter {
        it.displayId != here && it.state != Display.STATE_OFF && (it.flags and Display.FLAG_PRIVATE) == 0
    }
    private var shownRole: ScreenRole? = null

    fun start() {
        started = true
        dm.registerDisplayListener(this, handler)
        SecondScreenActivity.onGone = { launch -> handler.post { onSecondActivityGone(launch) } }
        SecondScreenActivity.onFocus = ::onFocus
        activity.window.decorView.viewTreeObserver.addOnWindowFocusChangeListener(mainFocus)
        im?.registerInputDeviceListener(controllers, handler)
        refresh()
    }

    fun stop() {
        started = false
        dm.unregisterDisplayListener(this)
        hide()
        activity.window.decorView.viewTreeObserver.removeOnWindowFocusChangeListener(mainFocus)
        im?.unregisterInputDeviceListener(controllers)
        handler.removeCallbacks(focusCheck); focus.clear()
        state.input.letGo()                       // while the engine still runs: nothing stays held on the way out
    }

    // ---- the controller: when it goes away, or plays another app, nothing it held may stay held ----
    // (Android lets go of the buttons itself in both cases, but not of the sticks and triggers.)
    private val im: InputManager? = activity.getSystemService(InputManager::class.java)
    private val controllers = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) {}
        override fun onInputDeviceChanged(deviceId: Int) {}
        override fun onInputDeviceRemoved(deviceId: Int) = state.input.controllerGone(deviceId)
    }
    private val focus = FocusedWindows()
    private val focusCheck = Runnable { if (focus.none) state.input.letGo() }
    private val mainFocus = ViewTreeObserver.OnWindowFocusChangeListener { onFocus(activity, it) }
    /** Touching the other screen moves the focus there: for a moment neither window has it, and that's not a loss. */
    private fun onFocus(window: Any, has: Boolean) {
        if (!started) return
        focus.set(window, has)
        handler.removeCallbacks(focusCheck)
        if (focus.none) handler.postDelayed(focusCheck, HANDOVER_MS)
    }

    override fun onDisplayAdded(displayId: Int) = refreshSoon()
    override fun onDisplayRemoved(displayId: Int) = refreshSoon()
    override fun onDisplayChanged(displayId: Int) = refreshSoon()

    private fun refreshSoon() { handler.removeCallbacks(refreshRunnable); handler.postDelayed(refreshRunnable, 150) }
    private val refreshRunnable = Runnable { refresh() }

    fun refresh() {
        publishProbe()
        if (!started) return
        val here = activity.display?.displayId ?: Display.DEFAULT_DISPLAY
        val target = pickTarget(here)
        if (target == null) { hide(); state.secondScreenMode.value = "none (single-screen layout)"; return }

        val role = if (activityRole() == ScreenRole.SESSION) ScreenRole.DECK else ScreenRole.SESSION
        // Already showing the right thing on the right display?
        if (presentation?.isShowing == true && presentation?.display?.displayId == target.displayId && shownRole == role) return
        if (activityHostDisplay == target.displayId && shownRole == role) return
        hide()
        shownRole = role

        if (target.displayId !in presentationRejected) {
            val p = RolePresentation(activity, target, role, state)
            try {
                p.setOnDismissListener { if (presentation === p) { presentation = null; onFocus(p, false); _secondShowing.value = false; refreshSoon() } }
                p.show()
                p.window?.decorView?.viewTreeObserver?.addOnWindowFocusChangeListener { has -> if (presentation === p) onFocus(p, has) }
                presentation = p
                _secondShowing.value = true
                state.secondScreenMode.value = "Presentation → display ${target.displayId} ($role)"
                return
            } catch (e: WindowManager.InvalidDisplayException) {
                Log.w(TAG, "display ${target.displayId} rejected Presentation; falling back to an Activity", e)
                presentationRejected += target.displayId
            }
        }

        try {
            val opts = ActivityOptions.makeBasic().setLaunchDisplayId(target.displayId)
            val intent = Intent(activity, SecondScreenActivity::class.java)
                .putExtra(SecondScreenActivity.EXTRA_ROLE, role.name)
                .putExtra(SecondScreenActivity.EXTRA_LAUNCH, ++SecondScreenActivity.launch)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
            activity.startActivity(intent, opts.toBundle())
            activityHostDisplay = target.displayId
            _secondShowing.value = true
            state.secondScreenMode.value = "Activity → display ${target.displayId} ($role)"
        } catch (e: SecurityException) {
            Log.e(TAG, "cannot launch on display ${target.displayId}", e)
            state.secondScreenMode.value = "blocked by system (single-screen layout)"
            _secondShowing.value = false
        }
    }

    private fun hide() {
        shownRole = null
        presentation?.let { p -> presentation = null; p.setOnDismissListener(null); p.dismiss(); onFocus(p, false) }
        if (activityHostDisplay != null) {
            activityHostDisplay = null
            SecondScreenActivity.launch++                            // one that's still on its way isn't wanted either
            SecondScreenActivity.current?.get()?.let { a -> SecondScreenActivity.current = null; a.finish(); onFocus(a, false) }
        }
        _secondShowing.value = false
    }

    /** The second screen's activity closed by itself. Not the one that's there now ([launch]): a swap has replaced it already. */
    private fun onSecondActivityGone(launch: Int) {
        if (launch == SecondScreenActivity.launch && activityHostDisplay != null) { activityHostDisplay = null; _secondShowing.value = false; refreshSoon() }
    }

    /** The other built-in panel: on, public, and preferably the opposite shape from ours. */
    private fun pickTarget(here: Int): Display? {
        val candidates = otherPanels(here)
        val mine = roleOf(activity.display ?: dm.getDisplay(Display.DEFAULT_DISPLAY))
        return candidates.firstOrNull { roleOf(it) != mine } ?: candidates.firstOrNull()
    }

    private fun roleOf(d: Display): ScreenRole {
        val m = d.mode
        val ratio = max(m.physicalWidth, m.physicalHeight).toFloat() / min(m.physicalWidth, m.physicalHeight).coerceAtLeast(1)
        return if (ratio >= 1.4f) ScreenRole.SESSION else ScreenRole.DECK
    }

    private fun publishProbe() {
        val list = dm.displays.map { d ->
            DisplayProbe(
                id = d.displayId, name = d.name, widthPx = d.mode.physicalWidth, heightPx = d.mode.physicalHeight,
                refreshHz = d.refreshRate, isDefault = d.displayId == Display.DEFAULT_DISPLAY,
                presentationFlag = (d.flags and Display.FLAG_PRESENTATION) != 0,
                state = when (d.state) { Display.STATE_ON -> "on"; Display.STATE_OFF -> "off"; else -> "state ${d.state}" },
                role = roleOf(d),
            )
        }
        state.displays.value = list
        list.forEach { Log.i(TAG, "display $it") }
    }

    companion object {
        private const val TAG = "ThorboxDual"
        /** How long the input focus may be between our two windows. */
        private const val HANDOVER_MS = 400L
    }
}
