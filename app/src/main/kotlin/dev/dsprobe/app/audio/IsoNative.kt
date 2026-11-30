package dev.dsprobe.app.audio

import dev.dsprobe.pad.Limits

// P2: bit 7 of an endpoint address says which way it streams
private const val ENDPOINT_DIRECTION_BIT = 0x80

/**
 * The usbfs iso loop in iso.c. One live call at a time (DirectAudio's worker is the only caller).
 */
object IsoNative {
    init {
        System.loadLibrary("dsprobe_iso")
    }

    /**
     * Streams [pcm] to the OUT endpoint once. Returns the packets that came back clean, or a
     * negative errno.
     */
    external fun isoOutStart(fd: Int, endpoint: Int, pcm: ShortArray): Int

    /**
     * Records up to [out]'s whole size from the IN endpoint. Returns the packets that came back
     * clean (the rest of [out] stays zeroed), or a negative errno.
     */
    external fun isoInRecord(fd: Int, endpoint: Int, out: ShortArray): Int

    /**
     * release()'s break into a running call: seen on the loop's next pass, never later than one
     * poll interval, so every join after it is bounded.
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
fun checkIsoCall(fd: Int, port: IsoPort, sampleCount: Int) {
    require(fd > 0) { "usb fd $fd" }
    val packetSamples = port.samplesPerPacket()
    require(sampleCount > 0) { "no samples" }
    require(sampleCount % packetSamples == 0) { "$sampleCount samples is not whole packets" }
    val packetCount = sampleCount / packetSamples
    require(packetCount <= Limits.AUDIO_TEST_DURATION_MS_MAX) {
        "a run of $packetCount packets is over the ${Limits.AUDIO_TEST_DURATION_MS_MAX} ms cap"
    }
}
