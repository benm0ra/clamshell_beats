// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.io

import android.content.Context
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.runtime.mutableStateOf

/**
 * HAPTICS (SET → CONTROLS): a short tap under your finger when you hit a pad or a key on the touch deck,
 * toggle a step, or drag a fader through 0 dB. Only touches on the screens: never MIDI, never the buttons.
 * LIGHT uses the system's "tick", STRONG its "click" (heavier on the 0 dB detent). Hidden when the device
 * has no vibration motor.
 */
object Haptics {
    enum class Level { OFF, LIGHT, STRONG }

    val level = mutableStateOf(Level.LIGHT)
    private var vib: Vibrator? = null
    private var prefs: android.content.SharedPreferences? = null

    /** Whether this device can vibrate at all (the setting is hidden otherwise). */
    val available: Boolean get() = vib?.hasVibrator() == true

    fun init(ctx: Context) {
        vib = runCatching { ctx.getSystemService(VibratorManager::class.java)?.defaultVibrator }.getOrNull()
        prefs = ctx.getSharedPreferences("controls", Context.MODE_PRIVATE)
        level.value = runCatching { Level.valueOf(prefs?.getString("haptics", Level.LIGHT.name) ?: Level.LIGHT.name) }.getOrDefault(Level.LIGHT)
    }

    fun setLevel(l: Level) { level.value = l; prefs?.edit()?.putString("haptics", l.name)?.apply(); if (l != Level.OFF) pad() }
    fun cycle() = setLevel(Level.entries[(level.value.ordinal + 1) % Level.entries.size])

    private fun play(light: Int, strong: Int) {
        val l = level.value
        val v = vib ?: return
        if (l == Level.OFF) return
        runCatching { v.vibrate(VibrationEffect.createPredefined(if (l == Level.LIGHT) light else strong)) }
    }

    /** A pad or a key went down. */
    fun pad() = play(VibrationEffect.EFFECT_TICK, VibrationEffect.EFFECT_CLICK)
    /** A step was placed or removed. */
    fun step() = play(VibrationEffect.EFFECT_TICK, VibrationEffect.EFFECT_TICK)
    /** A fader passed 0 dB (or a knob its centre). */
    fun detent() = play(VibrationEffect.EFFECT_TICK, VibrationEffect.EFFECT_HEAVY_CLICK)
}
