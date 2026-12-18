package dev.dsprobe.app.audio

import dev.dsprobe.app.live.Frame
import dev.dsprobe.app.live.PadState
import dev.dsprobe.app.live.TouchPoint
import dev.dsprobe.pad.Button
import dev.dsprobe.pad.Dpad
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class SoundSynthTest {
    @Test fun everySoundEffectSynthesizesNonSilentBoundedPcm() {
        for (effect in SoundEffect.entries) {
            val samples = synthesizeEffect(effect)
            assertTrue("$effect empty", samples.isNotEmpty())
            val peak = samples.maxOf { abs(it.toInt()) }
            assertTrue("$effect silent (peak $peak)", peak > 500)
            assertTrue("$effect clipped (peak $peak)", peak <= Short.MAX_VALUE)
        }
    }

    @Test fun wavHeaderMatchesSamplePayloadLength() {
        val samples = synthesizeEffect(SoundEffect.UI_TAP)
        val wav = encodeWav(samples)
        assertEquals(44 + samples.size * 2, wav.size)
        assertEquals("RIFF", String(wav, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(wav, 8, 4, Charsets.US_ASCII))
        assertEquals("data", String(wav, 36, 4, Charsets.US_ASCII))
    }

    @Test fun cooldownBlocksRapidRepeatsAndReopensAfterWindow() {
        var now = 1_000L
        val guard = SfxCooldown { now }
        assertTrue(guard.allow(SoundEffect.BUTTON_DOWN))
        now += 10L
        assertFalse(guard.allow(SoundEffect.BUTTON_DOWN))
        now += SoundEffect.BUTTON_DOWN.cooldownMs
        assertTrue(guard.allow(SoundEffect.BUTTON_DOWN))
    }

    @Test fun padDetectorEmitsCuesForButtonsDpadTriggerStickAndTouch() {
        val detector = PadSfxDetector()
        val press =
            Frame(PadState.EMPTY.copy(held = setOf(Button.CROSS)), setOf(Button.CROSS), emptySet())
        assertEquals(listOf(SoundEffect.BUTTON_DOWN), detector.step(press).map { it.effect })

        val release = Frame(PadState.EMPTY, emptySet(), emptySet())
        assertEquals(listOf(SoundEffect.BUTTON_UP), detector.step(release).map { it.effect })

        val dpad = Frame(PadState.EMPTY.copy(dpad = Dpad.N), emptySet(), setOf(Dpad.N))
        assertEquals(listOf(SoundEffect.DPAD_TICK), detector.step(dpad).map { it.effect })

        val trigHigh = Frame(PadState.EMPTY.copy(r2 = 0.99f), emptySet(), emptySet())
        assertEquals(listOf(SoundEffect.TRIGGER_PEAK), detector.step(trigHigh).map { it.effect })
        // stays quiet while still held near full
        assertTrue(detector.step(trigHigh).isEmpty())

        val rim = Frame(PadState.EMPTY.copy(leftX = 1f), emptySet(), emptySet())
        assertEquals(listOf(SoundEffect.STICK_RIM), detector.step(rim).map { it.effect })

        val twoTouches = Frame(
            PadState.EMPTY.copy(
                touches = listOf(
                    TouchPoint(0, 0.2f, 0.2f, false),
                    TouchPoint(1, 0.8f, 0.8f, false),
                ),
            ),
            emptySet(),
            emptySet(),
        )
        val touchCues = detector.step(twoTouches)
        assertEquals(listOf(SoundEffect.TOUCH_TAP), touchCues.map { it.effect })
        assertTrue(touchCues.single().rate > 1f)
    }
}
