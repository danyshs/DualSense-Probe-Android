package dev.dsprobe.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.dsprobe.app.R
import dev.dsprobe.app.audio.AndroidMic
import dev.dsprobe.app.audio.AndroidTone
import dev.dsprobe.app.audio.ClaimFlow
import dev.dsprobe.app.audio.ClaimState
import dev.dsprobe.app.audio.DirectAudioState
import dev.dsprobe.app.audio.DuplexInFlow
import dev.dsprobe.app.audio.DuplexState
import dev.dsprobe.app.audio.MicFailure
import dev.dsprobe.app.audio.MicState
import dev.dsprobe.app.audio.ToneState
import dev.dsprobe.app.debug.ANDROID_NO_HAPTICS
import dev.dsprobe.app.debug.EndpointCard
import dev.dsprobe.app.debug.TryChoice
import dev.dsprobe.app.debug.TryIt
import dev.dsprobe.app.debug.TryKind
import dev.dsprobe.app.debug.directAudioKindOf
import dev.dsprobe.app.debug.featureOf
import dev.dsprobe.app.debug.fireChoice
import dev.dsprobe.app.output.OutputController
import dev.dsprobe.app.output.OutputsShown
import dev.dsprobe.app.pad.Transport
import dev.dsprobe.app.route.Feature
import dev.dsprobe.app.route.Reduction
import dev.dsprobe.app.route.RouteState
import dev.dsprobe.pad.MuteLed
import kotlin.math.roundToInt

private const val PERCENT_MAX = 100
private const val MS_PER_SECOND = 1_000L

@Composable
fun ReasonLine(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun TryItButton(enabled: Boolean, onClick: () -> Unit) {
    PrimaryButton(onClick, Modifier.fillMaxWidth(), enabled) {
        Text(
            stringResource(R.string.tour_try_it),
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            softWrap = false,
        )
    }
}

private fun muteOf(choice: TryChoice): MuteLed? = when (choice) {
    TryChoice.MUTE_OFF -> MuteLed.OFF
    TryChoice.MUTE_ON -> MuteLed.ON
    TryChoice.MUTE_PULSE -> MuteLed.PULSE
    else -> null
}

// why a control is off: Android offers nothing for it, or there is no live route
@Composable
private fun OutputReason(lock: Reduction?, env: TryEnv) {
    if (lock != null) {
        ReasonLine(stringResource(R.string.locked_reason, reasonText(lock)))
    } else if (!canSendOutputs(env.state)) {
        ReasonLine(stringResource(R.string.tour_no_route))
    }
}

/** The main area's rumble: Try it and Stop side by side, and a button to the full panel. */
@Composable
private fun RumbleTry(env: TryEnv, onTried: () -> Unit, onMore: () -> Unit) {
    val lock = env.locked.firstOrNull { it.feature == Feature.RUMBLE }
    val enabled = canSendOutputs(env.state) && lock == null
    val fire = { choice: TryChoice ->
        fireChoice(choice, env.outputs)
        onTried()
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PrimaryButton({ fire(TryChoice.RUMBLE_BOTH) }, Modifier.weight(1f), enabled) {
            OneLine(R.string.tour_try_it)
        }
        QuietButton({ fire(TryChoice.RUMBLE_STOP) }, Modifier.weight(1f), enabled) {
            OneLine(R.string.rumble_stop)
        }
    }
    TonalButton(onMore, Modifier.fillMaxWidth()) { OneLine(R.string.rumble_more) }
    OutputReason(lock, env)
    val isRumbling = env.shown.rumbleRemainingMs > 0L
    LaunchedEffect(isRumbling) { if (isRumbling) onTried() }
}

/**
 * The Outputs screen's rumble panel with every pattern as a button that plays at once. The
 * question comes once something is rumbling. Lives in the Details sheet of the rumble card.
 */
@Composable
fun RumbleFullControls(env: TryEnv, onTried: () -> Unit) {
    val lock = env.locked.firstOrNull { it.feature == Feature.RUMBLE }
    val enabled = canSendOutputs(env.state) && lock == null
    RumbleSection(enabled, env.shown, env.outputs, playOnPick = true)
    OutputReason(lock, env)
    val isRumbling = env.shown.rumbleRemainingMs > 0L
    LaunchedEffect(isRumbling) { if (isRumbling) onTried() }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OutputTry(kind: TryKind, choices: List<TryChoice>, env: TryEnv, onTried: () -> Unit) {
    val lock = featureOf(kind)?.let { f -> env.locked.firstOrNull { it.feature == f } }
    val enabled = canSendOutputs(env.state) && lock == null
    val fire = { choice: TryChoice ->
        fireChoice(choice, env.outputs)
        onTried()
    }
    TryItButton(enabled) { fire(choices.first()) }
    when (kind) {
        TryKind.PLAYER_LEDS -> PlayerLedDots(env.shown.playerLeds, enabled) {
            env.outputs.setPlayerLeds(it)
            onTried()
        }

        TryKind.MUTE_LED -> Segmented(
            choices.map { it to it.labelRes },
            choices.firstOrNull {
                muteOf(it) ==
                    env.shown.muteLed
            },
            enabled,
            fire,
        )

        else -> Unit
    }
    val showChips = kind != TryKind.MUTE_LED && (choices.size > 1 || kind == TryKind.PLAYER_LEDS)
    if (showChips) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (choice in choices) {
                QuietButton({
                    fire(choice)
                }, enabled = enabled) { OneLine(choice.labelRes) }
            }
        }
    }
    OutputReason(lock, env)
}

@Composable
private fun micFailureText(why: MicFailure, code: Int): String = when (why) {
    MicFailure.PERMISSION_REFUSED -> stringResource(R.string.mic_failed_permission)
    MicFailure.NO_DEVICE -> stringResource(R.string.mic_failed_no_device)
    MicFailure.OPEN_FAILED -> stringResource(R.string.mic_failed_open)
    MicFailure.READ_ERROR -> stringResource(R.string.mic_failed_read, code)
}

@Composable
private fun MicStatus(state: MicState) {
    val meter = stringResource(R.string.mic_level_cd)
    when (state) {
        MicState.Idle -> Unit

        is MicState.Recording -> {
            val seconds = ((state.msLeft + MS_PER_SECOND - 1) / MS_PER_SECOND).toInt()
            ReasonLine(stringResource(R.string.mic_recording, seconds))
            LinearProgressIndicator(
                { state.level },
                Modifier.fillMaxWidth().semantics {
                    contentDescription =
                        meter
                },
            )
        }

        is MicState.Done -> ReasonLine(
            stringResource(R.string.mic_done, (state.peak * PERCENT_MAX).roundToInt()),
        )

        is MicState.Failed -> ReasonLine(micFailureText(state.why, state.code))
    }
}

@Composable
private fun ToneStatus(state: ToneState) {
    val res = when (state) {
        ToneState.Idle -> return
        ToneState.Playing -> R.string.tone_playing
        ToneState.Played -> R.string.tone_played
        ToneState.NoDevice -> R.string.tone_no_device
        ToneState.Failed -> R.string.tone_failed
    }
    ReasonLine(stringResource(res))
}

// Direct USB: each test claims its own streaming interface on the audio worker, so the button
// just starts it and the state line tells the story the worker publishes
@Composable
private fun DirectUsbAudioTry(kind: TryKind, env: TryEnv, onTried: () -> Unit) {
    val audioKind = directAudioKindOf(kind)
    val audio = env.usb.solo
    if (audioKind == null || audio == null) {
        ReasonLine(stringResource(R.string.tour_no_route))
        return
    }
    TryItButton(true) { audio.start(audioKind) }
    DirectAudioStatus(audio.state)
    LaunchedEffect(audio.state) { if (audio.state is DirectAudioState.Running) onTried() }
}

/** The state line of a Direct USB audio test: streaming, live level, or the packet counts. */
@Composable
private fun DirectAudioStatus(state: DirectAudioState) {
    val meter = stringResource(R.string.mic_level_cd)
    when (state) {
        DirectAudioState.Idle -> Unit

        is DirectAudioState.Running -> if (state.level != null) {
            val seconds = ((state.msLeft + MS_PER_SECOND - 1) / MS_PER_SECOND).toInt()
            ReasonLine(stringResource(R.string.mic_recording, seconds))
            LinearProgressIndicator(
                { state.level },
                Modifier.fillMaxWidth().semantics {
                    contentDescription = meter
                },
            )
        } else {
            ReasonLine(stringResource(R.string.usb_audio_streaming))
        }

        is DirectAudioState.Done -> ReasonLine(
            if (state.peak != null) {
                stringResource(
                    R.string.usb_mic_done,
                    state.packetsOk,
                    state.packetsWithErrors,
                    (state.peak * PERCENT_MAX).roundToInt(),
                )
            } else {
                stringResource(
                    R.string.usb_tone_done,
                    state.packetsOk,
                    state.packetsWithErrors,
                )
            },
        )

        is DirectAudioState.Failed -> ReasonLine(
            stringResource(R.string.usb_audio_failed, state.detail),
        )
    }
}

@Composable
private fun AudioTry(kind: TryKind, env: TryEnv, onTried: () -> Unit) {
    if (env.state is RouteState.DirectUsb) {
        DirectUsbAudioTry(kind, env, onTried)
        return
    }
    if (env.state !is RouteState.AndroidMode) {
        ReasonLine(stringResource(R.string.tour_no_route))
        return
    }
    // P44: the HD haptics channels are reachable only through the Direct USB claim
    if (kind == TryKind.HAPTICS) {
        ReasonLine(ANDROID_NO_HAPTICS)
        return
    }
    if (kind == TryKind.MIC) {
        TryItButton(true, env.taps.onMic)
        MicStatus(env.mic.state)
        // the question is asked only once the recording really started, not when the permission was
        // refused
        LaunchedEffect(env.mic.state) { if (env.mic.state is MicState.Recording) onTried() }
        return
    }
    TryItButton(true) { env.tone.play(quiet = kind == TryKind.HEADPHONES) }
    ToneStatus(env.tone.state)
    LaunchedEffect(env.tone.state) { if (env.tone.state == ToneState.Playing) onTried() }
}

// Android mode on USB only: record through the mic panel and force-claim interface 3 mid-recording
// (P4, P80); the button's wiring lives in GuidedScreen, here it is only the card's face
@Composable
private fun ClaimTry(env: TryEnv, onTried: () -> Unit) {
    if (env.state !is RouteState.AndroidMode) {
        ReasonLine(stringResource(R.string.tour_no_route))
        return
    }
    if (env.state.pad.transport != Transport.USB) {
        ReasonLine(stringResource(R.string.claim_needs_usb))
        return
    }
    TryItButton(true, env.taps.onClaim)
    MicStatus(env.mic.state)
    ClaimStatus(env.claim.state)
    LaunchedEffect(env.claim.state) { if (env.claim.state is ClaimState.Claimed) onTried() }
}

/** The claim card's own line, beside the mic's: what the claim is doing or what it proved. */
@Composable
private fun ClaimStatus(state: ClaimState) {
    when (state) {
        ClaimState.Idle -> Unit

        is ClaimState.Claimed -> {
            val seconds = ((state.msLeft + MS_PER_SECOND - 1) / MS_PER_SECOND).toInt()
            ReasonLine(stringResource(R.string.claim_holding, seconds))
        }

        is ClaimState.Done -> {
            val lineRes = when (state.flow) {
                ClaimFlow.FLOWED -> R.string.claim_flow_flowed
                ClaimFlow.FLOWED_THEN_STOPPED -> R.string.claim_flow_flowed_then_stopped
                ClaimFlow.STOPPED -> R.string.claim_flow_stopped
                ClaimFlow.RESUMED_AFTER_RELEASE -> R.string.claim_flow_resumed
                ClaimFlow.NONE_WHILE_CLAIMED -> R.string.claim_flow_none_while_claimed
                ClaimFlow.NO_FRAMES -> R.string.claim_flow_no_frames
            }
            ReasonLine(stringResource(lineRes, state.atClaim, state.midClaim, state.afterRelease))
            if (!state.released) ReasonLine(stringResource(R.string.claim_release_refused))
        }

        is ClaimState.Failed -> ReasonLine(
            stringResource(R.string.usb_audio_failed, state.detail),
        )
    }
}

// Direct USB only: both usbfs iso streams at once, each on its own claim (P61, P62)
@Composable
private fun DuplexTry(env: TryEnv, onTried: () -> Unit) {
    val duplex = env.usb.duplex
    if (env.state !is RouteState.DirectUsb || duplex == null) {
        ReasonLine(stringResource(R.string.tour_no_route))
        return
    }
    TryItButton(true) { duplex.start() }
    DuplexStatus(duplex.state)
    LaunchedEffect(duplex.state) { if (duplex.state is DuplexState.Running) onTried() }
}

/** Both streams' one line: the countdown while they run, or what each direction delivered. */
@Composable
private fun DuplexStatus(state: DuplexState) {
    when (state) {
        DuplexState.Idle -> Unit

        is DuplexState.Running -> {
            val seconds = ((state.msLeft + MS_PER_SECOND - 1) / MS_PER_SECOND).toInt()
            ReasonLine(stringResource(R.string.duplex_streaming, seconds))
        }

        is DuplexState.Done -> {
            val lineRes = when (state.inFlow) {
                DuplexInFlow.FLOWED -> R.string.duplex_done_flowed
                DuplexInFlow.PARTIAL -> R.string.duplex_done_partial
                DuplexInFlow.NONE -> R.string.duplex_done_none
            }
            ReasonLine(
                stringResource(
                    lineRes,
                    state.inOk,
                    state.inExpected,
                    state.outOk,
                    state.outExpected,
                ),
            )
        }

        is DuplexState.Failed -> ReasonLine(
            stringResource(R.string.usb_audio_failed, state.detail),
        )
    }
}

/**
 * The card's Try it: the big button and its variants, or the stated reason there is nothing to
 * fire.
 */
@Composable
fun TryPanel(card: EndpointCard, env: TryEnv, onTried: () -> Unit, onMore: () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (val tryIt = card.tryIt) {
            is TryIt.Reason -> ReasonLine(tryIt.text)

            is TryIt.Action -> when (tryIt.kind) {
                TryKind.MIC, TryKind.SPEAKER, TryKind.HEADPHONES, TryKind.HAPTICS -> AudioTry(
                    tryIt.kind,
                    env,
                    onTried,
                )

                TryKind.CLAIM_UNDER_RECORD -> ClaimTry(env, onTried)

                TryKind.FULL_DUPLEX -> DuplexTry(env, onTried)

                TryKind.RUMBLE -> RumbleTry(env, onTried, onMore)

                TryKind.ALL_OFF -> EverythingOffPanel(env, onTried)

                TryKind.LIGHTBAR_FADE -> LightbarFadeTry(env, onTried)

                TryKind.RAW_BITS -> RawBitsTry(env, onTried)

                else -> OutputTry(tryIt.kind, tryIt.choices, env, onTried)
            }
        }
    }
}
