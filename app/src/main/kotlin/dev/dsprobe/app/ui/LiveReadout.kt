package dev.dsprobe.app.ui

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dsprobe.app.R
import dev.dsprobe.app.debug.Axis
import dev.dsprobe.app.debug.BarOrientation
import dev.dsprobe.app.debug.ButtonState
import dev.dsprobe.app.debug.CardChallengeSnapshot
import dev.dsprobe.app.debug.EndpointCard
import dev.dsprobe.app.debug.MotionPoseTracker
import dev.dsprobe.app.debug.PILL_FONT_SP_TABLE
import dev.dsprobe.app.debug.Readout
import dev.dsprobe.app.debug.ReadoutKind
import dev.dsprobe.app.debug.StickDir
import dev.dsprobe.app.debug.accelAxisCues
import dev.dsprobe.app.debug.axisText
import dev.dsprobe.app.debug.barOrientation
import dev.dsprobe.app.debug.dominantMotionSummary
import dev.dsprobe.app.debug.gyroAxisCues
import dev.dsprobe.app.debug.pillPlace
import dev.dsprobe.app.debug.pillRows
import dev.dsprobe.app.debug.readoutKindOf
import dev.dsprobe.app.debug.triggerText
import dev.dsprobe.app.live.Frame
import dev.dsprobe.app.live.Motion
import dev.dsprobe.app.live.MotionUnit
import dev.dsprobe.app.live.PadState
import dev.dsprobe.app.live.TouchPoint
import dev.dsprobe.app.route.Route
import dev.dsprobe.app.ui.theme.BenchColors
import dev.dsprobe.app.ui.theme.ChartColors
import dev.dsprobe.app.ui.theme.CodeChipStyle
import dev.dsprobe.app.ui.theme.NumberStyle
import dev.dsprobe.pad.Button
import dev.dsprobe.pad.Dpad
import kotlin.math.abs

private val BIG_NUMBER = NumberStyle.copy(fontSize = 32.sp, fontWeight = FontWeight.Bold)
private val LINE_NUMBER = NumberStyle.copy(fontSize = 22.sp, fontWeight = FontWeight.Bold)
private val KEYCAP_SHAPE = RoundedCornerShape(10.dp)
private val MILESTONE_SHAPE = RoundedCornerShape(6.dp)
private val COMPASS_SHAPE = RoundedCornerShape(8.dp)
private const val BAR_THICKNESS_DP = 16
private const val BAR_LENGTH_DP = 112
private const val BAR_WIDTH_DP = 30
private const val BAR_CORNER_PX = 6f
private const val CENTRE_LINE_PX = 2f
private const val KEYCAP_HEIGHT_DP = 46
private const val COMPASS_CELL_DP = 42
private const val PILL_SIDE_PAD_DP = 10
private const val CENTRE_RATIO = 0.5f
private const val TOUCH_CENTRE = 0.5f

private val COMPASS_GRID = listOf(
    listOf(Dpad.NW, Dpad.N, Dpad.NE),
    listOf(Dpad.W, Dpad.NONE, Dpad.E),
    listOf(Dpad.SW, Dpad.S, Dpad.SE),
)

/** The card's live readout, enriched with gamified per-card verification milestones. */
@Composable
fun ReadoutArea(
    card: EndpointCard,
    readout: Readout?,
    route: Route,
    onResetGyro: () -> Unit,
    compact: Boolean = false,
    challenge: CardChallengeSnapshot? = null,
) {
    val kind = readoutKindOf(card)
    if (kind == ReadoutKind.NONE) return
    if (!compact) {
        Text(
            stringResource(R.string.tour_live_value),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (card.id == "in.dpad" && readout is Readout.Lines) {
        val current =
            Dpad.entries.firstOrNull { it.name == readout.lines.firstOrNull() } ?: Dpad.NONE
        DpadCompassReadout(current, challenge?.seenDpad.orEmpty())
        return
    }
    when (readout) {
        null -> Text(
            stringResource(
                if (kind == ReadoutKind.BYTES) R.string.tour_no_raw else R.string.readout_none,
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        is Readout.Stick -> StickReadout(readout, route, challenge)

        is Readout.Trigger -> TriggerReadout(readout, route, challenge)

        is Readout.Buttons -> ButtonsReadout(card, readout, compact, challenge)

        is Readout.Bars -> MotionReadout(readout, card.id == "in.accel", onResetGyro, compact)

        is Readout.Finger -> FingerReadout(readout, route, compact, challenge)

        is Readout.Lines -> for (line in readout.lines) {
            Text(line, style = LINE_NUMBER, maxLines = 1, softWrap = false)
        }

        is Readout.Bytes -> BytesView(readout)
    }
}

private class AxisBar(
    val control: String,
    val label: String,
    val value: Float,
    val scale: Float,
    val colour: Color,
)

private fun DrawScope.centredBar(c: DrawColors, bar: AxisBar, isVertical: Boolean) {
    val corner = CornerRadius(BAR_CORNER_PX, BAR_CORNER_PX)
    drawRoundRect(c.surfaceHigh, Offset.Zero, size, corner)
    val length = if (isVertical) size.height else size.width
    val half = length * CENTRE_RATIO
    val reach = (bar.value / bar.scale).coerceIn(-1f, 1f) * half
    val from = if (reach >= 0f) half else half + reach
    if (isVertical) {
        drawRect(bar.colour, Offset(0f, from), Size(size.width, abs(reach)))
        drawRect(c.outline, Offset(0f, half), Size(size.width, CENTRE_LINE_PX))
    } else {
        drawRect(bar.colour, Offset(from, 0f), Size(abs(reach), size.height))
        drawRect(c.outline, Offset(half, 0f), Size(CENTRE_LINE_PX, size.height))
    }
    drawRoundRect(c.outline, Offset.Zero, size, corner, style = Stroke(1f))
}

@Composable
private fun VerticalBar(bar: AxisBar) {
    val c = drawColors()
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.width(BAR_WIDTH_DP.dp).height(BAR_LENGTH_DP.dp)) {
            centredBar(c, bar, isVertical = true)
        }
        Text(bar.label, style = NumberStyle, color = c.textDim)
    }
}

@Composable
private fun HorizontalBar(bar: AxisBar) {
    val c = drawColors()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(bar.label, style = NumberStyle, color = c.textDim)
        Canvas(Modifier.weight(1f).height(BAR_THICKNESS_DP.dp)) {
            centredBar(c, bar, isVertical = false)
        }
    }
}

@Composable
private fun AxesBars(bars: List<AxisBar>, modifier: Modifier = Modifier) {
    val vertical = bars.filter { barOrientation(it.control) == BarOrientation.VERTICAL }
    val horizontal = bars.filter { barOrientation(it.control) == BarOrientation.HORIZONTAL }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (vertical.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                for (bar in vertical) VerticalBar(bar)
            }
        }
        for (bar in horizontal) HorizontalBar(bar)
    }
}

@Composable
private fun MilestoneChip(label: String, hit: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val bg = if (hit) BenchColors.SuccessContainer else scheme.surfaceContainerLow
    val border = if (hit) BenchColors.Success else scheme.outlineVariant
    val fg = if (hit) BenchColors.OnSuccessContainer else scheme.onSurfaceVariant
    Box(
        Modifier
            .clip(MILESTONE_SHAPE)
            .background(bg)
            .border(1.dp, border, MILESTONE_SHAPE)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(
            text = if (hit) "✓ $label" else label,
            style = CodeChipStyle,
            color = fg,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun AxisRange(label: String, axis: Axis, route: Route) {
    Text(
        stringResource(
            R.string.readout_axis_range,
            label,
            axisText(axis.value, route),
            axisText(axis.min, route),
            axisText(axis.max, route),
        ),
        style = NumberStyle,
        maxLines = 1,
        softWrap = false,
    )
}

@Composable
private fun ClickLine(isDown: Boolean) {
    val state = stringResource(if (isDown) R.string.readout_pressed else R.string.readout_released)
    Text(
        stringResource(R.string.readout_click, state),
        style = NumberStyle,
        maxLines = 1,
        softWrap = false,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StickReadout(r: Readout.Stick, route: Route, challenge: CardChallengeSnapshot?) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        StickView("", r.x.value, r.y.value, emptyList(), 0L, Modifier.weight(1f))
        AxesBars(
            listOf(
                AxisBar("in.stick.x", "x", r.x.value, 1f, ChartColors.AxisX),
                AxisBar("in.stick.y", "y", r.y.value, 1f, ChartColors.AxisY),
            ),
            Modifier.weight(1f),
        )
    }
    if (challenge != null) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (dir in StickDir.entries) {
                MilestoneChip(dir.label, dir in challenge.seenStickDirs)
            }
            MilestoneChip("Click", challenge.stickClicked)
        }
    }
    AxisRange("x", r.x, route)
    AxisRange("y", r.y, route)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TriggerReadout(r: Readout.Trigger, route: Route, challenge: CardChallengeSnapshot?) {
    val c = drawColors()
    val isVertical = barOrientation("in.trigger") == BarOrientation.VERTICAL
    Row(
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val bar = if (isVertical) {
            Modifier.width(BAR_WIDTH_DP.dp).height(BAR_LENGTH_DP.dp)
        } else {
            Modifier.weight(1f).height(BAR_THICKNESS_DP.dp)
        }
        Canvas(bar) {
            val corner = CornerRadius(BAR_CORNER_PX, BAR_CORNER_PX)
            drawRoundRect(c.surfaceHigh, Offset.Zero, size, corner)
            if (isVertical) {
                val fill = size.height * r.value
                drawRoundRect(
                    c.accent,
                    Offset(0f, size.height - fill),
                    Size(size.width, fill),
                    corner,
                )
            } else {
                drawRoundRect(
                    c.accent,
                    Offset.Zero,
                    Size(size.width * r.value, size.height),
                    corner,
                )
            }
            drawRoundRect(c.outline, Offset.Zero, size, corner, style = Stroke(BORDER_STROKE_PX))
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(triggerText(r.value, route), style = BIG_NUMBER, maxLines = 1, softWrap = false)
            ClickLine(r.isClicked)
            if (challenge != null) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    MilestoneChip(stringResource(R.string.trigger_full_tag), challenge.triggerFull)
                    MilestoneChip(
                        stringResource(R.string.trigger_click_tag),
                        challenge.triggerClicked,
                    )
                }
            }
        }
    }
}

@Composable
private fun KeycapTile(
    label: String,
    isDown: Boolean,
    verified: Boolean,
    style: TextStyle,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val bg = when {
        isDown -> scheme.primary
        verified -> BenchColors.SuccessContainer
        else -> scheme.surfaceContainerHigh
    }
    val border = when {
        isDown -> scheme.primary
        verified -> BenchColors.Success
        else -> scheme.outline
    }
    val fg = when {
        isDown -> scheme.onPrimary
        verified -> BenchColors.OnSuccessContainer
        else -> scheme.onSurface
    }
    Box(
        modifier = modifier
            .heightIn(min = KEYCAP_HEIGHT_DP.dp)
            .clip(KEYCAP_SHAPE)
            .background(bg)
            .border(1.5.dp, border, KEYCAP_SHAPE)
            .padding(horizontal = PILL_SIDE_PAD_DP.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (verified && !isDown) "✓ $label" else label,
            style = style,
            color = fg,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun ButtonsReadout(
    card: EndpointCard,
    r: Readout.Buttons,
    compact: Boolean,
    challenge: CardChallengeSnapshot?,
) {
    val seen = challenge?.seenButtons.orEmpty()
    val buttonByLabel = card.fields.mapNotNull { field ->
        val name = field.id.removePrefix("in.button.").uppercase()
        Button.entries.firstOrNull { it.name == name }?.let { field.label to it }
    }.toMap()
    val defaultStyle = MaterialTheme.typography.titleMedium
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val full = Modifier.fillMaxWidth()
        if (r.items.isEmpty()) {
            KeycapTile(stringResource(R.string.readout_released), false, false, defaultStyle, full)
            return
        }
        if (!compact) {
            for (item in r.items) {
                val hit = buttonByLabel[item.label]?.let { it in seen } == true
                KeycapTile(item.label, item.isDown, hit, defaultStyle, full)
            }
            return
        }
        CompactKeycaps(r.items, buttonByLabel, seen)
    }
}

private fun pillStyleTable(base: TextStyle): List<TextStyle> =
    PILL_FONT_SP_TABLE.map { base.copy(fontSize = it.sp) }

@Composable
private fun pillStyles(): List<TextStyle> {
    val base = MaterialTheme.typography.titleMedium
    return remember(base) { pillStyleTable(base) }
}

private fun keycapWidthsPx(
    label: String,
    measurer: TextMeasurer,
    styles: List<TextStyle>,
): FloatArray {
    val wideText = "✓ $label"
    return styles
        .map { style -> measurer.measure(wideText, style).size.width.toFloat() }
        .toFloatArray()
}

@Composable
private fun CompactKeycaps(
    items: List<ButtonState>,
    buttonByLabel: Map<String, Button>,
    seen: Set<Button>,
) {
    val measurer = rememberTextMeasurer()
    val styles = pillStyles()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val halfPx: Float
        val fullPx: Float
        with(LocalDensity.current) {
            val sidePadPx = (2 * PILL_SIDE_PAD_DP).dp.toPx()
            val gapPx = 8.dp.toPx()
            val rowPx = maxWidth.toPx()
            halfPx = (rowPx - gapPx) / 2f - sidePadPx
            fullPx = rowPx - sidePadPx
        }
        val places = items.map { item ->
            pillPlace(keycapWidthsPx(item.label, measurer, styles), halfPx, fullPx)
        }
        val rows = remember(places, items) { pillRows(places.map { it.fullRow }) }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (row in rows) {
                val full = Modifier.fillMaxWidth()
                if (row.size == 1) {
                    val item = items[row[0]]
                    val hit = buttonByLabel[item.label]?.let { it in seen } == true
                    KeycapTile(
                        item.label,
                        item.isDown,
                        hit,
                        styles[places[row[0]].styleIndex],
                        full,
                    )
                } else {
                    Row(full, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (i in row) {
                            val item = items[i]
                            val hit = buttonByLabel[item.label]?.let { it in seen } == true
                            KeycapTile(
                                item.label,
                                item.isDown,
                                hit,
                                styles[places[i].styleIndex],
                                Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 8-way compass rose for D-pad verification: lights cyan live, locks emerald when hit. */
@Composable
private fun DpadCompassReadout(current: Dpad, seen: Set<Dpad>) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (row in COMPASS_GRID) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (dir in row) {
                    DpadCell(dir, current, dir in seen, Modifier.weight(1f))
                }
            }
        }
        val hitsColor = if (seen.size == COMPASS_TARGET_COUNT) {
            BenchColors.Success
        } else {
            scheme.onSurfaceVariant
        }
        Text(
            stringResource(R.string.dpad_hits, seen.size),
            style = CodeChipStyle,
            color = hitsColor,
        )
    }
}

@Composable
private fun DpadCell(dir: Dpad, current: Dpad, hit: Boolean, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    if (dir == Dpad.NONE) {
        Box(
            modifier
                .heightIn(min = COMPASS_CELL_DP.dp)
                .clip(COMPASS_SHAPE)
                .background(scheme.surfaceContainerLow)
                .border(1.dp, scheme.outlineVariant, COMPASS_SHAPE),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                current.name,
                style = CodeChipStyle,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
            )
        }
        return
    }
    val active = current == dir
    val bg = when {
        active -> scheme.primary
        hit -> BenchColors.SuccessContainer
        else -> scheme.surfaceContainerHigh
    }
    val fg = when {
        active -> scheme.onPrimary
        hit -> BenchColors.OnSuccessContainer
        else -> scheme.onSurfaceVariant
    }
    val border = when {
        active -> scheme.primary
        hit -> BenchColors.Success
        else -> scheme.outline
    }
    Box(
        modifier
            .heightIn(min = COMPASS_CELL_DP.dp)
            .clip(COMPASS_SHAPE)
            .background(bg)
            .border(BORDER_STROKE_DP.dp, border, COMPASS_SHAPE),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (hit && !active) "✓ ${dir.name}" else dir.name,
            style = NumberStyle.copy(fontWeight = FontWeight.Bold),
            color = fg,
            maxLines = 1,
            softWrap = false,
        )
    }
}

private const val BORDER_STROKE_PX = 1.5f
private const val BORDER_STROKE_DP = 1.5f
private const val COMPASS_TARGET_COUNT = 8
private const val COMPACT_STAGE_HEIGHT_DP = 136

private fun stepReadoutPose(
    tracker: MotionPoseTracker,
    r: Readout.Bars,
    isAccel: Boolean,
    motion: Motion,
) = if (isAccel) {
    tracker.step(null, motion, SystemClock.uptimeMillis())
} else {
    tracker.step(motion, r.gravity, SystemClock.uptimeMillis(), r.gyroSamples)
}

@Composable
private fun MotionReadout(
    r: Readout.Bars,
    isAccel: Boolean,
    onResetGyro: () -> Unit,
    compact: Boolean,
) {
    val angles = r.angles
    val unit = if (r.isRawCounts) MotionUnit.RAW_COUNTS else MotionUnit.SI
    val motion = Motion(r.x, r.y, r.z, unit)
    val tracker = remember(isAccel) { MotionPoseTracker() }
    var resetTick by remember(isAccel) { mutableIntStateOf(0) }
    val pose = remember(r, resetTick) { stepReadoutPose(tracker, r, isAccel, motion) }
    val resetAll = {
        tracker.reset()
        resetTick += 1
        onResetGyro()
    }
    val status = dominantMotionSummary(
        gyro = if (isAccel) null else motion,
        accel = if (isAccel) motion else r.gravity,
        isYUp = pose.isYUp,
    )
    Motion3dStage(
        pose = pose,
        mode = if (isAccel) MotionStageMode.ACCEL else MotionStageMode.GYRO,
        statusText = status,
        stageHeightDp = COMPACT_STAGE_HEIGHT_DP,
        onReset = resetAll,
    )
    if (isAccel) {
        BubbleLevel(motion)
    } else if (angles != null) {
        GyroDials(r, angles, resetAll)
    }
    val cues = if (isAccel) {
        accelAxisCues(motion, r.scale, isYUp = pose.isYUp)
    } else {
        gyroAxisCues(motion, r.scale, isYUp = pose.isYUp)
    }
    AxisDirectionList(cues, colors = if (isAccel) ChartColors.Accel else ChartColors.Gyro)
    if (!compact) MotionExtraNotes(isAccel, r.isRawCounts)
}

@Composable
private fun MotionExtraNotes(isAccel: Boolean, isRawCounts: Boolean) {
    if (isRawCounts) {
        Text(
            stringResource(R.string.label_motion_raw),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    val hints = if (isAccel) {
        listOf(R.string.accel_hint_flat, R.string.accel_hint_edge)
    } else {
        listOf(R.string.gyro_hint_still, R.string.gyro_hint_turn)
    }
    for (hint in hints) {
        Text(stringResource(hint), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun FingerReadout(
    r: Readout.Finger,
    route: Route,
    compact: Boolean,
    challenge: CardChallengeSnapshot?,
) {
    TouchDot(listOfNotNull(r.touch), route)
    if (challenge != null) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MilestoneChip(stringResource(R.string.touch_down_tag), challenge.touchDown)
            MilestoneChip(stringResource(R.string.touch_drag_tag), challenge.touchMoved)
        }
    }
    val touch = r.touch ?: return
    if (compact) return
    AxesBars(
        listOf(
            AxisBar(
                "in.touch.x",
                "x",
                (touch.x - TOUCH_CENTRE) / TOUCH_CENTRE,
                1f,
                ChartColors.AxisX,
            ),
            AxisBar(
                "in.touch.y",
                "y",
                (touch.y - TOUCH_CENTRE) / TOUCH_CENTRE,
                1f,
                ChartColors.AxisY,
            ),
        ),
    )
}

@Composable
private fun TouchDot(touches: List<TouchPoint>, route: Route) {
    val state = PadState.EMPTY.copy(touches = touches)
    val ui = LiveUi(Frame(state, emptySet(), emptySet()), FeelFrame.EMPTY)
    TouchpadView(ui, null, route == Route.ANDROID)
}

@Composable
private fun BytesView(r: Readout.Bytes) {
    Text(r.hex, style = BIG_NUMBER, maxLines = 1, softWrap = false)
    Text(
        stringResource(R.string.readout_bytes_changed, r.changes),
        style = NumberStyle,
        maxLines = 1,
        softWrap = false,
    )
}
