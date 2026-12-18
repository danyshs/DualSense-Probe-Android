package dev.dsprobe.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.dsprobe.app.AppLimits
import dev.dsprobe.app.R
import dev.dsprobe.app.ui.theme.BenchColors
import dev.dsprobe.app.ui.theme.CodeChipStyle
import dev.dsprobe.app.ui.theme.NumberStyle
import kotlin.math.roundToInt
import kotlin.math.sqrt

private const val RIM_PX = 4.5f
private const val DOT_PX = 12f
private const val TRAIL_DOT_RATIO = 0.65f
private const val TRAIL_ALPHA_MAX = 0.45f
private const val INNER_RING_RATIO = 0.5f
private const val RETICLE_ALPHA = 0.45f
private const val RETICLE_STROKE_PX = 1.5f
private const val BYTE_MAX = 255f

/**
 * A stick calibration reticle: crosshair, 50% ring, fading trail, live dot, and normalized + raw
 * byte coordinates.
 */
@Composable
fun StickView(
    label: String,
    x: Float,
    y: Float,
    trail: List<TrailPoint>,
    nowMs: Long,
    modifier: Modifier = Modifier,
    showRawByte: Boolean = false,
) {
    val c = drawColors()
    val atRim = sqrt(x * x + y * y) >= AppLimits.STICK_FULL_DEFLECTION_RATIO_MIN
    Column(
        modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (label.isNotEmpty()) {
            Text(label, style = MaterialTheme.typography.titleSmall, color = c.textDim)
        }
        Canvas(Modifier.fillMaxWidth().aspectRatio(1f)) {
            val radius = size.minDimension / 2f - RIM_PX
            drawCircle(c.surfaceHigh, radius, center)
            val reticle = c.outline.copy(alpha = RETICLE_ALPHA)
            drawCircle(
                reticle,
                radius * INNER_RING_RATIO,
                center,
                style = Stroke(width = RETICLE_STROKE_PX),
            )
            drawLine(
                reticle,
                Offset(center.x - radius, center.y),
                Offset(center.x + radius, center.y),
                RETICLE_STROKE_PX,
            )
            drawLine(
                reticle,
                Offset(center.x, center.y - radius),
                Offset(center.x, center.y + radius),
                RETICLE_STROKE_PX,
            )
            drawCircle(
                if (atRim) BenchColors.Success else c.outline,
                radius,
                center,
                style = Stroke(width = RIM_PX),
            )
            for (p in trail) {
                val age = (nowMs - p.atMs).toFloat() / AppLimits.STICK_TRAIL_MS
                drawCircle(
                    c.accent.copy(alpha = (1f - age).coerceIn(0f, 1f) * TRAIL_ALPHA_MAX),
                    DOT_PX * TRAIL_DOT_RATIO,
                    center + Offset(p.x, p.y) * radius,
                )
            }
            val dotColor = if (atRim) BenchColors.Success else c.accent
            drawCircle(dotColor, DOT_PX, center + Offset(x, y) * radius)
        }
        Text(
            stringResource(R.string.stick_values, signed(x), signed(y)),
            style = NumberStyle,
            maxLines = 1,
            softWrap = false,
        )
        if (showRawByte) {
            val rawX = ((x + 1f) / 2f * BYTE_MAX).roundToInt()
            val rawY = ((y + 1f) / 2f * BYTE_MAX).roundToInt()
            Text(
                stringResource(R.string.live_raw_pair, rawX, rawY),
                style = CodeChipStyle,
                color = c.textDim,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}
