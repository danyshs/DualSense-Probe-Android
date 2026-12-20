package dev.dsprobe.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.dsprobe.app.AppLimits
import dev.dsprobe.app.R
import dev.dsprobe.app.debug.AxisDirectionCue
import dev.dsprobe.app.debug.MotionPoseTracker
import dev.dsprobe.app.debug.accelAxisCues
import dev.dsprobe.app.debug.dominantMotionSummary
import dev.dsprobe.app.debug.gyroAxisCues
import dev.dsprobe.app.live.Motion
import dev.dsprobe.app.live.MotionUnit
import dev.dsprobe.app.ui.theme.AxisColors
import dev.dsprobe.app.ui.theme.ChartColors
import dev.dsprobe.app.ui.theme.CodeChipStyle

private const val GYRO_SCALE_FLOOR = 1f // rad/s
private const val ACCEL_SCALE_FLOOR = 4f // m/s2
private const val PLOT_HEIGHT_DP = 56
private const val PLOT_CORNER_PX = 8f
private const val ZERO_LINE_ALPHA = 0.35f
private const val TRACE_STROKE_PX = 2.8f

private class SensorSpec(
    val titleRes: Int,
    val scaleFloor: Float,
    val siUnitRes: Int,
    val colors: AxisColors,
)

private fun DrawScope.trace(
    history: List<Motion>,
    scale: Float,
    color: Color,
    pick: (Motion) -> Float,
) {
    if (history.size < 2) return
    val step = size.width / (AppLimits.MOTION_TRACE_SAMPLES_MAX - 1)
    var prev: Offset? = null
    for ((i, m) in history.withIndex()) {
        val point = Offset(i * step, size.height / 2f - pick(m) / scale * (size.height / 2f))
        prev?.let { drawLine(color, it, point, strokeWidth = TRACE_STROKE_PX) }
        prev = point
    }
}

@Composable
private fun SensorSection(spec: SensorSpec, history: List<Motion>, cues: List<AxisDirectionCue>) {
    val c = drawColors()
    val scheme = MaterialTheme.colorScheme
    val latest = history.lastOrNull()
    val scale = plotScale(history, spec.scaleFloor)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(spec.titleRes),
                style = MaterialTheme.typography.titleSmall,
                color = c.textDim,
            )
            val unitLabel = when (latest?.unit) {
                MotionUnit.RAW_COUNTS -> stringResource(R.string.motion_unit_raw)
                MotionUnit.SI -> stringResource(spec.siUnitRes)
                null -> stringResource(R.string.motion_waiting)
            }
            Text(unitLabel, style = CodeChipStyle, color = scheme.onSurfaceVariant)
        }
        AxisDirectionList(cues, colors = spec.colors)
        Canvas(Modifier.fillMaxWidth().height(PLOT_HEIGHT_DP.dp)) {
            val corner = CornerRadius(PLOT_CORNER_PX, PLOT_CORNER_PX)
            drawRoundRect(c.surfaceHigh, Offset.Zero, size, corner)
            drawLine(
                c.outline.copy(alpha = ZERO_LINE_ALPHA),
                Offset(0f, size.height / 2f),
                Offset(size.width, size.height / 2f),
                1f,
            )
            trace(history, scale, spec.colors.x) { it.x }
            trace(history, scale, spec.colors.y) { it.y }
            trace(history, scale, spec.colors.z) { it.z }
            drawRoundRect(c.outline, Offset.Zero, size, corner, style = Stroke(width = 1f))
        }
        if (latest != null && latest.unit == MotionUnit.RAW_COUNTS) {
            Text(
                stringResource(R.string.label_motion_raw),
                style = MaterialTheme.typography.bodyMedium,
                color = c.textDim,
            )
        } else if (latest == null) {
            Text(
                stringResource(R.string.motion_none),
                style = MaterialTheme.typography.bodyMedium,
                color = c.textDim,
            )
        }
    }
}

/** Live screen motion panel: 3D orientation stage plus directional X/Y/Z bars and rolling plots. */
@Composable
fun MotionTraces(ui: LiveUi, modifier: Modifier = Modifier) {
    val tracker = remember { MotionPoseTracker() }
    var resetTick by remember { mutableIntStateOf(0) }
    val gyro = ui.frame.state.gyro
    val accel = ui.frame.state.accel
    val pose = remember(ui.feel.nowMs, resetTick) {
        if (resetTick >= 0) {
            tracker.step(gyro, accel, ui.feel.nowMs, ui.frame.gyroSamples)
        } else {
            error("unreachable")
        }
    }
    val summary = dominantMotionSummary(gyro, accel, isYUp = pose.isYUp)
    val gyroCues = gyroAxisCues(
        gyro,
        plotScale(ui.feel.gyroHistory, GYRO_SCALE_FLOOR),
        isYUp = pose.isYUp,
    )
    val accelCues = accelAxisCues(
        accel,
        plotScale(ui.feel.accelHistory, ACCEL_SCALE_FLOOR),
        isYUp = pose.isYUp,
    )
    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Motion3dStage(
            pose = pose,
            mode = MotionStageMode.COMBINED,
            statusText = summary,
            onReset = {
                tracker.reset()
                resetTick += 1
            },
        )
        SensorSection(
            spec = SensorSpec(
                R.string.label_gyro,
                GYRO_SCALE_FLOOR,
                R.string.motion_unit_rad_s,
                ChartColors.Gyro,
            ),
            history = ui.feel.gyroHistory,
            cues = gyroCues,
        )
        SensorSection(
            spec = SensorSpec(
                R.string.label_accel,
                ACCEL_SCALE_FLOOR,
                R.string.motion_unit_m_s2,
                ChartColors.Accel,
            ),
            history = ui.feel.accelHistory,
            cues = accelCues,
        )
    }
}
