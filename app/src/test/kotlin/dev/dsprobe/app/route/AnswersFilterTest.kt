package dev.dsprobe.app.route

import android.media.AudioDeviceInfo
import android.view.InputDevice
import dev.dsprobe.pad.Button
import org.junit.Assert.assertEquals
import org.junit.Test

class AnswersFilterTest {
    @Test fun groupAnswersSplitsPresentKeysAndPadAudioFromPhoneNoise() {
        val raw = AndroidAnswers(
            keys = listOf(
                KeyAnswer(96, "KEYCODE_BUTTON_A", Button.CROSS, present = true),
                KeyAnswer(100, "KEYCODE_BUTTON_Y", Button.TRIANGLE, present = false),
            ),
            axes = emptyList(),
            sources = InputDevice.SOURCE_GAMEPAD or InputDevice.SOURCE_JOYSTICK,
            sensors = emptyList(),
            vibratorIds = listOf(0, 1),
            lights = emptyList(),
            battery = null,
            audioInputs = listOf(
                AudioAnswer(AudioDeviceInfo.TYPE_USB_HEADSET, listOf(2)),
                AudioAnswer(AudioDeviceInfo.TYPE_BUILTIN_MIC, listOf(1)),
            ),
            audioOutputs = listOf(
                AudioAnswer(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, listOf(2)),
            ),
            touchPointersSeen = 1,
            failed = emptyList(),
            deviceName = "DualSense Wireless Controller",
        )
        val grouped = groupAnswers(raw)
        assertEquals(listOf("GAMEPAD", "JOYSTICK"), grouped.sourceNames)
        assertEquals(1, grouped.presentKeys.size)
        assertEquals(1, grouped.absentMappedKeys.size)
        assertEquals(1, grouped.padAudioIn.size)
        assertEquals(1, grouped.otherAudioIn.size)
        assertEquals(0, grouped.padAudioOut.size)
        assertEquals(1, grouped.otherAudioOut.size)
        assertEquals("USB_HEADSET", audioDeviceTypeName(AudioDeviceInfo.TYPE_USB_HEADSET))
    }
}
