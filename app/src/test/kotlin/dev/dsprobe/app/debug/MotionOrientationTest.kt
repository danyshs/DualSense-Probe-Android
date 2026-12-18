package dev.dsprobe.app.debug

import dev.dsprobe.app.live.Motion
import dev.dsprobe.app.live.MotionUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val DELTA = 0.05f
private const val G = 9.8f
private const val SCREEN_CENTER = 200f
private const val SCREEN_SCALE = 100f

private fun si(x: Float, y: Float, z: Float) = Motion(x, y, z, MotionUnit.SI)

private fun raw(x: Float, y: Float, z: Float) = Motion(x, y, z, MotionUnit.RAW_COUNTS)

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
        // Left edge down (+X gravity) yields positive roll in rotate3d, dropping -X on screen.
        val pose = tracker.step(si(0f, 0f, 0f), si(4.9f, 0f, 8.5f), 0L)
        val left = projectPoint(
            rotate3d(Vec3(-1f, 0f, 0f), pose.pitchDeg, pose.rollDeg, pose.yawDeg),
            SCREEN_CENTER,
            SCREEN_CENTER,
            SCREEN_SCALE,
        )
        val right = projectPoint(
            rotate3d(Vec3(1f, 0f, 0f), pose.pitchDeg, pose.rollDeg, pose.yawDeg),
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
        val p0 = tracker.step(spin, raw(0f, 0f, 8192f), 0L)
        assertTrue(p0.isRaw)
        assertEquals(0f, p0.pitchDeg, DELTA)
        val p1 = tracker.step(spin, raw(4000f, 0f, 0f), 100L)
        assertTrue("pitch ${p1.pitchDeg}", p1.pitchDeg > 0f)
        assertTrue("roll ${p1.rollDeg}", p1.rollDeg < 0f)
        assertTrue("yaw ${p1.yawDeg}", p1.yawDeg > 0f)
        assertEquals(1f, checkNotNull(p1.accelVec).x, DELTA)

        tracker.reset()
        val pReset = tracker.step(spin, raw(0f, 0f, 0f), 200L)
        assertEquals(0f, pReset.pitchDeg, 0f)
        assertEquals(0f, pReset.rollDeg, 0f)
        assertEquals(0f, pReset.yawDeg, 0f)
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
}
