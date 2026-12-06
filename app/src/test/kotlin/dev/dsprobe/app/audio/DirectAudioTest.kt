package dev.dsprobe.app.audio

import dev.dsprobe.app.AppLimits
import dev.dsprobe.app.debug.ANDROID_NO_HAPTICS
import dev.dsprobe.app.debug.TryIt
import dev.dsprobe.app.debug.TryKind
import dev.dsprobe.app.debug.buildEndpointCards
import dev.dsprobe.app.route.OutputWriter
import dev.dsprobe.pad.ChannelMask
import dev.dsprobe.pad.Limits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

private const val POLL_STEP_MS = 5L
private const val WAIT_MS_MAX = 5_000L
private const val SPEAKER_VOLUME_BYTE = 6
private const val HEADPHONE_VOLUME_BYTE = 5
private const val MIC_VOLUME_BYTE = 7
private const val AUDIO_PATH_BYTE = 8
private const val SPEAKER_PATH_BITS = 0x30

/**
 * A claim factory that writes down what each run did, in order: the claim of the port, then its
 * give-back. [fd] is what each claim hands out; null means every claim refuses.
 */
private class FakeClaims(private val fd: Int?) : IsoClaimFactory {
    val events = CopyOnWriteArrayList<String>()

    override fun claim(port: IsoPort): IsoClaim? {
        events.add("claim ${port.interfaceId} alt ${port.altSetting}")
        if (fd == null) return null
        return IsoClaim(
            fd,
            giveBack = {
                events.add("release ${port.interfaceId}")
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

class DirectAudioTest {
    private val states = CopyOnWriteArrayList<DirectAudioState>()
    private val log = CopyOnWriteArrayList<String>()

    private fun audio(
        claims: IsoClaimFactory,
        out: IsoOutCall = IsoOutCall { _, _, _, _ -> 0 },
        inCall: IsoInCall = IsoInCall { _, _, _, _ -> 0 },
        stop: () -> Unit = {},
        writer: OutputWriter? = null,
        // one sink per run: a shared one lets one run's terminal state end another run's wait
        sink: MutableList<DirectAudioState> = states,
        trace: (DirectAudioKind, String, String) -> Unit = { _, _, _ -> },
    ) = DirectAudio(
        claims,
        writer ?: OutputWriter({ it.size }, { 0L }, {}, { msg -> log.add(msg) }),
        { msg -> log.add(msg) },
        { next -> sink.add(next) },
        out,
        inCall,
        stop,
        trace,
    )

    /** Waits for the worker's terminal state; [DirectAudio.stop] afterwards posts Idle. */
    private fun runToEnd(
        audio: DirectAudio,
        sink: MutableList<DirectAudioState> = states,
    ): DirectAudioState {
        waitFor("a terminal state") {
            sink.isNotEmpty() && sink.last() !is DirectAudioState.Running
        }
        val terminal = sink.last()
        audio.stop()
        return terminal
    }

    @Test fun theIsoPortsMatchTheFactsLayout() {
        assertEquals(1, ISO_OUT_PORT.interfaceId)
        assertEquals(1, ISO_OUT_PORT.altSetting)
        assertEquals(0x01, ISO_OUT_PORT.endpointAddress)
        assertEquals(4, ISO_OUT_PORT.channelCount)
        // P3: one packet is one millisecond across the channels: 48 frames x 4 channels
        assertEquals(192, ISO_OUT_PORT.samplesPerPacket())
        assertEquals(2, ISO_IN_PORT.interfaceId)
        assertEquals(1, ISO_IN_PORT.altSetting)
        assertEquals(0x82, ISO_IN_PORT.endpointAddress)
        assertEquals(2, ISO_IN_PORT.channelCount)
        assertEquals(96, ISO_IN_PORT.samplesPerPacket())
        assertEquals(ISO_OUT_PORT, portOf(DirectAudioKind.SPEAKER))
        assertEquals(ISO_OUT_PORT, portOf(DirectAudioKind.HEADPHONES))
        assertEquals(ISO_OUT_PORT, portOf(DirectAudioKind.HAPTICS))
        assertEquals(ISO_IN_PORT, portOf(DirectAudioKind.MIC))
    }

    @Test fun aBadIsoArgumentNeverReachesUsbfs() {
        val good = 192 * 100
        checkIsoCall(7, ISO_OUT_PORT, good, ISO_SLOT_SOLO) // a 100 ms run is fine
        checkIsoCall(7, ISO_OUT_PORT, good, ISO_SLOT_DUPLEX_OUT) // the second slot is legal too
        // the boundary itself: exactly the cap passes, in whole packets
        checkIsoCall(9, ISO_OUT_PORT, 192 * Limits.AUDIO_TEST_DURATION_MS_MAX, ISO_SLOT_SOLO)
        val badCalls = listOf<() -> Unit>(
            { checkIsoCall(0, ISO_OUT_PORT, good, ISO_SLOT_SOLO) }, // no fd
            { checkIsoCall(7, ISO_OUT_PORT, 0, ISO_SLOT_SOLO) }, // no samples
            { checkIsoCall(7, ISO_OUT_PORT, 191 * 100 + 1, ISO_SLOT_SOLO) }, // not whole packets
            // a slot the engine has no stop flag for
            { checkIsoCall(7, ISO_OUT_PORT, good, ISO_SLOTS) },
            // 10001 packets: one whole packet over the duration cap
            {
                checkIsoCall(
                    7,
                    ISO_OUT_PORT,
                    192 * (Limits.AUDIO_TEST_DURATION_MS_MAX + 1),
                    ISO_SLOT_SOLO,
                )
            },
        )
        for (call in badCalls) {
            try {
                call()
                throw AssertionError("a bad argument passed")
            } catch (expected: IllegalArgumentException) {
                assertTrue(expected.message!!, expected.message!!.isNotEmpty())
            }
        }
    }

    @Test fun pcmForBuildsTheToneEachCardPromises() {
        for (kind in listOf(
            DirectAudioKind.SPEAKER,
            DirectAudioKind.HEADPHONES,
            DirectAudioKind.HAPTICS,
        )) {
            val pcm = pcmFor(kind)
            // one second of 4-channel 48 kHz: 192,000 shorts, whole 192-sample packets
            assertEquals(AppLimits.TONE_MS * 48 * 4, pcm.size.toLong())
            assertEquals(0, pcm.size % ISO_OUT_PORT.samplesPerPacket())
        }
        val speaker = DirectAudioKind.SPEAKER.tone!!
        val headphones = DirectAudioKind.HEADPHONES.tone!!
        val haptics = DirectAudioKind.HAPTICS.tone!!
        assertEquals(AppLimits.TONE_FREQUENCY_HZ, speaker.freqHz)
        assertEquals(AppLimits.TONE_FREQUENCY_HZ, headphones.freqHz)
        assertEquals(150, haptics.freqHz)
        assertEquals(ChannelMask(0b0011), speaker.channels)
        assertEquals(ChannelMask(0b0011), headphones.channels)
        assertEquals(ChannelMask(0b1100), haptics.channels)
        // the headphones card promises quiet, and the buzz moves only channels 3-4
        assertTrue(headphones.amplitude < speaker.amplitude)
        val pcm = pcmFor(DirectAudioKind.HAPTICS)
        // frame 0 of a sine is all zeros, so read the first few frames: 1-2 never move, 3-4 do
        val firstFrames = pcm.take(4 * 8)
        assertTrue(
            "channels 1-2 of the buzz are silent",
            firstFrames.withIndex().all { (i, v) -> i % 4 >= 2 || v == 0.toShort() },
        )
        assertTrue(
            "channels 3-4 of the buzz move",
            firstFrames.withIndex().any { (i, v) -> i % 4 >= 2 && v != 0.toShort() },
        )
        try {
            pcmFor(DirectAudioKind.MIC)
            throw AssertionError("the mic plays no tone")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message!!, expected.message!!.contains("no tone"))
        }
    }

    /**
     * WART 1 pinned: each run's steps publish on the card's own control id, so the audio card's log
     * sheet shows its run. Method: a trace sink instead of the feed, captured over a whole fake
     * speaker run; the expected steps are the claim, the stream and the honest end counts.
     */
    @Test fun aRunPublishesItsStepsOnItsOwnCardControl() {
        val claims = FakeClaims(fd = 7)
        val steps = CopyOnWriteArrayList<String>()
        val out = IsoOutCall { _, _, pcm, _ -> pcm.size / ISO_OUT_PORT.samplesPerPacket() }
        val a = audio(claims, out = out, trace = { kind, step, detail ->
            steps.add("$kind $step: $detail")
        })
        a.start(DirectAudioKind.SPEAKER)
        runToEnd(a)
        assertEquals(
            listOf(
                "SPEAKER claim taken: claimed interface 1, alt 1",
                "SPEAKER streaming started: streaming SPEAKER, 1000 packets",
                "SPEAKER run ended: SPEAKER 1000 of 1000 packets ok",
            ),
            steps,
        )
    }

    @Test fun aRefusedClaimPublishesOnlyItsOwnRefusal() {
        val steps = CopyOnWriteArrayList<String>()
        val a = audio(
            FakeClaims(fd = null),
            trace = { kind, step, detail -> steps.add("$kind $step: $detail") },
        )
        a.start(DirectAudioKind.HEADPHONES)
        runToEnd(a)
        assertEquals(listOf("HEADPHONES claim refused: claiming interface 1 was refused"), steps)
    }

    @Test fun aFailedMicChunkPublishesTheRunFailedStep() {
        val steps = CopyOnWriteArrayList<String>()
        val a = audio(
            FakeClaims(fd = 9),
            inCall = IsoInCall { _, _, _, _ -> -5 },
            trace = { kind, step, detail -> steps.add("$kind $step: $detail") },
        )
        a.start(DirectAudioKind.MIC)
        runToEnd(a)
        assertEquals(
            listOf(
                "MIC claim taken: claimed interface 2, alt 1",
                "MIC run failed: mic chunk 0 failed: usbfs error -5",
            ),
            steps,
        )
    }

    @Test fun aStreamRunClaimsRoutesStreamsThenReleasesInThatOrder() {
        val claims = FakeClaims(fd = 7)
        val out = IsoOutCall { fd, endpoint, pcm, slot ->
            // into the claims' list, so claim/stream/release are ONE order across both fakes
            claims.events.add(
                "out fd=$fd ep=0x%02x samples=${pcm.size} slot=$slot".format(endpoint),
            )
            val expected = pcm.size / ISO_OUT_PORT.samplesPerPacket()
            expected - 10
        }
        val a = audio(claims, out = out)
        a.start(DirectAudioKind.SPEAKER)
        val terminal = runToEnd(a)
        assertEquals(
            listOf(
                "claim 1 alt 1",
                "out fd=7 ep=0x01 samples=192000 slot=$ISO_SLOT_SOLO",
                "release 1",
            ),
            claims.events,
        )
        val done = terminal as DirectAudioState.Done
        assertEquals(990, done.packetsOk)
        assertEquals(10, done.packetsWithErrors)
        assertEquals(null, done.peak)
    }

    @Test fun aRefusedClaimFailsAndNeverCallsNative() {
        val claims = FakeClaims(fd = null)
        var nativeCalls = 0
        val a = audio(
            claims,
            out = IsoOutCall { _, _, _, _ ->
                nativeCalls += 1
                0
            },
        )
        a.start(DirectAudioKind.HEADPHONES)
        val terminal = runToEnd(a)
        assertEquals(0, nativeCalls)
        val failed = terminal as DirectAudioState.Failed
        assertTrue(failed.detail, failed.detail.contains("interface 1 was refused"))
        // the claim was attempted and refused; nothing left to release
        assertEquals(listOf("claim 1 alt 1"), claims.events)
    }

    @Test fun theMicRecordsInChunksWithALiveLevelAndHonestCounts() {
        val claims = FakeClaims(fd = 9)
        val chunk = ShortArray(9600) { if (it % 2 == 0) 16384 else -16384 }
        val inCall = IsoInCall { fd, endpoint, out, slot ->
            assertEquals(9, fd)
            assertEquals(0x82, endpoint)
            assertEquals(ISO_SLOT_SOLO, slot)
            System.arraycopy(chunk, 0, out, 0, out.size)
            100
        }
        val a = audio(claims, inCall = inCall)
        a.start(DirectAudioKind.MIC)
        val terminal = runToEnd(a)
        assertEquals(listOf("claim 2 alt 1", "release 2"), claims.events)
        val running = states.filterIsInstance<DirectAudioState.Running>()
        assertTrue("a live level each chunk", running.size >= 50)
        // half scale filled in by the fake: the meter reads it, rounded nothing away
        assertEquals(0.5f, running.last().level!!, 1e-3f)
        val done = terminal as DirectAudioState.Done
        assertEquals(5_000, done.packetsOk)
        assertEquals(0, done.packetsWithErrors)
        assertEquals(0.5f, done.peak!!, 1e-3f)
    }

    @Test fun aUsbfsErrorFailsTheMicRunAndStillReleasesTheClaim() {
        val claims = FakeClaims(fd = 9)
        val a = audio(claims, inCall = IsoInCall { _, _, _, _ -> -5 })
        a.start(DirectAudioKind.MIC)
        val terminal = runToEnd(a)
        val failed = terminal as DirectAudioState.Failed
        assertTrue(failed.detail, failed.detail.contains("usbfs error -5"))
        assertEquals(listOf("claim 2 alt 1", "release 2"), claims.events)
    }

    @Test fun stopReachesIntoTheNativeCallAndBoundsTheJoin() {
        val claims = FakeClaims(fd = 7)
        val entered = CountDownLatch(1)
        val nativeGo = CountDownLatch(1)
        val order = CopyOnWriteArrayList<String>()
        val out = IsoOutCall { _, _, _, _ ->
            entered.countDown()
            check(nativeGo.await(WAIT_MS_MAX, TimeUnit.MILLISECONDS))
            order.add("native returned")
            0
        }
        val a = audio(claims, out = out, stop = {
            order.add("stop")
            nativeGo.countDown()
        })
        a.start(DirectAudioKind.SPEAKER)
        check(entered.await(WAIT_MS_MAX, TimeUnit.MILLISECONDS))
        val before = System.nanoTime()
        a.stop()
        val tookMs = (System.nanoTime() - before) / 1_000_000
        assertTrue("stop took ${tookMs}ms", tookMs < AppLimits.RELEASE_JOIN_TIMEOUT_MS)
        // the flag reaches the native loop before its thread is let go
        assertEquals(listOf("stop", "native returned"), order)
        // a stopped run reports Idle, never a count of half-run packets
        assertEquals(DirectAudioState.Idle, states.last())
        assertTrue("a stopped run never reports Done", states.none { it is DirectAudioState.Done })
    }

    @Test fun aSecondStartWhileOneRunsIsIgnored() {
        val claims = FakeClaims(fd = 7)
        val entered = CountDownLatch(1)
        val nativeGo = CountDownLatch(1)
        var calls = 0
        val out = IsoOutCall { _, _, _, _ ->
            calls += 1
            entered.countDown()
            check(nativeGo.await(WAIT_MS_MAX, TimeUnit.MILLISECONDS))
            0
        }
        val a = audio(claims, out = out, stop = { nativeGo.countDown() })
        a.start(DirectAudioKind.SPEAKER)
        check(entered.await(WAIT_MS_MAX, TimeUnit.MILLISECONDS))
        a.start(DirectAudioKind.MIC)
        assertEquals(1, calls)
        a.stop()
        // one claim only: the ignored start never even reached for the mic interface
        assertEquals(listOf("claim 1 alt 1", "release 1"), claims.events)
    }

    /**
     * The crash of 2026-12-04, pinned: the fd each native call rides must be handed out by that
     * run's own claim, never a standing one. Each claim hands out a fresh fd, so a rewind to any
     * fixed fd - the shared HID connection's included - cannot pass this test.
     */
    @Test fun eachRunRidesItsOwnFreshClaimFdAndGivesItBack() {
        val handedOut = CopyOnWriteArrayList<Int>()
        val seenByNative = CopyOnWriteArrayList<Int>()
        val released = CopyOnWriteArrayList<Int>()
        val nextFd = AtomicInteger(11)
        val claims = IsoClaimFactory { port ->
            val fd = nextFd.getAndIncrement()
            handedOut.add(fd)
            IsoClaim(fd, giveBack = {
                released.add(port.interfaceId)
                true
            })
        }
        val out = IsoOutCall { fd, _, _, _ ->
            seenByNative.add(fd)
            0
        }
        for (kind in listOf(DirectAudioKind.SPEAKER, DirectAudioKind.HEADPHONES)) {
            val a = audio(claims, out = out)
            a.start(kind)
            runToEnd(a)
        }
        assertEquals("a fresh claim each run", listOf(11, 12), handedOut)
        assertEquals("the native call rode exactly the claims' fds", handedOut, seenByNative)
        assertEquals("both claims were given back", listOf(1, 1), released)
    }

    @Test fun theRoutingReportsReachARealWriter() {
        val writes = CopyOnWriteArrayList<ByteArray>()
        // a ticking clock: the writer holds each send a minimum gap apart, and a frozen one
        // would make the second report wait forever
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
        fun pumpOnceOrMore() {
            var pumps = 0
            while (writer.pumpOnce() != null && pumps < 20) {
                clock += Limits.OUTPUT_INTERVAL_MS_MIN
                pumps += 1
            }
        }
        for (kind in listOf(
            DirectAudioKind.SPEAKER,
            DirectAudioKind.HEADPHONES,
            DirectAudioKind.MIC,
        )) {
            val perRun = CopyOnWriteArrayList<DirectAudioState>()
            val a = audio(FakeClaims(fd = 7), writer = writer, sink = perRun)
            a.start(kind)
            runToEnd(a, perRun)
            pumpOnceOrMore()
        }
        // P61/P62 as reports on the wire: speaker path 3 at volume 0x64, mic on at 0x40
        assertTrue(
            writes.any {
                it[SPEAKER_VOLUME_BYTE] == 0x64.toByte() &&
                    it[AUDIO_PATH_BYTE] == SPEAKER_PATH_BITS.toByte()
            },
        )
        assertTrue(writes.any { it[HEADPHONE_VOLUME_BYTE] == 0x3f.toByte() })
        assertTrue(writes.any { it[MIC_VOLUME_BYTE] == 0x40.toByte() })
    }

    @Test fun theGuidedAudioCardsAllFireAndNoneSaysNotBuilt() {
        val cards = buildEndpointCards().filter { it.kind == dev.dsprobe.app.debug.CardKind.AUDIO }
        assertEquals(
            setOf(
                TryKind.MIC,
                TryKind.SPEAKER,
                TryKind.HEADPHONES,
                TryKind.HAPTICS,
                TryKind.CLAIM_UNDER_RECORD,
                TryKind.FULL_DUPLEX,
            ),
            cards.map { (it.tryIt as TryIt.Action).kind }.toSet(),
        )
        assertTrue("every audio card is its own kind", cards.size == 6)
        val texts = buildEndpointCards().joinToString(" ") { it.guess }
        assertTrue("no card still waits on a later step", !texts.contains("not built yet"))
        assertTrue(ANDROID_NO_HAPTICS, ANDROID_NO_HAPTICS.contains("P44"))
    }
}
