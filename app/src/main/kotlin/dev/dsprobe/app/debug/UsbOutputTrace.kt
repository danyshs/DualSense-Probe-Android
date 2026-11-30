package dev.dsprobe.app.debug

import dev.dsprobe.app.route.OutputRequest
import dev.dsprobe.app.route.Route
import dev.dsprobe.app.route.takenText
import dev.dsprobe.pad.Limits
import dev.dsprobe.pad.OutputField
import dev.dsprobe.pad.RELEASE_FIELDS
import dev.dsprobe.pad.u8

/**
 * One group of an output report: its valid-flag bit, the value bytes that bit enables, and the
 * FACTS row.
 */
data class FlagGroup(
    val flagByte: Int,
    val flagBit: Int,
    val label: String,
    val valueOffsets: List<Int>,
    val factsRow: String,
)

private const val FLAG0_BYTE = 1
private const val FLAG1_BYTE = 2
private const val FLAG2_BYTE = 39
private const val REPORT_ID_OUTPUT = 0x02
private const val RIGHT_TRIGGER_FIRST = 11
private const val LEFT_TRIGGER_FIRST = 22

private fun trigger(first: Int) = (first until first + Limits.TRIGGER_EFFECT_BYTES_MAX).toList()

/**
 * The valid-flag bits the app uses (P30-P43) and the bytes each one enables. Data, not code: the
 * trace and its test read the same table.
 */
val OUTPUT_FLAG_GROUPS: List<FlagGroup> = listOf(
    FlagGroup(FLAG0_BYTE, 0x01, "compatible vibration", emptyList(), "P31"),
    FlagGroup(FLAG0_BYTE, 0x02, "motors (3 right, 4 left)", listOf(3, 4), "P31"),
    FlagGroup(FLAG0_BYTE, 0x04, "right trigger effect", trigger(RIGHT_TRIGGER_FIRST), "P39"),
    FlagGroup(FLAG0_BYTE, 0x08, "left trigger effect", trigger(LEFT_TRIGGER_FIRST), "P39"),
    FlagGroup(FLAG0_BYTE, 0x10, "headphone volume", listOf(5), "P33"),
    FlagGroup(FLAG0_BYTE, 0x20, "speaker volume", listOf(6), "P34"),
    FlagGroup(FLAG0_BYTE, 0x40, "mic volume", listOf(7), "P35"),
    FlagGroup(FLAG0_BYTE, 0x80, "audio path", listOf(8), "P36"),
    FlagGroup(FLAG1_BYTE, 0x01, "mute LED", listOf(9), "P37"),
    FlagGroup(FLAG1_BYTE, 0x02, "power save (mic mute)", listOf(10), "P38"),
    FlagGroup(FLAG1_BYTE, 0x04, "lightbar (45 red, 46 green, 47 blue)", listOf(45, 46, 47), "P43"),
    FlagGroup(FLAG1_BYTE, 0x10, "player LEDs", listOf(44), "P42"),
    FlagGroup(FLAG1_BYTE, 0x80, "speaker preamp gain", listOf(38), "P40"),
    FlagGroup(FLAG2_BYTE, 0x04, "vibration v2", emptyList(), "P31"),
)

/**
 * One valid-flag bit no named group covers (P41, and the unknown ones): where its one value byte
 * sits, and the FACTS row when one exists (null: unknown, one shared card). Data, not code: the
 * raw cards, the route and the tests read the same table.
 */
data class RawOutputBit(
    val id: String,
    val flagByte: Int,
    val flagBit: Int,
    val valueByte: Int,
    val factsRow: String?,
) {
    /** "byte 39 (flag2) bit 0x08" — the one way a raw bit is named in text. */
    val label: String
        get() = "byte $flagByte (${FLAG_BYTE_NAMES.getValue(flagByte)}) bit 0x%02x".format(flagBit)
}

/*
 * The value bytes of the null-row bits are UI choices, not FACTS claims: FACTS names no value byte
 * for them, and each entry picks one no named group uses.
 */
val RAW_OUTPUT_BITS: List<RawOutputBit> = listOf(
    RawOutputBit("flag1.08", FLAG1_BYTE, 0x08, 33, null),
    RawOutputBit("flag1.20", FLAG1_BYTE, 0x20, 34, null),
    RawOutputBit("flag1.40", FLAG1_BYTE, 0x40, 40, null),
    // P41: FACTS names byte 42 as the lightbar setup
    RawOutputBit("flag2.01", FLAG2_BYTE, 0x01, 41, null),
    RawOutputBit("flag2.02", FLAG2_BYTE, 0x02, 42, "P41"),
    RawOutputBit("flag2.08", FLAG2_BYTE, 0x08, 43, null),
    RawOutputBit("flag2.10", FLAG2_BYTE, 0x10, 48, null),
    RawOutputBit("flag2.20", FLAG2_BYTE, 0x20, 49, null),
    RawOutputBit("flag2.40", FLAG2_BYTE, 0x40, 50, null),
    RawOutputBit("flag2.80", FLAG2_BYTE, 0x80, 51, null),
)

/** The raw bits with no FACTS row: the shared Unknown output bits card lists these. */
val UNKNOWN_OUTPUT_BITS: List<RawOutputBit> = RAW_OUTPUT_BITS.filter { it.factsRow == null }

/** The [RawOutputBit] at [flagByte]/[flagBit], or null when the app names no such bit. */
fun rawOutputBitOf(flagByte: Int, flagBit: Int): RawOutputBit? =
    RAW_OUTPUT_BITS.firstOrNull { it.flagByte == flagByte && it.flagBit == flagBit }

/**
 * Every bit of [flagByte] the tables name. The completeness test fails the build on any bit
 * neither [OUTPUT_FLAG_GROUPS] nor [RAW_OUTPUT_BITS] covers, so no flag bit can be hidden.
 */
fun namedFlagBits(flagByte: Int): Int {
    val groups = OUTPUT_FLAG_GROUPS
        .filter { it.flagByte == flagByte }
        .fold(0) { acc, g -> acc or g.flagBit }
    val raw = RAW_OUTPUT_BITS
        .filter { it.flagByte == flagByte }
        .fold(0) { acc, b -> acc or b.flagBit }
    return groups or raw
}

private val FLAG_BYTE_NAMES = mapOf(
    FLAG0_BYTE to "flag0",
    FLAG1_BYTE to "flag1",
    FLAG2_BYTE to "flag2",
)

/** [offset] went from [old] to [new]. */
data class ByteChange(val offset: Int, val old: Int, val new: Int)

private fun isSet(group: FlagGroup, report: ByteArray): Boolean =
    report.u8(group.flagByte) and group.flagBit != 0

private fun checkReport(report: ByteArray) {
    require(report.size == Limits.USB_OUTPUT_REPORT_BYTES) {
        "output report is ${report.size} bytes"
    }
    require(report.u8(0) == REPORT_ID_OUTPUT) { "output report id" }
}

/**
 * Valid-flag bits set in [report] that no group names: they would be a byte the table cannot
 * explain.
 */
fun unknownFlagBits(report: ByteArray): List<String> {
    checkReport(report)
    val out = ArrayList<String>()
    for ((byteIndex, name) in FLAG_BYTE_NAMES) {
        val unknown = report.u8(byteIndex) and namedFlagBits(byteIndex).inv()
        if (unknown != 0) out.add("$name byte $byteIndex bits 0x%02x".format(unknown))
    }
    return out
}

/** What the pad was last told, byte by byte, so each send can name exactly what it changed. */
class UsbOutputTrace {
    private val shadow = ByteArray(Limits.USB_OUTPUT_REPORT_BYTES)

    /** Every value byte of every enabled group that differs from what was last sent. */
    fun diff(report: ByteArray): List<ByteChange> {
        checkReport(report)
        val changes = ArrayList<ByteChange>()
        for (group in OUTPUT_FLAG_GROUPS) {
            if (!isSet(group, report)) continue
            for (offset in group.valueOffsets) {
                if (report.u8(offset) != shadow.u8(offset)) {
                    changes.add(ByteChange(offset, shadow.u8(offset), report.u8(offset)))
                }
            }
        }
        for (bit in RAW_OUTPUT_BITS) {
            if (report.u8(bit.flagByte) and bit.flagBit == 0) continue
            if (report.u8(bit.valueByte) != shadow.u8(bit.valueByte)) {
                changes.add(
                    ByteChange(bit.valueByte, shadow.u8(bit.valueByte), report.u8(bit.valueByte)),
                )
            }
        }
        check(changes.size <= Limits.USB_OUTPUT_REPORT_BYTES) { "more changes than bytes" }
        return changes
    }

    /** The pad took [report]: its enabled bytes are now what the pad holds. */
    fun commit(report: ByteArray) {
        checkReport(report)
        for (group in OUTPUT_FLAG_GROUPS) {
            if (isSet(group, report)) {
                for (offset in group.valueOffsets) {
                    shadow[offset] =
                        report[offset]
                }
            }
        }
        for (bit in RAW_OUTPUT_BITS) {
            if (report.u8(bit.flagByte) and bit.flagBit != 0) {
                shadow[bit.valueByte] = report[bit.valueByte]
            }
        }
    }

    /**
     * The row for one send, or null for a refresh that changes nothing (a resend every half second
     * would bury the list). A report the pad did not take leaves the shadow alone.
     */
    fun row(send: UsbSend, timeMs: Long): TraceRow? {
        val changes = diff(send.report)
        // only the whole report taken moves the shadow; the byte-count text stays in takenText
        if (send.takenBytes == send.report.size) commit(send.report)
        if (send.isResend && changes.isEmpty()) return null
        val control = if (send.raw != null) {
            "out.raw"
        } else {
            controlOfFields(send.fields, send.isFinal)
        }
        val taken = takenText(send.takenBytes, send.report.size)
        val detail =
            "request ${send.request}  fields ${send.fields.joinToString(
                "+",
            )}  report 0x02 ${changesText(changes)}  " +
                "flags ${flagsText(send.report)}  $taken"
        val location = "report 0x02 · ${changesText(
            changes,
        )} · flags ${flagsText(send.report)} · $taken"
        return TraceRow(
            timeMs,
            Route.DIRECT_USB,
            control,
            traceLine(control, Route.DIRECT_USB, detail),
            "$control  ${send.request}",
            location,
        )
    }
}

/** One output send as the writer saw it: [takenBytes] is what `bulkTransfer` returned. */
class UsbSend(
    val report: ByteArray,
    val fields: Set<OutputField>,
    val request: String,
    val takenBytes: Int,
    val isFinal: Boolean,
    val isResend: Boolean,
    val raw: OutputRequest.RawBit? = null,
)

private fun changesText(changes: List<ByteChange>): String = if (changes.isEmpty()) {
    "no value byte changed"
} else {
    "bytes " +
        changes.joinToString(", ") { "%d: %02x -> %02x".format(it.offset, it.old, it.new) }
}

private fun flagsText(report: ByteArray): String {
    val parts = OUTPUT_FLAG_GROUPS.filter { isSet(it, report) }.map {
        "byte ${it.flagByte} (${FLAG_BYTE_NAMES.getValue(
            it.flagByte,
        )}) bit 0x%02x ${it.label} [${it.factsRow}]".format(it.flagBit)
    }
    // a raw bit names itself the same way so its row says which bit went out
    val raw = RAW_OUTPUT_BITS.filter { report.u8(it.flagByte) and it.flagBit != 0 }.map {
        "${it.label} [${it.factsRow ?: "no FACTS row"}]"
    }
    val unknown = unknownFlagBits(report)
    return (parts + raw + unknown.map { "UNKNOWN $it" }).joinToString("; ").ifEmpty { "none" }
}

/**
 * The control ID a send belongs to: the one field, "out.release" for the all-off report, else
 * "out.multi".
 */
fun controlOfFields(fields: Set<OutputField>, isFinal: Boolean): String {
    if (isFinal || fields == RELEASE_FIELDS) return "out.release"
    if (fields.size != 1) return "out.multi"
    return when (fields.single()) {
        OutputField.RUMBLE, OutputField.RUMBLE_BOTH_MODES -> "out.rumble"
        OutputField.RIGHT_TRIGGER -> "out.trigger.r2"
        OutputField.LEFT_TRIGGER -> "out.trigger.l2"
        OutputField.LIGHTBAR -> "out.lightbar"
        OutputField.PLAYER_LEDS -> "out.led.player"
        OutputField.MUTE_LED -> "out.led.mute"
        OutputField.AUDIO_ROUTE -> "out.audio.route"
        OutputField.MIC_VOLUME -> "out.audio.mic"
    }
}
