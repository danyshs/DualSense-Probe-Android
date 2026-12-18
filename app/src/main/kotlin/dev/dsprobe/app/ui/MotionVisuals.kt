package dev.dsprobe.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.dsprobe.app.AppLimits
import dev.dsprobe.app.R
import dev.dsprobe.app.debug.Angles
import dev.dsprobe.app.debug.Readout
import dev.dsprobe.app.debug.bubbleOf
import dev.dsprobe.app.live.Motion
import dev.dsprobe.app.live.MotionUnit
import dev.dsprobe.app.ui.theme.ChartColors
import dev.dsprobe.app.ui.theme.CodeChipStyle
import dev.dsprobe.app.ui.theme.NumberStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private const val LEVEL_SIZE_DP = 148
private const val Z_BAR_WIDTH_DP = 18
private const val Z_BAR_CORNER_PX = 5f
private const val Z_CENTER_TICK_PX = 2f
private const val Z_MIN_SPAN_PX = 2f
private const val Z_SCALE_RAW = 10_000f
private const val DIAL_SIZE_DP = 84
private const val STILL_DOT_DP = 16
private const val STROKE_PX = 3f
private const val DIAL_ARC_STROKE_PX = 6f
private const val DIAL_ARC_ALPHA = 0.28f
private const val DIAL_START_TOP_DEG = -90f
private const val DOT_RADIUS_RATIO = 0.08f
private const val TRAVEL_RATIO = 0.85f // the dot and needle never leave the ring
private const val ARROW_HEAD_RATIO = 0.12f
private const val ARROW_HEAD_SPREAD_RAD = 0.5f
private const val DEG_TO_RAD = 0.017453292f
private const val HALF_RATIO = 0.5f

/** A line from [from] to [to] with a small head at [to]. */
private fun DrawScope.arrow(colour: Color, from: Offset, to: Offset) {
    drawLine(colour, from, to, STROKE_PX)
    val backX = from.x - to.x
    val backY = from.y - to.y
    if (hypot(backX, backY) == 0f) return
    val head = size.minDimension * ARROW_HEAD_RATIO
    val base = atan2(backY, backX)
    for (side in listOf(-ARROW_HEAD_SPREAD_RAD, ARROW_HEAD_SPREAD_RAD)) {
        val tip = Offset(to.x + head * cos(base + side), to.y + head * sin(base + side))
        drawLine(colour, to, tip, STROKE_PX)
    }
}

private fun DrawScope.ring(c: DrawColors) {
    val centre = Offset(size.width * HALF_RATIO, size.height * HALF_RATIO)
    drawCircle(c.surfaceHigh, size.minDimension * HALF_RATIO, centre)
    drawCircle(c.outline, size.minDimension * HALF_RATIO, centre, style = Stroke(STROKE_PX))
}

@Composable
private fun totalText(m: Motion, total: Float): String = if (m.unit == MotionUnit.SI) {
    stringResource(R.string.accel_total_si, String.format(Locale.ROOT, "%.2f", total))
} else {
    stringResource(R.string.accel_total_raw, String.format(Locale.ROOT, "%.0f", total))
}

@Composable
private fun BubbleDisc(m: Motion, description: String) {
    val c = drawColors()
    val bubble = bubbleOf(m)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            stringResource(R.string.motion_axis_minus_x),
            style = CodeChipStyle,
            color = ChartColors.AccelX,
        )
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                stringResource(R.string.motion_axis_plus_y),
                style = CodeChipStyle,
                color = ChartColors.AccelY,
            )
            Box(contentAlignment = Alignment.Center) {
                Canvas(
                    Modifier
                        .size(LEVEL_SIZE_DP.dp)
                        .semantics { contentDescription = description },
                ) {
                    ring(c)
                    val centre = Offset(size.width * HALF_RATIO, size.height * HALF_RATIO)
                    val reach = size.minDimension * HALF_RATIO * TRAVEL_RATIO
                    drawLine(c.outline, Offset(centre.x, 0f), Offset(centre.x, size.height))
                    drawLine(c.outline, Offset(0f, centre.y), Offset(size.width, centre.y))
                    // the pad's y runs up the screen
                    val dot = Offset(centre.x + bubble.dx * reach, centre.y - bubble.dy * reach)
                    val down = Offset(centre.x - bubble.dx * reach, centre.y + bubble.dy * reach)
                    arrow(c.warn, centre, down)
                    drawCircle(c.accent, size.minDimension * DOT_RADIUS_RATIO, dot)
                }
            }
            Text(
                stringResource(R.string.motion_axis_minus_y),
                style = CodeChipStyle,
                color = ChartColors.AccelY,
            )
        }
        Text(
            stringResource(R.string.motion_axis_plus_x),
            style = CodeChipStyle,
            color = ChartColors.AccelX,
        )
    }
}

@Composable
private fun ZVerticalGauge(m: Motion) {
    val c = drawColors()
    val ref = if (m.unit == MotionUnit.SI) AppLimits.ACCEL_REST_M_PER_S2 else Z_SCALE_RAW
    val ratio = (m.z / ref).coerceIn(-1f, 1f)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            stringResource(R.string.motion_z_up),
            style = CodeChipStyle,
            color = ChartColors.AccelZ,
        )
        Canvas(Modifier.width(Z_BAR_WIDTH_DP.dp).height(LEVEL_SIZE_DP.dp)) {
            val corner = CornerRadius(Z_BAR_CORNER_PX, Z_BAR_CORNER_PX)
            drawRoundRect(c.surfaceHigh, Offset.Zero, size, corner)
            val half = size.height * HALF_RATIO
            val span = ratio * half
            if (abs(span) >= Z_MIN_SPAN_PX) {
                val topY = if (span >= 0f) half - span else half
                drawRect(ChartColors.AccelZ, Offset(0f, topY), Size(size.width, abs(span)))
            }
            drawRect(
                c.outline,
                Offset(0f, half - Z_CENTER_TICK_PX * HALF_RATIO),
                Size(size.width, Z_CENTER_TICK_PX),
            )
            drawRoundRect(c.outline, Offset.Zero, size, corner, style = Stroke(width = 1f))
        }
        Text(
            stringResource(R.string.motion_z_down),
            style = CodeChipStyle,
            color = ChartColors.AccelZ,
        )
    }
}

/**
 * A bubble level for the accelerometer with X/Y edge tags and a vertical Z gauge so tilts and
 * upside-down flips are immediately legible.
 */
@Composable
fun BubbleLevel(m: Motion) {
    val c = drawColors()
    val bubble = bubbleOf(m)
    val description = stringResource(R.string.accel_level_cd)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BubbleDisc(m, description)
            ZVerticalGauge(m)
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.accel_down),
                color = c.warn,
                style = MaterialTheme.typography.titleSmall,
            )
            Text(totalText(m, bubble.total), style = NumberStyle)
        }
    }
}

@Composable
private fun Dial(label: String, subtitle: String, angleDeg: Float, colour: Color) {
    val c = drawColors()
    val description = stringResource(R.string.gyro_dial_cd, label)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Canvas(Modifier.size(DIAL_SIZE_DP.dp).semantics { contentDescription = description }) {
            ring(c)
            val centre = Offset(size.width * HALF_RATIO, size.height * HALF_RATIO)
            val radius = size.minDimension * HALF_RATIO * TRAVEL_RATIO
            if (abs(angleDeg) > 1f) {
                val inset = size.minDimension * (HALF_RATIO - HALF_RATIO * TRAVEL_RATIO)
                val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
                drawArc(
                    color = colour.copy(alpha = DIAL_ARC_ALPHA),
                    startAngle = DIAL_START_TOP_DEG,
                    sweepAngle = angleDeg,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = DIAL_ARC_STROKE_PX, cap = StrokeCap.Round),
                )
            }
            // 0 is straight up, positive turns clockwise
            val rad = angleDeg * DEG_TO_RAD
            val tip = Offset(centre.x + radius * sin(rad), centre.y - radius * cos(rad))
            val markEnd = Offset(centre.x, size.height * DOT_RADIUS_RATIO)
            drawLine(c.outline, Offset(centre.x, 0f), markEnd)
            drawLine(colour, centre, tip, STROKE_PX * 2f, cap = StrokeCap.Round)
        }
        Text(
            String.format(Locale.ROOT, "%s %+4.0f°", label, angleDeg),
            style = NumberStyle,
            maxLines = 1,
            softWrap = false,
        )
        Text(
            subtitle,
            style = CodeChipStyle,
            color = c.textDim,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun StillLight(isStill: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(STILL_DOT_DP.dp)) {
            drawCircle(if (isStill) scheme.primary else scheme.outlineVariant)
        }
        Text(
            stringResource(if (isStill) R.string.gyro_still else R.string.gyro_moving),
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/**
 * Three dials turned by the angle each axis has integrated since the card opened, a still light,
 * and Reset.
 */
@Composable
fun GyroDials(r: Readout.Bars, angles: Angles, onReset: () -> Unit) {
    val subX = if (r.isRawCounts) "X" else stringResource(R.string.motion_dial_pitch)
    val subY = if (r.isRawCounts) "Y" else stringResource(R.string.motion_dial_roll)
    val subZ = if (r.isRawCounts) "Z" else stringResource(R.string.motion_dial_yaw)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            Dial("x", subX, angles.x, ChartColors.AxisX)
            Dial("y", subY, angles.y, ChartColors.AxisY)
            Dial("z", subZ, angles.z, ChartColors.AxisZ)
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StillLight(r.isStill)
            QuietButton(onReset) { OneLine(R.string.gyro_reset) }
        }
        if (r.isRawCounts) {
            Text(
                stringResource(R.string.gyro_raw_note),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
