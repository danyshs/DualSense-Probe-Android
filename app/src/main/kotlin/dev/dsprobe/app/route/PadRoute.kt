package dev.dsprobe.app.route

import dev.dsprobe.pad.AudioRoute
import dev.dsprobe.pad.MuteLed
import dev.dsprobe.pad.Rgb
import dev.dsprobe.pad.RumbleMode
import dev.dsprobe.pad.TriggerEffect

/** What the Outputs panel can ask of a route; each route answers per request. */
sealed interface OutputRequest {
    data class Rumble(val left: UByte, val right: UByte, val durationMs: Int) : OutputRequest

    /** A timed rumble pattern; the route plays it and it ends by itself. */
    data class RumblePattern(val steps: List<RumbleStep>) : OutputRequest
    data class SetRumbleMode(val mode: RumbleMode) : OutputRequest
    data class Lightbar(val rgb: Rgb) : OutputRequest
    data class PlayerLeds(val mask: Int) : OutputRequest
    data class SetMuteLed(val mode: MuteLed) : OutputRequest

    /** A trigger effect that the route sets back to off after [durationMs]. */
    data class Trigger(val isRight: Boolean, val effect: TriggerEffect, val durationMs: Int) :
        OutputRequest

    /**
     * One raw valid-flag bit of output report 0x02 with its one value byte (P30): the raw
     * cards' send. Direct USB only; Android mode has no raw wire.
     */
    data class RawBit(val flagByte: Int, val flagBit: Int, val valueByte: Int, val value: UByte) :
        OutputRequest

    /** The standard all-off (release) report again: the raw cards' "back to safe". */
    data object RawBackToSafe : OutputRequest

    data class AudioTone(val route: AudioRoute, val freqHz: Int) : OutputRequest
}

sealed interface ApiAnswer {
    data object Ok : ApiAnswer
    data class Failed(val reason: String) : ApiAnswer
}

/** The one interface, two routes, one caller. */
interface PadRoute {
    fun send(req: OutputRequest): ApiAnswer

    /** The rumble flags in use, or null on a route that has none. */
    val rumbleMode: RumbleMode? get() = null

    /** The motor values last sent, or null on a route that cannot say. */
    fun rumbleSent(): MotorLevels? = null

    /** Hands the pad back: cancels outputs and drops listeners. Safe to call twice. */
    fun stop()
}
