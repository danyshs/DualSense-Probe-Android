package dev.dsprobe.app.audio

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.dsprobe.app.AppLimits

private const val WORKER_NAME = "claim-under-record"

// All four windows are guesses until a phone run: they must wait out the mic's first read and
// still leave the after-release read inside the one recording (see the init check). The phone
// checklist re-tunes them; the sums below only guard the shape.
private const val FIRST_FRAMES_WAIT_MS_MAX = 2_000L
private const val CLAIM_HOLD_MS = 2_000L
private const val AFTER_RELEASE_READ_MS = 500L
private const val POLL_MS = 100L

/** What one recording offers the claim test: start it, read its frame count, ask its route. */
interface MicSource {
    /** False when it cannot record; the own card reports that reason to the user. */
    fun start(): Boolean

    /** Frames read since the recording began; 0 before the first read lands. */
    fun framesRead(): Long

    /** What the record is routed to, as a short logged string; null while nothing is open. */
    fun routedDeviceName(): String?
}

/** Interface 3 held on its own connection; [release] gives it back and closes the connection. */
class HidClaim(val release: () -> Boolean)

/** Opens one [HidClaim], or null when the claim is refused; injected so JVM tests can fake it. */
fun interface HidClaimFactory {
    fun open(): HidClaim?
}

/** What the three frame samples say about Android's recording through the claim (P4, P80). */
enum class ClaimFlow {
    NO_FRAMES,
    NONE_WHILE_CLAIMED,
    STOPPED,
    RESUMED_AFTER_RELEASE,
    FLOWED_THEN_STOPPED,
    FLOWED,
}

/**
 * The one deduction the card is for, pure so tests pin every path: did the frame count keep
 * growing while interface 3 was held, and what did it do after the release? The samples are frames
 * at the claim, mid-claim and after the release window.
 */
fun claimFlowOf(atClaim: Long, midClaim: Long, afterRelease: Long): ClaimFlow {
    require(atClaim >= 0 && midClaim >= atClaim && afterRelease >= midClaim) {
        "frames $atClaim -> $midClaim -> $afterRelease are not a growing count"
    }
    if (afterRelease == 0L) return ClaimFlow.NO_FRAMES
    if (midClaim == atClaim) {
        if (atClaim == 0L) return ClaimFlow.NONE_WHILE_CLAIMED
        return if (afterRelease <= midClaim) ClaimFlow.STOPPED else ClaimFlow.RESUMED_AFTER_RELEASE
    }
    return if (afterRelease > midClaim) ClaimFlow.FLOWED else ClaimFlow.FLOWED_THEN_STOPPED
}

/** What the claim card shows; the panel puts the words on it. */
sealed interface ClaimState {
    data object Idle : ClaimState

    /** Holding the claim: the time left and the frames read so far. */
    data class Claimed(val msLeft: Long, val framesRead: Long, val routed: String?) : ClaimState

    /**
     * The run finished: the verdict, the three frame samples it rests on, and whether the release
     * worked - the pad returns to Android within a second when it did (P4).
     */
    data class Done(
        val flow: ClaimFlow,
        val atClaim: Long,
        val midClaim: Long,
        val afterRelease: Long,
        val released: Boolean,
    ) : ClaimState

    /** The run could not happen, with the reason (a refused claim, a silent microphone). */
    data class Failed(val detail: String) : ClaimState
}

/**
 * The microphone-under-the-HID-claim card (P4, P80): records through Android's own path
 * (AudioRecord on the USB headset input), force-claims interface 3 on a separate connection for
 * the middle of that recording, and says plainly whether the frames kept flowing. One recording,
 * bounded by [AppLimits.MIC_RECORD_MS]; the claim never outlives the worker that opened it, and a
 * stopped run reports [ClaimState.Idle], never a verdict.
 */
class ClaimUnderRecord(
    private val log: (String) -> Unit,
    publish: ((ClaimState) -> Unit)? = null,
    private val firstFramesWaitMs: Long = FIRST_FRAMES_WAIT_MS_MAX,
    private val claimHoldMs: Long = CLAIM_HOLD_MS,
    private val afterReleaseReadMs: Long = AFTER_RELEASE_READ_MS,
    private val pollMs: Long = POLL_MS,
    // one step of the run onto the claim card's log sheet; the app wires a feed publisher
    private val trace: (step: String, detail: String) -> Unit = { _, _ -> },
) {
    init {
        require(pollMs > 0) { "poll $pollMs ms" }
        require(claimHoldMs > pollMs * 2) {
            "a $claimHoldMs ms claim leaves no mid sample beside polls of $pollMs ms"
        }
        require(
            firstFramesWaitMs % pollMs == 0L && claimHoldMs % pollMs == 0L &&
                afterReleaseReadMs % pollMs == 0L,
        ) { "windows must be whole polls of $pollMs ms" }
        val totalMs = firstFramesWaitMs + claimHoldMs + afterReleaseReadMs + pollMs
        require(totalMs <= AppLimits.MIC_RECORD_MS) {
            "the claim window ($totalMs ms) does not fit inside the " +
                "${AppLimits.MIC_RECORD_MS} ms recording"
        }
    }

    var state: ClaimState by mutableStateOf(ClaimState.Idle)
        private set

    // the panel's live copy; a test replaces it and never touches Compose or a Handler
    private val onState: (ClaimState) -> Unit =
        publish ?: { next -> main.post { state = next } }

    private val main by lazy { Handler(Looper.getMainLooper()) }

    @Volatile
    private var stopRequested = false

    private var worker: Thread? = null

    /** Starts the test; a start while one runs is ignored - one claim at a time. */
    fun begin(claim: HidClaimFactory, mic: MicSource) {
        if (worker?.isAlive == true) return
        stopRequested = false
        worker = Thread({ run(claim, mic) }, WORKER_NAME).also { it.start() }
    }

    /** Gating already said no; the card shows this reason instead of running anything. */
    fun deny(detail: String) {
        say("run refused", detail)
        onState(ClaimState.Failed(detail))
    }

    /** Stops the test; the worker releases its claim on the way out, bounded by the joins. */
    fun stop() {
        stopRequested = true
        val thread = worker
        if (thread != null) {
            try {
                thread.join(AppLimits.RELEASE_JOIN_TIMEOUT_MS)
            } catch (expected: InterruptedException) {
                Thread.currentThread().interrupt()
            }
            if (thread.isAlive) log("claim test worker still running after the stop wait")
        }
        worker = null
        onState(ClaimState.Idle)
    }

    private fun run(claim: HidClaimFactory, mic: MicSource) {
        try {
            runOnce(claim, mic)
        } catch (expected: RuntimeException) {
            // the one catch site: every road here has already released its claim
            fail("the claim test threw: $expected")
        }
    }

    private fun runOnce(claimFactory: HidClaimFactory, mic: MicSource) {
        if (!mic.start()) return fail("the microphone would not start - the mic card says why")
        if (!awaitFirstFrames(mic)) return
        if (stopRequested) return
        val atClaim = mic.framesRead()
        val routed = mic.routedDeviceName()
        logAt("at claim", atClaim, routed)
        val claim = claimFactory.open() ?: return fail("claiming interface 3 was refused")
        val midClaim: Long
        var released: Boolean? = null // set exactly once: the claim must not outlive this worker
        try {
            midClaim = holdClaim(mic, atClaim, routed) ?: return
        } finally {
            released = claim.release()
            if (released == true) {
                say("claim released", "released")
            } else {
                say("release refused", "release was refused")
            }
        }
        val afterRelease = readAfterRelease(mic)
        if (stopRequested) return // a stopped run reports Idle, never a verdict
        val flow = claimFlowOf(atClaim, midClaim, afterRelease)
        say("run ended", "flow $flow, frames $atClaim -> $midClaim -> $afterRelease")
        onState(ClaimState.Done(flow, atClaim, midClaim, afterRelease, released == true))
    }

    // bounded polls for the first frames; false on a stop, and the fail on a silent microphone
    private fun awaitFirstFrames(mic: MicSource): Boolean {
        val waitPollsMax = (firstFramesWaitMs / pollMs).toInt()
        for (poll in 0 until waitPollsMax) {
            if (stopRequested) return false
            if (mic.framesRead() > 0) return true
            sleepInterruptibly(pollMs)
        }
        if (mic.framesRead() > 0) return true
        fail("the microphone produced no frames in $firstFramesWaitMs ms")
        return false
    }

    /**
     * Holds the claim for its window, publishing the live state each poll and sampling mid at
     * half. Returns the mid frames on a completed hold, null when a stop broke it; the claim
     * itself stays the caller's, released in its finally.
     */
    private fun holdClaim(mic: MicSource, atClaim: Long, routed: String?): Long? {
        val holdPollsMax = (claimHoldMs / pollMs).toInt()
        var midClaim = atClaim
        for (poll in 0 until holdPollsMax) {
            if (stopRequested) return null
            sleepInterruptibly(pollMs)
            if (poll == holdPollsMax / 2) {
                midClaim = mic.framesRead()
                logAt("mid claim", midClaim, null)
            }
            val msLeft = (holdPollsMax - poll - 1) * pollMs
            onState(ClaimState.Claimed(msLeft, mic.framesRead(), routed))
        }
        return midClaim
    }

    // the after-release window: keeps polling the count so the verdict sees what came back
    private fun readAfterRelease(mic: MicSource): Long {
        val readPollsMax = (afterReleaseReadMs / pollMs).toInt()
        for (poll in 0 until readPollsMax) {
            if (stopRequested) return mic.framesRead()
            sleepInterruptibly(pollMs)
        }
        val afterRelease = mic.framesRead()
        logAt("after release", afterRelease, null)
        return afterRelease
    }

    private fun fail(detail: String) {
        say("run failed", detail)
        onState(ClaimState.Failed(detail))
    }

    private fun logAt(stage: String, frames: Long, routed: String?) {
        val routing = if (routed == null) "" else " routed=$routed"
        say("frames $stage", "$stage frames=$frames$routing")
    }

    // one step of the run: the log line as before, plus the row the card's sheet listens for
    private fun say(step: String, detail: String) {
        log("claim test: $detail")
        trace(step, detail)
    }

    private fun sleepInterruptibly(ms: Long) {
        try {
            Thread.sleep(ms)
        } catch (expected: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }
}
