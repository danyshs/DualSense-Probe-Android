package dev.dsprobe.app.debug

import dev.dsprobe.app.AppLimits
import dev.dsprobe.app.live.Motion
import dev.dsprobe.app.live.MotionUnit
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

private const val DEG_TO_RAD = 0.017453292f
private const val RAD_TO_DEG = 57.29578f
private const val CAMERA_ELEV_DEG = 32f
private const val CAMERA_DISTANCE = 3.8f
private const val DEPTH_MIN = 1.2f
private const val GRAVITY_MIN_SI = 0.5f
private const val ACCEL_TILT_DEADZONE_SI = 0.6f
private const val ACCEL_TILT_DEADZONE_RAW = 350f
private const val ACCEL_FLOOR_SI = 12f
private const val ACCEL_FLOOR_RAW = 8_192f
private const val ACCEL_RAW_ONE_G = 8_192f
private const val GYRO_FLOOR_SI = 4f
private const val GYRO_FLOOR_RAW = 4_000f
private const val ACCEL_VECTOR_CLAMP_G = 1.8f
private const val GYRO_VECTOR_CLAMP = 1.5f
private const val UPSIDE_DOWN_Z_THRESHOLD = -0.3f
private const val GRAVITY_TAU_MS = 280f
private const val LINEAR_FULL_SI = 5.5f
private const val LINEAR_FULL_RAW = 4_200f
private const val LINEAR_DEADZONE_SI = 0.35f
private const val LINEAR_DEADZONE_RAW = 260f
private const val SHIFT_MAX_RADIUS = 0.55f
private const val SHIFT_ATTACK_ALPHA = 0.45f
private const val SHIFT_DECAY_ALPHA = 0.20f

data class Vec3(val x: Float, val y: Float, val z: Float)

data class Point2(val x: Float, val y: Float)

enum class AxisSign { NEG, ZERO, POS }

/** Directional status for one sensor axis: negative label, positive label, live value and ratio. */
data class AxisDirectionCue(
    val axis: String,
    val negLabel: String,
    val posLabel: String,
    val value: Float,
    val ratio: Float,
    val sign: AxisSign,
)

/** Live 3D controller pose, directional gyro rates, acceleration vector, and 3D linear shift. */
data class MotionPose(
    val pitchDeg: Float,
    val rollDeg: Float,
    val yawDeg: Float,
    val accelVec: Vec3?,
    val gyroRates: Vec3?,
    val isRaw: Boolean,
    val linearShift: Vec3 = Vec3(0f, 0f, 0f),
)

/**
 * Rotates a point in controller-local coordinates (`+X` right, `+Y` front lightbar, `+Z` up):
 * positive [rollDeg] lifts `+X`, positive [pitchDeg] lifts `+Y`, positive [yawDeg] turns CCW
 * looking down `+Z`.
 */
fun rotate3d(v: Vec3, pitchDeg: Float, rollDeg: Float, yawDeg: Float): Vec3 {
    val pr = pitchDeg * DEG_TO_RAD
    val rr = rollDeg * DEG_TO_RAD
    val yr = yawDeg * DEG_TO_RAD
    val xr = v.x * cos(rr) - v.z * sin(rr)
    val zr = v.x * sin(rr) + v.z * cos(rr)
    val yp = v.y * cos(pr) - zr * sin(pr)
    val zp = v.y * sin(pr) + zr * cos(pr)
    val xy = xr * cos(yr) - yp * sin(yr)
    val yy = xr * sin(yr) + yp * cos(yr)
    return Vec3(xy, yy, zp)
}

/** Projects a 3D point onto a 2D canvas using a fixed elevated camera looking at the origin. */
fun projectPoint(v: Vec3, centerX: Float, centerY: Float, scale: Float): Point2 {
    val elevRad = CAMERA_ELEV_DEG * DEG_TO_RAD
    val cosE = cos(elevRad)
    val sinE = sin(elevRad)
    val depth = (CAMERA_DISTANCE + v.y * cosE - v.z * sinE).coerceAtLeast(DEPTH_MIN)
    val persp = CAMERA_DISTANCE / depth
    val screenYOffset = v.y * sinE + v.z * cosE
    return Point2(
        x = centerX + v.x * scale * persp,
        y = centerY - screenYOffset * scale * persp,
    )
}

/** Z component of the rotated `+Z` touchpad normal (`< 0` means the pad is upside down). */
fun topFaceZ(pose: MotionPose): Float = rotate3d(
    Vec3(0f, 0f, 1f),
    pose.pitchDeg,
    pose.rollDeg,
    pose.yawDeg,
).z

/** Continuous 3D pose tracker for both SI Android sensors and Direct USB raw counts. */
class MotionPoseTracker {
    private val gyroIntegrator = GyroIntegrator()
    private var gravityEst: Vec3? = null
    private var shift = Vec3(0f, 0f, 0f)
    private var lastAccelMs: Long? = null

    fun step(gyro: Motion?, accel: Motion?, nowMs: Long): MotionPose {
        val angles = gyro?.let { gyroIntegrator.step(it, nowMs) } ?: gyroIntegrator.angles
        val unit = accel?.unit ?: gyro?.unit ?: MotionUnit.SI
        val isRaw = unit == MotionUnit.RAW_COUNTS
        val currentShift = updateLinearShift(accel, nowMs)
        return if (isRaw) {
            MotionPose(
                pitchDeg = angles.x,
                rollDeg = angles.y,
                yawDeg = angles.z,
                accelVec = rawAccelVec(accel),
                gyroRates = normalizedGyro(gyro),
                isRaw = true,
                linearShift = currentShift,
            )
        } else {
            val (pitch, roll) = siPitchRoll(accel)
            MotionPose(
                pitchDeg = pitch,
                rollDeg = roll,
                yawDeg = angles.z,
                accelVec = siAccelVec(accel),
                gyroRates = normalizedGyro(gyro),
                isRaw = false,
                linearShift = currentShift,
            )
        }
    }

    fun reset() {
        gyroIntegrator.reset()
        gravityEst = null
        shift = Vec3(0f, 0f, 0f)
        lastAccelMs = null
    }

    private fun updateLinearShift(accel: Motion?, nowMs: Long): Vec3 {
        if (accel == null) {
            shift = blendVec(shift, Vec3(0f, 0f, 0f), SHIFT_DECAY_ALPHA)
            return shift
        }
        val dtMs = lastAccelMs?.let { (nowMs - it).coerceIn(0L, AppLimits.GYRO_STEP_MS_MAX) } ?: 0L
        lastAccelMs = nowMs
        val current = Vec3(accel.x, accel.y, accel.z)
        val prevGravity = gravityEst ?: current
        val deadzone = if (accel.unit == MotionUnit.RAW_COUNTS) {
            LINEAR_DEADZONE_RAW
        } else {
            LINEAR_DEADZONE_SI
        }
        val fullScale = if (accel.unit == MotionUnit.RAW_COUNTS) LINEAR_FULL_RAW else LINEAR_FULL_SI
        val delta = Vec3(
            stripDeadzone(current.x - prevGravity.x, deadzone),
            stripDeadzone(current.y - prevGravity.y, deadzone),
            stripDeadzone(current.z - prevGravity.z, deadzone),
        )
        val rawTarget = Vec3(delta.x / fullScale, delta.y / fullScale, delta.z / fullScale)
        val clampedTarget = clampVec(rawTarget, SHIFT_MAX_RADIUS)
        val targetMag = hypot(hypot(clampedTarget.x, clampedTarget.y), clampedTarget.z)
        val blend = if (targetMag > 0f) SHIFT_ATTACK_ALPHA else SHIFT_DECAY_ALPHA
        shift = blendVec(shift, clampedTarget, blend)
        val lpAlpha = (dtMs / (GRAVITY_TAU_MS + dtMs)).coerceIn(0f, 1f)
        gravityEst = blendVec(prevGravity, current, lpAlpha)
        return shift
    }
}

/** Builds a [MotionPose] from a Guided card's [Readout.Bars] snapshot. */
fun poseFromReadout(r: Readout.Bars, isAccel: Boolean): MotionPose {
    val angles = r.angles ?: Angles.ZERO
    val unit = if (r.isRawCounts) MotionUnit.RAW_COUNTS else MotionUnit.SI
    val currentMotion = Motion(r.x, r.y, r.z, unit)
    return if (r.isRawCounts) {
        MotionPose(
            pitchDeg = angles.x,
            rollDeg = angles.y,
            yawDeg = angles.z,
            accelVec = if (isAccel) rawAccelVec(currentMotion) else null,
            gyroRates = if (!isAccel) normalizedGyro(currentMotion) else null,
            isRaw = true,
        )
    } else {
        val (pitch, roll) = siPitchRoll(r.gravity)
        MotionPose(
            pitchDeg = pitch,
            rollDeg = roll,
            yawDeg = angles.z,
            accelVec = siAccelVec(r.gravity),
            gyroRates = if (!isAccel) normalizedGyro(currentMotion) else null,
            isRaw = false,
        )
    }
}

private fun stripDeadzone(value: Float, deadzone: Float): Float =
    if (abs(value) <= deadzone) 0f else value

private fun blendVec(a: Vec3, b: Vec3, alpha: Float): Vec3 = Vec3(
    a.x + (b.x - a.x) * alpha,
    a.y + (b.y - a.y) * alpha,
    a.z + (b.z - a.z) * alpha,
)

private fun siPitchRoll(accel: Motion?): Pair<Float, Float> {
    if (accel == null || accel.unit != MotionUnit.SI) return 0f to 0f
    if (hypot(hypot(accel.x, accel.y), accel.z) < GRAVITY_MIN_SI) return 0f to 0f
    val pitch = atan2(accel.y, hypot(accel.x, accel.z)) * RAD_TO_DEG
    val roll = atan2(accel.x, accel.z) * RAD_TO_DEG
    return pitch to roll
}

private fun siAccelVec(accel: Motion?): Vec3? {
    if (accel == null || accel.unit != MotionUnit.SI) return null
    val g = AppLimits.ACCEL_REST_M_PER_S2
    return clampVec(Vec3(accel.x / g, accel.y / g, accel.z / g), ACCEL_VECTOR_CLAMP_G)
}

private fun rawAccelVec(accel: Motion?): Vec3? {
    if (accel == null) return null
    return clampVec(
        Vec3(accel.x / ACCEL_RAW_ONE_G, accel.y / ACCEL_RAW_ONE_G, accel.z / ACCEL_RAW_ONE_G),
        ACCEL_VECTOR_CLAMP_G,
    )
}

private fun normalizedGyro(gyro: Motion?): Vec3? {
    if (gyro == null) return null
    val ref = if (gyro.unit == MotionUnit.RAW_COUNTS) GYRO_FLOOR_RAW else GYRO_FLOOR_SI
    return Vec3(
        (gyro.x / ref).coerceIn(-GYRO_VECTOR_CLAMP, GYRO_VECTOR_CLAMP),
        (gyro.y / ref).coerceIn(-GYRO_VECTOR_CLAMP, GYRO_VECTOR_CLAMP),
        (gyro.z / ref).coerceIn(-GYRO_VECTOR_CLAMP, GYRO_VECTOR_CLAMP),
    )
}

private fun clampVec(v: Vec3, maxMag: Float): Vec3 {
    val mag = hypot(hypot(v.x, v.y), v.z)
    if (mag <= maxMag || mag == 0f) return v
    val s = maxMag / mag
    return Vec3(v.x * s, v.y * s, v.z * s)
}

private fun signOf(value: Float, deadzone: Float): AxisSign = when {
    value > deadzone -> AxisSign.POS
    value < -deadzone -> AxisSign.NEG
    else -> AxisSign.ZERO
}

private data class AxisSpec(val axis: String, val neg: String, val pos: String)

private fun cue(spec: AxisSpec, value: Float, scale: Float, deadzone: Float): AxisDirectionCue {
    val ratio = if (scale > 0f) (value / scale).coerceIn(-1f, 1f) else 0f
    return AxisDirectionCue(spec.axis, spec.neg, spec.pos, value, ratio, signOf(value, deadzone))
}

private val GYRO_RAW_SPECS = listOf(
    AxisSpec("X", "-X", "+X"),
    AxisSpec("Y", "-Y", "+Y"),
    AxisSpec("Z", "-Z", "+Z"),
)

private val GYRO_SI_SPECS = listOf(
    AxisSpec("X", "Nose up", "Nose down"),
    AxisSpec("Y", "Roll left", "Roll right"),
    AxisSpec("Z", "Spin CW", "Spin CCW"),
)

private val ACCEL_SI_SPECS = listOf(
    AxisSpec("X", "Tilt right", "Tilt left"),
    AxisSpec("Y", "Nose down", "Nose up"),
    AxisSpec("Z", "Upside down", "Face up"),
)

/** Per-axis directional cues for gyroscope rates, with proven motion words in SI mode. */
fun gyroAxisCues(gyro: Motion?, scale: Float = 0f): List<AxisDirectionCue> {
    val values = listOf(gyro?.x ?: 0f, gyro?.y ?: 0f, gyro?.z ?: 0f)
    val isRaw = gyro?.unit == MotionUnit.RAW_COUNTS
    val floor = if (isRaw) GYRO_FLOOR_RAW else GYRO_FLOOR_SI
    val activeScale = max(scale, floor)
    val deadzone = if (isRaw) AppLimits.GYRO_STILL_RAW_COUNTS else AppLimits.GYRO_STILL_RAD_PER_S
    val specs = if (isRaw) GYRO_RAW_SPECS else GYRO_SI_SPECS
    return specs.zip(values) { spec, v -> cue(spec, v, activeScale, deadzone) }
}

/** Per-axis directional cues for accelerometer force/tilt, with proven meanings in SI mode. */
fun accelAxisCues(accel: Motion?, scale: Float = 0f): List<AxisDirectionCue> {
    val values = listOf(accel?.x ?: 0f, accel?.y ?: 0f, accel?.z ?: 0f)
    val isRaw = accel?.unit == MotionUnit.RAW_COUNTS
    val floor = if (isRaw) ACCEL_FLOOR_RAW else ACCEL_FLOOR_SI
    val activeScale = max(scale, floor)
    val deadzone = if (isRaw) ACCEL_TILT_DEADZONE_RAW else ACCEL_TILT_DEADZONE_SI
    val specs = if (isRaw) GYRO_RAW_SPECS else ACCEL_SI_SPECS
    return specs.zip(values) { spec, v -> cue(spec, v, activeScale, deadzone) }
}

/** Single-line human summary of the strongest current rotation or tilt direction. */
fun dominantMotionSummary(gyro: Motion?, accel: Motion?): String? {
    if (gyro == null && accel == null) return null
    val activeGyro = gyroAxisCues(gyro).filter { it.sign != AxisSign.ZERO }
        .maxByOrNull { abs(it.value) }
    if (activeGyro != null) {
        val dir = if (activeGyro.sign == AxisSign.POS) activeGyro.posLabel else activeGyro.negLabel
        val signedAxis = if (activeGyro.sign == AxisSign.POS) {
            "+${activeGyro.axis}"
        } else {
            "-${activeGyro.axis}"
        }
        return "$dir ($signedAxis)"
    }
    if (accel == null) return null
    if (accel.unit == MotionUnit.RAW_COUNTS) return "Raw still · counts steady"
    return siTiltSummary(accel)
}

private fun siTiltSummary(accel: Motion): String {
    val total = hypot(hypot(accel.x, accel.y), accel.z)
    if (total > 0f && accel.z / total < UPSIDE_DOWN_Z_THRESHOLD) return "Upside down (-Z)"
    val tiltCue = accelAxisCues(accel)
        .filter { it.axis != "Z" && it.sign != AxisSign.ZERO }
        .maxByOrNull { abs(it.value) }
        ?: return "Flat · Face up"
    val dir = if (tiltCue.sign == AxisSign.POS) tiltCue.posLabel else tiltCue.negLabel
    val signedAxis = if (tiltCue.sign == AxisSign.POS) "+${tiltCue.axis}" else "-${tiltCue.axis}"
    return "$dir ($signedAxis)"
}
