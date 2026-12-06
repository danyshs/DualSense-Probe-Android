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
import dev.dsprobe.pad.ChannelMask
import dev.dsprobe.pad.Limits
import dev.dsprobe.pad.OutputField
import dev.dsprobe.pad.toneFrames

private const val WORKER_NAME = "usb-audio-test"
private const val MS_PER_SECOND = 1_000L

// P61: the headphones tone is quiet on purpose; this amplitude is a guess tuned by ear, the same
// standing as AUDIO_AMPLITUDE_MAX it sits beside
private const val QUIET_AMPLITUDE = 0.05f

// the mic level is read out per chunk; 100 ms keeps the meter moving without a native call every
// few packets
private const val MIC_CHUNK_MS = 100L

// the buzz that was felt on the haptics channels (P61)
private const val HAPTICS_BUZZ_HZ = 150

// P61: 440 Hz is the tone the speaker and the headphones play
private const val FREQ_HZ = AppLimits.TONE_FREQUENCY_HZ

// channels 1-2 of the 4-channel stream carry the tone, 3-4 the haptics buzz (P44, P61)
private const val TONE_CHANNELS = 0b0011
private const val HAPTICS_CHANNELS = 0b1100

// the mic level readout is a percentage of full scale
private const val PERCENT_FULL = 100

// P62: the proven mic-on volume; the duplex card streams the same one
const val MIC_ON_VOLUME: UByte = 0x40u

// there is no ack from the writer or the pad for a routing report; the honest thing is to give
// the report time to leave before the samples move. A guess, bounded, tuned on the phone.
const val ROUTE_SETTLE_MS = 50L

/** The tone one stream test plays: frequency, channels of the 4-channel stream, amplitude. */
data class ToneSpec(val freqHz: Int, val channels: ChannelMask, val amplitude: Float)

/** What a Direct USB audio test drives; MIC records instead of playing. */
enum class DirectAudioKind(val tone: ToneSpec?) {
    // P61: 440 Hz heard from the speaker, kept quiet on headphones; P44/P61: the haptics
    // channels carry the 150 Hz buzz that was felt
    SPEAKER(ToneSpec(FREQ_HZ, ChannelMask(TONE_CHANNELS), Limits.AUDIO_AMPLITUDE_MAX)),
    HEADPHONES(ToneSpec(FREQ_HZ, ChannelMask(TONE_CHANNELS), QUIET_AMPLITUDE)),
    HAPTICS(ToneSpec(HAPTICS_BUZZ_HZ, ChannelMask(HAPTICS_CHANNELS), Limits.AUDIO_AMPLITUDE_MAX)),
    MIC(null),
}

/** What a Direct USB audio test shows; the panel puts the words on it. */
sealed interface DirectAudioState {
    data object Idle : DirectAudioState

    /** Running: the time left, and the mic's live level (null while a tone plays). */
    data class Running(val msLeft: Long, val level: Float?) : DirectAudioState

    /** The run finished: clean packets, packets that did not come back clean, and the mic peak. */
    data class Done(val packetsOk: Int, val packetsWithErrors: Int, val peak: Float?) :
        DirectAudioState

    /** The run could not happen, with the reason (a refused claim, usbfs's errno). */
    data class Failed(val detail: String) : DirectAudioState
}

/** The native OUT stream, injected so JVM tests can fake a whole run without a library. */
fun interface IsoOutCall {
    fun start(fd: Int, endpoint: Int, pcm: ShortArray, slot: Int): Int
}

/** The native IN record call, injected for the same reason. */
fun interface IsoInCall {
    fun record(fd: Int, endpoint: Int, out: ShortArray, slot: Int): Int
}

/** The whole tone a stream test plays (P61, P44), in the pad's 4-channel layout. */
fun pcmFor(kind: DirectAudioKind, ms: Long = AppLimits.TONE_MS): ShortArray {
    val tone = checkNotNull(kind.tone) { "$kind plays no tone" }
    val frames = (ms * Limits.AUDIO_SAMPLE_RATE_HZ / MS_PER_SECOND).toInt()
    return toneFrames(tone.freqHz, tone.amplitude, tone.channels, frames)
}

/**
 * The Direct USB audio tests (P61, P62, P44): speaker, headphones, haptics buzz and mic, one at a
 * time on one worker thread. Each run claims its audio interface around itself and gives it back
 * (P2, P64), on a connection of its own: usbfs reaps completed URBs per fd, so riding the shared
 * HID fd mixed Android's HID URBs into the iso reaps and crashed iso.c's identity assert
 * (2026-12-04). The [writer] still speaks the routing bytes the pad needs before any sample
 * moves - those are synchronous bulk writes on the shared connection and are safe. [stop] breaks
 * into a running native call within one poll interval, so nothing here can outlive its own
 * bounded join.
 */
class DirectAudio(
    private val claims: IsoClaimFactory,
    private val writer: OutputWriter,
    private val log: (String) -> Unit,
    publish: ((DirectAudioState) -> Unit)? = null,
    // lambdas, not method references: the library loads only when a call really fires
    private val isoOut: IsoOutCall =
        IsoOutCall { fd, ep, pcm, slot -> IsoNative.isoOutStart(fd, ep, pcm, slot) },
    private val isoIn: IsoInCall =
        IsoInCall { fd, ep, out, slot -> IsoNative.isoInRecord(fd, ep, out, slot) },
    private val isoStop: () -> Unit = { IsoNative.isoStop() },
    // one step of the run onto the card's log sheet; the app wires a feed publisher, tests a sink
    private val trace: (kind: DirectAudioKind, step: String, detail: String) -> Unit =
        { _, _, _ -> },
) {
    var state: DirectAudioState by mutableStateOf(DirectAudioState.Idle)
        private set

    // the panel's live copy; a test replaces it and never touches Compose or a Handler
    private val onState: (DirectAudioState) -> Unit =
        publish ?: { next -> main.post { state = next } }

    private val main by lazy { Handler(Looper.getMainLooper()) }

    @Volatile
    private var stopRequested = false

    private var worker: Thread? = null

    /** Starts one test; a start while one runs is ignored - one stream at a time. */
    fun start(kind: DirectAudioKind) {
        if (worker?.isAlive == true) return
        stopRequested = false
        onState(
            if (kind == DirectAudioKind.MIC) {
                DirectAudioState.Running(AppLimits.MIC_RECORD_MS, 0f)
            } else {
                DirectAudioState.Running(AppLimits.TONE_MS, null)
            },
        )
        worker = Thread({ run(kind) }, WORKER_NAME).also { it.start() }
    }

    /** Stops the test and waits out its join, which the native loop bounds to one poll interval. */
    fun stop() {
        stopRequested = true
        isoStop()
        val thread = worker
        if (thread != null) {
            try {
                thread.join(AppLimits.RELEASE_JOIN_TIMEOUT_MS)
            } catch (expected: InterruptedException) {
                Thread.currentThread().interrupt()
            }
            if (thread.isAlive) log("usb-audio worker still running after the stop wait")
        }
        worker = null
        onState(DirectAudioState.Idle)
    }

    // the worker: claim, route the pad, stream or record, give the interface back (P2, P64)
    private fun run(kind: DirectAudioKind) {
        if (kind == DirectAudioKind.MIC) runMic() else runStream(kind)
    }

    // one step of the run: the log line as before, plus the row the card's sheet listens for
    private fun say(kind: DirectAudioKind, step: String, detail: String) {
        log("usb audio: $detail")
        trace(kind, step, detail)
    }

    private fun runStream(kind: DirectAudioKind) {
        val port = portOf(kind)
        val pcm = pcmFor(kind)
        val claim = prepare(port, kind) ?: return
        try {
            checkIsoCall(claim.fd, port, pcm.size, ISO_SLOT_SOLO)
            val expected = pcm.size / port.samplesPerPacket()
            say(kind, "streaming started", "streaming $kind, $expected packets")
            val ok = isoOut.start(claim.fd, port.endpointAddress, pcm, ISO_SLOT_SOLO)
            say(kind, "run ended", "$kind $ok of $expected packets ok")
            onState(finishedOrIdle(ok, expected, 0f, stopRequested))
        } finally {
            giveInterfaceBack(claim)
        }
    }

    // one recording (P62): chunks of packets, a live level each chunk, all on the IN port
    private fun runMic() {
        val port = ISO_IN_PORT
        val claim = prepare(port, DirectAudioKind.MIC) ?: return
        try {
            val packetsPerChunk = (
                MIC_CHUNK_MS * Limits.AUDIO_SAMPLE_RATE_HZ /
                    MS_PER_SECOND / Limits.AUDIO_FRAMES_PER_PACKET
                ).toInt()
            val chunkSamples = packetsPerChunk * port.samplesPerPacket()
            checkIsoCall(claim.fd, port, chunkSamples, ISO_SLOT_SOLO)
            val chunk = ShortArray(chunkSamples)
            val chunkCount = (AppLimits.MIC_RECORD_MS / MIC_CHUNK_MS).toInt()
            val expected = chunkCount * packetsPerChunk
            var ok = 0
            var peak = 0f
            var done = 0
            while (!stopRequested && done < chunkCount) {
                val packets = isoIn.record(claim.fd, port.endpointAddress, chunk, ISO_SLOT_SOLO)
                if (packets < 0) {
                    val failed = DirectAudioState.Failed("usbfs error $packets")
                    say(
                        DirectAudioKind.MIC,
                        "run failed",
                        "mic chunk $done failed: ${failed.detail}",
                    )
                    onState(failed)
                    return
                }
                ok += packets
                val level = peakLevel(chunk, minOf(packets * port.samplesPerPacket(), chunk.size))
                peak = maxOf(peak, level)
                done += 1
                onState(
                    DirectAudioState.Running(
                        AppLimits.MIC_RECORD_MS - done * MIC_CHUNK_MS,
                        level,
                    ),
                )
            }
            val loudestPercent = "%.0f".format(peak * PERCENT_FULL)
            say(
                DirectAudioKind.MIC,
                "run ended",
                "mic $ok of $expected packets ok, loudest level $loudestPercent%",
            )
            onState(finishedOrIdle(ok, expected, peak, stopRequested))
        } finally {
            giveInterfaceBack(claim)
        }
    }

    /**
     * A finished run, told honestly: packets that never went out because of a stop are not
     * reported as errors.
     */
    private fun finishedOrIdle(ok: Int, expected: Int, peak: Float, wasStopped: Boolean) =
        if (wasStopped) {
            DirectAudioState.Idle
        } else {
            DirectAudioState.Done(ok, expected - ok, peak.takeIf { it > 0f })
        }

    // P2: claim the port's interface on its own connection, speak the routing bytes the pad needs,
    // then give the routing report time to leave. Null posts the refusal itself.
    private fun prepare(port: IsoPort, kind: DirectAudioKind): IsoClaim? {
        val claim = claims.claim(port)
        if (claim == null) {
            val why = "claiming interface ${port.interfaceId} was refused"
            say(kind, "claim refused", why)
            onState(DirectAudioState.Failed(why))
            return null
        }
        say(kind, "claim taken", "claimed interface ${port.interfaceId}, alt ${port.altSetting}")
        routeFor(kind)
        try {
            Thread.sleep(ROUTE_SETTLE_MS)
        } catch (expected: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        return claim
    }

    /**
     * The routing bytes the pad needs before anything plays (P61): speaker path with volume 0x64,
     * headphones path with volume 0x3f, mic volume 0x40 (P62). Haptics route nothing, but the pad
     * plays them only while compatible vibration is off (P44), so both motors are zeroed first.
     */
    private fun routeFor(kind: DirectAudioKind) {
        when (kind) {
            DirectAudioKind.SPEAKER -> writer.change(OutputField.AUDIO_ROUTE) {
                it.copy(audioRoute = AudioRoute.SPEAKER, speakerVolume = 0x64u)
            }

            DirectAudioKind.HEADPHONES -> writer.change(OutputField.AUDIO_ROUTE) {
                it.copy(audioRoute = AudioRoute.HEADPHONES, headphoneVolume = 0x3fu)
            }

            DirectAudioKind.HAPTICS -> writer.setRumble(0u, 0u, AppLimits.TONE_MS.toInt())

            DirectAudioKind.MIC -> writer.change(OutputField.MIC_VOLUME) {
                it.copy(micVolume = MIC_ON_VOLUME)
            }
        }
    }

    /** P64 with the errors of the way handled: the claim's own alt 0, release and close. */
    private fun giveInterfaceBack(claim: IsoClaim) {
        boundary("release audio claim", log) { claim.giveBack() }
    }
}
