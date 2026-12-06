package dev.dsprobe.app.audio

import dev.dsprobe.app.route.OutputWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

private const val POLL_STEP_MS = 5L
private const val WAIT_MS_MAX = 5_000L
private const val RUN_MS = 200L
private const val CHUNK_MS = 100L

// P3: one packet per millisecond, so a chunk is 100 ms is 100 packets is 9,600 samples
private const val PACKETS_PER_CHUNK = 100
private const val OUT_PACKETS = (RUN_MS * 48).toInt() * 4 / 192

/**
 * DuplexAudio, the raw full-duplex card's driver. Method: an injected IsoClaimFactory and
 * injected native calls, a state sink instead of Compose, and a run shrunk to 200 ms (two 100 ms
 * chunks) so each test finishes fast; every wait is a bounded sink poll, never a sleep-to-guess.
 */
class DuplexAudioTest {
    private val states = CopyOnWriteArrayList<DuplexState>()
    private val log = CopyOnWriteArrayList<String>()

    /** A fake writer that takes every change and says nothing failed. */
    private fun writer() = OutputWriter({ it.size }, { 0L }, {}, { msg -> log.add(msg) })

    /** A claim factory: one live claim per port, each on its own fd, refusable port by port. */
    private class FakeClaims(
        private val refuseOut: Boolean = false,
        private val refuseIn: Boolean = false,
    ) : IsoClaimFactory {
        val opened = AtomicInteger()
        val live = AtomicInteger()
        val released = CopyOnWriteArrayList<Int>()

        override fun claim(port: IsoPort): IsoClaim? {
            if (port.interfaceId == 1 && refuseOut) return null
            if (port.interfaceId == 2 && refuseIn) return null
            val fd = 100 + port.interfaceId
            opened.incrementAndGet()
            live.incrementAndGet()
            return IsoClaim(
                fd = fd,
                giveBack = {
                    live.decrementAndGet()
                    released.add(port.interfaceId)
                    true
                },
            )
        }
    }

    /** Polls [until] true, failing on [WAIT_MS_MAX] instead of hanging on a wedged worker. */
    private fun waitFor(what: String, until: () -> Boolean) {
        var waited = 0L
        while (!until()) {
            check(waited < WAIT_MS_MAX) { "gave up waiting for $what" }
            Thread.sleep(POLL_STEP_MS)
            waited += POLL_STEP_MS
        }
    }

    private fun waitForTerminal(): DuplexState {
        waitFor("a terminal state") {
            states.isNotEmpty() && states.last() !is DuplexState.Running
        }
        return states.last()
    }

    private fun duplex(
        claims: IsoClaimFactory,
        out: IsoOutCall = IsoOutCall { _, _, _, _ -> OUT_PACKETS },
        inCall: IsoInCall = IsoInCall { _, _, _, _ -> PACKETS_PER_CHUNK },
        isoStop: () -> Unit = {},
        writer: OutputWriter = writer(),
        trace: (String, String) -> Unit = { _, _ -> },
    ) = DuplexAudio(
        claims,
        writer,
        { msg -> log.add(msg) },
        { next -> states.add(next) },
        RUN_MS,
        CHUNK_MS,
        out,
        inCall,
        isoStop,
        trace,
    )

    @Test fun theInFlowDeductionReadsTheWholeWindowHonestly() {
        assertEquals(DuplexInFlow.NONE, inFlowOf(0, RUN_MS.toInt()))
        assertEquals(DuplexInFlow.FLOWED, inFlowOf(RUN_MS.toInt(), RUN_MS.toInt()))
        assertEquals(DuplexInFlow.PARTIAL, inFlowOf(50, RUN_MS.toInt()))
        val bad = listOf(
            { inFlowOf(0, 0) }, // nothing was expected
            { inFlowOf(-1, RUN_MS.toInt()) }, // below zero
            { inFlowOf(RUN_MS.toInt() + 1, RUN_MS.toInt()) }, // over expectation
        )
        for (call in bad) {
            try {
                call()
                throw AssertionError("an impossible count passed")
            } catch (expected: IllegalArgumentException) {
                assertTrue(expected.message!!, expected.message!!.isNotEmpty())
            }
        }
    }

    @Test fun badDurationsRefuseToConstructWithTheirOwnReason() {
        val claims = FakeClaims()
        val w = writer()
        val publish: (DuplexState) -> Unit = {}
        val bad = listOf<() -> Unit>(
            { DuplexAudio(claims, w, {}, publish, 0, CHUNK_MS) }, // no run at all
            // one millisecond over the every-audio-test cap
            { DuplexAudio(claims, w, {}, publish, 10_001, CHUNK_MS) },
            { DuplexAudio(claims, w, {}, publish, 150, CHUNK_MS) }, // not whole chunks
            { DuplexAudio(claims, w, {}, publish, RUN_MS, 0) }, // no chunk
        )
        for (call in bad) {
            try {
                call()
                throw AssertionError("a bad duration passed")
            } catch (expected: IllegalArgumentException) {
                assertTrue(expected.message!!, expected.message!!.isNotEmpty())
            }
        }
    }

    @Test fun aHappyRunClaimsBothPortsEachOnItsOwnFdAndSlot() {
        val claims = FakeClaims()
        val calls = CopyOnWriteArrayList<String>()
        val d = duplex(
            claims,
            out = IsoOutCall { fd, endpoint, _, slot ->
                calls.add("out fd=$fd ep=$endpoint slot=$slot")
                OUT_PACKETS
            },
            inCall = IsoInCall { fd, endpoint, _, slot ->
                calls.add("in fd=$fd ep=$endpoint slot=$slot")
                PACKETS_PER_CHUNK
            },
        )
        d.start()
        val terminal = waitForTerminal()
        val done = terminal as DuplexState.Done
        assertEquals(OUT_PACKETS, done.outOk)
        assertEquals(OUT_PACKETS, done.outExpected)
        assertEquals((RUN_MS / CHUNK_MS * PACKETS_PER_CHUNK).toInt(), done.inOk)
        assertEquals(done.inExpected, done.inOk)
        assertEquals(DuplexInFlow.FLOWED, done.inFlow)
        // P63's per-fd rule made visible: OUT on interface 1's fd in slot 1, IN on 2's fd in slot 0
        assertTrue(calls.toString(), calls.contains("out fd=101 ep=1 slot=$ISO_SLOT_DUPLEX_OUT"))
        assertTrue(calls.toString(), calls.contains("in fd=102 ep=130 slot=$ISO_SLOT_SOLO"))
        assertEquals("both ports gave their claims back", listOf(1, 2), claims.released.sorted())
        assertEquals("a claim leaked", 0, claims.live.get())
    }

    @Test fun theLiveStatesCountOnePerChunkDownToZero() {
        duplex(FakeClaims()).start()
        waitForTerminal()
        // the opening one at full length, then one per chunk as the mic level arrives
        val running = states.filterIsInstance<DuplexState.Running>()
        assertEquals(1 + RUN_MS / CHUNK_MS, running.size.toLong())
        assertEquals(RUN_MS, running.first().msLeft)
        assertTrue("the countdown runs to zero", running.last().msLeft == 0L)
        assertTrue("a live level every chunk", running.drop(1).all { it.inLevel != null })
    }

    @Test fun aRefusedOutClaimFailsTheRunAndTheInClaimStopsClean() {
        val claims = FakeClaims(refuseOut = true)
        duplex(claims).start()
        val failed = waitForTerminal() as DuplexState.Failed
        assertTrue(failed.detail, failed.detail.contains("interface 1 was refused"))
        // whatever the IN worker held was given back on the way out
        waitFor("the in claim back", { claims.live.get() == 0 })
        assertTrue(states.none { it is DuplexState.Done })
    }

    @Test fun aUsbfsErrorOnTheMicStopsTheSpeakerTooAndBothClaimsComeBack() {
        val claims = FakeClaims()
        var stops = 0
        duplex(
            claims,
            inCall = IsoInCall { _, _, _, _ -> -7 },
            isoStop = { stops += 1 },
        ).start()
        val failed = waitForTerminal() as DuplexState.Failed
        assertTrue(failed.detail, failed.detail.contains("mic stream failed: usbfs error -7"))
        assertTrue("the stop reached into the streams", stops >= 1)
        waitFor("both claims back", { claims.live.get() == 0 && claims.released.contains(1) })
    }

    @Test fun aSecondStartWhileOneRunsIsIgnored() {
        val claims = FakeClaims()
        val entered = CountDownLatch(1)
        val nativeGo = CountDownLatch(1)
        val d = duplex(
            claims,
            out = IsoOutCall { _, _, _, _ ->
                entered.countDown()
                check(nativeGo.await(WAIT_MS_MAX, TimeUnit.MILLISECONDS))
                OUT_PACKETS
            },
            isoStop = { nativeGo.countDown() },
        )
        d.start()
        check(entered.await(WAIT_MS_MAX, TimeUnit.MILLISECONDS))
        d.start()
        // one claim per port ever: the IN worker may already have handed its claim back,
        // so the pin is how many were opened, not how many are live right now
        waitFor("exactly two claims opened", { claims.opened.get() == 2 })
        d.stop()
        assertEquals(DuplexState.Idle, states.last())
    }

    @Test fun stopBoundsTheJoinsAndReportsIdleNeverDone() {
        val claims = FakeClaims()
        val entered = CountDownLatch(1)
        val nativeGo = CountDownLatch(1)
        val d = duplex(
            claims,
            out = IsoOutCall { _, _, _, _ ->
                entered.countDown()
                check(nativeGo.await(WAIT_MS_MAX, TimeUnit.MILLISECONDS))
                OUT_PACKETS
            },
            isoStop = { nativeGo.countDown() },
        )
        d.start()
        check(entered.await(WAIT_MS_MAX, TimeUnit.MILLISECONDS))
        val before = System.nanoTime()
        d.stop()
        val tookMs = (System.nanoTime() - before) / 1_000_000
        assertTrue("stop took ${tookMs}ms", tookMs < 1_000)
        assertEquals(DuplexState.Idle, states.last())
        assertTrue("a stopped run reports no verdict", states.none { it is DuplexState.Done })
        waitFor("both claims back", { claims.live.get() == 0 })
    }

    /**
     * WART 1 pinned: the duplex run's steps publish as its card's rows. Method: a trace sink
     * instead of the feed; the OUT and IN workers interleave, so the steps are compared as a set
     * while the verdict is pinned as the last one (the coordinator runs after both workers).
     */
    @Test fun aRunPublishesItsStepsOnTheDuplexCardControl() {
        val steps = CopyOnWriteArrayList<String>()
        duplex(FakeClaims(), trace = { step, detail -> steps.add("$step: $detail") }).start()
        waitForTerminal()
        assertEquals(
            listOf(
                "streaming started: streaming $OUT_PACKETS packets out",
                "out stream ended: $OUT_PACKETS of $OUT_PACKETS packets out ok",
                "in stream ended: 200 of 200 packets in ok",
                "run ended: verdict in=FLOWED",
            ).sorted(),
            steps.sorted(),
        )
        assertEquals("run ended: verdict in=FLOWED", steps.last())
    }

    @Test fun aUsbfsFailurePublishesTheRunFailedStep() {
        val steps = CopyOnWriteArrayList<String>()
        duplex(
            FakeClaims(),
            inCall = IsoInCall { _, _, _, _ -> -7 },
            trace = { step, detail -> steps.add("$step: $detail") },
        ).start()
        waitForTerminal()
        assertTrue(steps.toString(), steps.any { it.startsWith("run failed: ") })
    }

    @Test fun theRoutingReportsReachARealWriter() {
        val writes = CopyOnWriteArrayList<ByteArray>()
        var clock = 0L
        val writer = OutputWriter(
            { report ->
                writes.add(report.copyOf())
                report.size
            },
            { clock },
            {},
            { msg -> log.add(msg) },
        )
        duplex(FakeClaims(), writer = writer).start()
        waitForTerminal()
        var pumps = 0
        while (writer.pumpOnce() != null && pumps < 20) {
            clock += 10
            pumps += 1
        }
        // P61/P62 on the wire: the speaker path at 0x64 and the mic volume at 0x40
        assertTrue(writes.any { it[6] == 0x64.toByte() })
        assertTrue(writes.any { it[7] == 0x40.toByte() })
    }
}
