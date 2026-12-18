package dev.dsprobe.app.audio

import dev.dsprobe.app.live.Frame
import dev.dsprobe.pad.Button
import dev.dsprobe.pad.Dpad
import java.io.ByteArrayOutputStream
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin

const val SFX_SAMPLE_RATE_HZ = 22_050

private const val TWO_PI = 2.0 * PI
private const val WAV_HEADER_BYTES = 44
private const val WAV_FMT_CHUNK_SIZE = 16
private const val WAV_AUDIO_FORMAT_PCM = 1
private const val WAV_CHANNELS_MONO = 1
private const val WAV_BITS_PER_SAMPLE = 16
private const val MS_PER_SECOND = 1_000.0
private const val BYTE_MASK = 0xff
private const val SHIFT_8 = 8
private const val SHIFT_16 = 16
private const val SHIFT_24 = 24
private const val MAX_SAMPLE_DOUBLE = Short.MAX_VALUE.toDouble()
private const val MIN_SAMPLE_DOUBLE = Short.MIN_VALUE.toDouble()

private const val ATTACK_DEFAULT_MS = 2.0
private const val HARMONIC_WEIGHT = 0.25
private const val CHIME_HARMONIC_WEIGHT = 0.20

private const val COOLDOWN_BUTTON_MS = 28L
private const val COOLDOWN_RELEASE_MS = 40L
private const val COOLDOWN_DPAD_MS = 45L
private const val COOLDOWN_STICK_RIM_MS = 160L
private const val COOLDOWN_TRIGGER_MS = 180L
private const val COOLDOWN_TOUCH_MS = 80L
private const val COOLDOWN_UI_MS = 35L
private const val COOLDOWN_OUTPUT_MS = 70L
private const val COOLDOWN_DISCOVERY_MS = 200L
private const val COOLDOWN_COMPLETE_MS = 350L
private const val COOLDOWN_VERDICT_MS = 120L
private const val COOLDOWN_ROUTE_MS = 250L

private const val TRIGGER_PEAK_ON = 0.96f
private const val TRIGGER_PEAK_RESET = 0.85f
private const val STICK_RIM_ON = 0.95f
private const val STICK_RIM_RESET = 0.80f
private const val SECOND_FINGER_RATE = 1.26f
private const val RELEASE_VOLUME = 0.35f
private const val SOFT_VOLUME = 0.65f

// Pentatonic pitch multipliers so pressing across buttons sounds musical without clashing.
private const val RATE_CROSS = 1.00f
private const val RATE_CIRCLE = 1.122f
private const val RATE_SQUARE = 1.260f
private const val RATE_TRIANGLE = 1.498f
private const val RATE_SHOULDER_L = 0.891f
private const val RATE_SHOULDER_R = 0.944f
private const val RATE_TRIGGER_CLICK = 0.841f
private const val RATE_STICK_CLICK = 0.794f
private const val RATE_SYSTEM = 1.189f
private const val RATE_MUTE = 1.335f

private const val RATE_DPAD_N = 1.12f
private const val RATE_DPAD_E = 1.04f
private const val RATE_DPAD_S = 0.92f
private const val RATE_DPAD_W = 0.98f

/** Tactile sound effects synthesized as short mono PCM clips. */
enum class SoundEffect(val cooldownMs: Long) {
    BUTTON_DOWN(COOLDOWN_BUTTON_MS),
    BUTTON_UP(COOLDOWN_RELEASE_MS),
    DPAD_TICK(COOLDOWN_DPAD_MS),
    TRIGGER_PEAK(COOLDOWN_TRIGGER_MS),
    STICK_RIM(COOLDOWN_STICK_RIM_MS),
    TOUCH_TAP(COOLDOWN_TOUCH_MS),
    UI_TAP(COOLDOWN_UI_MS),
    OUTPUT_FIRE(COOLDOWN_OUTPUT_MS),
    BYTE_DISCOVERED(COOLDOWN_DISCOVERY_MS),
    CARD_COMPLETE(COOLDOWN_COMPLETE_MS),
    VERDICT_YES(COOLDOWN_VERDICT_MS),
    VERDICT_NO(COOLDOWN_VERDICT_MS),
    ROUTE_DIRECT(COOLDOWN_ROUTE_MS),
    ROUTE_ANDROID(COOLDOWN_ROUTE_MS),
    ERROR_SOFT(COOLDOWN_VERDICT_MS),
}

private data class ToneStep(
    val startMs: Double,
    val durationMs: Double,
    val startHz: Double,
    val endHz: Double,
    val amplitude: Double,
    val decay: Double,
    val harmonic: Double = HARMONIC_WEIGHT,
)

private val EFFECT_RECIPES: Map<SoundEffect, Pair<Double, List<ToneStep>>> = mapOf(
    SoundEffect.BUTTON_DOWN to (
        28.0 to listOf(
            ToneStep(0.0, 26.0, 620.0, 440.0, 0.38, 7.5, 0.30),
            ToneStep(0.0, 8.0, 1_900.0, 1_100.0, 0.16, 10.0, 0.0),
        )
        ),
    SoundEffect.BUTTON_UP to (
        18.0 to listOf(
            ToneStep(0.0, 16.0, 340.0, 250.0, 0.24, 8.0, 0.15),
        )
        ),
    SoundEffect.DPAD_TICK to (
        22.0 to listOf(
            ToneStep(0.0, 20.0, 760.0, 520.0, 0.32, 9.0, 0.22),
        )
        ),
    SoundEffect.TRIGGER_PEAK to (
        42.0 to listOf(
            ToneStep(0.0, 14.0, 1_450.0, 980.0, 0.24, 9.0, 0.10),
            ToneStep(10.0, 30.0, 880.0, 1_175.0, 0.30, 6.5, 0.20),
        )
        ),
    SoundEffect.STICK_RIM to (
        30.0 to listOf(
            ToneStep(0.0, 28.0, 290.0, 185.0, 0.34, 7.0, 0.18),
        )
        ),
    SoundEffect.TOUCH_TAP to (
        34.0 to listOf(
            ToneStep(0.0, 32.0, 980.0, 1_240.0, 0.28, 7.0, 0.12),
        )
        ),
    SoundEffect.UI_TAP to (
        20.0 to listOf(
            ToneStep(0.0, 18.0, 820.0, 680.0, 0.22, 9.5, 0.12),
        )
        ),
    SoundEffect.OUTPUT_FIRE to (
        60.0 to listOf(
            ToneStep(0.0, 56.0, 523.25, 659.25, 0.32, 5.5, CHIME_HARMONIC_WEIGHT),
        )
        ),
    SoundEffect.BYTE_DISCOVERED to (
        150.0 to listOf(
            ToneStep(0.0, 70.0, 783.99, 783.99, 0.34, 5.5, CHIME_HARMONIC_WEIGHT),
            ToneStep(48.0, 96.0, 1_174.66, 1_174.66, 0.36, 4.8, CHIME_HARMONIC_WEIGHT),
        )
        ),
    SoundEffect.CARD_COMPLETE to (
        230.0 to listOf(
            ToneStep(0.0, 75.0, 523.25, 523.25, 0.30, 5.2, CHIME_HARMONIC_WEIGHT),
            ToneStep(45.0, 80.0, 659.25, 659.25, 0.30, 5.0, CHIME_HARMONIC_WEIGHT),
            ToneStep(90.0, 85.0, 783.99, 783.99, 0.32, 4.8, CHIME_HARMONIC_WEIGHT),
            ToneStep(132.0, 95.0, 1_046.50, 1_046.50, 0.34, 4.2, CHIME_HARMONIC_WEIGHT),
        )
        ),
    SoundEffect.VERDICT_YES to (
        120.0 to listOf(
            ToneStep(0.0, 55.0, 587.33, 587.33, 0.30, 5.8, CHIME_HARMONIC_WEIGHT),
            ToneStep(42.0, 75.0, 880.0, 880.0, 0.32, 5.0, CHIME_HARMONIC_WEIGHT),
        )
        ),
    SoundEffect.VERDICT_NO to (
        125.0 to listOf(
            ToneStep(0.0, 60.0, 392.0, 370.0, 0.28, 5.5, 0.15),
            ToneStep(48.0, 75.0, 311.13, 293.66, 0.28, 5.0, 0.15),
        )
        ),
    SoundEffect.ROUTE_DIRECT to (
        165.0 to listOf(
            ToneStep(0.0, 75.0, 440.0, 554.37, 0.30, 5.0, CHIME_HARMONIC_WEIGHT),
            ToneStep(60.0, 100.0, 659.25, 880.0, 0.32, 4.5, CHIME_HARMONIC_WEIGHT),
        )
        ),
    SoundEffect.ROUTE_ANDROID to (
        155.0 to listOf(
            ToneStep(0.0, 70.0, 659.25, 554.37, 0.28, 5.0, CHIME_HARMONIC_WEIGHT),
            ToneStep(55.0, 95.0, 493.88, 392.0, 0.28, 4.8, CHIME_HARMONIC_WEIGHT),
        )
        ),
    SoundEffect.ERROR_SOFT to (
        95.0 to listOf(
            ToneStep(0.0, 90.0, 220.0, 165.0, 0.30, 6.0, 0.18),
        )
        ),
)

/** Synthesizes one mono 16-bit PCM sound effect clip at [sampleRateHz]. */
fun synthesizeEffect(effect: SoundEffect, sampleRateHz: Int = SFX_SAMPLE_RATE_HZ): ShortArray {
    require(sampleRateHz > 0) { "sample rate $sampleRateHz" }
    val (totalMs, steps) = checkNotNull(EFFECT_RECIPES[effect]) { "no recipe for $effect" }
    val count = ((totalMs / MS_PER_SECOND) * sampleRateHz).toInt().coerceAtLeast(1)
    val mix = DoubleArray(count)
    for (step in steps) {
        addStep(mix, step, sampleRateHz)
    }
    return ShortArray(count) { i ->
        (mix[i].coerceIn(-1.0, 1.0) * MAX_SAMPLE_DOUBLE)
            .coerceIn(MIN_SAMPLE_DOUBLE, MAX_SAMPLE_DOUBLE)
            .toInt()
            .toShort()
    }
}

private fun addStep(mix: DoubleArray, step: ToneStep, sampleRateHz: Int) {
    val startIdx = ((step.startMs / MS_PER_SECOND) * sampleRateHz).toInt().coerceAtLeast(0)
    val length = ((step.durationMs / MS_PER_SECOND) * sampleRateHz).toInt().coerceAtLeast(1)
    val endIdx = minOf(mix.size, startIdx + length)
    val attackSamples = ((ATTACK_DEFAULT_MS / MS_PER_SECOND) * sampleRateHz).coerceAtLeast(1.0)
    var phase = 0.0
    for (i in startIdx until endIdx) {
        val local = i - startIdx
        val progress = local.toDouble() / length.toDouble()
        val freq = step.startHz + (step.endHz - step.startHz) * progress
        phase += TWO_PI * freq / sampleRateHz
        val attack = (local / attackSamples).coerceIn(0.0, 1.0)
        val env = attack * exp(-step.decay * progress)
        val wave = sin(phase) + step.harmonic * sin(phase * 2.0)
        mix[i] += wave * env * step.amplitude
    }
}

/** Wraps mono 16-bit PCM [samples] in a standard 44-byte RIFF/WAVE container. */
fun encodeWav(samples: ShortArray, sampleRateHz: Int = SFX_SAMPLE_RATE_HZ): ByteArray {
    require(sampleRateHz > 0) { "sample rate $sampleRateHz" }
    val dataBytes = samples.size * Short.SIZE_BYTES
    val byteRate = sampleRateHz * WAV_CHANNELS_MONO * Short.SIZE_BYTES
    val blockAlign = WAV_CHANNELS_MONO * Short.SIZE_BYTES
    val out = ByteArrayOutputStream(WAV_HEADER_BYTES + dataBytes)
    out.write("RIFF".toByteArray(Charsets.US_ASCII))
    out.writeIntLe(WAV_HEADER_BYTES - SHIFT_8 + dataBytes)
    out.write("WAVE".toByteArray(Charsets.US_ASCII))
    out.write("fmt ".toByteArray(Charsets.US_ASCII))
    out.writeIntLe(WAV_FMT_CHUNK_SIZE)
    out.writeShortLe(WAV_AUDIO_FORMAT_PCM)
    out.writeShortLe(WAV_CHANNELS_MONO)
    out.writeIntLe(sampleRateHz)
    out.writeIntLe(byteRate)
    out.writeShortLe(blockAlign)
    out.writeShortLe(WAV_BITS_PER_SAMPLE)
    out.write("data".toByteArray(Charsets.US_ASCII))
    out.writeIntLe(dataBytes)
    for (s in samples) out.writeShortLe(s.toInt())
    return out.toByteArray()
}

private fun ByteArrayOutputStream.writeShortLe(v: Int) {
    write(v and BYTE_MASK)
    write((v ushr SHIFT_8) and BYTE_MASK)
}

private fun ByteArrayOutputStream.writeIntLe(v: Int) {
    write(v and BYTE_MASK)
    write((v ushr SHIFT_8) and BYTE_MASK)
    write((v ushr SHIFT_16) and BYTE_MASK)
    write((v ushr SHIFT_24) and BYTE_MASK)
}

/** Subtle pitch multiplier per button so mashing across controls feels tactile and musical. */
fun buttonPitchRate(button: Button): Float = when (button) {
    Button.CROSS -> RATE_CROSS
    Button.CIRCLE -> RATE_CIRCLE
    Button.SQUARE -> RATE_SQUARE
    Button.TRIANGLE -> RATE_TRIANGLE
    Button.L1 -> RATE_SHOULDER_L
    Button.R1 -> RATE_SHOULDER_R
    Button.L2, Button.R2 -> RATE_TRIGGER_CLICK
    Button.L3, Button.R3 -> RATE_STICK_CLICK
    Button.CREATE, Button.OPTIONS, Button.PS, Button.TOUCHPAD_CLICK -> RATE_SYSTEM
    Button.MUTE -> RATE_MUTE
}

/** Slight pitch distinction across D-pad directions. */
fun dpadPitchRate(dir: Dpad): Float = when (dir) {
    Dpad.N, Dpad.NE, Dpad.NW -> RATE_DPAD_N
    Dpad.E, Dpad.SE -> RATE_DPAD_E
    Dpad.S, Dpad.SW -> RATE_DPAD_S
    Dpad.W, Dpad.NONE -> RATE_DPAD_W
}

/** Per-effect cooldown guard so fast polling or jitter cannot buzz the audio stream. */
class SfxCooldown(private val nowMs: () -> Long) {
    private val lastPlayedMs = HashMap<SoundEffect, Long>()

    fun allow(effect: SoundEffect): Boolean {
        val now = nowMs()
        val prev = lastPlayedMs[effect]
        if (prev != null && now - prev < effect.cooldownMs) return false
        lastPlayedMs[effect] = now
        return true
    }
}

/** One sound cue emitted when a controller frame crosses an interaction edge. */
data class SoundCue(val effect: SoundEffect, val rate: Float = 1f, val volume: Float = 1f)

/**
 * Watches consecutive live pad frames and emits crisp sound cues for presses, releases, D-pad
 * detents, trigger peaks, stick rims, and touchpad landings.
 */
class PadSfxDetector {
    private var prevHeld: Set<Button> = emptySet()
    private var prevDpad: Dpad = Dpad.NONE
    private var prevTouchCount: Int = 0
    private var l2Peaked = false
    private var r2Peaked = false
    private var leftRim = false
    private var rightRim = false

    fun reset() {
        prevHeld = emptySet()
        prevDpad = Dpad.NONE
        prevTouchCount = 0
        l2Peaked = false
        r2Peaked = false
        leftRim = false
        rightRim = false
    }

    fun step(frame: Frame): List<SoundCue> {
        val cues = ArrayList<SoundCue>()
        val s = frame.state
        val pressed = (s.held - prevHeld) + frame.pressedSinceLast
        pressed.firstOrNull()?.let { b ->
            cues.add(SoundCue(SoundEffect.BUTTON_DOWN, rate = buttonPitchRate(b)))
        }
        val released = prevHeld - s.held
        if (pressed.isEmpty() && released.isNotEmpty()) {
            cues.add(SoundCue(SoundEffect.BUTTON_UP, volume = RELEASE_VOLUME))
        }
        prevHeld = s.held

        val newDpad = frame.dpadSinceLast.firstOrNull { it != Dpad.NONE }
            ?: if (s.dpad != Dpad.NONE && s.dpad != prevDpad) s.dpad else null
        if (newDpad != null) {
            cues.add(SoundCue(SoundEffect.DPAD_TICK, rate = dpadPitchRate(newDpad)))
        }
        prevDpad = s.dpad

        stepTriggersAndSticks(s, cues)
        if (s.touches.size > prevTouchCount) {
            val rate = if (s.touches.size >= 2) SECOND_FINGER_RATE else 1f
            cues.add(SoundCue(SoundEffect.TOUCH_TAP, rate = rate, volume = SOFT_VOLUME))
        }
        prevTouchCount = s.touches.size
        return cues
    }

    private fun stepTriggersAndSticks(
        s: dev.dsprobe.app.live.PadState,
        cues: MutableList<SoundCue>,
    ) {
        stepTriggers(s, cues)
        stepSticks(s, cues)
    }

    private fun stepTriggers(s: dev.dsprobe.app.live.PadState, cues: MutableList<SoundCue>) {
        if (!l2Peaked && s.l2 >= TRIGGER_PEAK_ON) {
            l2Peaked = true
            cues.add(SoundCue(SoundEffect.TRIGGER_PEAK, rate = RATE_SHOULDER_L))
        } else if (l2Peaked && s.l2 < TRIGGER_PEAK_RESET) {
            l2Peaked = false
        }
        if (!r2Peaked && s.r2 >= TRIGGER_PEAK_ON) {
            r2Peaked = true
            cues.add(SoundCue(SoundEffect.TRIGGER_PEAK, rate = RATE_SHOULDER_R))
        } else if (r2Peaked && s.r2 < TRIGGER_PEAK_RESET) {
            r2Peaked = false
        }
    }

    private fun stepSticks(s: dev.dsprobe.app.live.PadState, cues: MutableList<SoundCue>) {
        val leftMag = hypot(s.leftX, s.leftY)
        if (!leftRim && leftMag >= STICK_RIM_ON) {
            leftRim = true
            cues.add(SoundCue(SoundEffect.STICK_RIM, volume = SOFT_VOLUME))
        } else if (leftRim && leftMag < STICK_RIM_RESET) {
            leftRim = false
        }
        val rightMag = hypot(s.rightX, s.rightY)
        if (!rightRim && rightMag >= STICK_RIM_ON) {
            rightRim = true
            cues.add(SoundCue(SoundEffect.STICK_RIM, rate = RATE_CIRCLE, volume = SOFT_VOLUME))
        } else if (rightRim && rightMag < STICK_RIM_RESET) {
            rightRim = false
        }
    }
}
