package dev.dsprobe.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import dev.dsprobe.app.ui.theme.BenchColors
import dev.dsprobe.app.ui.theme.NumberStyle
import java.util.Locale
import kotlin.math.roundToInt

private const val TRIGGER_COUNTS_MAX = 255
private const val PERCENT_MAX = 100
private const val MARKER_PX = 4f
private const val TRACK_CORNER_PX = 8f
private const val TRACK_STROKE_PX = 1.5f
private const val TICK_ALPHA = 0.45f
private const val TRIGGER_FULL_RATIO = 0.96f
private const val TRIGGER_COLUMN_DP = 76
private const val TRIGGER_BAR_WIDTH_DP = 28
private const val TRIGGER_BAR_HEIGHT_DP = 136
private val SCALE_TICKS = listOf(0.25f, 0.50f, 0.75f)

/**
 * The marker's top edge, or null when the bar can't fit it. Below MARKER_PX the coerceIn range
 * would be empty and throw (the layout squeeze that crashed the live readout).
 */
internal fun markerTopY(heightPx: Float, peak: Float): Float? {
    if (heightPx < MARKER_PX) return null
    return (heightPx * (1f - peak)).coerceIn(0f, heightPx - MARKER_PX)
}

/** A filling trigger gauge with quarter-scale ticks, peak hold bar, and 0-255 / percent readout. */
@Composable
fun TriggerBar(label: String, value: Float, peak: Peak, modifier: Modifier = Modifier) {
    val c = drawColors()
    val counts = (value * TRIGGER_COUNTS_MAX).roundToInt()
    val percent = (value * PERCENT_MAX).roundToInt()
    val isFull = value >= TRIGGER_FULL_RATIO
    Column(
        modifier.width(TRIGGER_COLUMN_DP.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.titleSmall,
            color = if (isFull) BenchColors.Success else c.textDim,
        )
        Canvas(Modifier.width(TRIGGER_BAR_WIDTH_DP.dp).height(TRIGGER_BAR_HEIGHT_DP.dp)) {
            val markerY = markerTopY(size.height, peak.value) ?: return@Canvas
            val corner = CornerRadius(TRACK_CORNER_PX, TRACK_CORNER_PX)
            drawRoundRect(c.surfaceHigh, Offset.Zero, size, corner)
            val fill = size.height * value
            if (fill > 0f) {
                drawRoundRect(
                    if (isFull) BenchColors.Success else c.accent,
                    Offset(0f, size.height - fill),
                    Size(size.width, fill),
                    corner,
                )
            }
            val tickColor = c.outline.copy(alpha = TICK_ALPHA)
            for (frac in SCALE_TICKS) {
                val y = size.height * frac
                drawLine(tickColor, Offset(0f, y), Offset(size.width, y), 1f)
            }
            if (peak.value > 0f) {
                drawRect(c.text, Offset(0f, markerY), Size(size.width, MARKER_PX))
            }
            drawRoundRect(
                if (isFull) BenchColors.Success else c.outline,
                Offset.Zero,
                size,
                corner,
                style = Stroke(width = TRACK_STROKE_PX),
            )
        }
        Text(
            String.format(Locale.ROOT, "%3d %3d%%", counts, percent),
            style = NumberStyle,
            maxLines = 1,
            softWrap = false,
        )
    }
}
