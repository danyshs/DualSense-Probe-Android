package dev.dsprobe.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.dsprobe.app.AppLimits
import dev.dsprobe.app.R
import dev.dsprobe.app.live.TouchPoint
import dev.dsprobe.app.ui.theme.BenchColors
import dev.dsprobe.app.ui.theme.NumberStyle
import dev.dsprobe.pad.Limits

private const val PAD_ASPECT = 1919f / 1079f
private const val FINGER_PX = 16f
private const val FINGER_RING_PX = 24f
private const val RIPPLE_RADIUS_PX = 90f
private const val TRAIL_DOT_PER_FINGER = 0.6f
private const val TRAIL_ALPHA_MAX = 0.4f
private const val LOCK_INSET_PER_LOCK = 1.5f
private const val FRAME_STROKE_PX = 2f
private const val FRAME_CORNER_PX = 10f
private const val RIPPLE_STROKE_PX = 3.5f
private const val GRID_ALPHA = 0.22f
private const val LOCK_PX = 26f
private const val TOUCH_LINES = 2
private val GRID_COLS = listOf(0.25f, 0.50f, 0.75f)
private val GRID_ROWS = listOf(0.50f)

/**
 * Up to two fingers and a click ripple on a 1920x1080 reference plane. In Android mode the dot is
 * Android's mouse pointer scaled to the rectangle.
 */
@Composable
fun TouchpadView(
    ui: LiveUi,
    lockedReason: Int?,
    androidMode: Boolean,
    modifier: Modifier = Modifier,
    showTitle: Boolean = true,
) {
    val c = drawColors()
    val touches = ui.frame.state.touches
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (showTitle || touches.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showTitle) {
                    Text(
                        stringResource(R.string.label_touchpad),
                        style = MaterialTheme.typography.titleSmall,
                        color = c.textDim,
                    )
                }
                if (touches.isNotEmpty()) {
                    StatusBadge(
                        text = "${touches.size} active",
                        containerColor = BenchColors.SuccessContainer,
                        contentColor = BenchColors.OnSuccessContainer,
                    )
                }
            }
        }
        TouchpadCanvas(ui, c, lockedReason != null)
        if (androidMode) {
            Text(
                stringResource(R.string.touchpad_android_note),
                style = MaterialTheme.typography.bodyMedium,
                color = c.textDim,
            )
        }
        Text(
            touchText(touches),
            style = NumberStyle,
            minLines = TOUCH_LINES,
            maxLines = TOUCH_LINES,
            softWrap = false,
        )
        if (lockedReason != null) {
            Text(
                stringResource(lockedReason),
                style = MaterialTheme.typography.bodyMedium,
                color = c.textDim,
            )
        }
    }
}

@Composable
private fun TouchpadCanvas(ui: LiveUi, c: DrawColors, isLocked: Boolean) {
    val touches = ui.frame.state.touches
    Canvas(Modifier.fillMaxWidth().aspectRatio(PAD_ASPECT)) {
        val corner = CornerRadius(FRAME_CORNER_PX, FRAME_CORNER_PX)
        drawRoundRect(c.surfaceHigh, Offset.Zero, size, corner)
        val grid = c.outline.copy(alpha = GRID_ALPHA)
        for (fx in GRID_COLS) {
            drawLine(grid, Offset(size.width * fx, 0f), Offset(size.width * fx, size.height), 1f)
        }
        for (fy in GRID_ROWS) {
            drawLine(grid, Offset(0f, size.height * fy), Offset(size.width, size.height * fy), 1f)
        }
        drawRoundRect(
            c.outline,
            Offset.Zero,
            size,
            corner,
            style = Stroke(width = FRAME_STROKE_PX),
        )
        for (p in ui.feel.touchTrail) {
            val age = (ui.feel.nowMs - p.atMs).toFloat() / AppLimits.STICK_TRAIL_MS
            drawCircle(
                c.accent.copy(alpha = (1f - age).coerceIn(0f, 1f) * TRAIL_ALPHA_MAX),
                FINGER_PX * TRAIL_DOT_PER_FINGER,
                Offset(p.x * size.width, p.y * size.height),
            )
        }
        for (r in ui.feel.ripples) {
            val ageMs = (ui.feel.nowMs - r.atMs).toFloat()
            val progress = (ageMs / AppLimits.CLICK_RIPPLE_MS).coerceIn(0f, 1f)
            drawCircle(
                c.accent.copy(alpha = 1f - progress),
                RIPPLE_RADIUS_PX * progress,
                Offset(r.x * size.width, r.y * size.height),
                style = Stroke(width = RIPPLE_STROKE_PX),
            )
        }
        touches.forEachIndexed { idx, t ->
            val color = if (idx == 0) c.accent else BenchColors.Success
            val pos = Offset(t.x * size.width, t.y * size.height)
            drawCircle(color.copy(alpha = GRID_ALPHA), FINGER_RING_PX, pos)
            drawCircle(color, FINGER_PX, pos)
        }
        if (isLocked) {
            val inset = LOCK_PX * LOCK_INSET_PER_LOCK
            drawLock(c, Offset(size.width - inset, inset), LOCK_PX)
        }
    }
}

@Composable
private fun touchText(touches: List<TouchPoint>): String {
    if (touches.isEmpty()) return stringResource(R.string.touch_none)
    val parts = ArrayList<String>(touches.size)
    for (t in touches) {
        parts.add(
            if (t.isPointer) {
                stringResource(R.string.touch_pointer, signed(t.x), signed(t.y))
            } else {
                stringResource(
                    R.string.touch_finger,
                    t.id,
                    Math.round(t.x * Limits.TOUCH_X_PX_MAX),
                    Math.round(t.y * Limits.TOUCH_Y_PX_MAX),
                )
            },
        )
    }
    return parts.joinToString("\n")
}
