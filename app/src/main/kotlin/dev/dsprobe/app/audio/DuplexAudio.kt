package dev.dsprobe.app.audio

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.dsprobe.app.AppLimits
import dev.dsprobe.app.route.OutputWriter
import dev.dsprobe.app.route.boundary
import dev.dsprobe.pad.AudioRoute
import dev.dsprobe.pad.Limits
import dev.dsprobe.pad.OutputField
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

private const val OUT_WORKER_NAME = "duplex-speaker"
private const val IN_WORKER_NAME = "duplex-mic"
private const val COORDINATOR_NAME = "duplex-wait"

// the mic level is read per chunk, as the solo mic card does; 100 ms keeps the meter moving
private const val DUPLEX_IN_CHUNK_MS = 100L

// a guess for the phone checklist: slack over the run itself, so worker start and one final
// bounded native poll cannot turn into an unbounded coordinator wait
private const val DUPLEX_FINISH_SLACK_MS = 3_000L

private const val MS_PER_SECOND = 1_000L

/**
 * One iso interface held on its own connection: the usbfs fd of a private [UsbDeviceConnection]
 * (the reaper queue is per-fd, so two streams never reap each other's URBs, P63) and how it is
 * given back (P64).
 */
class IsoClaim(val fd: Int, val giveBack: () -> Boolean)

/** Claims one [IsoPort] or refuses; injected so JVM tests can fake both directions. */
fun interface IsoClaimFactory {
    fun claim(port: IsoPort): IsoClaim?
}

/** What the IN packets did across the whole overlapping window. */
enum class DuplexInFlow { NONE, PARTIAL, FLOWED }

/** Pure so tests pin every path: how much of the expected IN window came back clean. */
fun inFlowOf(inOk: Int, inExpected: Int): DuplexInFlow {
    require(inExpected > 0) { "no packets expected" }
    require(inOk in 0..inExpected) { "$inOk ok packets of $inExpected expected" }
    return when (inOk) {
        0 -> DuplexInFlow.NONE
        inExpected -> DuplexInFlow.FLOWED
        else -> DuplexInFlow.PARTIAL
    }
}

/** What the duplex card shows; the panel puts the words on it. */
sealed interface DuplexState {
    data object Idle : DuplexState

    /** Both streams are running: the time left and the mic's live level. */
    data class Running(val msLeft: Long, val inLevel: Float?) : DuplexState

    /** Both streams finished their window: each stream's clean packets against its expectation. */
    data class Done(
        val outOk: Int,
        val outExpected: Int,
        val inOk: Int,
        val inExpected: Int,
        val inFlow: DuplexInFlow,
    ) : DuplexState

    /** The run could not happen, with the reason (a refused claim, usbfs's errno). */
    data class Failed(val detail: String) : DuplexState
}

/**
 * The raw full-duplex card (P61, P62): the speaker tone streams OUT on interface 1 while the mic
 * records IN on interface 2, both through usbfs iso calls for one bounded run. Each direction
 * holds its own connection, so each native call reaps only its own URBs (P63). A failure in
 * either direction stops the other within one poll interval; both claims are given back no matter
 * how the run ends (P64).
 */
class DuplexAudio(
    private val claims: IsoClaimFactory,
    private val writer: OutputWriter,
    private val log: (String) -> Unit,
    publish: ((DuplexState) -> Unit)? = null,
    private val runMs: Long = AppLimits.MIC_RECORD_MS,
    private val inChunkMs: Long = DUPLEX_IN_CHUNK_MS,
    // lambdas, not method references: the library loads only when a call really fires
    private val isoOut: IsoOutCall =
        IsoOutCall { fd, ep, pcm, slot -> IsoNative.isoOutStart(fd, ep, pcm, slot) },
    private val isoIn: IsoInCall =
        IsoInCall { fd, ep, out, slot -> IsoNative.isoInRecord(fd, ep, out, slot) },
    private val isoStop: () -> Unit = { IsoNative.isoStop() },
    // one step of the run onto the duplex card's log sheet; the app wires a feed publisher
    private val trace: (step: String, detail: String) -> Unit = { _, _ -> },
) {
    init {
        val durationMsMax = Limits.AUDIO_TEST_DURATION_MS_MAX.toLong()
        require(runMs in 1..durationMsMax) {
            "a $runMs ms run is over the $durationMsMax ms cap"
        }
        require(inChunkMs > 0) { "chunk $inChunkMs ms" }
        require(runMs % inChunkMs == 0L) { "$runMs ms is not whole chunks of $inChunkMs ms" }
    }

    var state: DuplexState by mutableStateOf(DuplexState.Idle)
        private set

    // the panel's live copy; a test replaces it and never touches Compose or a Handler
    private val onState: (DuplexState) -> Unit =
        publish ?: { next -> main.post { state = next } }

    private val main by lazy { Handler(Looper.getMainLooper()) }

    @Volatile
    private var stopRequested = false

    // the first failure wins; later ones only stop their own stream
    private val failure = AtomicReference<String?>(null)

    @Volatile
    private var outOk = 0

    @Volatile
    private var outExpected = 0

    @Volatile
    private var inOk = 0

    @Volatile
    private var inExpected = 0

    private var outWorker: Thread? = null
    private var inWorker: Thread? = null
    private var coordinator: Thread? = null

    /** Starts both streams; a start while one runs is ignored - one duplex run at a time. */
    fun start() {
        if (outWorker?.isAlive == true || inWorker?.isAlive == true) return
        stopRequested = false
        failure.set(null)
        outOk = 0
        outExpected = 0
        inOk = 0
        inExpected = 0
        onState(DuplexState.Running(runMs, 0f))
        routeForDuplex()
        val finished = CountDownLatch(2)
        outWorker = Thread({ runOut(finished) }, OUT_WORKER_NAME).also { it.start() }
        inWorker = Thread({ runIn(finished) }, IN_WORKER_NAME).also { it.start() }
        coordinator = Thread({ coordinate(finished) }, COORDINATOR_NAME).also { it.start() }
    }

    /** Stops the run; isoStop breaks both native calls, then the joins are bounded. */
    fun stop() {
        stopRequested = true
        isoStop()
        for (thread in listOfNotNull(outWorker, inWorker, coordinator)) {
            try {
                thread.join(AppLimits.RELEASE_JOIN_TIMEOUT_MS)
            } catch (expected: InterruptedException) {
                Thread.currentThread().interrupt()
            }
            if (thread.isAlive) log("duplex ${thread.name} still running after the stop wait")
        }
        outWorker = null
        inWorker = null
        coordinator = null
        onState(DuplexState.Idle)
    }

    // P61, P62: the bytes each direction needs - the speaker path 3 at 0x64, the mic volume 0x40
    private fun routeForDuplex() {
        writer.change(OutputField.AUDIO_ROUTE) {
            it.copy(audioRoute = AudioRoute.SPEAKER, speakerVolume = 0x64u)
        }
        writer.change(OutputField.MIC_VOLUME) { it.copy(micVolume = MIC_ON_VOLUME) }
    }

    // the OUT worker: the whole tone in one bounded native call, on its own interface-1 claim
    private fun runOut(finished: CountDownLatch) {
        try {
            val claim =
                claims.claim(ISO_OUT_PORT) ?: return abort("claiming interface 1 was refused")
            try {
                sleep(ROUTE_SETTLE_MS)
                val pcm = pcmFor(DirectAudioKind.SPEAKER, runMs)
                checkIsoCall(claim.fd, ISO_OUT_PORT, pcm.size, ISO_SLOT_DUPLEX_OUT)
                outExpected = pcm.size / ISO_OUT_PORT.samplesPerPacket()
                say("streaming started", "streaming $outExpected packets out")
                val ok =
                    isoOut.start(
                        claim.fd,
                        ISO_OUT_PORT.endpointAddress,
                        pcm,
                        ISO_SLOT_DUPLEX_OUT,
                    )
                if (ok < 0) {
                    abort("the speaker stream failed: usbfs error $ok")
                } else {
                    outOk = ok
                    say("out stream ended", "$ok of $outExpected packets out ok")
                }
            } finally {
                boundary("duplex release out", log) { claim.giveBack() }
            }
        } catch (expected: RuntimeException) {
            // the one catch site: the claim is given back in the finally above
            abort("the duplex test threw: $expected")
        } finally {
            finished.countDown()
        }
    }

    // the IN worker: chunked bounded calls, mirroring the solo mic card, on its own interface-2
    // claim
    private fun runIn(finished: CountDownLatch) {
        try {
            val claim = claims.claim(ISO_IN_PORT)
                ?: return abort("claiming interface 2 was refused")
            try {
                sleep(ROUTE_SETTLE_MS)
                recordInChunks(claim)
            } finally {
                boundary("duplex release in", log) { claim.giveBack() }
            }
        } catch (expected: RuntimeException) {
            // the one catch site: the claim is given back in the finally above
            abort("the duplex test threw: $expected")
        } finally {
            finished.countDown()
        }
    }

    // the mic half of the run: one bounded call per chunk, a live level each time, until the
    // window closes or a stop lands
    private fun recordInChunks(claim: IsoClaim) {
        val packetsPerChunk =
            (
                inChunkMs * Limits.AUDIO_SAMPLE_RATE_HZ / MS_PER_SECOND /
                    Limits.AUDIO_FRAMES_PER_PACKET
                ).toInt()
        val chunkSamples = packetsPerChunk * ISO_IN_PORT.samplesPerPacket()
        checkIsoCall(claim.fd, ISO_IN_PORT, chunkSamples, ISO_SLOT_SOLO)
        val chunk = ShortArray(chunkSamples)
        val chunkCount = (runMs / inChunkMs).toInt()
        inExpected = chunkCount * packetsPerChunk
        var chunksDone = 0
        while (!stopRequested && chunksDone < chunkCount) {
            val packets = isoIn.record(claim.fd, ISO_IN_PORT.endpointAddress, chunk, ISO_SLOT_SOLO)
            if (packets < 0) {
                return abort("the mic stream failed: usbfs error $packets")
            }
            inOk += packets
            val chunkFrames = packets * ISO_IN_PORT.samplesPerPacket()
            val level = peakLevel(chunk, minOf(chunkFrames, chunk.size))
            chunksDone += 1
            onState(DuplexState.Running(runMs - chunksDone * inChunkMs, level))
        }
        say("in stream ended", "$inOk of $inExpected packets in ok")
    }

    // the verdict, once both workers finish - or the honest failure when the window is not enough
    private fun coordinate(finished: CountDownLatch) {
        val waitMs = runMs + DUPLEX_FINISH_SLACK_MS
        val reached = try {
            finished.await(waitMs, TimeUnit.MILLISECONDS)
        } catch (expected: InterruptedException) {
            Thread.currentThread().interrupt()
            return
        }
        val detail = failure.get()
        if (detail != null) {
            onState(DuplexState.Failed(detail))
            return
        }
        if (!reached) {
            // the streams are bounded by the same caps as every audio test, so this is a bug
            abort("the streams did not finish within $waitMs ms")
            onState(DuplexState.Failed(checkNotNull(failure.get()) { "no failure recorded" }))
            return
        }
        if (stopRequested) return // a stopped run reports Idle, never a verdict
        say("run ended", "verdict in=${inFlowOf(inOk, inExpected)}")
        onState(DuplexState.Done(outOk, outExpected, inOk, inExpected, inFlowOf(inOk, inExpected)))
    }

    /** Records the first failure and stops both streams within one poll interval. */
    private fun abort(detail: String) {
        say("run failed", detail)
        failure.compareAndSet(null, detail)
        stopRequested = true
        isoStop()
    }

    // one step of the run: the log line as before, plus the row the card's sheet listens for
    private fun say(step: String, detail: String) {
        log("duplex: $detail")
        trace(step, detail)
    }

    private fun sleep(ms: Long) {
        try {
            Thread.sleep(ms)
        } catch (expected: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }
}
