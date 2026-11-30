package dev.dsprobe.app.route

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.hardware.usb.UsbRequest
import dev.dsprobe.app.AppLimits
import dev.dsprobe.pad.Limits
import java.nio.ByteBuffer
import java.util.concurrent.TimeoutException

private const val OPEN_FAILED_NO_ERRNO = -1 // the Java API gives no errno

// HID GET_REPORT for a feature report: class request, device to host, to the interface
private const val HID_GET_REPORT_REQUEST_TYPE = 0xA1
private const val HID_GET_REPORT_REQUEST = 0x01
private const val HID_FEATURE_REPORT_VALUE = 0x0300

/**
 * A claim of interface 3: one queued [UsbRequest] reads input, [UsbDeviceConnection.bulkTransfer]
 * writes output (P7). Audio tests claim the streaming interfaces through [claimAudio] instead -
 * isochronous packets do not fit this class's queued request or bulk transfer.
 */
class AndroidUsbLink(
    private val connection: UsbDeviceConnection,
    private val device: UsbDevice,
    private val log: (String) -> Unit,
    hid: UsbInterface,
    private val request: UsbRequest,
    private val outEndpoint: UsbEndpoint,
) : UsbLink {
    private val buffer = ByteBuffer.allocate(Limits.USB_INPUT_REPORT_BYTES)
    private var queued = false
    private val claimed = ArrayList<UsbInterface>()

    // the audio claims by interface id, so a route release mid-run can give them back too (P64)
    private val audioClaims = HashMap<Int, UsbInterface>()

    init {
        claimed.add(hid)
    }

    override fun readReport(timeoutMs: Int): ReadResult {
        if (!queued) {
            buffer.clear()
            if (!request.queue(buffer)) return ReadResult.Failed("queue refused")
            queued = true
        }
        val done = try {
            connection.requestWait(timeoutMs.toLong())
        } catch (expected: TimeoutException) {
            return ReadResult.Timeout // the request stays queued; the next wait picks it up
        }
        queued = false
        if (done !== request) {
            val why = if (done == null) "gave no request" else "returned another request"
            return ReadResult.Failed("requestWait $why")
        }
        // dequeue leaves the position at the bytes transferred
        return ReadResult.Report(buffer.array().copyOf(buffer.position()))
    }

    // P7: bulkTransfer's return is the byte count, or its negative error code
    override fun writeReport(report: ByteArray): Int {
        check(report.size == Limits.USB_OUTPUT_REPORT_BYTES) {
            "output report is ${report.size} bytes"
        }
        return connection.bulkTransfer(
            outEndpoint,
            report,
            report.size,
            AppLimits.OUTPUT_WRITE_TIMEOUT_MS,
        )
    }

    override fun readFeature(reportId: Int, length: Int): ByteArray? {
        val buffer = ByteArray(length)
        val got = connection.controlTransfer(
            HID_GET_REPORT_REQUEST_TYPE,
            HID_GET_REPORT_REQUEST,
            HID_FEATURE_REPORT_VALUE or reportId,
            Limits.USB_HID_INTERFACE_ID,
            buffer,
            length,
            AppLimits.FEATURE_READ_TIMEOUT_MS,
        )
        return if (got > 0) buffer.copyOf(got) else null
    }

    // alt 1 carries the streaming endpoints (P2); claim first, then select the alt setting, so
    // the pad sees the interface held before its endpoints change. Android selects the alt by the
    // interface object's own alternateSetting attribute, so the lookup above must have it right.
    override fun claimAudio(interfaceId: Int, altSetting: Int): Int? {
        if (audioClaims.containsKey(interfaceId)) return null
        val iface = findInterface(device, interfaceId, altSetting) ?: return null
        if (!connection.claimInterface(iface, true)) return null
        if (!connection.setInterface(iface)) {
            // undo the claim, newest first, so a refused alt leaves nothing held
            boundary("release refused alt", log) { connection.releaseInterface(iface) }
            return null
        }
        audioClaims[interfaceId] = iface
        claimed.add(iface)
        return connection.fileDescriptor
    }

    override fun releaseAudio(interfaceId: Int) {
        val iface = audioClaims.remove(interfaceId) ?: return
        // P64: alt 0 first, then release; the alt 0 entry is its own interface object
        val alt0 = findInterface(device, interfaceId, 0)
        if (alt0 != null && alt0 !== iface) {
            boundary("audio alt 0", log) { connection.setInterface(alt0) }
        }
        boundary("audio release", log) { connection.releaseInterface(iface) }
        claimed.remove(iface)
    }

    override fun releaseInterfaces() {
        request.cancel()
        request.close()
        for (iface in claimed) connection.releaseInterface(iface)
        claimed.clear()
        // a route release mid-audio-run hands the audio claims back too, P64-style
        for (iface in audioClaims.values) connection.releaseInterface(iface)
        audioClaims.clear()
    }

    override fun close() = connection.close()
}

class OpenOutcome(val result: OpenResult, val link: UsbLink?)

private fun describe(iface: UsbInterface): List<EndpointDesc> = (0 until iface.endpointCount).map {
    val ep = iface.getEndpoint(it)
    EndpointDesc(ep.address, ep.type == UsbConstants.USB_ENDPOINT_XFER_INT, ep.maxPacketSize)
}

// P2: interfaces 1 and 2 come as ids with alt settings, so look the pair up, not a position
private fun findInterface(device: UsbDevice, interfaceId: Int, altSetting: Int): UsbInterface? =
    (0 until device.interfaceCount)
        .map { device.getInterface(it) }
        .firstOrNull { it.id == interfaceId && it.alternateSetting == altSetting }

private fun findHid(device: UsbDevice): UsbInterface? = findInterface(
    device,
    Limits.USB_HID_INTERFACE_ID,
    0,
)

private fun endpointAt(iface: UsbInterface, address: Int): UsbEndpoint = checkNotNull(
    (0 until iface.endpointCount).map { iface.getEndpoint(it) }.firstOrNull {
        it.address ==
            address
    },
) { "no endpoint $address" }

/**
 * Checks permission and layout, opens the device, claims interface 3 (P4). Nothing is claimed
 * unless the layout matches.
 */
fun claimHidInterface(manager: UsbManager, device: UsbDevice, log: (String) -> Unit): OpenOutcome {
    if (!manager.hasPermission(device)) return OpenOutcome(OpenResult.NoPermission, null)
    val hid =
        findHid(device)
            ?: return OpenOutcome(
                OpenResult.WrongLayout("no interface ${Limits.USB_HID_INTERFACE_ID}"),
                null,
            )
    checkHidLayout(hid.interfaceClass == UsbConstants.USB_CLASS_HID, describe(hid))?.let {
        return OpenOutcome(OpenResult.WrongLayout(it), null)
    }
    val connection =
        manager.openDevice(device)
            ?: return OpenOutcome(OpenResult.ClaimFailed(OPEN_FAILED_NO_ERRNO), null)
    if (!connection.claimInterface(hid, true)) {
        boundary("close after refused claim", log) { connection.close() }
        return OpenOutcome(OpenResult.ClaimFailed(OPEN_FAILED_NO_ERRNO), null)
    }
    return linkOn(connection, device, hid, log)?.let { OpenOutcome(OpenResult.Opened, it) }
        ?: OpenOutcome(OpenResult.ClaimFailed(OPEN_FAILED_NO_ERRNO), null)
}

/** The link over a claimed interface, or null with the claim and the open undone. */
private fun linkOn(
    connection: UsbDeviceConnection,
    device: UsbDevice,
    hid: UsbInterface,
    log: (String) -> Unit,
): AndroidUsbLink? {
    val request = UsbRequest()
    if (request.initialize(connection, endpointAt(hid, Limits.USB_HID_IN_ENDPOINT_ADDRESS))) {
        val out = endpointAt(hid, Limits.USB_HID_OUT_ENDPOINT_ADDRESS)
        return AndroidUsbLink(connection, device, log, hid, request, out)
    }
    // undo the claim and the open, newest first
    boundary("release after refused request", log) { connection.releaseInterface(hid) }
    boundary("close after refused request", log) { connection.close() }
    return null
}
