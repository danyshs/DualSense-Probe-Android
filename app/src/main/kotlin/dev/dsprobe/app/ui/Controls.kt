package dev.dsprobe.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.dsprobe.app.R
import dev.dsprobe.app.audio.LocalSfx
import dev.dsprobe.app.audio.SoundEffect
import dev.dsprobe.app.ui.theme.CodeChipStyle

/** The smallest a tappable control may be, on each side. */
const val TOUCH_TARGET_DP = 48

private val BUTTON_SHAPE = RoundedCornerShape(8.dp)
private val CARD_SHAPE = RoundedCornerShape(12.dp)
private val BADGE_SHAPE = RoundedCornerShape(6.dp)
private val MIN_BUTTON = Modifier.heightIn(min = TOUCH_TARGET_DP.dp)

private const val SPEAKER_ICON_DP = 16
private const val SPEAKER_STROKE_PX = 2.2f

private val SPEAKER_CONE = listOf(
    Offset(0.10f, 0.36f),
    Offset(0.32f, 0.36f),
    Offset(0.56f, 0.16f),
    Offset(0.56f, 0.84f),
    Offset(0.32f, 0.64f),
    Offset(0.10f, 0.64f),
)
private val SPEAKER_WAVES = listOf(
    Offset(0.72f, 0.32f) to Offset(0.72f, 0.68f),
    Offset(0.88f, 0.20f) to Offset(0.88f, 0.80f),
)
private val SPEAKER_MUTE_CROSS = listOf(
    Offset(0.68f, 0.30f) to Offset(0.94f, 0.70f),
    Offset(0.94f, 0.30f) to Offset(0.68f, 0.70f),
)

/** The primary filled button of a screen, with tactile tap feedback. */
@Composable
fun PrimaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    sound: SoundEffect? = SoundEffect.UI_TAP,
    content: @Composable RowScope.() -> Unit,
) {
    val sfx = LocalSfx.current
    Button(
        onClick = {
            sound?.let { sfx.play(it) }
            onClick()
        },
        modifier = modifier.then(MIN_BUTTON),
        enabled = enabled,
        shape = BUTTON_SHAPE,
        content = content,
    )
}

/** A quieter tonal button for secondary actions. */
@Composable
fun TonalButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    sound: SoundEffect? = SoundEffect.UI_TAP,
    content: @Composable RowScope.() -> Unit,
) {
    val sfx = LocalSfx.current
    FilledTonalButton(
        onClick = {
            sound?.let { sfx.play(it) }
            onClick()
        },
        modifier = modifier.then(MIN_BUTTON),
        enabled = enabled,
        shape = BUTTON_SHAPE,
        content = content,
    )
}

/** An outlined button for choices and secondary actions. */
@Composable
fun QuietButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    sound: SoundEffect? = SoundEffect.UI_TAP,
    content: @Composable RowScope.() -> Unit,
) {
    val sfx = LocalSfx.current
    OutlinedButton(
        onClick = {
            sound?.let { sfx.play(it) }
            onClick()
        },
        modifier = modifier.then(MIN_BUTTON),
        enabled = enabled,
        shape = BUTTON_SHAPE,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        content = content,
    )
}

/** A button label: one line, words never broken. */
@Composable
fun OneLine(textRes: Int) {
    Text(stringResource(textRes), maxLines = 1, softWrap = false)
}

/**
 * A panel a screen opens behind one of its buttons: it takes the rest of the screen's height
 * and scrolls inside. Inside the screen's main Column, not a dialog, so pad events keep arriving.
 */
@Composable
fun ColumnScope.PanelSheet(title: String, content: @Composable () -> Unit) {
    Surface(
        Modifier.fillMaxWidth().weight(1f),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

/** A compact status label with sharp bench geometry (no decorative capsule glow). */
@Composable
fun StatusBadge(
    text: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        color = containerColor,
        contentColor = contentColor,
        shape = BADGE_SHAPE,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            style = CodeChipStyle,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** Framed instrument panel card with crisp 1dp border and optional header trailing slot. */
@Composable
fun SectionCard(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = CARD_SHAPE,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                trailing?.invoke()
            }
            content()
        }
    }
}

/** Compact SFX mute/unmute toggle meeting the 48dp touch minimum, usable from any screen. */
@Composable
fun SoundToggleButton(modifier: Modifier = Modifier) {
    val sfx = LocalSfx.current
    val on = sfx.enabled
    val scheme = MaterialTheme.colorScheme
    val cd = stringResource(if (on) R.string.sfx_toggle_on_cd else R.string.sfx_toggle_off_cd)
    val tint = if (on) scheme.primary else scheme.onSurfaceVariant
    val bg = if (on) scheme.surfaceContainerHigh else scheme.surfaceContainerLow
    val borderColor = if (on) scheme.outline else scheme.outlineVariant
    Row(
        modifier = modifier
            .heightIn(min = TOUCH_TARGET_DP.dp)
            .clip(BUTTON_SHAPE)
            .background(bg)
            .border(1.dp, borderColor, BUTTON_SHAPE)
            .clickable(role = Role.Switch, onClick = sfx::toggle)
            .semantics { contentDescription = cd }
            .padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SpeakerGlyph(on = on, tint = tint)
        Text(
            text = stringResource(if (on) R.string.sfx_on else R.string.sfx_muted),
            style = CodeChipStyle,
            color = tint,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun SpeakerGlyph(on: Boolean, tint: Color) {
    Canvas(Modifier.size(SPEAKER_ICON_DP.dp)) {
        val w = size.width
        val h = size.height
        val cone = Path().apply {
            val first = SPEAKER_CONE.first()
            moveTo(first.x * w, first.y * h)
            for (pt in SPEAKER_CONE.drop(1)) lineTo(pt.x * w, pt.y * h)
            close()
        }
        drawPath(cone, tint)
        val strokes = if (on) SPEAKER_WAVES else SPEAKER_MUTE_CROSS
        for ((a, b) in strokes) {
            drawLine(
                tint,
                Offset(a.x * w, a.y * h),
                Offset(b.x * w, b.y * h),
                strokeWidth = SPEAKER_STROKE_PX,
                cap = StrokeCap.Round,
            )
        }
    }
}

/** A short exclusive choice drawn as a segmented row; [selected] null means none is picked yet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> Segmented(
    options: List<Pair<T, Int>>,
    selected: T?,
    enabled: Boolean,
    onPick: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val sfx = LocalSfx.current
    SingleChoiceSegmentedButtonRow(modifier.fillMaxWidth()) {
        options.forEachIndexed { index, (value, labelRes) ->
            SegmentedButton(
                selected = value == selected,
                onClick = {
                    sfx.play(SoundEffect.UI_TAP)
                    onPick(value)
                },
                shape = SegmentedButtonDefaults.itemShape(
                    index = index,
                    count = options.size,
                    baseShape = BUTTON_SHAPE,
                ),
                enabled = enabled,
                modifier = MIN_BUTTON,
            ) { OneLine(labelRes) }
        }
    }
}

/** Subtle recessed instrument well for live numbers, hex cells, and plots. */
@Composable
fun InstrumentWell(
    modifier: Modifier = Modifier,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .clip(BUTTON_SHAPE)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(1.dp, borderColor, BUTTON_SHAPE)
            .padding(10.dp),
    ) {
        content()
    }
}
