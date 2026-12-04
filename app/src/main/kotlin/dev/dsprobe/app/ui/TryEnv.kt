package dev.dsprobe.app.ui

import dev.dsprobe.app.audio.AndroidMic
import dev.dsprobe.app.audio.AndroidTone
import dev.dsprobe.app.audio.ClaimUnderRecord
import dev.dsprobe.app.audio.DirectAudio
import dev.dsprobe.app.audio.DuplexAudio
import dev.dsprobe.app.output.OutputController
import dev.dsprobe.app.output.OutputsShown
import dev.dsprobe.app.route.Reduction
import dev.dsprobe.app.route.RouteState

/**
 * The taps Compose cannot run inline: each routes through a permission or route check in
 * the screen before its driver starts.
 */
class TryTaps(val onMic: () -> Unit, val onClaim: () -> Unit)

/**
 * Direct USB's Try it drivers: the one-stream-at-a-time one and the full-duplex one. Each is
 * null while that route is closed.
 */
class DirectUsbTry(val solo: DirectAudio?, val duplex: DuplexAudio?)

/**
 * What a Try it needs from the app: the route, what Android locks, the outputs, Android's two
 * audio tests, the claim-under-record card's driver, and Direct USB's own.
 */
class TryEnv(
    val state: RouteState,
    val locked: List<Reduction>,
    val shown: OutputsShown,
    val outputs: OutputController,
    val mic: AndroidMic,
    val tone: AndroidTone,
    val taps: TryTaps,
    val usb: DirectUsbTry,
    val claim: ClaimUnderRecord,
)
