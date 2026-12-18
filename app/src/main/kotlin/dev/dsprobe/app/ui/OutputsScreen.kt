package dev.dsprobe.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.dsprobe.app.R
import dev.dsprobe.app.audio.LocalSfx
import dev.dsprobe.app.audio.SoundEffect
import dev.dsprobe.app.live.LiveState
import dev.dsprobe.app.output.OutputController
import dev.dsprobe.app.output.OutputsShown
import dev.dsprobe.app.pad.Transport
import dev.dsprobe.app.route.Feature
import dev.dsprobe.app.route.Reduction
import dev.dsprobe.app.route.Route
import dev.dsprobe.app.route.RouteState
import dev.dsprobe.pad.Limits
import dev.dsprobe.pad.MuteLed
import dev.dsprobe.pad.Rgb

private val SWATCH_CHIP_SHAPE = RoundedCornerShape(8.dp)
private val PREVIEW_CARD_SHAPE = RoundedCornerShape(12.dp)
private const val SWATCH_DOT_DP = 14

private data class LightbarPreset(val labelRes: Int, val rgb: Rgb)

private val LIGHTBAR_PRESETS = listOf(
    LightbarPreset(R.string.try_red, Rgb(255u, 0u, 0u)),
    LightbarPreset(R.string.try_green, Rgb(0u, 255u, 0u)),
    LightbarPreset(R.string.try_blue, Rgb(0u, 80u, 255u)),
    LightbarPreset(R.string.outputs_cyan, Rgb(0u, 224u, 255u)),
    LightbarPreset(R.string.outputs_amber, Rgb(255u, 170u, 0u)),
    LightbarPreset(R.string.try_white, Rgb(255u, 255u, 255u)),
    LightbarPreset(R.string.leds_off, Rgb(0u, 0u, 0u)),
)

private val MUTE_MODES = listOf(
    MuteLed.OFF to R.string.mute_off,
    MuteLed.ON to R.string.mute_on,
    MuteLed.PULSE to R.string.mute_pulse,
)

private data class OutputGroupSpec(val feature: Feature, val titleRes: Int)

private val OUTPUT_GROUPS = listOf(
    OutputGroupSpec(Feature.LIGHTBAR, R.string.section_lightbar),
    OutputGroupSpec(Feature.RUMBLE, R.string.section_rumble),
    OutputGroupSpec(Feature.PLAYER_LEDS, R.string.section_player_leds),
    OutputGroupSpec(Feature.MUTE_LED, R.string.section_mute_led),
    OutputGroupSpec(Feature.ADAPTIVE_TRIGGERS, R.string.section_triggers),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LightbarPresetRow(enabled: Boolean, outputs: OutputController) {
    val scheme = MaterialTheme.colorScheme
    val sfx = LocalSfx.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            stringResource(R.string.outputs_presets_label),
            style = MaterialTheme.typography.labelLarge,
            color = scheme.onSurfaceVariant,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (preset in LIGHTBAR_PRESETS) {
                val color = Color(
                    preset.rgb.r.toInt(),
                    preset.rgb.g.toInt(),
                    preset.rgb.b.toInt(),
                )
                Row(
                    modifier = Modifier
                        .heightIn(min = TOUCH_TARGET_DP.dp)
                        .clip(SWATCH_CHIP_SHAPE)
                        .background(scheme.surfaceContainerHigh)
                        .border(1.dp, scheme.outline, SWATCH_CHIP_SHAPE)
                        .clickable(enabled = enabled, role = Role.Button) {
                            sfx.play(SoundEffect.OUTPUT_FIRE)
                            outputs.setLightbar(preset.rgb)
                            outputs.flushLightbar()
                        }
                        .padding(horizontal = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(SWATCH_DOT_DP.dp)
                            .clip(CircleShape)
                            .background(color)
                            .border(1.dp, scheme.outline, CircleShape),
                    )
                    Text(
                        stringResource(preset.labelRes),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (enabled) scheme.onSurface else scheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlayerLedSection(enabled: Boolean, mask: Int, outputs: OutputController) {
    PlayerLedDots(mask, enabled, outputs::setPlayerLeds)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        QuietButton(
            { outputs.setPlayerLeds(0) },
            enabled = enabled,
            sound = SoundEffect.OUTPUT_FIRE,
        ) {
            OneLine(R.string.leds_off)
        }
        QuietButton(
            { outputs.setPlayerLeds(Limits.PLAYER_LED_MASK_MAX) },
            enabled = enabled,
            sound = SoundEffect.OUTPUT_FIRE,
        ) { OneLine(R.string.leds_all) }
    }
}

@Composable
private fun OutputControlsFor(
    feature: Feature,
    enabled: Boolean,
    ui: LiveUi,
    shown: OutputsShown,
    outputs: OutputController,
) {
    when (feature) {
        Feature.LIGHTBAR -> {
            LightbarPresetRow(enabled, outputs)
            ColourPicker(enabled, shown.lightbar, outputs::setLightbar, outputs::flushLightbar)
        }

        Feature.RUMBLE -> RumbleSection(enabled, shown, outputs)

        Feature.PLAYER_LEDS -> PlayerLedSection(enabled, shown.playerLeds, outputs)

        Feature.MUTE_LED -> Segmented(MUTE_MODES, shown.muteLed, enabled, outputs::setMuteLed)

        Feature.ADAPTIVE_TRIGGERS -> TriggerSection(enabled, ui, shown.r2, shown.l2, outputs)

        else -> Unit
    }
}

@Composable
private fun LockedOutputCard(
    spec: OutputGroupSpec,
    lock: Reduction,
    ui: LiveUi,
    shown: OutputsShown,
    outputs: OutputController,
) {
    var expanded by remember(spec.feature) { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    SectionCard(
        title = stringResource(spec.titleRes),
        trailing = {
            StatusBadge("Locked", scheme.surfaceContainerHigh, scheme.onSurfaceVariant)
        },
    ) {
        Text(
            stringResource(R.string.locked_reason, reasonText(lock)),
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant,
        )
        QuietButton({ expanded = !expanded }) {
            OneLine(if (expanded) R.string.outputs_locked_hide else R.string.outputs_locked_show)
        }
        if (expanded) {
            OutputControlsFor(spec.feature, enabled = false, ui, shown, outputs)
        }
    }
}

/**
 * Outputs bench: available controls sit at the top ready to drive; outputs Android offers no API
 * for stay present below in compact expandable cards so they never drown out working controls.
 */
@Composable
fun OutputsScreen(
    view: RouteView,
    live: LiveState,
    outputs: OutputController,
    actions: ScreenActions,
) {
    val ui = rememberLiveUi(live)
    LaunchedEffect(outputs) {
        while (true) withFrameMillis { outputs.tick() }
    }
    val state = view.state
    val shown = view.shown
    val canSend = canSendOutputs(state)
    val reasons = view.locked.associate { it.feature to it }
    val (lockedGroups, availableGroups) = OUTPUT_GROUPS.partition { it.feature in reasons }
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar(R.string.open_outputs)
        HeaderStrip(view, ui.frame.state.battery, ui.frame.state.headphonesIn, actions)
        Column(
            Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Card(
                Modifier.fillMaxWidth(),
                shape = PREVIEW_CARD_SHAPE,
                border = BorderStroke(1.dp, scheme.outlineVariant),
                colors = CardDefaults.cardColors(containerColor = scheme.surfaceContainer),
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ControllerDrawing(ui, reasons.keys, shown)
                    AnswerCard(shown, routeOf(state) == Route.ANDROID, outputs)
                }
            }
            for (spec in availableGroups) {
                SectionCard(stringResource(spec.titleRes)) {
                    OutputControlsFor(spec.feature, canSend, ui, shown, outputs)
                }
            }
            if (lockedGroups.isNotEmpty()) {
                Text(
                    stringResource(R.string.outputs_locked_heading, lockedGroups.size),
                    style = MaterialTheme.typography.titleSmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
                val canSwitchUsb = state is RouteState.AndroidMode &&
                    state.pad.transport == Transport.USB
                if (canSwitchUsb) {
                    TonalButton(actions.onSwitch, Modifier.fillMaxWidth()) {
                        OneLine(R.string.switch_to_direct_usb)
                    }
                }
                for (spec in lockedGroups) {
                    val lock = checkNotNull(reasons[spec.feature])
                    LockedOutputCard(spec, lock, ui, shown, outputs)
                }
            }
        }
    }
}
