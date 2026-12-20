package dev.dsprobe.app.debug

import dev.dsprobe.app.live.Motion
import dev.dsprobe.app.live.MotionUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private const val DELTA = 0.05f
private const val G = 9.8f
private const val SCREEN_CENTER = 200f
private const val SCREEN_SCALE = 100f
private const val DEG_TO_RAD = 0.017453292f

private fun si(x: Float, y: Float, z: Float) = Motion(x, y, z, MotionUnit.SI)

private fun raw(x: Float, y: Float, z: Float) = Motion(x, y, z, MotionUnit.RAW_COUNTS)

private fun vecMag(v: Vec3): Float = hypot(hypot(v.x, v.y), v.z)

class MotionOrientationTest {
    @Test fun flatPadPlacesFrontHigherAndRightToTheRight() {
        val left = projectPoint(Vec3(-1f, 0f, 0f), SCREEN_CENTER, SCREEN_CENTER, SCREEN_SCALE)
        val right = projectPoint(Vec3(1f, 0f, 0f), SCREEN_CENTER, SCREEN_CENTER, SCREEN_SCALE)
        val back = projectPoint(Vec3(0f, -1f, 0f), SCREEN_CENTER, SCREEN_CENTER, SCREEN_SCALE)
        val front = projectPoint(Vec3(0f, 1f, 0f), SCREEN_CENTER, SCREEN_CENTER, SCREEN_SCALE)
        assertTrue("left ${left.x} < right ${right.x}", left.x < right.x)
        assertTrue("front ${front.y} < back ${back.y}", front.y < back.y)
    }

    @Test fun tiltingLeftDropsLeftSideOnScreen() {
        val tracker = MotionPoseTracker()
        // Left edge down (+X gravity) drops -X on screen.
        val pose = tracker.step(si(0f, 0f, 0f), si(4.9f, 0f, 8.5f), 0L)
        val left = projectPoint(
            rotatePose(pose, Vec3(-1f, 0f, 0f)),
            SCREEN_CENTER,
            SCREEN_CENTER,
            SCREEN_SCALE,
        )
        val right = projectPoint(
            rotatePose(pose, Vec3(1f, 0f, 0f)),
            SCREEN_CENTER,
            SCREEN_CENTER,
            SCREEN_SCALE,
        )
        assertTrue("left ${left.y} should be lower (> y) than right ${right.y}", left.y > right.y)
        assertTrue(topFaceZ(pose) > 0f)
    }

    @Test fun upsideDownFlipMakesTopNormalNegative() {
        val tracker = MotionPoseTracker()
        val pose = tracker.step(si(0f, 0f, 0f), si(0f, 0f, -G), 0L)
        assertTrue("topFaceZ ${topFaceZ(pose)} should be < 0", topFaceZ(pose) < 0f)
    }

    @Test fun rawTrackerIntegratesAllThreeGyroAxesAndResetsCleanly() {
        val tracker = MotionPoseTracker()
        val spin = raw(500f, -250f, 1000f)
        val p0 = tracker.step(spin, null, 0L)
        assertTrue(p0.isRaw)
        assertEquals(0f, p0.pitchDeg, DELTA)
        val p1 = tracker.step(spin, null, 100L)
        assertTrue("pitch ${p1.pitchDeg}", p1.pitchDeg > 0f)
        assertTrue("roll ${p1.rollDeg}", p1.rollDeg < 0f)
        assertTrue("yaw ${p1.yawDeg}", p1.yawDeg > 0f)

        val pGrav = tracker.step(spin, raw(4_096f, 0f, 7_095f), 150L)
        assertEquals(0.5f, checkNotNull(pGrav.accelVec).x, DELTA)
        val pFull = tracker.step(spin, raw(8_192f, 0f, 0f), 200L)
        assertEquals(1f, checkNotNull(pFull.accelVec).x, DELTA)

        tracker.reset()
        val pReset = tracker.step(spin, raw(0f, 0f, 0f), 250L)
        assertEquals(0f, pReset.pitchDeg, 0f)
        assertEquals(0f, pReset.rollDeg, 0f)
        assertEquals(0f, pReset.yawDeg, 0f)
        assertEquals(0f, pReset.linearShift.x, 0f)
    }

    @Test fun linearShiftReactsToPushAndLiftAndDecaysAtRest() {
        val tracker = MotionPoseTracker()
        val steady = tracker.step(null, si(0f, 0f, G), 0L)
        assertEquals(0f, steady.linearShift.x, DELTA)
        assertEquals(0f, steady.linearShift.z, DELTA)

        var pushedRight = steady
        for (i in 1..3) {
            pushedRight = tracker.step(null, si(6f, 0f, G), i * 30L)
        }
        assertTrue(
            "expected +x shift > 0.08, got ${pushedRight.linearShift.x}",
            pushedRight.linearShift.x > 0.08f,
        )

        var liftedUp = pushedRight
        for (i in 1..3) {
            liftedUp = tracker.step(null, si(0f, 0f, G + 6f), 90L + i * 30L)
        }
        assertTrue(
            "expected +z shift > 0.08, got ${liftedUp.linearShift.z}",
            liftedUp.linearShift.z > 0.08f,
        )

        var decayed = liftedUp
        for (i in 1..30) {
            decayed = tracker.step(null, si(0f, 0f, G), 180L + i * 100L)
        }
        assertTrue(
            "expected shift to decay back near 0, got ${decayed.linearShift}",
            decayed.linearShift.z < 0.03f,
        )
    }

    @Test fun rawLinearShiftDetectsSuddenPushOverBaseline() {
        val tracker = MotionPoseTracker()
        val rest = tracker.step(null, raw(0f, 0f, 8_192f), 0L)
        assertEquals(0f, rest.linearShift.x, DELTA)
        var shoved = rest
        for (i in 1..3) {
            shoved = tracker.step(null, raw(4_500f, 0f, 8_192f), i * 20L)
        }
        assertTrue(
            "expected +x raw shift > 0.08, got ${shoved.linearShift.x}",
            shoved.linearShift.x > 0.08f,
        )
    }

    @Test fun pointingHalfwayTowardFeetDoesNotFlipInZUp() {
        val angles = listOf(0f, 15f, 30f, 45f, 70f, 90f, 105f)
        for (deg in angles) {
            val rad = deg * DEG_TO_RAD
            val tracker = MotionPoseTracker()
            val pose = tracker.step(
                null,
                si(0.2f, -G * sin(rad), G * cos(rad)),
                0L,
            )
            assertFalse("expected Z-up at $deg deg", pose.isYUp)
            val left = projectPoint(
                rotatePose(pose, Vec3(-1f, 0f, 0f)),
                SCREEN_CENTER,
                SCREEN_CENTER,
                SCREEN_SCALE,
            )
            val right = projectPoint(
                rotatePose(pose, Vec3(1f, 0f, 0f)),
                SCREEN_CENTER,
                SCREEN_CENTER,
                SCREEN_SCALE,
            )
            assertTrue("at $deg deg left ${left.x} < right ${right.x}", left.x < right.x)
            assertTrue("at $deg deg roll ${pose.rollDeg} flipped", abs(pose.rollDeg) < 5f)
            if (deg == 45f) {
                val front = projectPoint(
                    rotatePose(pose, Vec3(0f, 0.42f, 0.1f)),
                    SCREEN_CENTER,
                    SCREEN_CENTER,
                    SCREEN_SCALE,
                )
                val back = projectPoint(
                    rotatePose(pose, Vec3(0f, -0.58f, 0.1f)),
                    SCREEN_CENTER,
                    SCREEN_CENTER,
                    SCREEN_SCALE,
                )
                assertTrue("at 45 deg front ${front.y} < back ${back.y}", front.y < back.y)
                assertTrue(
                    "at 45 deg topFaceTowardCamera ${topFaceTowardCamera(pose)} > 0",
                    topFaceTowardCamera(pose) > 0f,
                )
            }
        }
    }

    @Test fun pointingHalfwayTowardFeetDoesNotFlipInYUp() {
        val angles = listOf(0f, 15f, 30f, 45f, 70f, 90f, 105f)
        val tracker = MotionPoseTracker()
        val flat = tracker.step(null, si(0.2f, G, 0f), 0L)
        assertTrue("expected Y-up detection", flat.isYUp)
        for (deg in angles) {
            val rad = deg * DEG_TO_RAD
            val stepTracker = MotionPoseTracker()
            stepTracker.step(null, si(0.2f, G, 0f), 0L)
            var pose = flat
            for (i in 1..20) {
                pose = stepTracker.step(
                    null,
                    si(0.2f, G * cos(rad), G * sin(rad)),
                    i * 50L,
                )
            }
            assertTrue("expected Y-up locked at $deg deg", pose.isYUp)
            val left = projectPoint(
                rotatePose(pose, Vec3(-1f, 0f, 0f)),
                SCREEN_CENTER,
                SCREEN_CENTER,
                SCREEN_SCALE,
            )
            val right = projectPoint(
                rotatePose(pose, Vec3(1f, 0f, 0f)),
                SCREEN_CENTER,
                SCREEN_CENTER,
                SCREEN_SCALE,
            )
            assertTrue("at $deg deg left ${left.x} < right ${right.x}", left.x < right.x)
            assertTrue("at $deg deg roll ${pose.rollDeg} flipped", abs(pose.rollDeg) < 5f)
            if (deg == 45f) {
                val front = projectPoint(
                    rotatePose(pose, Vec3(0f, 0.42f, 0.1f)),
                    SCREEN_CENTER,
                    SCREEN_CENTER,
                    SCREEN_SCALE,
                )
                val back = projectPoint(
                    rotatePose(pose, Vec3(0f, -0.58f, 0.1f)),
                    SCREEN_CENTER,
                    SCREEN_CENTER,
                    SCREEN_SCALE,
                )
                assertTrue("at 45 deg front ${front.y} < back ${back.y}", front.y < back.y)
                assertTrue(
                    "at 45 deg topFaceTowardCamera ${topFaceTowardCamera(pose)} > 0",
                    topFaceTowardCamera(pose) > 0f,
                )
            }
        }
    }

    @Test fun realIdleCaptureRestsNearlyFlatInRawMode() {
        val tracker = MotionPoseTracker()
        val pose = tracker.step(null, raw(56f, 8_257f, 1_064f), 0L)
        assertTrue(pose.isYUp)
        assertTrue("topFaceZ ${topFaceZ(pose)} > 0.95", topFaceZ(pose) > 0.95f)
        assertTrue(
            "topFaceTowardCamera ${topFaceTowardCamera(pose)} > 0.7",
            topFaceTowardCamera(pose) > 0.7f,
        )
        assertTrue("roll ${pose.rollDeg} < 5", abs(pose.rollDeg) < 5f)
    }

    @Test fun pureTiltingDoesNotTriggerPhantomLinearShift() {
        val tracker45 = MotionPoseTracker()
        tracker45.step(null, si(0f, 0f, G), 0L)
        for (i in 1..16) {
            val rad = (45f * i / 16f) * DEG_TO_RAD
            val pose = tracker45.step(null, si(0f, -G * sin(rad), G * cos(rad)), i * 16L)
            assertTrue(
                "45 deg tilt frame $i shift ${vecMag(pose.linearShift)}",
                vecMag(pose.linearShift) < 0.02f,
            )
        }

        val tracker90 = MotionPoseTracker()
        tracker90.step(null, si(0f, 0f, G), 0L)
        for (i in 1..16) {
            val rad = (90f * i / 16f) * DEG_TO_RAD
            val pose = tracker90.step(null, si(0f, -G * sin(rad), G * cos(rad)), i * 16L)
            assertTrue(
                "90 deg tilt frame $i shift ${vecMag(pose.linearShift)}",
                vecMag(pose.linearShift) < 0.02f,
            )
        }
    }

    @Test fun directionalCuesIdentifyEveryAxisDirection() {
        val gyroCues = gyroAxisCues(si(1.5f, -1.2f, 2.5f))
        assertEquals(listOf("X", "Y", "Z"), gyroCues.map { it.axis })
        assertEquals(AxisSign.POS, gyroCues[0].sign)
        assertEquals(AxisSign.NEG, gyroCues[1].sign)
        assertEquals(AxisSign.POS, gyroCues[2].sign)

        val accelCues = accelAxisCues(si(-3f, 2f, -9.8f))
        assertEquals(AxisSign.NEG, accelCues[0].sign)
        assertEquals(AxisSign.POS, accelCues[1].sign)
        assertEquals(AxisSign.NEG, accelCues[2].sign)

        val rawCues = gyroAxisCues(raw(0f, -500f, 500f))
        assertEquals("-Y", rawCues[1].negLabel)
        assertEquals("+Z", rawCues[2].posLabel)
        assertEquals(AxisSign.ZERO, rawCues[0].sign)
        assertEquals(AxisSign.NEG, rawCues[1].sign)
        assertEquals(AxisSign.POS, rawCues[2].sign)
    }

    @Test fun dominantSummaryMatchesStrongestMotionOrOrientation() {
        assertNull(dominantMotionSummary(null, null))
        assertEquals("Flat · Face up", dominantMotionSummary(si(0f, 0f, 0f), si(0f, 0f, G)))
        assertEquals("Upside down (-Z)", dominantMotionSummary(si(0f, 0f, 0f), si(0f, 0f, -G)))
        assertEquals(
            "Spin CCW (+Z)",
            dominantMotionSummary(si(0.2f, 0f, 2.2f), si(0f, 0f, G)),
        )
        assertEquals(
            "Tilt left (+X)",
            dominantMotionSummary(si(0f, 0f, 0f), si(4f, 0.2f, 8.9f)),
        )
        assertFalse(
            dominantMotionSummary(raw(0f, 0f, 0f), raw(0f, 0f, 8000f)).isNullOrEmpty(),
        )
    }

    @Test fun yUpAxisCuesAndSummaryMatchDualSenseOrientation() {
        assertEquals(
            "Flat · Face up",
            dominantMotionSummary(si(0f, 0f, 0f), si(0f, G, 0f), isYUp = true),
        )
        assertEquals(
            "Upside down (-Y)",
            dominantMotionSummary(si(0f, 0f, 0f), si(0f, -G, 0f), isYUp = true),
        )
        assertEquals(
            "Nose down (+Z)",
            dominantMotionSummary(si(0f, 0f, 0f), si(0f, 6.9f, 6.9f), isYUp = true),
        )
        val yUpAccel = accelAxisCues(si(0f, G, 0f), isYUp = true)
        assertEquals("Upside down", yUpAccel[1].negLabel)
        assertEquals("Face up", yUpAccel[1].posLabel)
        assertEquals("Nose up", yUpAccel[2].negLabel)
        assertEquals("Nose down", yUpAccel[2].posLabel)
        val yUpGyro = gyroAxisCues(si(0f, 1f, 0f), isYUp = true)
        assertEquals("Spin CW", yUpGyro[1].negLabel)
        assertEquals("Spin CCW", yUpGyro[1].posLabel)
        assertEquals("Roll right", yUpGyro[2].negLabel)
        assertEquals("Roll left", yUpGyro[2].posLabel)
    }
}
