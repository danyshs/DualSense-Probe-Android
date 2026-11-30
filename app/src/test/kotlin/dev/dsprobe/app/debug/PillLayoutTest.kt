package dev.dsprobe.app.debug

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Goal: the compact pills pair by measured width and never clip — a label too wide for half a row
 * steps its style down, and one that fits nowhere half-wide takes the full row alone (spec
 * amendment, no-clipped pills). Method: the pure choices of PillLayout driven by hand-made widths,
 * plus the longest live label against a stand-in text-width model, since a JVM test has no fonts
 * to measure with. The phone screenshot check stays the real proof of the fits.
 */
// the stand-in model, all of it the amendment's 1080×2404 screen (420 dpi): how many px one sp is
// there, and the average share of an em a wide label's char takes at these sizes
private const val DENSITY_PX_PER_SP = 2.625f
private const val CHAR_PER_EM = 0.55f

// the side spaces the pill row loses: the screen's 16 dp padding each side, the 8 dp pair gap, the
// pill's own 4 dp side padding on each pill, both ends of the divider of two
private const val SCREEN_SIDE_PAD_DP = 16
private const val PILL_GAP_DP = 8
private const val PILL_SIDE_PAD_DP = 2

// the pill's two state words; unreachable from a JVM test, so restated here (strings: readout_*)
private val STATE_WORDS = listOf("Pressed", "Released")

private fun widthsPx(text: String): FloatArray =
    PILL_FONT_SP_TABLE.map { sp -> text.length * sp * DENSITY_PX_PER_SP * CHAR_PER_EM }
        .toFloatArray()

private fun rowPx(): Float = 1080f - 2 * SCREEN_SIDE_PAD_DP * DENSITY_PX_PER_SP

private fun halfWidthPx(): Float =
    (rowPx() - PILL_GAP_DP * DENSITY_PX_PER_SP) / 2f - PILL_SIDE_PAD_DP * DENSITY_PX_PER_SP

private fun fullWidthPx(): Float = rowPx() - PILL_SIDE_PAD_DP * DENSITY_PX_PER_SP

class PillLayoutTest {
    @Test fun theFirstStyleThatFitsIsThePickAndNoneFittingSaysSo() {
        val widths = floatArrayOf(900f, 700f, 300f, 250f)
        assertEquals(-1, pillStyleIndex(widths, 200f))
        assertEquals(2, pillStyleIndex(widths, 300f))
        assertEquals(0, pillStyleIndex(widths, 900f))
    }

    @Test fun tooManyWidthsIsRejected() {
        try {
            pillStyleIndex(floatArrayOf(1f, 2f, 3f), 1f)
            fail("three widths for a four-style table went unchallenged")
        } catch (expected: IllegalArgumentException) {
        }
    }

    @Test fun aHalfFitSharesAndAWholeFitStandsAlone() {
        val shares = floatArrayOf(900f, 400f, 300f, 250f)
        assertEquals(PillPlace(1, fullRow = false), pillPlace(shares, 400f, 900f))
        // no style at all fits half a row, the second-small fits the whole of it
        val alone = floatArrayOf(900f, 700f, 650f, 600f)
        assertEquals(PillPlace(2, fullRow = true), pillPlace(alone, 500f, 650f))
        // nothing to step down to: the floor style and the full row, still no clipping
        val floor = floatArrayOf(900f, 700f, 650f, 600f)
        assertEquals(PillPlace(3, fullRow = true), pillPlace(floor, 400f, 500f))
    }

    @Test fun rowsPairInOrderAndAAlonePillFlushesThePairItInterrupts() {
        val rows = pillRows(listOf(false, false, true, false, false))
        assertEquals(listOf(listOf(0, 1), listOf(2), listOf(3, 4)), rows)
        val odd = pillRows(listOf(false, false, false))
        assertEquals(listOf(listOf(0, 1), listOf(2)), odd)
        val none = pillRows(listOf(false, false))
        assertEquals(listOf(listOf(0, 1)), none)
    }

    @Test fun aRowNeverHoldsMoreThanThePairAndNoPillIsLostOrDoubled() {
        val fullRowStates = listOf(
            emptyList(),
            listOf(false),
            listOf(true),
            List(7) { false } + listOf(true) + List(4) { false },
            List(3) { true } + List(2) { true },
        )
        for (states in fullRowStates) {
            val rows = pillRows(states)
            for (row in rows) {
                assertTrue("a row of ${row.size} pills exceeds the pair", row.size <= 2)
            }
            assertEquals(
                "a pill is on no row or two: $states",
                states.size,
                rows.sumOf { it.size },
            )
        }
    }

    @Test fun everyLivePillTextFitsTheWidthItsOwnPlaceGivesIt() {
        val labels = livePillLabels()
        assertTrue("no live pill label to measure", labels.isNotEmpty())
        // every text a compact pill can show: each label with each state word, and the state words
        // alone (the empty-buttons pill)
        val texts = buildList {
            for (label in labels) {
                for (word in STATE_WORDS) {
                    add("$label  $word")
                }
            }
            addAll(STATE_WORDS)
        }
        val longest = texts.maxBy { it.length }
        println(
            "pill texts measured: ${texts.size}; label count ${labels.size}; " +
                "widest \"$longest\" at ${longest.length} chars",
        )
        for (text in texts) {
            val widths = widthsPx(text)
            val place = pillPlace(widths, halfWidthPx(), fullWidthPx())
            val width = widths[place.styleIndex]
            val widthAvailable = if (place.fullRow) fullWidthPx() else halfWidthPx()
            // this is the amendment's own check, on the longest (widest in the model) live label
            // first: if the widest text fits its slot, every narrower one does
            assertTrue(
                "${PILL_FONT_SP_TABLE[place.styleIndex]}sp (${width.toInt()} px) does not fit " +
                    "${widthAvailable.toInt()} px: \"$text\"",
                width <= widthAvailable,
            )
        }
        // a label that already fits half a row at titleLarge keeps the style it had and shares
        for (text in texts) {
            val widths = widthsPx(text)
            if (widths[0] <= halfWidthPx()) {
                assertEquals(
                    PillPlace(0, fullRow = false),
                    pillPlace(widths, halfWidthPx(), fullWidthPx()),
                )
            }
        }
    }
}
