// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.input

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import com.thorbox.app.AppState
import com.thorbox.app.TopView
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Motion as an instrument (opt-in: the TILT toggle on the FX deck).
 *
 *  TILT → FX   While any punch-in effect is held, leaning the device steers its X/Y around where
 *              you touched it: lean right = X right, tip the top edge away = Y up. The pose you hold
 *              it in when the effect engages is zero (it settles for [SETTLE_MS] first, so the jolt
 *              of your finger landing isn't read as a lean). [rangeDeg] of lean (±15/30/45°, SET →
 *              CONTROLS) takes the effect half the pad either way; a ±1.5° dead zone keeps a steady
 *              hand still. Let go of every effect and the offset is gone (back to centre).
 *  SHAKE → DICE Two sharp shakes within 0.45 s roll the dice for the current view: a new synth
 *              sound (SYN), a new beat (DRM) or a new pattern (SEQ). 1.2 s cooldown.
 *
 * The pose comes from the game rotation vector (gyro + accelerometer fused by the sensor hub: fast,
 * smooth and drift-free in pitch and roll, no magnetometer), falling back to the gravity sensor, then
 * the raw accelerometer. A one-euro filter takes out the jitter at rest without lagging a real lean.
 * Axes follow the display's rotation, so a phone works either way round in landscape.
 *
 * Battery: the pose sensor only runs while an effect is held (or the diagnostics panel is open); the
 * motion sensor for SHAKE runs while TILT is on and the app is in the foreground. No permission is
 * needed (100 Hz, well under Android's 200 Hz limit).
 */
class TiltController(private val app: AppState, context: Context) : SensorEventListener {
    val enabled = mutableStateOf(false)
    private val sm = context.getSystemService(SensorManager::class.java)
    private val dm = context.getSystemService(android.hardware.display.DisplayManager::class.java)
    private val prefs = context.getSharedPreferences("controls", Context.MODE_PRIVATE)

    /** How far you lean for the full sweep (half the pad either way): 15, 30 or 45 degrees. */
    val rangeDeg = mutableIntStateOf(prefs.getInt("tilt_range", 30).let { if (it in RANGES) it else 30 })
    fun cycleRange() {
        val next = RANGES[(RANGES.indexOf(rangeDeg.intValue) + 1) % RANGES.size]
        rangeDeg.intValue = next
        prefs.edit().putInt("tilt_range", next).apply()
    }

    private val rotVec = sm?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
    private val gravity = sm?.getDefaultSensor(Sensor.TYPE_GRAVITY)
    private val linAccel = sm?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
    private val rawAccel = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    /** The pose sensor: fused rotation if there is one, else gravity (null: the raw accelerometer does both jobs). */
    private val pose: Sensor? = rotVec ?: gravity
    /** The motion sensor for SHAKE (and the pose, low-passed, when there's nothing better). */
    private val motion: Sensor? = linAccel ?: rawAccel
    val available get() = pose != null || motion != null

    private var runningFlag = false
    private var poseOn = false
    private var foreground = false
    private var rotation = 0                                       // display rotation, quarter turns
    private var rotationCheckedAt = 0L

    // pose (radians), filtered
    private val fRoll = OneEuro(); private val fPitch = OneEuro()
    private var roll = 0f; private var pitch = 0f; private var havePose = false
    private var neutralRoll = 0f; private var neutralPitch = 0f
    private var heldBefore = false
    private var wheelOn = false; private var wheelAt = 0f          // TILT as the synth's mod wheel (a sound that uses WHEEL, no FX held)
    private var settleUntil = 0L                                   // uptime ms: until then, the pose is re-zeroed

    // shake detection
    private var lastPeak = 0L; private var lastDice = 0L; private var peaks = 0
    private val lowG = FloatArray(3)

    // scratch (sensor callbacks run on the main thread: no allocation per event)
    private val rot = FloatArray(9)
    private val quat = FloatArray(4)
    private val ang = FloatArray(2)

    // Live readouts for the diagnostics panel / bubble level (plain fields, read in draw).
    /** Lean from the zero pose while an effect is held (absolute otherwise), in degrees. */
    var rollDeg = 0f; private set
    var pitchDeg = 0f; private set
    var events = 0L; private set
    var lastShake = 0f; private set
    val running get() = runningFlag
    fun sensorSummary(): String = "pose=${pose?.name ?: "accelerometer"} · motion=${motion?.name ?: "none"}"

    /** "x, y" tilt offsets currently applied to held effects (read by the FX deck glyphs). */
    var dx = 0f; private set
    var dy = 0f; private set

    fun setEnabled(on: Boolean) { enabled.value = on; sync() }
    fun onForeground(fg: Boolean) { foreground = fg; sync() }

    private fun sync() {
        val want = enabled.value && foreground && sm != null
        if (want == runningFlag) return
        runningFlag = want
        if (want) {
            val okM = motion?.let { sm!!.registerListener(this, it, RATE_US) } ?: false
            android.util.Log.i("ThorboxTilt", "start: ${sensorSummary()} registered motion=$okM")
        } else {
            android.util.Log.i("ThorboxTilt", "stop (events so far: $events)")
            sm?.unregisterListener(this)
            poseOn = false; havePose = false; heldBefore = false
            zero()
        }
    }

    /** The pose sensor runs only while something reads it. */
    private fun setPose(on: Boolean) {
        if (on == poseOn) return
        poseOn = on
        if (on) { refreshRotation(); fRoll.reset(); fPitch.reset() }
        havePose = false
        if (pose == null) return                                  // the accelerometer (already on for SHAKE) does it
        if (on) {
            val ok = sm!!.registerListener(this, pose, RATE_US)
            android.util.Log.d("ThorboxTilt", "pose on (${pose.name}) registered=$ok")
        } else {
            sm?.unregisterListener(this, pose)
            havePose = false
        }
    }

    private fun refreshRotation() {
        rotation = dm?.getDisplay(android.view.Display.DEFAULT_DISPLAY)?.rotation ?: 0
        rotationCheckedAt = SystemClock.uptimeMillis()
    }

    private fun zero() { if (dx != 0f || dy != 0f) { dx = 0f; dy = 0f; app.groove.setTilt(0f, 0f) } }

    override fun onSensorChanged(e: SensorEvent) {
        events++
        when (e.sensor.type) {
            Sensor.TYPE_GAME_ROTATION_VECTOR -> {
                for (i in 0..3) quat[i] = if (i < e.values.size) e.values[i] else 0f   // some devices send 5 values; the call wants 3 or 4
                SensorManager.getRotationMatrixFromVector(rot, quat)
                // the matrix maps device → world; its bottom row is world "up" in device axes
                onUp(rot[6], rot[7], rot[8], e.timestamp)
            }
            Sensor.TYPE_GRAVITY -> onUp(e.values[0], e.values[1], e.values[2], e.timestamp)
            Sensor.TYPE_LINEAR_ACCELERATION -> shake(e.values[0], e.values[1], e.values[2])
            Sensor.TYPE_ACCELEROMETER -> {
                // No linear-accel sensor: high-pass the raw accelerometer ourselves.
                for (i in 0..2) lowG[i] += (e.values[i] - lowG[i]) * 0.1f
                if (pose == null && poseOn) onUp(lowG[0], lowG[1], lowG[2], e.timestamp)
                shake(e.values[0] - lowG[0], e.values[1] - lowG[1], e.values[2] - lowG[2])
            }
        }
    }
    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    /** A new "up" vector in device axes (any length): filter it into lean angles and steer. */
    private fun onUp(x: Float, y: Float, z: Float, tNanos: Long) {
        val n = sqrt(x * x + y * y + z * z)
        if (n < 1e-3f) return
        TiltMath.leanAngles(rotation, x / n, y / n, z / n, ang)
        val t = tNanos * 1e-9
        // Filter the change from the last sample (wrapped), so a pose near ±180° never jumps a turn.
        roll = if (havePose) fRoll.filter(fRoll.value + TiltMath.wrapPi(ang[0] - fRoll.value), t) else fRoll.filter(ang[0], t)
        pitch = if (havePose) fPitch.filter(fPitch.value + TiltMath.wrapPi(ang[1] - fPitch.value), t) else fPitch.filter(ang[1], t)
        havePose = true
        steer()
    }

    /** Apply the lean to held effects, straight from the sensor event (no wait for the next frame). */
    private fun steer() {
        val held = app.groove.fxHeld.intValue != 0
        if (!held && wheelOn) {                                       // the synth's WHEEL: lean forward or back from where you held it
            if (SystemClock.uptimeMillis() < settleUntil) { neutralRoll = roll; neutralPitch = pitch; return }
            val lean = abs(TiltMath.offset(TiltMath.wrapPi(pitch - neutralPitch), Math.toRadians(rangeDeg.intValue.toDouble()).toFloat(), DEAD_RAD)) * 2f
            if (abs(lean - wheelAt) > 0.004f || lean == 0f && wheelAt != 0f) { wheelAt = lean; app.synthDesk.wheel(app.synthTrack.intValue, lean) }
            return
        }
        if (!held || SystemClock.uptimeMillis() < settleUntil) {
            // not steering, or settling: this pose is zero
            neutralRoll = if (held) roll else 0f; neutralPitch = if (held) pitch else 0f
            rollDeg = Math.toDegrees((roll - neutralRoll).toDouble()).toFloat()
            pitchDeg = Math.toDegrees((pitch - neutralPitch).toDouble()).toFloat()
            if (held) zero()
            return
        }
        val r = TiltMath.wrapPi(roll - neutralRoll); val p = TiltMath.wrapPi(pitch - neutralPitch)
        rollDeg = Math.toDegrees(r.toDouble()).toFloat(); pitchDeg = Math.toDegrees(p.toDouble()).toFloat()
        val range = Math.toRadians(rangeDeg.intValue.toDouble()).toFloat()
        val tx = TiltMath.offset(r, range, DEAD_RAD)
        val ty = TiltMath.offset(p, range, DEAD_RAD)
        if (abs(tx - dx) > 0.001f || abs(ty - dy) > 0.001f) { dx = tx; dy = ty; app.groove.setTilt(tx, ty) }
    }

    private fun shake(x: Float, y: Float, z: Float) {
        val m = sqrt(x * x + y * y + z * z)
        lastShake = maxOf(m, lastShake * 0.97f)
        val now = SystemClock.uptimeMillis()
        if (m < SHAKE_MS2) return
        if (now - lastPeak < 90) return                    // same jolt
        peaks = if (now - lastPeak < 450) peaks + 1 else 1
        lastPeak = now
        android.util.Log.d("ThorboxTilt", "shake peak %.1f m/s² (#$peaks)".format(m))
        if (peaks >= 2 && now - lastDice > 1200) { lastDice = now; peaks = 0; dice() }   // sensor callbacks arrive on the main looper (registered there)
    }

    private fun dice() {
        when (app.topView.value) {
            TopView.SYNTH -> app.diceSynth()
            TopView.DRUM -> app.groove.diceBeat()
            TopView.SEQ -> app.groove.diceNotes(app.groove.seqTrack.intValue)
            else -> return
        }
        app.lastInput.value = "SHAKE → DICE"
    }

    /** Per UI frame: start / stop the pose sensor, zero on engage, back to centre on release. */
    fun onFrame() {
        if (!runningFlag) return
        val held = app.groove.fxHeld.intValue != 0
        if (held && !heldBefore) {
            settleUntil = SystemClock.uptimeMillis() + SETTLE_MS            // hold still → zero
            refreshRotation()
        }
        heldBefore = held
        val wheel = !held && app.topView.value == TopView.SYNTH && app.synthDesk.usesWheel(app.synthTrack.intValue)
        if (wheel != wheelOn) {
            wheelOn = wheel
            if (wheel) settleUntil = SystemClock.uptimeMillis() + SETTLE_MS            // this pose is the wheel at rest
            else if (wheelAt != 0f) { wheelAt = 0f; app.synthDesk.wheel(app.synthTrack.intValue, 0f) }
        }
        setPose(held || wheelOn || app.showDiagnostics.value)
        if (!held) zero()
        // a phone can flip between the two landscapes while you play
        if (poseOn && SystemClock.uptimeMillis() - rotationCheckedAt > 500) {
            val before = rotation
            refreshRotation()
            if (rotation != before) { fRoll.reset(); fPitch.reset(); havePose = false; settleUntil = SystemClock.uptimeMillis() + SETTLE_MS }
        }
    }

    companion object {
        val RANGES = listOf(15, 30, 45)
        private const val DEAD_RAD = 0.026f        // 1.5°
        private const val SETTLE_MS = 120L
        private const val RATE_US = 10_000         // 100 Hz
        private const val SHAKE_MS2 = 13f
    }
}
