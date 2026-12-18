package dev.dsprobe.app.route

import android.media.AudioDeviceInfo
import android.view.InputDevice

/** Structured, low-noise view of [AndroidAnswers] for the developer inspector sheet. */
data class GroupedAnswers(
    val deviceName: String,
    val sourceNames: List<String>,
    val presentKeys: List<KeyAnswer>,
    val absentMappedKeys: List<KeyAnswer>,
    val axes: List<AxisAnswer>,
    val sensors: List<SensorAnswer>,
    val vibratorIds: List<Int>?,
    val lights: List<LightAnswer>?,
    val battery: BatteryAnswer?,
    val padAudioIn: List<AudioAnswer>,
    val otherAudioIn: List<AudioAnswer>,
    val padAudioOut: List<AudioAnswer>,
    val otherAudioOut: List<AudioAnswer>,
    val touchPointersSeen: Int,
    val probe: ApiProbe?,
    val mayOfferList: List<MayOffer>,
    val failed: List<String>,
)

private val SOURCE_FLAGS = listOf(
    "GAMEPAD" to InputDevice.SOURCE_GAMEPAD,
    "JOYSTICK" to InputDevice.SOURCE_JOYSTICK,
    "KEYBOARD" to InputDevice.SOURCE_KEYBOARD,
    "MOUSE" to InputDevice.SOURCE_MOUSE,
    "TOUCHPAD" to InputDevice.SOURCE_TOUCHPAD,
    "SENSOR" to InputDevice.SOURCE_SENSOR,
)

private fun isUsbPadAudio(type: Int): Boolean =
    type == AudioDeviceInfo.TYPE_USB_HEADSET || type == AudioDeviceInfo.TYPE_USB_DEVICE

/** Human-readable audio device type label for Android's [AudioDeviceInfo] constants. */
fun audioDeviceTypeName(type: Int): String = when (type) {
    AudioDeviceInfo.TYPE_USB_HEADSET -> "USB_HEADSET"
    AudioDeviceInfo.TYPE_USB_DEVICE -> "USB_DEVICE"
    AudioDeviceInfo.TYPE_BUILTIN_MIC -> "BUILTIN_MIC"
    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "BUILTIN_SPEAKER"
    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "BUILTIN_EARPIECE"
    AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "BLUETOOTH_SCO"
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "BLUETOOTH_A2DP"
    AudioDeviceInfo.TYPE_TELEPHONY -> "TELEPHONY"
    else -> "TYPE_$type"
}

/** Splits raw Android query results so pad-relevant data sits first and phone noise folds away. */
fun groupAnswers(a: AndroidAnswers): GroupedAnswers {
    val sources = SOURCE_FLAGS.filter { (_, flag) -> a.sources and flag == flag }.map { it.first }
    val keys = a.keys.orEmpty()
    val presentKeys = keys.filter { it.present }
    val absentMapped = keys.filter { !it.present && it.button != null }
    val (padIn, otherIn) = a.audioInputs.orEmpty().partition { isUsbPadAudio(it.type) }
    val (padOut, otherOut) = a.audioOutputs.orEmpty().partition { isUsbPadAudio(it.type) }
    return GroupedAnswers(
        deviceName = a.deviceName.ifEmpty { "no answer" },
        sourceNames = sources,
        presentKeys = presentKeys,
        absentMappedKeys = absentMapped,
        axes = a.axes.orEmpty(),
        sensors = a.sensors.orEmpty(),
        vibratorIds = a.vibratorIds,
        lights = a.lights,
        battery = a.battery,
        padAudioIn = padIn,
        otherAudioIn = otherIn,
        padAudioOut = padOut,
        otherAudioOut = otherOut,
        touchPointersSeen = a.touchPointersSeen,
        probe = a.probe,
        mayOfferList = mayOffer(a),
        failed = a.failed,
    )
}
