package dev.dsprobe.app.debug

import dev.dsprobe.app.route.Route
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun crossRow() =
    TraceRow(0L, Route.DIRECT_USB, "in.button.cross", "x", "Cross  pressed", "report 0x01")

private fun tourAtCross(): EndpointTour {
    val tour = EndpointTour(buildEndpointCards())
    tour.start()
    while (tour.current?.id != "in.buttons.face") tour.next()
    return tour
}

class EndpointTourTest {
    @Test fun aMatchingInputMarksTheCardSeenAndDoesNotAdvance() {
        val tour = tourAtCross()
        val at = tour.index
        tour.observe(listOf(crossRow()), null)
        assertEquals(at, tour.index)
        assertEquals("in.buttons.face", tour.current?.id)
        assertEquals("Cross  pressed", tour.seenNow.single().headline)
    }

    @Test fun rowsOfOtherControlsAreNotKeptUnderTheCard() {
        val tour = tourAtCross()
        tour.observe(listOf(TraceRow(0L, Route.DIRECT_USB, "in.button.l1", "x")), null)
        assertTrue(tour.seenNow.isEmpty())
    }

    @Test fun nextAndBackMoveExactlyOneCard() {
        val tour = EndpointTour(buildEndpointCards())
        tour.start()
        assertEquals(0, tour.index)
        tour.next()
        assertEquals(1, tour.index)
        tour.next()
        tour.back()
        assertEquals(1, tour.index)
        tour.back()
        tour.back()
        assertEquals("back stops at the first card", 0, tour.index)
    }

    @Test fun nextPastTheLastCardEndsTheTourAndAnswersAreKeptPerCard() {
        val cards = buildEndpointCards().take(2)
        val tour = EndpointTour(cards)
        tour.start()
        tour.answer(Verdict.WORKS, "felt it")
        tour.next()
        tour.next()
        assertNull(tour.current)
        assertEquals(listOf(Verdict.WORKS, null), tour.answers.map { it.verdict })
        assertEquals("felt it", tour.answers.first().note)
    }

    @Test fun whatWasSeenIsInTheLogUnderItsEndpoint() {
        val tour = tourAtCross()
        tour.observe(listOf(crossRow()), null)
        val lines = tourLines(tour.answers)
        assertTrue(
            lines.toString(),
            lines.any {
                it.startsWith("endpoint-seen id=in.buttons.face Cross  pressed")
            },
        )
    }

    @Test fun aFreeRangeCardNotesItsRawChange() {
        val tour = EndpointTour(buildEndpointCards())
        tour.start()
        while (tour.current?.kind != CardKind.INPUT_RANGE) tour.next()
        val card = tour.current!!
        val a = ByteArray(64)
        val b = ByteArray(64)
        b[card.rawByte] = card.rawMask.toByte()
        tour.observe(emptyList(), a)
        tour.observe(emptyList(), b)
        assertEquals(1, tour.seenNow.size)
        assertEquals(card.id, tour.current?.id)
    }

    @Test fun withoutARawWireTheTourSkipsTheRawCardsAndKeepsTheirAnswers() {
        val tour = EndpointTour(buildEndpointCards())
        val rawIds = tour.allCards.filter { it.kind == CardKind.RAW_OUTPUT }.map { it.id }
        assertEquals(listOf("out.lightbar_setup", "out.raw_bits"), rawIds)
        assertTrue("the full deck shows them at first", tour.cards.containsAll(tour.allCards))
        tour.noteRawWire(present = false)
        assertEquals(
            "no raw card is shown without the wire",
            emptyList<String>(),
            tour.cards.filter { it.kind == CardKind.RAW_OUTPUT }.map { it.id },
        )
        assertEquals(tour.allCards.size - 2, tour.cards.size)
        // an answer recorded while the wire was up survives the deck shrinking
        tour.noteRawWire(present = true)
        tour.start()
        while (tour.current?.kind != CardKind.RAW_OUTPUT) tour.next()
        tour.answer(Verdict.WORKS, "it faded")
        tour.noteRawWire(present = false)
        tour.noteRawWire(present = true)
        assertEquals(
            "answers keep a slot per card, null until answered",
            listOf(Verdict.WORKS),
            tour.answers.map { it.verdict }.filterNotNull(),
        )
        // a raw card open when the wire goes is clamped, never left dangling
        tour.noteRawWire(present = false)
        assertTrue(tour.index in 0..tour.cards.size)
    }
}
