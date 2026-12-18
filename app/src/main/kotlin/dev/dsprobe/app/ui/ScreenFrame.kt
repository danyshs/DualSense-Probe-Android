package dev.dsprobe.app.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.dsprobe.app.R
import dev.dsprobe.app.audio.LocalSfx
import dev.dsprobe.app.audio.SoundEffect
import dev.dsprobe.app.output.maskToLeds
import dev.dsprobe.app.output.toggleLed
import dev.dsprobe.app.ui.theme.NumberStyle

private const val NAV_ICON_DP = 20
private const val NAV_STROKE_PX = 2.4f
private const val NAV_INDICATOR_WIDTH_DP = 24
private const val NAV_INDICATOR_HEIGHT_DP = 2.5f
private const val LED_PITCH_STEP = 0.08f
private val NAV_ITEM_SHAPE = RoundedCornerShape(8.dp)
private val NAV_INDICATOR_SHAPE = RoundedCornerShape(2.dp)

private const val PAD_BODY_LEFT = 0.08f
private const val PAD_BODY_TOP = 0.24f
private const val PAD_BODY_WIDTH = 0.84f
private const val PAD_BODY_HEIGHT = 0.52f
private const val PAD_BODY_CORNER = 0.22f
private const val PAD_DOT_RADIUS = 0.055f
private val PAD_DPAD_LINES = listOf(
    Offset(0.24f, 0.50f) to Offset(0.40f, 0.50f),
    Offset(0.32f, 0.42f) to Offset(0.32f, 0.58f),
)
private val PAD_FACE_DOTS = listOf(Offset(0.68f, 0.44f), Offset(0.76f, 0.56f))

private const val SLIDER_START_X = 0.10f
private const val SLIDER_END_X = 0.90f
private const val SLIDER_KNOB_RADIUS = 0.09f
private val SLIDER_ROWS = listOf(0.28f to 0.34f, 0.52f to 0.68f, 0.76f to 0.46f)

private const val TARGET_RING_RADIUS = 0.36f
private const val TARGET_CENTER_RADIUS = 0.11f
private val TARGET_TICKS = listOf(
    Offset(0.50f, 0.00f) to Offset(0.50f, 0.22f),
    Offset(0.50f, 0.78f) to Offset(0.50f, 1.00f),
    Offset(0.00f, 0.50f) to Offset(0.22f, 0.50f),
    Offset(0.78f, 0.50f) to Offset(1.00f, 0.50f),
)

private val TRACE_WAVE = listOf(
    Offset(0.08f, 0.56f),
    Offset(0.30f, 0.56f),
    Offset(0.44f, 0.20f),
    Offset(0.60f, 0.80f),
    Offset(0.74f, 0.44f),
    Offset(0.92f, 0.44f),
)

private data class NavDestination(val screen: Screen, @param:StringRes val labelRes: Int)

private val BENCH_DESTINATIONS = listOf(
    NavDestination(Screen.LIVE, R.string.nav_live),
    NavDestination(Screen.OUTPUTS, R.string.nav_outputs),
    NavDestination(Screen.GUIDED, R.string.nav_guided),
    NavDestination(Screen.DEBUG, R.string.nav_debug),
)

/** Compact 4-destination bottom bench bar so every tool stays one thumb-tap away. */
@Composable
fun BenchBottomBar(current: Screen, onSelect: (Screen) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val sfx = LocalSfx.current
    Column(Modifier.fillMaxWidth().background(scheme.surfaceContainerLow)) {
        HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (dest in BENCH_DESTINATIONS) {
                val active = current == dest.screen
                val tint = if (active) scheme.primary else scheme.onSurfaceVariant
                val bg = if (active) scheme.surfaceContainerHigh else Color.Transparent
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = TOUCH_TARGET_DP.dp)
                        .clip(NAV_ITEM_SHAPE)
                        .background(bg)
                        .clickable(role = Role.Tab) {
                            if (!active) {
                                sfx.play(SoundEffect.UI_TAP)
                                onSelect(dest.screen)
                            }
                        }
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        Modifier
                            .width(NAV_INDICATOR_WIDTH_DP.dp)
                            .height(NAV_INDICATOR_HEIGHT_DP.dp)
                            .background(
                                if (active) scheme.primary else Color.Transparent,
                                NAV_INDICATOR_SHAPE,
                            ),
                    )
                    NavGlyph(dest.screen, tint)
                    Text(
                        stringResource(dest.labelRes),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = tint,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

@Composable
private fun NavGlyph(screen: Screen, tint: Color) {
    Canvas(Modifier.size(NAV_ICON_DP.dp)) {
        when (screen) {
            Screen.LIVE -> drawGamepadGlyph(tint)
            Screen.OUTPUTS -> drawSlidersGlyph(tint)
            Screen.GUIDED -> drawTargetGlyph(tint)
            else -> drawTraceGlyph(tint)
        }
    }
}

private fun DrawScope.drawGamepadGlyph(tint: Color) {
    val w = size.width
    val h = size.height
    drawRoundRect(
        color = tint,
        topLeft = Offset(w * PAD_BODY_LEFT, h * PAD_BODY_TOP),
        size = Size(w * PAD_BODY_WIDTH, h * PAD_BODY_HEIGHT),
        cornerRadius = CornerRadius(h * PAD_BODY_CORNER, h * PAD_BODY_CORNER),
        style = Stroke(NAV_STROKE_PX),
    )
    for ((a, b) in PAD_DPAD_LINES) {
        drawLine(
            tint,
            Offset(w * a.x, h * a.y),
            Offset(w * b.x, h * b.y),
            NAV_STROKE_PX,
            StrokeCap.Round,
        )
    }
    for (pt in PAD_FACE_DOTS) drawCircle(tint, w * PAD_DOT_RADIUS, Offset(w * pt.x, h * pt.y))
}

private fun DrawScope.drawSlidersGlyph(tint: Color) {
    val w = size.width
    val h = size.height
    for ((y, knobX) in SLIDER_ROWS) {
        drawLine(
            tint,
            Offset(w * SLIDER_START_X, h * y),
            Offset(w * SLIDER_END_X, h * y),
            NAV_STROKE_PX,
            StrokeCap.Round,
        )
        drawCircle(tint, w * SLIDER_KNOB_RADIUS, Offset(w * knobX, h * y))
    }
}

private fun DrawScope.drawTargetGlyph(tint: Color) {
    val w = size.width
    val h = size.height
    drawCircle(tint, size.minDimension * TARGET_RING_RADIUS, center, style = Stroke(NAV_STROKE_PX))
    drawCircle(tint, size.minDimension * TARGET_CENTER_RADIUS, center)
    for ((a, b) in TARGET_TICKS) {
        drawLine(tint, Offset(w * a.x, h * a.y), Offset(w * b.x, h * b.y), NAV_STROKE_PX)
    }
}

private fun DrawScope.drawTraceGlyph(tint: Color) {
    val w = size.width
    val h = size.height
    for (i in 0 until TRACE_WAVE.size - 1) {
        val a = TRACE_WAVE[i]
        val b = TRACE_WAVE[i + 1]
        drawLine(
            tint,
            Offset(w * a.x, h * a.y),
            Offset(w * b.x, h * b.y),
            NAV_STROKE_PX,
            StrokeCap.Round,
        )
    }
}

/** Top bar with screen title, optional back action, and right-aligned actions + sound toggle. */
@Composable
fun TopBar(
    @StringRes titleRes: Int,
    modifier: Modifier = Modifier,
    onUp: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (onUp != null) {
            QuietButton(onUp) { OneLine(R.string.nav_back) }
        }
        Text(
            stringResource(titleRes),
            Modifier.weight(1f),
            style = MaterialTheme.typography.headlineSmall,
            maxLines = 1,
        )
        trailing?.invoke()
        SoundToggleButton()
    }
}

/** The bar of a focused screen with a close icon, title, optional action, and sound toggle. */
@Composable
fun CloseBar(
    @StringRes titleRes: Int,
    closeDescriptionRes: Int,
    onClose: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    val sfx = LocalSfx.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        IconButton(
            onClick = {
                sfx.play(SoundEffect.UI_TAP)
                onClose()
            },
            modifier = Modifier.size(TOUCH_TARGET_DP.dp),
        ) {
            Icon(Icons.Filled.Close, stringResource(closeDescriptionRes))
        }
        Text(
            stringResource(titleRes),
            Modifier.weight(1f),
            style = MaterialTheme.typography.headlineSmall,
            maxLines = 1,
        )
        trailing?.invoke()
        SoundToggleButton()
    }
}

/**
 * The five player LEDs as dots in a row, lit or not, each a tap target of 48 dp that flips its LED.
 */
@Composable
fun PlayerLedDots(mask: Int, enabled: Boolean, onChange: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val sfx = LocalSfx.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        maskToLeds(mask).forEachIndexed { index, lit ->
            val description = stringResource(
                if (lit) R.string.led_cd_on else R.string.led_cd_off,
                index + 1,
            )
            Box(
                Modifier.size(TOUCH_TARGET_DP.dp).clip(CircleShape)
                    .background(if (lit) scheme.primary else scheme.surfaceContainerHigh)
                    .border(
                        2.dp,
                        if (enabled) scheme.outline else scheme.outlineVariant,
                        CircleShape,
                    )
                    .toggleable(
                        value = lit,
                        enabled = enabled,
                        role = Role.Switch,
                        onValueChange = {
                            sfx.play(SoundEffect.OUTPUT_FIRE, rate = 1f + index * LED_PITCH_STEP)
                            onChange(toggleLed(mask, index))
                        },
                    )
                    .semantics { contentDescription = description },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    (index + 1).toString(),
                    style = NumberStyle,
                    fontWeight = FontWeight.Bold,
                    color = if (lit) scheme.onPrimary else scheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * "Did the pad react?" with three full-width answers; [picked] is the answer already given, if any.
 */
@Composable
fun ReactionRow(picked: Int?, onYes: () -> Unit, onNo: () -> Unit, onNotSure: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val each = Modifier.weight(1f)
        val options = listOf(
            Triple(R.string.reaction_yes, onYes, SoundEffect.VERDICT_YES),
            Triple(R.string.reaction_no, onNo, SoundEffect.VERDICT_NO),
            Triple(R.string.reaction_not_sure, onNotSure, SoundEffect.UI_TAP),
        )
        for ((labelRes, onPick, sound) in options) {
            if (picked == labelRes) {
                TonalButton(onPick, each, sound = sound) { OneLine(labelRes) }
            } else {
                QuietButton(onPick, each, sound = sound) { OneLine(labelRes) }
            }
        }
    }
}
