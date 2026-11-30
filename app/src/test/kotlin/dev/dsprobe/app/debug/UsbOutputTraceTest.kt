package dev.dsprobe.app.debug

import dev.dsprobe.app.TestFixtures
import dev.dsprobe.app.route.OutputRequest
import dev.dsprobe.pad.Limits
import dev.dsprobe.pad.OutputField
import dev.dsprobe.pad.RELEASE_FIELDS
import dev.dsprobe.pad.buildRawOutput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val NOT_VALUE_BYTES = setOf(0, 1, 2, 39) // the report id and the three valid-flag bytes

private fun send(
    report: ByteArray,
    fields: Set<OutputField>,
    takenBytes: Int = report.size,
    isResend: Boolean = false,
    isFinal: Boolean = false,
    raw: OutputRequest.RawBit? = null,
// the constructor's order is takenBytes, isFinal, isResend — keep the names honest
) = UsbSend(report, fields, "test request", takenBytes, isFinal, isResend, raw)

class UsbOutputTraceTest {
    @Test fun eachGoldenListsExactlyItsNonZeroValueBytesAndNothingElse() {
        val names = TestFixtures.names("golden")
        assertTrue("golden fixtures found: ${names.size}", names.size >= 30)
        for (name in names) {
            val report = TestFixtures.bytes("golden/$name.hex")
            val expected = report.indices.filter {
                it !in NOT_VALUE_BYTES && report[it].toInt() != 0
            }
            val changes = UsbOutputTrace().diff(report)
            assertEquals(name, expected, changes.map { it.offset })
            for (c in changes) {
                assertEquals(name, 0, c.old)
                assertEquals(name, report[c.offset].toInt() and 0xff, c.new)
            }
            assertEquals(
                "$name has a valid-flag bit no group names",
                emptyList<String>(),
                unknownFlagBits(report),
            )
        }
    }

    @Test fun lightbarRedChangesOnlyByteFortyFiveAndSaysWhere() {
        val trace = UsbOutputTrace()
        val row =
            checkNotNull(
                trace.row(
                    send(
                        TestFixtures.bytes("golden/lightbar-ff0000.hex"),
                        setOf(OutputField.LIGHTBAR),
                    ),
                    0L,
                ),
            )
        assertEquals("out.lightbar", row.control)
        val text = row.text
        assertTrue(text, text.contains("bytes 45: 00 -> ff"))
        assertTrue(text, !text.contains("46:") && !text.contains("47:"))
        assertTrue(
            text,
            text.contains("byte 2 (flag1) bit 0x04 lightbar (45 red, 46 green, 47 blue) [P43]"),
        )
        for (part in listOf("fields LIGHTBAR", "pad took 63 of 63 bytes", "request test request")) {
            assertTrue(text, text.contains(part))
        }
    }

    @Test fun theNextColourShowsOldToNewFromWhatThePadWasLastTold() {
        val trace = UsbOutputTrace()
        trace.row(
            send(TestFixtures.bytes("golden/lightbar-ff0000.hex"), setOf(OutputField.LIGHTBAR)),
            0L,
        )
        val text = checkNotNull(
            trace.row(
                send(TestFixtures.bytes("golden/lightbar-00ff00.hex"), setOf(OutputField.LIGHTBAR)),
                1L,
            ),
        ).text
        assertTrue(text, text.contains("bytes 45: ff -> 00, 46: 00 -> ff"))
    }

    @Test fun aResendThatChangesNothingIsNotARowButARealChangeAlwaysIs() {
        val trace = UsbOutputTrace()
        val red = TestFixtures.bytes("golden/lightbar-ff0000.hex")
        assertNotNull(trace.row(send(red, setOf(OutputField.LIGHTBAR)), 0L))
        assertNull(trace.row(send(red, setOf(OutputField.LIGHTBAR), isResend = true), 1L))
        val firstResend = UsbOutputTrace().row(
            send(red, setOf(OutputField.LIGHTBAR), isResend = true),
            0L,
        )
        assertNotNull("a resend that does change a byte still shows", firstResend)
    }

    @Test fun aReportThePadDidNotTakeLeavesTheShadowAndSaysSo() {
        val trace = UsbOutputTrace()
        val red = TestFixtures.bytes("golden/lightbar-ff0000.hex")
        val failed =
            checkNotNull(trace.row(send(red, setOf(OutputField.LIGHTBAR), takenBytes = -1), 0L))
        assertTrue(failed.text, failed.text.contains("NOT taken (bulkTransfer -1)"))
        val again = checkNotNull(trace.row(send(red, setOf(OutputField.LIGHTBAR)), 1L))
        assertTrue("the failed send did not count as sent", again.text.contains("45: 00 -> ff"))
    }

    @Test fun rumbleAndTriggerGoldensNameTheirFlagBitsAndFactsRows() {
        val rumble =
            checkNotNull(
                UsbOutputTrace().row(
                    send(TestFixtures.bytes("golden/rumble-both.hex"), setOf(OutputField.RUMBLE)),
                    0L,
                ),
            )
        assertEquals("out.rumble", rumble.control)
        assertTrue(
            rumble.text,
            rumble.text.contains("byte 1 (flag0) bit 0x02 motors (3 right, 4 left) [P31]"),
        )
        val trigger =
            checkNotNull(
                UsbOutputTrace().row(
                    send(
                        TestFixtures.bytes("golden/r2-resistance.hex"),
                        setOf(OutputField.RIGHT_TRIGGER),
                    ),
                    0L,
                ),
            )
        assertEquals("out.trigger.r2", trigger.control)
        assertTrue(
            trigger.text,
            trigger.text.contains("bytes 11: 00 -> 01, 12: 00 -> 30, 13: 00 -> c0"),
        )
        assertTrue(trigger.text, trigger.text.contains("[P39]"))
    }

    @Test fun theAllOffReportIsTheReleaseRowAndListsNoValueByteFromAZeroShadow() {
        val row =
            checkNotNull(
                UsbOutputTrace().row(
                    send(TestFixtures.allOffGolden, setOf(OutputField.LIGHTBAR), isFinal = true),
                    0L,
                ),
            )
        assertEquals("out.release", row.control)
        assertTrue(row.text, row.text.contains("no value byte changed"))
    }

    @Test fun theTablesNameEveryFlagBitSoNoBitIsEverHidden() {
        for (flagByte in Limits.OUTPUT_FLAG_BYTES) {
            assertEquals("every bit of byte $flagByte is named", 0xff, namedFlagBits(flagByte))
        }
        for (bit in RAW_OUTPUT_BITS) {
            assertTrue(
                "bit 0x%02x also has a named group".format(bit.flagBit),
                OUTPUT_FLAG_GROUPS.none { g ->
                    g.flagByte == bit.flagByte && g.flagBit == bit.flagBit
                },
            )
            assertTrue(
                "value byte ${bit.valueByte} is not a byte a report can hold",
                bit.valueByte in 1 until Limits.USB_OUTPUT_REPORT_BYTES &&
                    bit.valueByte !in Limits.OUTPUT_FLAG_BYTES,
            )
            assertTrue(
                "value byte ${bit.valueByte} collides with a named group's bytes",
                OUTPUT_FLAG_GROUPS.none { g ->
                    g.flagByte == bit.flagByte && bit.valueByte in g.valueOffsets
                },
            )
        }
        // P41 is named, so it is not one of the unknown bits
        assertEquals(
            RAW_OUTPUT_BITS.size - 1,
            UNKNOWN_OUTPUT_BITS.size,
        )
        assertTrue(UNKNOWN_OUTPUT_BITS.all { it.factsRow == null })
    }

    @Test fun aRawSendIsOneRowThatNamesItsBitAndItsTakenBytes() {
        val report = buildRawOutput(39, 0x02, 42, 0x10u)
        val row = checkNotNull(
            UsbOutputTrace().row(
                send(report, emptySet(), raw = OutputRequest.RawBit(39, 0x02, 42, 0x10u)),
                0L,
            ),
        )
        assertEquals("out.raw", row.control)
        for (part in listOf(
            "bytes 42: 00 -> 10",
            "byte 39 (flag2) bit 0x02 [P41]",
            "pad took 63 of 63 bytes",
        )) {
            assertTrue(row.text, row.text.contains(part))
        }
    }

    @Test fun controlIdsFollowTheFields() {
        assertEquals("out.led.player", controlOfFields(setOf(OutputField.PLAYER_LEDS), false))
        assertEquals("out.led.mute", controlOfFields(setOf(OutputField.MUTE_LED), false))
        assertEquals(
            "out.multi",
            controlOfFields(setOf(OutputField.LIGHTBAR, OutputField.PLAYER_LEDS), false),
        )
        assertEquals("out.release", controlOfFields(setOf(OutputField.LIGHTBAR), true))
        assertEquals(
            "the back-to-safe all-off is a release too",
            "out.release",
            controlOfFields(RELEASE_FIELDS, false),
        )
    }

    @Test fun aWrongSizedReportIsRefused() {
        val failed = runCatching { UsbOutputTrace().diff(ByteArray(10)) }.exceptionOrNull()
        assertTrue(failed is IllegalArgumentException)
    }
}
