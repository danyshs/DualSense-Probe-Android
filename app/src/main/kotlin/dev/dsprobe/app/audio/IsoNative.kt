package dev.dsprobe.app.audio

import dev.dsprobe.pad.Limits

// P2: bit 7 of an endpoint address says which way it streams
private const val ENDPOINT_DIRECTION_BIT = 0x80

/** How many runs may be live at once: the solo one, plus full duplex's second stream. */
const val ISO_SLOTS = 2

/** The slot every solo run uses; full duplex's IN worker shares it. */
const val ISO_SLOT_SOLO = 0

/** Full duplex's OUT worker gets its own stop flag, so stopping one never stops the other. */
const val ISO_SLOT_DUPLEX_OUT = 1

/**
 * The usbfs iso loop in iso.c. One live call per slot: solo runs own [ISO_SLOT_SOLO], and the
 * raw full-duplex card runs its OUT worker on [ISO_SLOT_DUPLEX_OUT] beside it. Only the native
 * calls live in the object, so JVM tests can read the slot constants without loading the library.
 */
object IsoNative {
    init {
        System.loadLibrary("dsprobe_iso")
    }

    /**
     * Streams [pcm] to the OUT endpoint once on [slot]. Returns the packets that came back clean,
     * or a negative errno.
     */
    external fun isoOutStart(fd: Int, endpoint: Int, pcm: ShortArray, slot: Int): Int

    /**
     * Records up to [out]'s whole size from the IN endpoint on [slot]. Returns the packets that
     * came back clean (the rest of [out] stays zeroed), or a negative errno.
     */
    external fun isoInRecord(fd: Int, endpoint: Int, out: ShortArray, slot: Int): Int

    /**
     * release()'s break into every running call: seen on each loop's next pass, never later than
     * one poll interval, so every join after it is bounded.
     */
    external fun isoStop()
}

/**
 * One iso endpoint exactly as Direct USB claims it (P2, P3): the claim and alt setting, the
 * endpoint address, and how many channels one packet carries. The one home of this data; the
 * cards and the checks below read it and add nothing.
 */
data class IsoPort(
    val interfaceId: Int,
    val altSetting: Int,
    val endpointAddress: Int,
    val isIn: Boolean,
    val channelCount: Int,
) {
    init {
        check(interfaceId > 0 && altSetting >= 0) { "interface $interfaceId alt $altSetting" }
        // P2: bit 7 of the address says which way an endpoint streams
        val streamsIn = endpointAddress and ENDPOINT_DIRECTION_BIT != 0
        check(
            streamsIn == isIn,
        ) { "endpoint 0x%02x cannot stream %s".format(endpointAddress, if (isIn) "in" else "out") }
        check(channelCount in 1..Limits.AUDIO_OUT_CHANNELS) { "channels $channelCount" }
    }

    /** P3: a packet is one millisecond of 48 kHz across this port's channels. */
    fun samplesPerPacket(): Int = Limits.AUDIO_FRAMES_PER_PACKET * channelCount
}

/** P2, P3: interface 1 alt 1 streams the 4-channel OUT path on 0x01, 384 bytes a packet. */
val ISO_OUT_PORT = IsoPort(
    interfaceId = 1,
    altSetting = 1,
    endpointAddress = 0x01,
    isIn = false,
    channelCount = Limits.AUDIO_OUT_CHANNELS,
)

/** P2, P3: interface 2 alt 1 streams the 2-channel IN path on 0x82, 192 bytes a packet (P62). */
val ISO_IN_PORT = IsoPort(
    interfaceId = 2,
    altSetting = 1,
    endpointAddress = 0x82,
    isIn = true,
    channelCount = 2,
)

/** [ISO_OUT_PORT] plays for speaker, headphones and haptics; [ISO_IN_PORT] records the mic. */
fun portOf(kind: DirectAudioKind): IsoPort =
    if (kind == DirectAudioKind.MIC) ISO_IN_PORT else ISO_OUT_PORT

/**
 * Checked before every native call, so no bad argument ever reaches usbfs. One packet per
 * millisecond (P3) is why the packet count is also the run's milliseconds and the duration's cap
 * applies to it.
 */
fun checkIsoCall(fd: Int, port: IsoPort, sampleCount: Int, slot: Int) {
    require(fd > 0) { "usb fd $fd" }
    require(slot in 0 until ISO_SLOTS) { "slot $slot" }
    val packetSamples = port.samplesPerPacket()
    require(sampleCount > 0) { "no samples" }
    require(sampleCount % packetSamples == 0) { "$sampleCount samples is not whole packets" }
    val packetCount = sampleCount / packetSamples
    require(packetCount <= Limits.AUDIO_TEST_DURATION_MS_MAX) {
        "a run of $packetCount packets is over the ${Limits.AUDIO_TEST_DURATION_MS_MAX} ms cap"
    }
}
