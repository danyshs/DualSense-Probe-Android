package dev.dsprobe.app.ui

import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.withFrameMillis
import dev.dsprobe.app.audio.PadSfxDetector
import dev.dsprobe.app.audio.SfxPlayer
import dev.dsprobe.app.audio.SoundEffect
import dev.dsprobe.app.debug.CardChallengeSnapshot
import dev.dsprobe.app.debug.CardChallengeTracker
import dev.dsprobe.app.debug.ChallengePulse
import dev.dsprobe.app.debug.DebugRunner
import dev.dsprobe.app.debug.Readout
import dev.dsprobe.app.debug.ReadoutTracker
import dev.dsprobe.app.route.PadSession

private const val PROBE_PITCH_STEP = 0.055f

/**
 * The live values the feed screens watch: trace version, open card readout, and tactile challenge
 * / Signal Hunt progress, advanced once per display frame.
 */
class FeedPump {
    val traceVersion: MutableLongState = mutableLongStateOf(0L)
    val readout: MutableState<Readout?> = mutableStateOf(null)
    val challenge: MutableState<CardChallengeSnapshot?> = mutableStateOf(null)
    val completedCards: MutableState<Set<String>> = mutableStateOf(emptySet())
    val signalFoundCards: MutableState<Set<String>> = mutableStateOf(emptySet())

    private val tracker = ReadoutTracker()
    private val challenges = CardChallengeTracker()
    private val padSfx = PadSfxDetector()

    /** The gyroscope card's Reset button. */
    fun resetGyro() = tracker.resetGyro()

    /** Marks a card done from an output verdict or action. */
    fun markCardComplete(cardId: String) {
        challenges.markExternalComplete(cardId)
        completedCards.value = challenges.completedCards
    }

    /** Clears the open card's Signal Hunt counters so the user can re-probe cleanly. */
    fun resetCardChallenge() {
        challenges.resetCard()
    }

    /**
     * One pass per frame while a feed screen is on top: feed to trace, tour and runner, output
     * timers, live readout, challenge state, and pad sound cues.
     */
    suspend fun run(session: PadSession, runner: DebugRunner) {
        val hub = session.debug
        val sfx = session.sfx
        padSfx.reset()
        while (true) {
            withFrameMillis { frameMs ->
                hub.pump(runner)
                session.outputs.tick()
                if (traceVersion.longValue != hub.trace.version) {
                    traceVersion.longValue = hub.trace.version
                }
                val frame = session.live.takeFrame()
                for (cue in padSfx.step(frame)) sfx.play(cue.effect, cue.rate, cue.volume)
                val card = hub.tour.current
                val report = hub.trace.latestReport
                val next = card?.let {
                    tracker.read(it, frame.state, report, frameMs, frame.gyroSamples)
                }
                if (readout.value != next) readout.value = next
                if (card != null) {
                    val step = challenges.step(card, frame.state, report)
                    if (challenge.value != step.snapshot) challenge.value = step.snapshot
                    playChallengeSfx(sfx, step.pulse)
                    if (completedCards.value != challenges.completedCards) {
                        completedCards.value = challenges.completedCards
                    }
                    if (signalFoundCards.value != challenges.signalFoundCards) {
                        signalFoundCards.value = challenges.signalFoundCards
                    }
                } else if (challenge.value != null) {
                    challenge.value = null
                }
            }
        }
    }

    private fun playChallengeSfx(sfx: SfxPlayer, pulse: ChallengePulse) {
        when {
            pulse.signalSpotted -> sfx.play(SoundEffect.BYTE_DISCOVERED)

            pulse.justCompleted -> sfx.play(SoundEffect.CARD_COMPLETE)

            pulse.probeTicked -> {
                val rate = 1f + pulse.probeCount * PROBE_PITCH_STEP
                sfx.play(SoundEffect.UI_TAP, rate = rate)
            }
        }
    }
}
