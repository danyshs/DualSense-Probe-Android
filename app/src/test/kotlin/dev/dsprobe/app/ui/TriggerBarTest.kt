package dev.dsprobe.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Goal: the peak-marker offset and its too-short-to-draw guard — the guard is the fix for the
 * crash where a squeezed bar (height 0) built an empty coerceIn range. Method: pure-function
 * checks at the boundaries. MARKER_PX is 4f.
 */
class TriggerBarTest {
    @Test fun markerTracksThePeakInsideTheBar() {
        // peak at full pull: marker pinned to the top of a 140 px bar
        assertEquals(0f, markerTopY(140f, 1f)!!, 0f)
        // peak never fired: marker rests on the bar's last 4 px
        assertEquals(136f, markerTopY(140f, 0f)!!, 0f)
        assertEquals(70f, markerTopY(140f, 0.5f)!!, 0f)
        // exactly one marker tall still fits
        assertEquals(0f, markerTopY(4f, 0f)!!, 0f)
    }

    @Test fun aBarTooShortForTheMarkerHasNothingToDraw() {
        assertNull(markerTopY(0f, 0.5f))
        assertNull(markerTopY(3.9f, 1f))
    }
}
