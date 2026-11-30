package dev.dsprobe.app.route

import dev.dsprobe.pad.Limits

/** What one wait on the input endpoint gave. */
sealed interface ReadResult {
    data object Timeout : ReadResult
    class Report(val bytes: ByteArray) : ReadResult
    data class Failed(val detail: String) : ReadResult
}

/**
 * What the route needs from an open claim of the HID interface. The Android side is
 * [AndroidUsbLink];
 * tests fake it so the release order and the reader can run on the JVM.
 */
interface UsbLink {
    /** Waits up to [timeoutMs] for one input report. */
    fun readReport(timeoutMs: Int): ReadResult

    /** Bytes the pad took of the report, or `bulkTransfer`'s negative code. */
    fun writeReport(report: ByteArray): Int

    /** One HID feature report (GET_REPORT), or null when the pad did not answer. */
    fun readFeature(reportId: Int, length: Int): ByteArray?

    /**
     * Gives back every interface this link claimed and drops its pending request. May throw
     * Android's own errors.
     */
    fun releaseInterfaces()

    /**
     * Claims one audio interface and selects its alt setting (P2), so isochronous packets can
     * stream; the returned fd is the usbfs one native calls ride on (P7). Null when the pad or
     * the system refused the claim.
     */
    fun claimAudio(interfaceId: Int, altSetting: Int): Int?

    /** P64: back to alt 0, then release the audio interface the claim above took. */
    fun releaseAudio(interfaceId: Int)

    fun close()
}

/**
 * The one text for a send's byte count: how much of the [reportBytes]-byte report the pad took, or
 * `bulkTransfer`'s code when it took none of it. Every row, log line and failure report in the
 * Direct USB output path uses this and nothing else.
 */
fun takenText(takenBytes: Int, reportBytes: Int): String {
    require(reportBytes in 1..Limits.USB_OUTPUT_REPORT_BYTES) { "report is $reportBytes bytes" }
    return if (takenBytes == reportBytes) {
        "pad took $takenBytes of $reportBytes bytes"
    } else {
        "NOT taken (bulkTransfer $takenBytes)"
    }
}

/** One endpoint as the layout check needs it. */
data class EndpointDesc(val address: Int, val isInterrupt: Boolean, val maxPacketBytes: Int)

/** Null when interface 3 is the HID layout we expect (P2); else what differs, for the screen. */
fun checkHidLayout(isHidClass: Boolean, endpoints: List<EndpointDesc>): String? {
    if (!isHidClass) return "interface ${Limits.USB_HID_INTERFACE_ID} is not HID class"
    for (address in listOf(
        Limits.USB_HID_IN_ENDPOINT_ADDRESS,
        Limits.USB_HID_OUT_ENDPOINT_ADDRESS,
    )) {
        val ep =
            endpoints.firstOrNull { it.address == address }
                ?: return "no endpoint 0x%02x".format(address)
        if (!ep.isInterrupt) return "endpoint 0x%02x is not interrupt".format(address)
        if (ep.maxPacketBytes != Limits.USB_HID_ENDPOINT_PACKET_BYTES) {
            return "endpoint 0x%02x packet is ${ep.maxPacketBytes} bytes".format(address)
        }
    }
    return null
}
