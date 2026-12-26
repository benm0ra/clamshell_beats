// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.export

/**
 * How long an EXPORT or RESAMPLE waits for samples that are still loading, being chopped or being stretched. It gives up
 * after [limitNs] in which nothing got ready; each one that does starts the clock again. Only time the app is running
 * counts ([MAX_STEP_NS] a frame): in the background nobody could have seen it wait. No clock of its own, so it's testable.
 */
class SampleWait(private val limitNs: Long = 60_000_000_000L) {
    enum class Now { WAIT, READY, GIVE_UP }

    private var last = -1L
    private var left = -1
    private var idle = 0L

    /** Once a frame: [now] is the time, [pending] how many tracks aren't ready yet. */
    fun step(now: Long, pending: Int): Now {
        if (pending <= 0) return Now.READY
        if (last >= 0) idle += (now - last).coerceIn(0L, MAX_STEP_NS)
        last = now
        if (left < 0 || pending < left) idle = 0L
        left = pending
        return if (idle >= limitNs) Now.GIVE_UP else Now.WAIT
    }

    companion object { const val MAX_STEP_NS = 100_000_000L }
}
