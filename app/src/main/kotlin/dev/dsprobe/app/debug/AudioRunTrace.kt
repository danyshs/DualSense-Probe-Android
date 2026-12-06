package dev.dsprobe.app.debug

import dev.dsprobe.app.audio.DirectAudioKind
import dev.dsprobe.app.live.FeedEvent
import dev.dsprobe.app.route.Route

// the two research cards whose drivers stand alone from DirectAudioKind: the duplex pair and the
// claim test; the four single-stream cards are named by audioControlOf below
const val DUPLEX_CARD_ID = "audio.full_duplex"
const val CLAIM_CARD_ID = "audio.claim_under_record"

/**
 * The control id one Direct USB single-stream run writes its steps under: the audio card's own
 * id, so the card's log sheet shows that run and no other card's sheet does.
 */
fun audioControlOf(kind: DirectAudioKind): String = "audio." + kind.name.lowercase()

/**
 * One step of an audio run (a claim, the stream, the packet counts, a failure) as a trace row
 * on the card that owns the run. [step] is what happened; [detail] is what it measured or the
 * reason it stopped. The detail is flattened to one line because a carried exception message
 * can hold a stack trace where the trace line would refuse it.
 */
fun audioRunEvent(
    timeNs: Long,
    route: Route,
    control: String,
    step: String,
    detail: String,
): FeedEvent {
    val oneLine = detail.lineSequence().joinToString(" ")
    return FeedEvent(
        timeNs,
        route,
        null,
        traceLine(control, route, "$step: $oneLine"),
        control,
        null,
        controlLabel(control) + "  " + step,
        oneLine,
    )
}
