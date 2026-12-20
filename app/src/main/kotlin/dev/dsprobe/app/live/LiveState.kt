package dev.dsprobe.app.live

import dev.dsprobe.app.AppLimits
import dev.dsprobe.pad.Button
import dev.dsprobe.pad.Dpad
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** One raw or SI gyroscope reading and the elapsed nanoseconds since the previous reading. */
data class GyroSample(val motion: Motion, val dtNs: Long)

/**
 * What the screen draws for one frame: the newest state plus every press seen since the last frame
 * and every distinct gyroscope sample published since the last frame.
 */
data class Frame(
    val state: PadState,
    val pressedSinceLast: Set<Button>,
    val dpadSinceLast: Set<Dpad>,
    val gyroSamples: List<GyroSample> = emptyList(),
) {
    companion object {
        val EMPTY = Frame(PadState.EMPTY, emptySet(), emptySet())
    }
}

private val BUTTONS = Button.entries
private val DPAD_DIRECTIONS = Dpad.entries.filter { it != Dpad.NONE }

// 15 buttons then 8 directions in one int
private const val DPAD_BIT_BASE = 15
private const val NANOS_PER_MS = 1_000_000L
private const val MAX_GYRO_STEP_NS = AppLimits.GYRO_STEP_MS_MAX * NANOS_PER_MS

private fun bitsOf(s: PadState): Int {
    var bits = 0
    for (b in s.held) bits = bits or (1 shl b.ordinal)
    if (s.dpad != Dpad.NONE) bits = bits or (1 shl (DPAD_BIT_BASE + s.dpad.ordinal))
    return bits
}

/**
 * Newest state wins, plus a latch bit per button and D-pad direction that catches a press shorter
 * than one frame, and a bounded queue of gyro samples so 3D motion integrates at full sensor rate.
 * One writer per route, checked on publish.
 */
class LiveState(private val nowNs: () -> Long = System::nanoTime) {
    private val state = AtomicReference(PadState.EMPTY)
    private val latched = AtomicInteger(0)
    private val gyroLock = Any()
    private val gyroQueue = ArrayDeque<GyroSample>()
    private var lastGyroRef: Motion? = null
    private var lastGyroNs: Long? = null

    @Volatile
    private var writer: Thread? = null

    init {
        check(BUTTONS.size <= DPAD_BIT_BASE) { "button bits overlap the D-pad bits" }
        check(DPAD_BIT_BASE + Dpad.NONE.ordinal <= Int.SIZE_BITS) { "latch does not fit one int" }
    }

    /** The route that is about to publish names its thread; null while no route is live. */
    fun setWriter(thread: Thread?) {
        writer = thread
    }

    fun publish(s: PadState) {
        check(writer === Thread.currentThread()) {
            "publish from a thread that is not the route's writer"
        }
        state.set(s)
        latched.getAndUpdate { it or bitsOf(s) }
        recordGyro(s.gyro)
    }

    private fun recordGyro(gyro: Motion?) {
        if (gyro == null) return
        synchronized(gyroLock) {
            if (gyro === lastGyroRef) return
            val now = nowNs()
            val dtNs = lastGyroNs?.let { (now - it).coerceIn(0L, MAX_GYRO_STEP_NS) } ?: 0L
            lastGyroNs = now
            lastGyroRef = gyro
            if (gyroQueue.size >= AppLimits.GYRO_SAMPLES_PER_FRAME_MAX) {
                gyroQueue.removeFirst()
            }
            gyroQueue.addLast(GyroSample(gyro, dtNs))
        }
    }

    fun takeFrame(): Frame {
        val bits = latched.getAndSet(0)
        val current = state.get()
        val samples = synchronized(gyroLock) {
            if (gyroQueue.isEmpty()) {
                emptyList()
            } else {
                ArrayList(gyroQueue).also { gyroQueue.clear() }
            }
        }
        val buttons = BUTTONS.filterTo(HashSet()) { bits and (1 shl it.ordinal) != 0 }
        val dirs = DPAD_DIRECTIONS.filterTo(HashSet()) {
            bits and
                (1 shl (DPAD_BIT_BASE + it.ordinal)) !=
                0
        }
        return Frame(current, buttons, dirs, samples)
    }

    /** Back to an empty pad, for a route change. Any thread. */
    fun reset() {
        state.set(PadState.EMPTY)
        latched.set(0)
        synchronized(gyroLock) {
            gyroQueue.clear()
            lastGyroRef = null
            lastGyroNs = null
        }
    }
}
