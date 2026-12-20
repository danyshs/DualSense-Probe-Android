package dev.dsprobe.app.live

import dev.dsprobe.app.AppLimits
import dev.dsprobe.pad.Button
import dev.dsprobe.pad.Dpad
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

private fun live(): LiveState = LiveState().also { it.setWriter(Thread.currentThread()) }

private fun pressed(vararg buttons: Button, dpad: Dpad = Dpad.NONE) =
    PadState.EMPTY.copy(held = buttons.toSet(), dpad = dpad)

class LiveStateTest {
    @Test fun aPressAndReleaseBetweenFramesStillShowsInTheNextFrame() {
        val l = live()
        l.publish(pressed(Button.CROSS))
        l.publish(PadState.EMPTY) // released before the screen looked
        val frame = l.takeFrame()
        assertEquals(emptySet<Button>(), frame.state.held)
        assertEquals(setOf(Button.CROSS), frame.pressedSinceLast)
    }

    @Test fun theLatchClearsAfterTheFrameIsTaken() {
        val l = live()
        l.publish(pressed(Button.L1))
        l.takeFrame()
        assertEquals(emptySet<Button>(), l.takeFrame().pressedSinceLast)
    }

    @Test fun aDpadTapBetweenFramesIsLatchedByDirection() {
        val l = live()
        l.publish(pressed(dpad = Dpad.NE))
        l.publish(pressed(dpad = Dpad.NONE))
        assertEquals(setOf(Dpad.NE), l.takeFrame().dpadSinceLast)
    }

    @Test fun everyButtonAndDirectionHasItsOwnBit() {
        val l = live()
        for (b in Button.entries) l.publish(pressed(b))
        for (d in Dpad.entries) l.publish(pressed(dpad = d))
        val frame = l.takeFrame()
        assertEquals(Button.entries.toSet(), frame.pressedSinceLast)
        assertEquals(Dpad.entries.filter { it != Dpad.NONE }.toSet(), frame.dpadSinceLast)
    }

    @Test fun newestStateWins() {
        val l = live()
        l.publish(PadState.EMPTY.copy(l2 = 0.2f))
        l.publish(PadState.EMPTY.copy(l2 = 0.9f))
        assertEquals(0.9f, l.takeFrame().state.l2, 0f)
    }

    @Test fun resetEmptiesStateAndLatch() {
        val l = live()
        l.publish(pressed(Button.PS))
        l.reset()
        assertEquals(Frame.EMPTY, l.takeFrame())
    }

    @Test fun publishFromAnotherThreadIsRefused() {
        val l = LiveState()
        l.setWriter(Thread.currentThread())
        var failure: Throwable? = null
        val other = Thread {
            try {
                l.publish(PadState.EMPTY)
            } catch (e: IllegalStateException) {
                failure = e
            }
        }
        other.start()
        other.join()
        assertTrue(failure != null)
    }

    @Test fun publishWithNoWriterIsRefused() {
        try {
            LiveState().publish(PadState.EMPTY)
            fail("expected a refusal")
        } catch (_: IllegalStateException) {
            // wanted
        }
    }

    @Test fun gyroSamplesBetweenFramesAreCapturedWithExactDtAndDrainedOnce() {
        var nowNs = 1_000_000_000L
        val l = LiveState { nowNs }.also { it.setWriter(Thread.currentThread()) }
        val g1 = Motion(0.1f, 0f, 0f, MotionUnit.SI)
        val g2 = Motion(0.2f, 0f, 0f, MotionUnit.SI)
        val g3 = Motion(0.3f, 0f, 0f, MotionUnit.SI)
        l.publish(PadState.EMPTY.copy(gyro = g1))
        nowNs += 4_000_000L
        l.publish(PadState.EMPTY.copy(gyro = g2))
        nowNs += 4_000_000L
        l.publish(PadState.EMPTY.copy(gyro = g3))

        val first = l.takeFrame().gyroSamples
        assertEquals(3, first.size)
        assertEquals(g1, first[0].motion)
        assertEquals(0L, first[0].dtNs)
        assertEquals(g2, first[1].motion)
        assertEquals(4_000_000L, first[1].dtNs)
        assertEquals(g3, first[2].motion)
        assertEquals(4_000_000L, first[2].dtNs)
        assertTrue(l.takeFrame().gyroSamples.isEmpty())
    }

    @Test fun republishingSameGyroReferenceDoesNotDuplicateSamples() {
        var nowNs = 1_000_000_000L
        val l = LiveState { nowNs }.also { it.setWriter(Thread.currentThread()) }
        val g = Motion(0.5f, 0f, 0f, MotionUnit.SI)
        l.publish(PadState.EMPTY.copy(gyro = g))
        nowNs += 4_000_000L
        l.publish(PadState.EMPTY.copy(gyro = g, accel = Motion(0f, 0f, 9.8f, MotionUnit.SI)))

        val samples = l.takeFrame().gyroSamples
        assertEquals(1, samples.size)
        assertEquals(g, samples[0].motion)
    }

    @Test fun gyroQueueIsBoundedAndClearedOnReset() {
        var nowNs = 0L
        val l = LiveState { nowNs }.also { it.setWriter(Thread.currentThread()) }
        for (i in 0 until AppLimits.GYRO_SAMPLES_PER_FRAME_MAX + 10) {
            nowNs += 4_000_000L
            l.publish(PadState.EMPTY.copy(gyro = Motion(i.toFloat(), 0f, 0f, MotionUnit.SI)))
        }
        val drained = l.takeFrame().gyroSamples
        assertEquals(AppLimits.GYRO_SAMPLES_PER_FRAME_MAX, drained.size)
        assertEquals(10f, drained.first().motion.x, 0f)

        nowNs += 4_000_000L
        l.publish(PadState.EMPTY.copy(gyro = Motion(99f, 0f, 0f, MotionUnit.SI)))
        l.reset()
        assertTrue(l.takeFrame().gyroSamples.isEmpty())
    }
}
