package dev.dsprobe.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

/**
 * usb_tone_done and usb_mic_done, WART 2 pinned in the resource file the test JVM reads from
 * app/. The raw strings are asserted, because TryPanel formats them positionally (clean packets
 * first, error packets second) and the two packet numbers must each say what they count: a clean
 * run reads "1000, errors: 0", never the old "1000 of 0". No word trails a number, so the lint
 * PluralsCandidate gate stays green.
 */
class ToneDoneStringTest {
    private fun stringText(name: String): String {
        val xml = File("src/main/res/values/strings.xml").readText()
        val match = Regex("""name="$name">([^<]*)<""").find(xml)
        return checkNotNull(match) { "$name missing from ${File(".").absolutePath}" }
            .groupValues[1]
    }

    private val toneDoneText get() = stringText("usb_tone_done")
    private val micDoneText get() = stringText("usb_mic_done")

    @Test fun theToneDoneNumbersSayWhatTheyCount() {
        assertEquals(
            "Packets out clean: %1\$d, errors: %2\$d. Did you hear or feel it?",
            toneDoneText,
        )
    }

    @Test fun theToneDoneMisreadableOfShapeIsGone() {
        assertFalse("the error count is not a denominator any more", " of %2\$d" in toneDoneText)
    }

    @Test fun theMicDoneNumbersSayWhatTheyCount() {
        assertEquals(
            "Packets recorded clean: %1\$d, errors: %2\$d. Loudest level %3\$d%%." +
                " Nothing was saved.",
            micDoneText,
        )
    }

    @Test fun theMicDoneMisreadableOfShapeIsGone() {
        assertFalse("the error count is not a denominator any more", " of %2\$d" in micDoneText)
    }
}
