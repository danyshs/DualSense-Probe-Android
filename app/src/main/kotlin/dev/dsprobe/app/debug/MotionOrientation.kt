package dev.dsprobe.app.debug

import dev.dsprobe.app.AppLimits
import dev.dsprobe.app.live.GyroSample
import dev.dsprobe.app.live.Motion
import dev.dsprobe.app.live.MotionUnit
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

private const val DEG_TO_RAD = 0.017453292f
private const val RAD_TO_DEG = 57.29578f
private const val MS_PER_SECOND = 1_000f
private const val NANOS_PER_SECOND = 1_000_000_000f
private const val CAMERA_ELEV_DEG = 58f
private const val CAMERA_DISTANCE = 3.8f
private const val DEPTH_MIN = 1.2f
private const val GRAVITY_MIN_SI = 0.5f
private const val GRAVITY_MIN_RAW = 1_200f
private const val Y_UP_DETECT_RATIO = 0.72f
private const val Z_UP_MAX_RATIO = 0.68f
private const val RAW_GYRO_DEG_PER_S_PER_COUNT = 2_000f / 32_768f
private const val RAW_GYRO_RAD_PER_S_PER_COUNT = RAW_GYRO_DEG_PER_S_PER_COUNT * DEG_TO_RAD
private const val GYRO_RATE_RAD_PER_S_MAX = AppLimits.GYRO_RATE_DEG_PER_S_MAX * DEG_TO_RAD
private const val GYRO_STILL_SI = 0.08f
private const val GYRO_STILL_RAW = 50f
private const val GYRO_DEADZONE_SI = 0.02f
private const val GYRO_DEADZONE_RAW = 12f
private const val GYRO_BIAS_TAU_SEC = 1.2f
private const val GYRO_BIAS_MAX_SI = 0.30f
private const val GYRO_BIAS_MAX_RAW = 200f
private const val CALM_ACCEL_EXCESS_MAX = 0.08f
private const val HIGH_ACCEL_EXCESS_MIN = 0.15f
private const val HIGH_ACCEL_EXCESS_MAX = 0.40f
private const val GRAVITY_CORR_TAU_SEC = 0.10f
private const val GRAVITY_CORR_MIN_SCALE = 0.15f
private const val SLERP_ANGLE_EPSILON = 1e-5f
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
private const val GRAVITY_TAU_MS = 140f
private const val LINEAR_FULL_SI = 12f
private const val LINEAR_FULL_RAW = 10_000f
private const val LINEAR_DEADZONE_SI = 1.2f
private const val LINEAR_DEADZONE_RAW = 1_000f
private const val EXCESS_G_DEADZONE_RATIO = 0.05f
private const val EXCESS_G_FULL_RATIO = 0.14f
private const val SHIFT_MAX_RADIUS = 0.26f
private const val SHIFT_ATTACK_ALPHA = 0.30f
private const val SHIFT_DECAY_ALPHA = 0.18f
private const val QUAT_EPSILON = 1e-6f
private const val HALF = 0.5f
private const val QUAT_DOUBLE = 2f

data class Vec3(val x: Float, val y: Float, val z: Float)

data class Point2(val x: Float, val y: Float)

data class Quat(val w: Float, val x: Float, val y: Float, val z: Float) {
    companion object {
        val IDENTITY = Quat(1f, 0f, 0f, 0f)
    }
}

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
    val rotation: Quat = Quat.IDENTITY,
    val isYUp: Boolean = false,
)

private fun length3(v: Vec3): Float = sqrt(v.x * v.x + v.y * v.y + v.z * v.z)

private fun normalize3(v: Vec3): Vec3 {
    val len = length3(v)
    if (len < QUAT_EPSILON) return Vec3(0f, 0f, 0f)
    return Vec3(v.x / len, v.y / len, v.z / len)
}

private fun dot3(a: Vec3, b: Vec3): Float = a.x * b.x + a.y * b.y + a.z * b.z

private fun cross3(a: Vec3, b: Vec3): Vec3 = Vec3(
    a.y * b.z - a.z * b.y,
    a.z * b.x - a.x * b.z,
    a.x * b.y - a.y * b.x,
)

private fun quatNormalize(q: Quat): Quat {
    val len = sqrt(q.w * q.w + q.x * q.x + q.y * q.y + q.z * q.z)
    if (len < QUAT_EPSILON) return Quat.IDENTITY
    return Quat(q.w / len, q.x / len, q.y / len, q.z / len)
}

private fun quatConjugate(q: Quat): Quat = Quat(q.w, -q.x, -q.y, -q.z)

private fun quatMultiply(a: Quat, b: Quat): Quat = Quat(
    w = a.w * b.w - a.x * b.x - a.y * b.y - a.z * b.z,
    x = a.w * b.x + a.x * b.w + a.y * b.z - a.z * b.y,
    y = a.w * b.y - a.x * b.z + a.y * b.w + a.z * b.x,
    z = a.w * b.z + a.x * b.y - a.y * b.x + a.z * b.w,
)

private fun quatFromAxisAngle(axis: Vec3, rad: Float): Quat {
    val halfAngle = rad * HALF
    val s = sin(halfAngle)
    return quatNormalize(Quat(cos(halfAngle), axis.x * s, axis.y * s, axis.z * s))
}

private fun quatFromRotationVector(omegaRadPerS: Vec3, dtSec: Float): Quat {
    val mag = length3(omegaRadPerS)
    val angle = mag * dtSec
    if (angle < QUAT_EPSILON) return Quat.IDENTITY
    return quatFromAxisAngle(
        Vec3(omegaRadPerS.x / mag, omegaRadPerS.y / mag, omegaRadPerS.z / mag),
        angle,
    )
}

private fun quatFromShortestArc(fromUnit: Vec3, toUnit: Vec3): Quat {
    val dot = dot3(fromUnit, toUnit)
    if (dot > 1f - QUAT_EPSILON) return Quat.IDENTITY
    if (dot < -1f + QUAT_EPSILON) return Quat(0f, 1f, 0f, 0f)
    val c = cross3(fromUnit, toUnit)
    return quatNormalize(Quat(1f + dot, c.x, c.y, c.z))
}

private fun quatSlerpFromIdentity(q: Quat, t: Float): Quat {
    val flip = if (q.w < 0f) -1f else 1f
    val w = (q.w * flip).coerceIn(-1f, 1f)
    val angle = QUAT_DOUBLE * acos(w)
    if (angle < SLERP_ANGLE_EPSILON) return Quat.IDENTITY
    val s = sin(angle * HALF)
    if (s < QUAT_EPSILON) return Quat.IDENTITY
    val axis = Vec3((q.x * flip) / s, (q.y * flip) / s, (q.z * flip) / s)
    return quatFromAxisAngle(axis, angle * t)
}

private fun quatRotate(q: Quat, v: Vec3): Vec3 {
    val qv = Vec3(q.x, q.y, q.z)
    val t = cross3(qv, v)
    val tx = t.x * QUAT_DOUBLE
    val ty = t.y * QUAT_DOUBLE
    val tz = t.z * QUAT_DOUBLE
    val qxt = cross3(qv, Vec3(tx, ty, tz))
    return Vec3(
        v.x + q.w * tx + qxt.x,
        v.y + q.w * ty + qxt.y,
        v.z + q.w * tz + qxt.z,
    )
}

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

/** Rotates a controller-local point by [pose]'s unit quaternion. */
fun rotatePose(pose: MotionPose, local: Vec3): Vec3 = quatRotate(pose.rotation, local)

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
fun topFaceZ(pose: MotionPose): Float = rotatePose(pose, Vec3(0f, 0f, 1f)).z

/** Dot product of the rotated `+Z` touchpad normal with the vector pointing toward the camera. */
fun topFaceTowardCamera(pose: MotionPose): Float {
    val elevRad = CAMERA_ELEV_DEG * DEG_TO_RAD
    val normal = rotatePose(pose, Vec3(0f, 0f, 1f))
    return -normal.y * cos(elevRad) + normal.z * sin(elevRad)
}

private fun alignToStage(v: Vec3, yUp: Boolean): Vec3 = if (yUp) Vec3(v.x, -v.z, v.y) else v

private fun alignMotion(m: Motion, yUp: Boolean): Motion {
    val v = alignToStage(Vec3(m.x, m.y, m.z), yUp)
    return Motion(v.x, v.y, v.z, m.unit)
}

private fun isAccelCalm(accel: Motion?): Boolean {
    if (accel == null) return true
    val oneG = if (accel.unit == MotionUnit.RAW_COUNTS) {
        ACCEL_RAW_ONE_G
    } else {
        AppLimits.ACCEL_REST_M_PER_S2
    }
    val mag = length3(Vec3(accel.x, accel.y, accel.z))
    return abs(mag - oneG) / oneG < CALM_ACCEL_EXCESS_MAX
}

private fun eulerFromQuat(q: Quat): Triple<Float, Float, Float> {
    val gBody = quatRotate(quatConjugate(q), Vec3(0f, 0f, 1f))
    val pitchDeg = atan2(gBody.y, gBody.z) * RAD_TO_DEG
    val rollDeg = atan2(gBody.x, hypot(gBody.y, gBody.z)) * RAD_TO_DEG
    val fwd = quatRotate(q, Vec3(0f, 1f, 0f))
    val right = quatRotate(q, Vec3(1f, 0f, 0f))
    val yawDeg = if (hypot(right.x, right.y) >= hypot(fwd.x, fwd.y)) {
        atan2(right.y, right.x) * RAD_TO_DEG
    } else {
        atan2(-fwd.x, fwd.y) * RAD_TO_DEG
    }
    return Triple(pitchDeg, rollDeg, yawDeg)
}

/** Continuous 6-DOF complementary quaternion pose tracker for SI and Direct USB raw sensors. */
class MotionPoseTracker {
    private var orientation = Quat.IDENTITY
    private var hasOrientation = false
    private var isYUp: Boolean? = null
    private var gyroBias = Vec3(0f, 0f, 0f)
    private var gravityBaseline: Vec3? = null
    private var shift = Vec3(0f, 0f, 0f)
    private var lastStepMs: Long? = null

    fun step(
        gyro: Motion?,
        accel: Motion?,
        nowMs: Long,
        gyroSamples: List<GyroSample> = emptyList(),
    ): MotionPose {
        val dtMs = lastStepMs?.let { (nowMs - it).coerceIn(0L, AppLimits.GYRO_STEP_MS_MAX) } ?: 0L
        lastStepMs = nowMs
        val yUp = resolveYUp(accel)
        val accelCalm = isAccelCalm(accel)
        if (gyroSamples.isNotEmpty()) {
            for (sample in gyroSamples) {
                integrateGyroSample(sample.motion, yUp, sample.dtNs / NANOS_PER_SECOND, accelCalm)
            }
        } else if (gyro != null) {
            integrateGyroSample(gyro, yUp, dtMs / MS_PER_SECOND, accelCalm)
        }
        applyGravityCorrection(accel, yUp, dtMs / MS_PER_SECOND)
        val (pitchDeg, rollDeg, yawDeg) = eulerFromQuat(orientation)
        val currentShift = updateLinearShift(accel, yUp, dtMs)
        val alignedGyro = gyro?.let { alignMotion(it, yUp) }
        val unit = accel?.unit ?: gyro?.unit ?: MotionUnit.SI
        return MotionPose(
            pitchDeg = pitchDeg,
            rollDeg = rollDeg,
            yawDeg = yawDeg,
            accelVec = stageAccelVec(accel, yUp),
            gyroRates = normalizedGyro(alignedGyro),
            isRaw = unit == MotionUnit.RAW_COUNTS,
            linearShift = currentShift,
            rotation = orientation,
            isYUp = yUp,
        )
    }

    fun reset() {
        orientation = Quat.IDENTITY
        hasOrientation = false
        isYUp = null
        gyroBias = Vec3(0f, 0f, 0f)
        gravityBaseline = null
        shift = Vec3(0f, 0f, 0f)
        lastStepMs = null
    }

    private fun resolveYUp(accel: Motion?): Boolean {
        isYUp?.let { return it }
        if (accel == null) return false
        val mag = length3(Vec3(accel.x, accel.y, accel.z))
        val minMag = if (accel.unit == MotionUnit.RAW_COUNTS) GRAVITY_MIN_RAW else GRAVITY_MIN_SI
        if (mag < minMag) return false
        val detected = accel.y > Y_UP_DETECT_RATIO * mag && abs(accel.z) < Z_UP_MAX_RATIO * mag
        isYUp = detected
        return detected
    }

    private fun integrateGyroSample(
        rawGyro: Motion,
        yUp: Boolean,
        dtSec: Float,
        accelCalm: Boolean,
    ) {
        val aligned = alignToStage(Vec3(rawGyro.x, rawGyro.y, rawGyro.z), yUp)
        val isRaw = rawGyro.unit == MotionUnit.RAW_COUNTS
        val stillLimit = if (isRaw) GYRO_STILL_RAW else GYRO_STILL_SI
        val maxBias = if (isRaw) GYRO_BIAS_MAX_RAW else GYRO_BIAS_MAX_SI
        val deadzone = if (isRaw) GYRO_DEADZONE_RAW else GYRO_DEADZONE_SI
        val sub = Vec3(aligned.x - gyroBias.x, aligned.y - gyroBias.y, aligned.z - gyroBias.z)
        if (dtSec > 0f && accelCalm && length3(sub) < stillLimit) {
            val biasAlpha = (dtSec / (GYRO_BIAS_TAU_SEC + dtSec)).coerceIn(0f, 1f)
            val blended = blendVec(gyroBias, aligned, biasAlpha)
            gyroBias = Vec3(
                blended.x.coerceIn(-maxBias, maxBias),
                blended.y.coerceIn(-maxBias, maxBias),
                blended.z.coerceIn(-maxBias, maxBias),
            )
        }
        if (dtSec <= 0f) return
        val scale = if (isRaw) RAW_GYRO_RAD_PER_S_PER_COUNT else 1f
        val lim = GYRO_RATE_RAD_PER_S_MAX
        val omega = Vec3(
            (stripContinuousDeadzone(aligned.x - gyroBias.x, deadzone) * scale).coerceIn(-lim, lim),
            (stripContinuousDeadzone(aligned.y - gyroBias.y, deadzone) * scale).coerceIn(-lim, lim),
            (stripContinuousDeadzone(aligned.z - gyroBias.z, deadzone) * scale).coerceIn(-lim, lim),
        )
        if (length3(omega) == 0f) return
        orientation = quatNormalize(quatMultiply(orientation, quatFromRotationVector(omega, dtSec)))
        hasOrientation = true
    }

    private fun applyGravityCorrection(accel: Motion?, yUp: Boolean, dtSec: Float) {
        if (accel == null) return
        val isRaw = accel.unit == MotionUnit.RAW_COUNTS
        val aligned = alignToStage(Vec3(accel.x, accel.y, accel.z), yUp)
        val mag = length3(aligned)
        val minMag = if (isRaw) GRAVITY_MIN_RAW else GRAVITY_MIN_SI
        if (mag < minMag) return
        val unitG = normalize3(aligned)
        if (!hasOrientation) {
            orientation = quatFromShortestArc(unitG, Vec3(0f, 0f, 1f))
            hasOrientation = true
            return
        }
        if (dtSec <= 0f) return
        val oneG = if (isRaw) ACCEL_RAW_ONE_G else AppLimits.ACCEL_REST_M_PER_S2
        val excessRatio = abs(mag - oneG) / oneG
        val excessFrac = (
            (excessRatio - HIGH_ACCEL_EXCESS_MIN) /
                (HIGH_ACCEL_EXCESS_MAX - HIGH_ACCEL_EXCESS_MIN)
            ).coerceIn(0f, 1f)
        val trust = 1f - excessFrac * (1f - GRAVITY_CORR_MIN_SCALE)
        val gWorld = quatRotate(orientation, unitG)
        val qErr = quatFromShortestArc(gWorld, Vec3(0f, 0f, 1f))
        val baseAlpha = (dtSec / (GRAVITY_CORR_TAU_SEC + dtSec)).coerceIn(0f, 1f)
        val alpha = (baseAlpha * trust).coerceIn(0f, 1f)
        orientation = quatNormalize(quatMultiply(quatSlerpFromIdentity(qErr, alpha), orientation))
    }

    private fun updateLinearShift(accel: Motion?, yUp: Boolean, dtMs: Long): Vec3 {
        if (accel == null) {
            shift = blendVec(shift, Vec3(0f, 0f, 0f), SHIFT_DECAY_ALPHA)
            return shift
        }
        val isRaw = accel.unit == MotionUnit.RAW_COUNTS
        val current = alignToStage(Vec3(accel.x, accel.y, accel.z), yUp)
        val prevBaseline = gravityBaseline ?: current
        val oneG = if (isRaw) ACCEL_RAW_ONE_G else AppLimits.ACCEL_REST_M_PER_S2
        val excessRatio = abs(length3(current) - oneG) / oneG
        val gate = (
            (excessRatio - EXCESS_G_DEADZONE_RATIO) /
                (EXCESS_G_FULL_RATIO - EXCESS_G_DEADZONE_RATIO)
            ).coerceIn(0f, 1f)
        val deadzone = if (isRaw) LINEAR_DEADZONE_RAW else LINEAR_DEADZONE_SI
        val fullScale = if (isRaw) LINEAR_FULL_RAW else LINEAR_FULL_SI
        val delta = Vec3(
            stripContinuousDeadzone(current.x - prevBaseline.x, deadzone) * gate,
            stripContinuousDeadzone(current.y - prevBaseline.y, deadzone) * gate,
            stripContinuousDeadzone(current.z - prevBaseline.z, deadzone) * gate,
        )
        val rawTarget = Vec3(delta.x / fullScale, delta.y / fullScale, delta.z / fullScale)
        val clampedTarget = clampVec(rawTarget, SHIFT_MAX_RADIUS)
        val blend = if (length3(clampedTarget) > 0f) SHIFT_ATTACK_ALPHA else SHIFT_DECAY_ALPHA
        shift = blendVec(shift, clampedTarget, blend)
        val lpAlpha = (dtMs / (GRAVITY_TAU_MS + dtMs)).coerceIn(0f, 1f)
        gravityBaseline = blendVec(prevBaseline, current, lpAlpha)
        return shift
    }
}

private fun stripContinuousDeadzone(value: Float, deadzone: Float): Float = when {
    abs(value) <= deadzone -> 0f
    value > 0f -> value - deadzone
    else -> value + deadzone
}

private fun blendVec(a: Vec3, b: Vec3, alpha: Float): Vec3 = Vec3(
    a.x + (b.x - a.x) * alpha,
    a.y + (b.y - a.y) * alpha,
    a.z + (b.z - a.z) * alpha,
)

private fun stageAccelVec(accel: Motion?, yUp: Boolean): Vec3? {
    if (accel == null) return null
    val aligned = alignToStage(Vec3(accel.x, accel.y, accel.z), yUp)
    val oneG = if (accel.unit == MotionUnit.RAW_COUNTS) {
        ACCEL_RAW_ONE_G
    } else {
        AppLimits.ACCEL_REST_M_PER_S2
    }
    return clampVec(
        Vec3(aligned.x / oneG, aligned.y / oneG, aligned.z / oneG),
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
    val mag = length3(v)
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

private val GYRO_SI_YUP_SPECS = listOf(
    AxisSpec("X", "Nose up", "Nose down"),
    AxisSpec("Y", "Spin CW", "Spin CCW"),
    AxisSpec("Z", "Roll right", "Roll left"),
)

private val ACCEL_SI_SPECS = listOf(
    AxisSpec("X", "Tilt right", "Tilt left"),
    AxisSpec("Y", "Nose down", "Nose up"),
    AxisSpec("Z", "Upside down", "Face up"),
)

private val ACCEL_SI_YUP_SPECS = listOf(
    AxisSpec("X", "Tilt right", "Tilt left"),
    AxisSpec("Y", "Upside down", "Face up"),
    AxisSpec("Z", "Nose up", "Nose down"),
)

/** Per-axis directional cues for gyroscope rates, with proven motion words in SI mode. */
fun gyroAxisCues(
    gyro: Motion?,
    scale: Float = 0f,
    isYUp: Boolean = false,
): List<AxisDirectionCue> {
    val values = listOf(gyro?.x ?: 0f, gyro?.y ?: 0f, gyro?.z ?: 0f)
    val isRaw = gyro?.unit == MotionUnit.RAW_COUNTS
    val floor = if (isRaw) GYRO_FLOOR_RAW else GYRO_FLOOR_SI
    val activeScale = max(scale, floor)
    val deadzone = if (isRaw) AppLimits.GYRO_STILL_RAW_COUNTS else AppLimits.GYRO_STILL_RAD_PER_S
    val specs = when {
        isRaw -> GYRO_RAW_SPECS
        isYUp -> GYRO_SI_YUP_SPECS
        else -> GYRO_SI_SPECS
    }
    return specs.zip(values) { spec, v -> cue(spec, v, activeScale, deadzone) }
}

/** Per-axis directional cues for accelerometer force/tilt, with proven meanings in SI mode. */
fun accelAxisCues(
    accel: Motion?,
    scale: Float = 0f,
    isYUp: Boolean = false,
): List<AxisDirectionCue> {
    val values = listOf(accel?.x ?: 0f, accel?.y ?: 0f, accel?.z ?: 0f)
    val isRaw = accel?.unit == MotionUnit.RAW_COUNTS
    val floor = if (isRaw) ACCEL_FLOOR_RAW else ACCEL_FLOOR_SI
    val activeScale = max(scale, floor)
    val deadzone = if (isRaw) ACCEL_TILT_DEADZONE_RAW else ACCEL_TILT_DEADZONE_SI
    val specs = when {
        isRaw -> GYRO_RAW_SPECS
        isYUp -> ACCEL_SI_YUP_SPECS
        else -> ACCEL_SI_SPECS
    }
    return specs.zip(values) { spec, v -> cue(spec, v, activeScale, deadzone) }
}

/** Single-line human summary of the strongest current rotation or tilt direction. */
fun dominantMotionSummary(gyro: Motion?, accel: Motion?, isYUp: Boolean = false): String? {
    if (gyro == null && accel == null) return null
    val activeGyro = gyroAxisCues(gyro, isYUp = isYUp).filter { it.sign != AxisSign.ZERO }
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
    return siTiltSummary(accel, isYUp)
}

private fun siTiltSummary(accel: Motion, isYUp: Boolean): String {
    val total = length3(Vec3(accel.x, accel.y, accel.z))
    val upAxis = if (isYUp) "Y" else "Z"
    val upComponent = if (isYUp) accel.y else accel.z
    if (total > 0f && upComponent / total < UPSIDE_DOWN_Z_THRESHOLD) {
        return "Upside down (-$upAxis)"
    }
    val tiltCue = accelAxisCues(accel, isYUp = isYUp)
        .filter { it.axis != upAxis && it.sign != AxisSign.ZERO }
        .maxByOrNull { abs(it.value) }
        ?: return "Flat · Face up"
    val dir = if (tiltCue.sign == AxisSign.POS) tiltCue.posLabel else tiltCue.negLabel
    val signedAxis = if (tiltCue.sign == AxisSign.POS) "+${tiltCue.axis}" else "-${tiltCue.axis}"
    return "$dir ($signedAxis)"
}
