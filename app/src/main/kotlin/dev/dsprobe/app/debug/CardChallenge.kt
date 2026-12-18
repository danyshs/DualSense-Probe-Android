package dev.dsprobe.app.debug

import dev.dsprobe.app.live.Motion
import dev.dsprobe.app.live.MotionUnit
import dev.dsprobe.app.live.PadState
import dev.dsprobe.pad.Button
import dev.dsprobe.pad.Dpad
import kotlin.math.abs
import kotlin.math.hypot

private const val STICK_PROBE_THRESHOLD = 0.35f
private const val STICK_RIM_THRESHOLD = 0.78f
private const val TRIGGER_PROBE_THRESHOLD = 0.25f
private const val TRIGGER_FULL_THRESHOLD = 0.94f
private const val TOUCH_MOVE_THRESHOLD = 0.12f
private const val GYRO_MOVE_SI = 0.45f
private const val GYRO_MOVE_RAW = 140f
private const val ACCEL_DELTA_SI = 1.6f
private const val ACCEL_DELTA_RAW = 600f
private const val BYTE_MASK_ALL = 0xff
private const val HINT_BUTTONS_MAX = 3

/** Cardinal stick directions tracked for full-sweep verification. */
enum class StickDir(val label: String) {
    UP("N"),
    RIGHT("E"),
    DOWN("S"),
    LEFT("W"),
}

/** Input families a user tries during a Signal Hunt on unknown report bytes. */
enum class HuntProbe(val label: String) {
    BUTTONS("Buttons"),
    DPAD("D-pad"),
    STICKS("Sticks"),
    TRIGGERS("Triggers"),
    TOUCH("Touch"),
    MOTION("Tilt"),
}

/** Live and historical bit activity for one byte in an unclaimed report range. */
data class ByteCell(
    val offset: Int,
    val value: Int,
    val mask: Int,
    val baseline: Int,
    val everChangedBits: Int,
    val justChangedBits: Int,
)

/** Live state of a Signal Hunt on an unknown/unclaimed HID byte range card. */
data class SignalHuntState(
    val cells: List<ByteCell>,
    val triedProbes: Set<HuntProbe>,
    val totalChanges: Int,
    val lastTriggerHint: String?,
) {
    val hasSignal: Boolean get() = totalChanges > 0
    val isQuietConfirmed: Boolean get() = triedProbes.size == HuntProbe.entries.size && !hasSignal
    val isDone: Boolean get() = hasSignal || isQuietConfirmed
}

/** Per-card gamified verification snapshot rendered on the open Guided card. */
data class CardChallengeSnapshot(
    val cardId: String,
    val done: Int,
    val total: Int,
    val seenButtons: Set<Button> = emptySet(),
    val seenDpad: Set<Dpad> = emptySet(),
    val seenStickDirs: Set<StickDir> = emptySet(),
    val stickClicked: Boolean = false,
    val triggerFull: Boolean = false,
    val triggerClicked: Boolean = false,
    val touchDown: Boolean = false,
    val touchMoved: Boolean = false,
    val motionMoved: Boolean = false,
    val hunt: SignalHuntState? = null,
) {
    val isComplete: Boolean get() = total > 0 && done >= total
}

/** Newly crossed milestones on one frame so the UI can play crisp sound feedback. */
data class ChallengePulse(
    val probeTicked: Boolean = false,
    val probeCount: Int = 0,
    val signalSpotted: Boolean = false,
    val justCompleted: Boolean = false,
)

/** Result of advancing the challenge tracker by one frame. */
data class ChallengeStep(val snapshot: CardChallengeSnapshot, val pulse: ChallengePulse)

private val DPAD_DIRECTIONS = Dpad.entries.filter { it != Dpad.NONE }
private const val STICK_TOTAL_GOALS = 5 // 4 rim directions + stick click
private const val TRIGGER_TOTAL_GOALS = 2 // full travel + click flag
private const val TOUCH_TOTAL_GOALS = 2 // touch + drag
private const val MOTION_TOTAL_GOALS = 1

/**
 * Tracks per-card tactile verification progress and Signal Hunt byte/bit discoveries while the
 * Guided Test is open. Pure data, main thread only.
 */
class CardChallengeTracker {
    private var openCardId: String? = null
    private var seenButtons = LinkedHashSet<Button>()
    private var seenDpad = LinkedHashSet<Dpad>()
    private var seenStickDirs = LinkedHashSet<StickDir>()
    private var stickClicked = false
    private var triggerFull = false
    private var triggerClicked = false
    private var touchDown = false
    private var touchMoved = false
    private var firstTouchX: Float? = null
    private var firstTouchY: Float? = null
    private var motionMoved = false
    private var baseAccel: Motion? = null

    private var huntBaseline: IntArray? = null
    private var huntPrev: IntArray? = null
    private var huntEverBits: IntArray? = null
    private var huntProbes = LinkedHashSet<HuntProbe>()
    private var huntChanges = 0
    private var huntLastHint: String? = null
    private var completedOpenCard = false

    private val completedIds = LinkedHashSet<String>()
    private val signalIds = LinkedHashSet<String>()

    val completedCards: Set<String> get() = completedIds.toSet()
    val signalFoundCards: Set<String> get() = signalIds.toSet()

    fun resetCard() {
        openCardId = null
    }

    fun markExternalComplete(cardId: String) {
        completedIds.add(cardId)
    }

    fun step(card: EndpointCard, state: PadState, report: ByteArray?): ChallengeStep {
        if (card.id != openCardId) startCard(card)
        val kind = readoutKindOf(card)
        return when (kind) {
            ReadoutKind.BYTES -> stepSignalHunt(card, state, report)
            ReadoutKind.BUTTONS -> stepButtons(card, state)
            ReadoutKind.STICK -> stepStick(card, state)
            ReadoutKind.TRIGGER -> stepTrigger(card, state)
            ReadoutKind.FINGER -> stepFinger(card, state)
            ReadoutKind.MOTION -> stepMotion(card, state)
            ReadoutKind.TEXT -> if (card.id == "in.dpad") stepDpad(card, state) else emptyStep(card)
            ReadoutKind.NONE -> emptyStep(card)
        }
    }

    private fun startCard(card: EndpointCard) {
        openCardId = card.id
        seenButtons.clear()
        seenDpad.clear()
        seenStickDirs.clear()
        stickClicked = false
        triggerFull = false
        triggerClicked = false
        touchDown = false
        touchMoved = false
        firstTouchX = null
        firstTouchY = null
        motionMoved = false
        baseAccel = null
        huntBaseline = null
        huntPrev = null
        huntEverBits = null
        huntProbes.clear()
        huntChanges = 0
        huntLastHint = null
        completedOpenCard = card.id in completedIds
    }

    private fun finishStep(
        cardId: String,
        snapshot: CardChallengeSnapshot,
        probeTicked: Boolean = false,
        probeCount: Int = 0,
        signalSpotted: Boolean = false,
    ): ChallengeStep {
        var justCompleted = false
        if (snapshot.isComplete && !completedOpenCard) {
            completedOpenCard = true
            completedIds.add(cardId)
            justCompleted = true
        }
        return ChallengeStep(
            snapshot,
            ChallengePulse(probeTicked, probeCount, signalSpotted, justCompleted),
        )
    }

    private fun emptyStep(card: EndpointCard): ChallengeStep =
        ChallengeStep(CardChallengeSnapshot(card.id, 0, 0), ChallengePulse())

    private fun stepButtons(card: EndpointCard, state: PadState): ChallengeStep {
        val target = card.fields.mapNotNull { buttonOfField(it.id) }.toSet()
        val before = seenButtons.size
        for (b in state.held) if (b in target) seenButtons.add(b)
        val snap = CardChallengeSnapshot(
            cardId = card.id,
            done = seenButtons.size,
            total = target.size,
            seenButtons = seenButtons.toSet(),
        )
        return finishStep(card.id, snap, probeTicked = seenButtons.size > before)
    }

    private fun stepDpad(card: EndpointCard, state: PadState): ChallengeStep {
        val before = seenDpad.size
        if (state.dpad != Dpad.NONE) seenDpad.add(state.dpad)
        val snap = CardChallengeSnapshot(
            cardId = card.id,
            done = seenDpad.size,
            total = DPAD_DIRECTIONS.size,
            seenDpad = seenDpad.toSet(),
        )
        return finishStep(card.id, snap, probeTicked = seenDpad.size > before)
    }

    private fun stepStick(card: EndpointCard, state: PadState): ChallengeStep {
        val isLeft = card.id == "in.stick.left"
        val x = if (isLeft) state.leftX else state.rightX
        val y = if (isLeft) state.leftY else state.rightY
        val clickBtn = if (isLeft) Button.L3 else Button.R3
        val before = seenStickDirs.size + if (stickClicked) 1 else 0
        if (y <= -STICK_RIM_THRESHOLD) seenStickDirs.add(StickDir.UP)
        if (y >= STICK_RIM_THRESHOLD) seenStickDirs.add(StickDir.DOWN)
        if (x <= -STICK_RIM_THRESHOLD) seenStickDirs.add(StickDir.LEFT)
        if (x >= STICK_RIM_THRESHOLD) seenStickDirs.add(StickDir.RIGHT)
        if (clickBtn in state.held) stickClicked = true
        val done = seenStickDirs.size + if (stickClicked) 1 else 0
        val snap = CardChallengeSnapshot(
            cardId = card.id,
            done = done,
            total = STICK_TOTAL_GOALS,
            seenStickDirs = seenStickDirs.toSet(),
            stickClicked = stickClicked,
        )
        return finishStep(card.id, snap, probeTicked = done > before)
    }

    private fun stepTrigger(card: EndpointCard, state: PadState): ChallengeStep {
        val isLeft = card.id == "in.trigger.l2"
        val travel = if (isLeft) state.l2 else state.r2
        val clickBtn = if (isLeft) Button.L2 else Button.R2
        val before = (if (triggerFull) 1 else 0) + (if (triggerClicked) 1 else 0)
        if (travel >= TRIGGER_FULL_THRESHOLD) triggerFull = true
        if (clickBtn in state.held) triggerClicked = true
        val done = (if (triggerFull) 1 else 0) + (if (triggerClicked) 1 else 0)
        val snap = CardChallengeSnapshot(
            cardId = card.id,
            done = done,
            total = TRIGGER_TOTAL_GOALS,
            triggerFull = triggerFull,
            triggerClicked = triggerClicked,
        )
        return finishStep(card.id, snap, probeTicked = done > before)
    }

    private fun stepFinger(card: EndpointCard, state: PadState): ChallengeStep {
        val slot = card.id.substringAfterLast('.').toIntOrNull() ?: 0
        val touch = state.touches.getOrNull(slot)
        val before = (if (touchDown) 1 else 0) + (if (touchMoved) 1 else 0)
        if (touch != null) {
            touchDown = true
            val sx = firstTouchX
            val sy = firstTouchY
            if (sx == null || sy == null) {
                firstTouchX = touch.x
                firstTouchY = touch.y
            } else if (hypot(touch.x - sx, touch.y - sy) >= TOUCH_MOVE_THRESHOLD) {
                touchMoved = true
            }
        }
        val done = (if (touchDown) 1 else 0) + (if (touchMoved) 1 else 0)
        val snap = CardChallengeSnapshot(
            cardId = card.id,
            done = done,
            total = TOUCH_TOTAL_GOALS,
            touchDown = touchDown,
            touchMoved = touchMoved,
        )
        return finishStep(card.id, snap, probeTicked = done > before)
    }

    private fun stepMotion(card: EndpointCard, state: PadState): ChallengeStep {
        val before = if (motionMoved) 1 else 0
        if (isMotionActive(state)) motionMoved = true
        val done = if (motionMoved) 1 else 0
        val snap = CardChallengeSnapshot(
            cardId = card.id,
            done = done,
            total = MOTION_TOTAL_GOALS,
            motionMoved = motionMoved,
        )
        return finishStep(card.id, snap, probeTicked = done > before)
    }

    private fun stepSignalHunt(
        card: EndpointCard,
        state: PadState,
        report: ByteArray?,
    ): ChallengeStep {
        val prevProbes = huntProbes.size
        recordActiveProbes(state)
        val probeTicked = huntProbes.size > prevProbes
        var signalSpotted = false
        val cells = if (report != null && card.rawByte + card.rawByteCount <= report.size) {
            updateHuntBytes(card, state, report).also { changed ->
                if (changed.second) {
                    signalSpotted = true
                    signalIds.add(card.id)
                }
            }.first
        } else {
            emptyList()
        }
        val hunt = SignalHuntState(cells, huntProbes.toSet(), huntChanges, huntLastHint)
        val done = if (hunt.hasSignal) HuntProbe.entries.size else huntProbes.size
        val snap = CardChallengeSnapshot(
            cardId = card.id,
            done = done,
            total = HuntProbe.entries.size,
            hunt = hunt,
        )
        return finishStep(card.id, snap, probeTicked, huntProbes.size, signalSpotted)
    }

    private fun updateHuntBytes(
        card: EndpointCard,
        state: PadState,
        report: ByteArray,
    ): Pair<List<ByteCell>, Boolean> {
        val count = card.rawByteCount
        val current = IntArray(count) { i ->
            report[card.rawByte + i].toInt() and BYTE_MASK_ALL and card.rawMask
        }
        val base = huntBaseline ?: current.copyOf().also { huntBaseline = it }
        val prev = huntPrev ?: current.copyOf().also { huntPrev = it }
        val ever = huntEverBits ?: IntArray(count).also { huntEverBits = it }
        var anyChanged = false
        val cells = ArrayList<ByteCell>(count)
        for (i in 0 until count) {
            val diff = prev[i] xor current[i]
            if (diff != 0) {
                ever[i] = ever[i] or diff
                anyChanged = true
            }
            cells.add(
                ByteCell(
                    offset = card.rawByte + i,
                    value = current[i],
                    mask = card.rawMask,
                    baseline = base[i],
                    everChangedBits = ever[i],
                    justChangedBits = diff,
                ),
            )
            prev[i] = current[i]
        }
        if (anyChanged) {
            huntChanges += 1
            huntLastHint = activeInputHint(state)
        }
        return cells to anyChanged
    }

    private fun recordActiveProbes(state: PadState) {
        if (state.held.isNotEmpty()) huntProbes.add(HuntProbe.BUTTONS)
        if (state.dpad != Dpad.NONE) huntProbes.add(HuntProbe.DPAD)
        val stickMoved = hypot(state.leftX, state.leftY) >= STICK_PROBE_THRESHOLD ||
            hypot(state.rightX, state.rightY) >= STICK_PROBE_THRESHOLD
        if (stickMoved) huntProbes.add(HuntProbe.STICKS)
        if (state.l2 >= TRIGGER_PROBE_THRESHOLD || state.r2 >= TRIGGER_PROBE_THRESHOLD) {
            huntProbes.add(HuntProbe.TRIGGERS)
        }
        if (state.touches.isNotEmpty()) huntProbes.add(HuntProbe.TOUCH)
        if (isMotionActive(state)) huntProbes.add(HuntProbe.MOTION)
    }

    private fun isMotionActive(state: PadState): Boolean {
        val g = state.gyro
        if (g != null) {
            val limit = if (g.unit == MotionUnit.RAW_COUNTS) GYRO_MOVE_RAW else GYRO_MOVE_SI
            if (maxOf(abs(g.x), abs(g.y), abs(g.z)) >= limit) return true
        }
        val a = state.accel ?: return false
        val base = baseAccel ?: a.also { baseAccel = it }
        val limit = if (a.unit == MotionUnit.RAW_COUNTS) ACCEL_DELTA_RAW else ACCEL_DELTA_SI
        return maxOf(abs(a.x - base.x), abs(a.y - base.y), abs(a.z - base.z)) >= limit
    }

    private fun activeInputHint(state: PadState): String {
        val active = ArrayList<String>()
        for (b in state.held.take(HINT_BUTTONS_MAX)) active.add(buttonShortName(b))
        if (state.dpad != Dpad.NONE) active.add("D-pad ${state.dpad.name}")
        if (state.l2 >= TRIGGER_PROBE_THRESHOLD) active.add("L2")
        if (state.r2 >= TRIGGER_PROBE_THRESHOLD) active.add("R2")
        if (hypot(state.leftX, state.leftY) >= STICK_PROBE_THRESHOLD) active.add("L-stick")
        if (hypot(state.rightX, state.rightY) >= STICK_PROBE_THRESHOLD) active.add("R-stick")
        if (state.touches.isNotEmpty()) active.add("Touch")
        if (active.isEmpty() && isMotionActive(state)) active.add("Motion")
        return if (active.isEmpty()) "idle (changed on its own)" else active.joinToString(" + ")
    }
}

private fun buttonOfField(fieldId: String): Button? {
    if (!fieldId.startsWith("in.button.")) return null
    val name = fieldId.removePrefix("in.button.").uppercase()
    return Button.entries.firstOrNull { it.name == name }
}

private fun buttonShortName(button: Button): String = when (button) {
    Button.TOUCHPAD_CLICK -> "Touch click"
    else -> button.name.lowercase().replaceFirstChar { it.uppercase() }
}
