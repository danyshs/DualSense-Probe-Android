package dev.dsprobe.app.audio

import dev.dsprobe.app.AppLimits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong

private const val POLL_STEP_MS = 5L
private const val WAIT_MS_MAX = 5_000L

/**
 * ClaimUnderRecord, the claim-under-record card's driver, and its one deduction.
 * Method: injected MicSource and HidClaimFactory, a state sink instead of Compose, and windows
 * shrunk to tens of milliseconds (whole polls each) so a run finishes fast; every test waits on
 * the sink, never a sleep.
 */
class ClaimUnderRecordTest {
    private val states = CopyOnWriteArrayList<ClaimState>()
    private val log = CopyOnWriteArrayList<String>()

    private fun claim(
        firstFramesWaitMs: Long = 30,
        claimHoldMs: Long = 50,
        afterReleaseReadMs: Long = 20,
        pollMs: Long = 10,
        trace: (String, String) -> Unit = { _, _ -> },
    ) = ClaimUnderRecord(
        { msg -> log.add(msg) },
        { next -> states.add(next) },
        firstFramesWaitMs,
        claimHoldMs,
        afterReleaseReadMs,
        pollMs,
        trace,
    )

    /** Polls [until] true, failing on [WAIT_MS_MAX] instead of hanging on a wedged worker. */
    private fun waitFor(what: String, until: () -> Boolean) {
        var waited = 0L
        while (!until()) {
            check(waited < WAIT_MS_MAX) { "gave up waiting for $what" }
            Thread.sleep(POLL_STEP_MS)
            waited += POLL_STEP_MS
        }
    }

    // fake mic: starts on demand and reads frames that grow every time it is asked, so the three
    // samples of a run can be told apart
    private class FakeMic(private val startOk: Boolean = true, private val step: Long = 480) :
        MicSource {
        val starts = AtomicLong()
        private val frames = AtomicLong()

        override fun start(): Boolean {
            starts.incrementAndGet()
            return startOk
        }

        override fun framesRead(): Long = frames.addAndGet(step)

        override fun routedDeviceName(): String? = "type 22"
    }

    // fake mic that never delivers a frame: what the silent-microphone path sees
    private object SilentMic : MicSource {
        override fun start() = true

        override fun framesRead(): Long = 0

        override fun routedDeviceName(): String? = null
    }

    /** A claim factory that can refuse, and counts its releases. */
    private class FakeClaims(
        private val refuse: Boolean = false,
        private val releasesOk: Boolean = true,
    ) : HidClaimFactory {
        val releases = AtomicLong()

        override fun open(): HidClaim? {
            if (refuse) return null
            return HidClaim(release = {
                releases.incrementAndGet()
                releasesOk
            })
        }
    }

    @Test fun theFlowDeductionCoversEveryHonestAnswer() {
        // flowed the whole way through: each sample grows
        assertEquals(ClaimFlow.FLOWED, claimFlowOf(1_000, 2_000, 3_000))
        // grew to mid, then froze
        assertEquals(ClaimFlow.FLOWED_THEN_STOPPED, claimFlowOf(1_000, 2_000, 2_000))
        // moving before, frozen through the whole claim window
        assertEquals(ClaimFlow.STOPPED, claimFlowOf(1_000, 1_000, 1_000))
        // frozen through the claim, moving after
        assertEquals(ClaimFlow.RESUMED_AFTER_RELEASE, claimFlowOf(1_000, 1_000, 1_500))
        // no frames at all until the claim was gone
        assertEquals(ClaimFlow.NONE_WHILE_CLAIMED, claimFlowOf(0, 0, 500))
        // the microphone never delivered anything
        assertEquals(ClaimFlow.NO_FRAMES, claimFlowOf(0, 0, 0))
    }

    @Test fun theFlowDeductionRejectsAFrozenOrRewindingCounter() {
        val bad = listOf(
            { claimFlowOf(-1, 0, 0) }, // negative start
            { claimFlowOf(1_000, 500, 1_500) }, // mid below at-claim
            { claimFlowOf(1_000, 2_000, 1_500) }, // after below mid
        )
        for (call in bad) {
            try {
                call()
                throw AssertionError("a rewinding counter passed")
            } catch (expected: IllegalArgumentException) {
                assertTrue(expected.message!!, expected.message!!.isNotEmpty())
            }
        }
    }

    @Test fun theWindowsMustBeWholePollsThatFitInsideOneRecording() {
        val bad = listOf(
            { claim(pollMs = 0) }, // no poll
            // a hold of exactly two polls leaves no mid sample between them
            { claim(claimHoldMs = 20, pollMs = 10) },
            { claim(afterReleaseReadMs = 25, pollMs = 10) }, // not a whole poll
            // waits, hold and after-window together must still fit the one bounded recording
            {
                claim(
                    firstFramesWaitMs = AppLimits.MIC_RECORD_MS,
                    claimHoldMs = 100,
                    afterReleaseReadMs = 100,
                )
            },
        )
        for (call in bad) {
            try {
                call()
                throw AssertionError("a bad window set passed")
            } catch (expected: IllegalArgumentException) {
                assertTrue(expected.message!!, expected.message!!.isNotEmpty())
            }
        }
    }

    @Test fun aHappyRunClaimsMidSamplesReleasesAndSaysFlowed() {
        val mic = FakeMic()
        val claims = FakeClaims()
        val c = claim()
        c.begin(claims, mic)
        waitFor("a terminal state") {
            states.isNotEmpty() && states.last() !is ClaimState.Claimed
        }
        val done = states.last() as ClaimState.Done
        assertEquals(ClaimFlow.FLOWED, done.flow)
        assertTrue("at-claim is the smallest: ${done.atClaim}", done.atClaim < done.midClaim)
        assertTrue("mid below after: ${done.midClaim}", done.midClaim < done.afterRelease)
        assertTrue(done.released)
        assertEquals(1, claims.releases.get())
        assertEquals(1, mic.starts.get())
        // the hold is visible while it runs, with its countdown live and the route beside it
        val holding = states.filterIsInstance<ClaimState.Claimed>()
        assertTrue("claim states published while holding", holding.isNotEmpty())
        assertTrue("the countdown runs down", holding.last().msLeft < holding.first().msLeft)
        assertTrue("the route is shown while holding", holding.any { it.routed == "type 22" })
    }

    @Test fun aRefusedClaimFailsWithoutTouchingTheDriverAgain() {
        val c = claim()
        c.begin(FakeClaims(refuse = true), FakeMic())
        waitFor("a terminal state") {
            states.isNotEmpty() && states.last() is ClaimState.Failed
        }
        val failed = states.last() as ClaimState.Failed
        assertTrue(failed.detail, failed.detail.contains("interface 3 was refused"))
        assertTrue(states.none { it is ClaimState.Done })
    }

    @Test fun aSilentMicrophoneFailsTheRunWithTheHonestReason() {
        val c = claim()
        c.begin(FakeClaims(), SilentMic)
        waitFor("a terminal state") {
            states.isNotEmpty() && states.last() is ClaimState.Failed
        }
        val failed = states.last() as ClaimState.Failed
        assertTrue(failed.detail, failed.detail.contains("no frames"))
        assertTrue(states.none { it is ClaimState.Done })
    }

    @Test fun aMicThatWillNotStartFailsWithoutOpeningAClaim() {
        val claims = FakeClaims()
        val c = claim()
        c.begin(claims, FakeMic(startOk = false))
        waitFor("a terminal state") {
            states.isNotEmpty() && states.last() is ClaimState.Failed
        }
        val failed = states.last() as ClaimState.Failed
        assertTrue(failed.detail, failed.detail.contains("would not start"))
        assertEquals("no claim was opened", 0, claims.releases.get())
    }

    @Test fun aStopMidHoldReleasesOnceAndReportsIdleNeverDone() {
        val claims = FakeClaims()
        val mic = FakeMic()
        // a hold long enough to stop inside: 400 ms of it
        val c = claim(claimHoldMs = 400)
        c.begin(claims, mic)
        waitFor("the claim to show") { states.any { it is ClaimState.Claimed } }
        c.stop()
        assertEquals("released exactly once on the stop", 1, claims.releases.get())
        assertEquals(ClaimState.Idle, states.last())
        assertTrue("a stopped run never reports Done", states.none { it is ClaimState.Done })
    }

    @Test fun aStopAfterTheReleaseWithinTheReadWindowReportsIdleNeverDone() {
        val claims = FakeClaims()
        // a long after-release window, so the stop lands inside it, not after the whole run
        val c = claim(claimHoldMs = 40, afterReleaseReadMs = 400)
        c.begin(claims, FakeMic())
        waitFor("the release", { claims.releases.get() >= 1 })
        c.stop()
        assertEquals(ClaimState.Idle, states.last())
        assertTrue("a stopped run never reports Done", states.none { it is ClaimState.Done })
    }

    @Test fun aRefusedReleaseIsSaidSoInTheDoneVerdict() {
        val claims = FakeClaims(releasesOk = false)
        val c = claim()
        c.begin(claims, FakeMic())
        waitFor("a terminal state") {
            states.isNotEmpty() && states.last() is ClaimState.Done
        }
        assertFalse("the refusal is in the verdict", (states.last() as ClaimState.Done).released)
        assertEquals("the release was attempted once", 1, claims.releases.get())
    }

    @Test fun denySaysTheRouteReasonAndRunsNothing() {
        val c = claim()
        c.deny("the pad is not on Android's USB route")
        val failed = states.single() as ClaimState.Failed
        assertTrue(failed.detail, failed.detail.contains("USB route"))
        assertTrue(states.none { it is ClaimState.Claimed || it is ClaimState.Done })
    }

    /**
     * WART 1 pinned: the claim run's steps publish as its card's rows. Method: a trace sink instead
     * of the feed over a whole deterministic fake run (the one worker thread reads the fake mic, so
     * the frame counts are exact): the three samples, the release, then the verdict.
     */
    @Test fun aHappyRunPublishesItsSamplesAndVerdictOnItsOwnCardControl() {
        val steps = CopyOnWriteArrayList<String>()
        claim(trace = { step, detail -> steps.add("$step: $detail") }).also { c ->
            c.begin(FakeClaims(), FakeMic())
        }
        waitFor("a terminal state") {
            states.isNotEmpty() && states.last() is ClaimState.Done
        }
        assertEquals(
            listOf(
                "frames at claim: at claim frames=960 routed=type 22",
                "frames mid claim: mid claim frames=2400",
                "claim released: released",
                "frames after release: after release frames=4320",
                "run ended: flow FLOWED, frames 960 -> 2400 -> 4320",
            ),
            steps,
        )
    }

    @Test fun aDeniedRunPublishesItsRefusalWithoutRunningAnything() {
        val steps = CopyOnWriteArrayList<String>()
        claim(trace = { step, detail -> steps.add("$step: $detail") })
            .deny("the pad is not on Android's USB route")
        assertEquals(listOf("run refused: the pad is not on Android's USB route"), steps)
        assertTrue(states.none { it is ClaimState.Claimed || it is ClaimState.Done })
    }

    @Test fun aFailedRunPublishesTheRunFailedStep() {
        val steps = CopyOnWriteArrayList<String>()
        claim(trace = { step, detail -> steps.add("$step: $detail") })
            .begin(FakeClaims(refuse = true), FakeMic())
        waitFor("a terminal state") {
            states.isNotEmpty() && states.last() is ClaimState.Failed
        }
        assertEquals(
            listOf(
                "frames at claim: at claim frames=960 routed=type 22",
                "run failed: claiming interface 3 was refused",
            ),
            steps,
        )
    }

    @Test fun theDefaultWindowsFitTheShippedRecording() {
        // the constants the app ships with must satisfy the constructor's own limits
        ClaimUnderRecord(log = {})
    }
}
