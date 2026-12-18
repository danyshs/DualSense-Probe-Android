package dev.dsprobe.app.debug

import dev.dsprobe.app.live.Motion
import dev.dsprobe.app.live.MotionUnit
import dev.dsprobe.app.live.PadState
import dev.dsprobe.app.live.TouchPoint
import dev.dsprobe.pad.Button
import dev.dsprobe.pad.Dpad
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private val ALL_CARDS = buildEndpointCards().associateBy { it.id }

private fun cardOf(id: String): EndpointCard = checkNotNull(ALL_CARDS[id]) { id }

class CardChallengeTest {
    @Test fun faceButtonsCompleteOnceAllFourPressed() {
        val tracker = CardChallengeTracker()
        val face = cardOf("in.buttons.face")
        val buttons = listOf(Button.SQUARE, Button.CROSS, Button.CIRCLE, Button.TRIANGLE)
        var last = tracker.step(face, PadState.EMPTY, null)
        assertEquals(0, last.snapshot.done)
        assertEquals(4, last.snapshot.total)
        for ((i, b) in buttons.withIndex()) {
            last = tracker.step(face, PadState.EMPTY.copy(held = setOf(b)), null)
            assertEquals(i + 1, last.snapshot.done)
            assertEquals(i == buttons.lastIndex, last.pulse.justCompleted)
        }
        assertTrue(last.snapshot.isComplete)
        assertTrue(face.id in tracker.completedCards)
        // repeating a press does not re-fire completion
        val repeat = tracker.step(face, PadState.EMPTY.copy(held = setOf(Button.CROSS)), null)
        assertFalse(repeat.pulse.justCompleted)
    }

    @Test fun dpadTracksAllEightDirections() {
        val tracker = CardChallengeTracker()
        val dpadCard = cardOf("in.dpad")
        var step = tracker.step(dpadCard, PadState.EMPTY, null)
        assertEquals(8, step.snapshot.total)
        for (dir in Dpad.entries.filter { it != Dpad.NONE }) {
            step = tracker.step(dpadCard, PadState.EMPTY.copy(dpad = dir), null)
        }
        assertTrue(step.snapshot.isComplete)
        assertTrue(step.pulse.justCompleted)
    }

    @Test fun stickTracksFourEdgesAndClick() {
        val tracker = CardChallengeTracker()
        val stick = cardOf("in.stick.left")
        tracker.step(stick, PadState.EMPTY.copy(leftY = -1f), null)
        tracker.step(stick, PadState.EMPTY.copy(leftY = 1f), null)
        tracker.step(stick, PadState.EMPTY.copy(leftX = -1f), null)
        tracker.step(stick, PadState.EMPTY.copy(leftX = 1f), null)
        val done = tracker.step(stick, PadState.EMPTY.copy(held = setOf(Button.L3)), null)
        assertEquals(5, done.snapshot.done)
        assertTrue(done.snapshot.isComplete)
    }

    @Test fun signalHuntDetectsBitFlipsAndRecordsActiveInputHint() {
        val tracker = CardChallengeTracker()
        val huntCard = ALL_CARDS.values.first { it.kind == CardKind.INPUT_RANGE }
        val base = ByteArray(64)
        val first = tracker.step(huntCard, PadState.EMPTY, base)
        assertFalse(first.pulse.signalSpotted)
        assertEquals(0, first.snapshot.hunt?.totalChanges)

        val changed = ByteArray(64)
        changed[huntCard.rawByte] = huntCard.rawMask.toByte()
        val state = PadState.EMPTY.copy(held = setOf(Button.CROSS), r2 = 0.8f)
        val hit = tracker.step(huntCard, state, changed)
        val hunt = checkNotNull(hit.snapshot.hunt)
        assertTrue(hit.pulse.signalSpotted)
        assertTrue(hunt.hasSignal)
        assertEquals(1, hunt.totalChanges)
        assertEquals(huntCard.rawMask, hunt.cells.first().everChangedBits)
        assertTrue(hunt.lastTriggerHint.orEmpty().contains("Cross"))
        assertTrue(hunt.lastTriggerHint.orEmpty().contains("R2"))
        assertTrue(huntCard.id in tracker.signalFoundCards)
    }

    @Test fun signalHuntConfirmsQuietAfterAllSixInputGroupsTriedWithZeroChanges() {
        val tracker = CardChallengeTracker()
        val huntCard = ALL_CARDS.values.first { it.kind == CardKind.INPUT_RANGE }
        val steady = ByteArray(64)
        tracker.step(huntCard, PadState.EMPTY.copy(held = setOf(Button.SQUARE)), steady)
        tracker.step(huntCard, PadState.EMPTY.copy(dpad = Dpad.E), steady)
        tracker.step(huntCard, PadState.EMPTY.copy(leftX = 0.9f), steady)
        tracker.step(huntCard, PadState.EMPTY.copy(l2 = 0.8f), steady)
        tracker.step(
            huntCard,
            PadState.EMPTY.copy(touches = listOf(TouchPoint(0, 0.5f, 0.5f, false))),
            steady,
        )
        val finalStep = tracker.step(
            huntCard,
            PadState.EMPTY.copy(gyro = Motion(2f, 0f, 0f, MotionUnit.SI)),
            steady,
        )
        val hunt = checkNotNull(finalStep.snapshot.hunt)
        assertEquals(HuntProbe.entries.toSet(), hunt.triedProbes)
        assertTrue(hunt.isQuietConfirmed)
        assertTrue(finalStep.pulse.justCompleted)
    }
}
