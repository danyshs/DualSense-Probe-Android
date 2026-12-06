package dev.dsprobe.app.debug

import dev.dsprobe.app.audio.DirectAudioKind
import dev.dsprobe.app.live.FeedEvent
import dev.dsprobe.app.route.Route
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val NANOS_PER_MS = 1_000_000L

private val AUDIO_CARD_IDS = listOf(
    "audio.mic",
    "audio.speaker",
    "audio.headphones",
    "audio.haptics",
    CLAIM_CARD_ID,
    DUPLEX_CARD_ID,
)

/**
 * WART 1 pinned end to end: each audio card's log sheet shows its own run's rows and nothing of
 * any other card's. Method: the drivers' steps through the same road production rows travel
 * (audioRunEvent, TraceModel.ingest, sheetLines), with one lightbar row beside them to prove a
 * non-audio card's sheet keeps exactly what it had.
 */
class AudioSheetTest {
    private val cards = buildEndpointCards()
    private val trace = TraceModel()

    private fun at(ms: Long) = ms * NANOS_PER_MS

    private fun runEvent(control: String, step: String, detail: String, ms: Long) =
        audioRunEvent(at(ms), Route.DIRECT_USB, control, step, detail)

    // one mic run, one speaker run and one lightbar send, interleaved
    private fun ingestRuns() {
        val events = listOf(
            runEvent("audio.mic", "claim taken", "claimed interface 2, alt 1", 10),
            runEvent("audio.mic", "run ended", "mic 5000 of 5000 packets ok", 50),
            runEvent("audio.speaker", "claim taken", "claimed interface 1, alt 1", 20),
            runEvent("audio.speaker", "streaming started", "streaming SPEAKER, 1000 packets", 21),
            runEvent("audio.speaker", "run ended", "SPEAKER 1000 of 1000 packets ok", 30),
            FeedEvent(
                at(25),
                Route.DIRECT_USB,
                null,
                traceLine("out.lightbar", Route.DIRECT_USB, "request 63"),
                "out.lightbar",
                null,
                "Lightbar  sent",
                "request 63",
            ),
        )
        assertEquals("each event became a row", events.size, trace.ingest(events).size)
    }

    @Test fun everyAudioCardIsARealCardThatListensToItsOwnIdAlone() {
        val audioCards = cards.filter { it.kind == CardKind.AUDIO }
        assertEquals(AUDIO_CARD_IDS.toSet(), audioCards.map { it.id }.toSet())
        for (id in AUDIO_CARD_IDS) {
            assertEquals(id, listOf(id), cards.single { it.id == id }.listens)
        }
        for (kind in DirectAudioKind.entries) {
            assertTrue("$kind maps to a real card", audioControlOf(kind) in AUDIO_CARD_IDS)
        }
    }

    @Test fun aSheetShowsItsOwnRunNewestFirstAndNoOtherCardRun() {
        ingestRuns()
        val rows = trace.rows
        val mic = cards.single { it.id == "audio.mic" }
        assertEquals(
            listOf("Mic  run ended", "Mic  claim taken"),
            sheetLines(rows, emptyList(), mic, false).map { it.headline },
        )
        val speaker = cards.single { it.id == "audio.speaker" }
        assertEquals(
            listOf(
                "Speaker  run ended",
                "Speaker  streaming started",
                "Speaker  claim taken",
            ),
            sheetLines(rows, emptyList(), speaker, false).map { it.headline },
        )
    }

    @Test fun aNonAudioCardKeepsOnlyItsOwnRows() {
        ingestRuns()
        val rows = trace.rows
        val lightbar = cards.single { it.id == "out.lightbar" }
        assertEquals(
            listOf(RowLines("Lightbar  sent", "request 63")),
            sheetLines(rows, emptyList(), lightbar, false),
        )
        val audioRoute = cards.single { it.id == "out.audio" }
        assertEquals(
            emptyList<RowLines>(),
            sheetLines(rows, emptyList(), audioRoute, false),
        )
    }

    @Test fun aStepRowCarriesItsTwoScreenLinesAndOneTraceLine() {
        val event = runEvent(
            DUPLEX_CARD_ID,
            "run ended",
            "verdict in=FLOWED\ncaught mid-line",
            1,
        )
        val row = trace.ingest(listOf(event)).single()
        assertEquals("Full duplex  run ended", rowLines(row).headline)
        assertEquals("verdict in=FLOWED caught mid-line", rowLines(row).location)
        assertTrue("the trace line stays one line", row.text.lines().size == 1)
        assertTrue("the row names its card", row.text.startsWith("audio.full_duplex"))
    }
}
