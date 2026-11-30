package dev.dsprobe.app.debug

import dev.dsprobe.app.AppLimits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Goal: one sheet at a time per screen, a locked section never opens, the crash sheet exists only
 * while a record does, and each no-scroll screen's main area stays inside its row budget (spec
 * amendment, Live/Outputs/Debug without scrolling). Method: the pure sheet and row functions
 * driven directly; the budget is a guess until the phone screenshot check confirms it.
 */
class ScreenSheetsTest {
    @Test fun theButtonOfTheOpenSheetClosesItAndAnyOtherOpensThatOne() {
        assertEquals(OutputsSheet.RUMBLE, sheetAfterTap(null, OutputsSheet.RUMBLE))
        assertEquals(
            OutputsSheet.PLAYER_LEDS,
            sheetAfterTap(OutputsSheet.RUMBLE, OutputsSheet.PLAYER_LEDS),
        )
        assertNull(sheetAfterTap(OutputsSheet.RUMBLE, OutputsSheet.RUMBLE))
        assertNull(sheetAfterTap(DebugSheet.AUTO_CHECKS, DebugSheet.AUTO_CHECKS))
    }

    @Test fun aLockedSectionOpensNothing() {
        assertEquals(OutputsSheet.MUTE_LED, sheetOfSection(OutputsSheet.MUTE_LED, locked = false))
        assertNull(sheetOfSection(OutputsSheet.MUTE_LED, locked = true))
    }

    @Test fun onlyTheCrashSheetNeedsARecord() {
        assertFalse(debugSheetShown(DebugSheet.CRASH_RECORD, crashRecordExists = false))
        assertTrue(debugSheetShown(DebugSheet.CRASH_RECORD, crashRecordExists = true))
        for (sheet in listOf(DebugSheet.TRY_OUTPUT, DebugSheet.AUTO_CHECKS)) {
            assertTrue(debugSheetShown(sheet, crashRecordExists = false))
            assertTrue(debugSheetShown(sheet, crashRecordExists = true))
        }
    }
}

class ScreenLayoutTest {
    @Test fun liveStaysInsideItsRowBudget() {
        val rows = liveMainRows()
        // the parts must sum to the stated total before the total is worth anything
        assertEquals(
            rows.header + rows.entries + rows.triggers + rows.sticks +
                rows.touchpad + rows.motion,
            rows.total,
        )
        assertTrue(
            "the live main area spends ${rows.total} rows, limit ${AppLimits.LIVE_MAIN_ROWS_MAX}",
            rows.total <= AppLimits.LIVE_MAIN_ROWS_MAX,
        )
        println("live layout: ${rows.total} of ${AppLimits.LIVE_MAIN_ROWS_MAX} rows")
    }

    @Test fun outputsStaysInsideItsBudgetForEveryRealisticNumberOfLockedSections() {
        // at most one is locked in practice (the mute LED, FACTS P77); the budget holds exactly
        // two before a third trips the limit, so the loop stays at the seam
        for (locked in 0..2) {
            val rows = outputsMainRows(locked)
            assertTrue(
                "$locked locked sections spend ${rows.total} rows, " +
                    "limit ${AppLimits.OUTPUTS_MAIN_ROWS_MAX}",
                rows.total <= AppLimits.OUTPUTS_MAIN_ROWS_MAX,
            )
        }
        println(
            "outputs layout: ${outputsMainRows(0).total} rows with no lock, " +
                "${outputsMainRows(1).total} with one, " +
                "limit ${AppLimits.OUTPUTS_MAIN_ROWS_MAX}",
        )
    }

    @Test fun aLockedSectionEarnsItsTallerRowAndTheCountCannotPassTheSections() {
        val oneLocked = outputsMainRows(1)
        assertEquals(oneLocked.total - 1, outputsMainRows(0).total)
        for (sections in listOf(-1, OUTPUTS_SECTION_COUNT + 1)) {
            try {
                outputsMainRows(sections)
                fail("$sections locked sections went unchallenged")
            } catch (expected: IllegalArgumentException) {
            }
        }
    }

    @Test fun debugStaysInsideItsRowBudget() {
        val rows = debugMainRows()
        assertTrue(
            "the debug main area spends ${rows.total} rows, limit ${AppLimits.DEBUG_MAIN_ROWS_MAX}",
            rows.total <= AppLimits.DEBUG_MAIN_ROWS_MAX,
        )
        println("debug layout: ${rows.total} of ${AppLimits.DEBUG_MAIN_ROWS_MAX} rows")
    }
}
