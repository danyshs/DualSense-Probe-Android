package dev.dsprobe.app.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.dsprobe.app.R
import dev.dsprobe.app.debug.OutputsSheet
import dev.dsprobe.app.debug.sheetAfterTap
import dev.dsprobe.app.debug.sheetOfSection
import dev.dsprobe.app.live.LiveState
import dev.dsprobe.app.output.OutputController
import dev.dsprobe.app.route.Feature
import dev.dsprobe.app.route.Reduction
import dev.dsprobe.app.route.Route
import dev.dsprobe.pad.Limits
import dev.dsprobe.pad.MuteLed

@Composable
private fun LockNote(reduction: Reduction) {
    val reason = reasonText(reduction)
    Text(
        stringResource(R.string.locked_reason, reason),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlayerLedSection(enabled: Boolean, mask: Int, outputs: OutputController) {
    PlayerLedDots(mask, enabled, outputs::setPlayerLeds)
    // buttons keep their natural width and the row wraps, so no label ever breaks
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        QuietButton({ outputs.setPlayerLeds(0) }, enabled = enabled) { OneLine(R.string.leds_off) }
        QuietButton({
            outputs.setPlayerLeds(Limits.PLAYER_LED_MASK_MAX)
        }, enabled = enabled) { OneLine(R.string.leds_all) }
    }
}

private val MUTE_MODES = listOf(
    MuteLed.OFF to R.string.mute_off,
    MuteLed.ON to R.string.mute_on,
    MuteLed.PULSE to R.string.mute_pulse,
)

@Composable
private fun MuteLedSection(enabled: Boolean, current: MuteLed, outputs: OutputController) {
    Segmented(MUTE_MODES, current, enabled, outputs::setMuteLed)
}

/**
 * One output section as one compact row: a tap opens the section's panel in a sheet; a locked
 * section shows its reason and opens nothing.
 */
@Composable
private fun SectionRow(
    @StringRes titleRes: Int,
    section: OutputsSheet,
    reason: Reduction?,
    sheet: OutputsSheet?,
    onSheet: (OutputsSheet?) -> Unit,
) {
    // the one shared gate: a locked row shows its reason and opens nothing, ever
    val open = sheetOfSection(section, reason != null)
    Card(
        Modifier.fillMaxWidth().heightIn(min = TOUCH_TARGET_DP.dp).then(
            if (open != null) {
                Modifier.clickable(role = Role.Button) { onSheet(sheetAfterTap(sheet, open)) }
            } else {
                Modifier
            },
        ),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                stringResource(titleRes),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                softWrap = false,
            )
            reason?.let { LockNote(it) }
        }
    }
}

/** The five output sections, one row each; [reasons] holds the locked ones with their reasons. */
@Composable
private fun SectionRows(
    reasons: Map<Feature, Reduction>,
    sheet: OutputsSheet?,
    onSheet: (OutputsSheet?) -> Unit,
) {
    SectionRow(
        R.string.section_lightbar,
        OutputsSheet.LIGHTBAR,
        reasons[Feature.LIGHTBAR],
        sheet,
        onSheet,
    )
    SectionRow(
        R.string.section_rumble,
        OutputsSheet.RUMBLE,
        reasons[Feature.RUMBLE],
        sheet,
        onSheet,
    )
    SectionRow(
        R.string.section_player_leds,
        OutputsSheet.PLAYER_LEDS,
        reasons[Feature.PLAYER_LEDS],
        sheet,
        onSheet,
    )
    SectionRow(
        R.string.section_mute_led,
        OutputsSheet.MUTE_LED,
        reasons[Feature.MUTE_LED],
        sheet,
        onSheet,
    )
    SectionRow(
        R.string.section_triggers,
        OutputsSheet.TRIGGERS,
        reasons[Feature.ADAPTIVE_TRIGGERS],
        sheet,
        onSheet,
    )
}

/**
 * The sheet one section row opened, holding the same panel composable the section always had.
 * ColumnScope: the sheet takes the rest of the screen's height.
 */
@Composable
private fun ColumnScope.SheetPanel(
    open: OutputsSheet,
    view: RouteView,
    ui: LiveUi,
    outputs: OutputController,
) {
    val state = view.state
    val shown = view.shown
    val lockedFeatures = view.locked.map { it.feature }.toSet()
    fun usable(f: Feature) = canSendOutputs(state) && f !in lockedFeatures
    when (open) {
        OutputsSheet.OS_REPORTS -> PanelSheet(stringResource(R.string.os_reports_button)) {
            AnswerCard(shown, routeOf(state) == Route.ANDROID, outputs)
        }

        OutputsSheet.LIGHTBAR -> PanelSheet(stringResource(R.string.section_lightbar)) {
            ColourPicker(
                usable(Feature.LIGHTBAR),
                shown.lightbar,
                outputs::setLightbar,
                outputs::flushLightbar,
            )
        }

        OutputsSheet.RUMBLE -> PanelSheet(stringResource(R.string.section_rumble)) {
            RumbleSection(usable(Feature.RUMBLE), shown, outputs)
        }

        OutputsSheet.PLAYER_LEDS -> PanelSheet(
            stringResource(R.string.section_player_leds),
        ) {
            PlayerLedSection(usable(Feature.PLAYER_LEDS), shown.playerLeds, outputs)
        }

        OutputsSheet.MUTE_LED -> PanelSheet(stringResource(R.string.section_mute_led)) {
            MuteLedSection(usable(Feature.MUTE_LED), shown.muteLed, outputs)
        }

        OutputsSheet.TRIGGERS -> PanelSheet(stringResource(R.string.section_triggers)) {
            TriggerSection(
                usable(Feature.ADAPTIVE_TRIGGERS),
                ui,
                shown.r2,
                shown.l2,
                outputs,
            )
        }
    }
}

/** The OS-reports button, the five section rows and whichever sheet one of them opened. */
@Composable
private fun SectionsAndSheets(view: RouteView, ui: LiveUi, outputs: OutputController) {
    var sheet by remember { mutableStateOf<OutputsSheet?>(null) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        QuietButton({ sheet = sheetAfterTap(sheet, OutputsSheet.OS_REPORTS) }) {
            OneLine(R.string.os_reports_button)
        }
        SectionRows(view.locked.associate { it.feature to it }, sheet) { sheet = it }
        val open = sheet
        if (open != null) {
            SheetPanel(open, view, ui, outputs)
        }
    }
}

/**
 * Every output the route can drive, one row per section: a control Android offers nothing for
 * stays visible with its reason, and every panel opens in a sheet behind its row.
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
    val lockedFeatures = view.locked.map { it.feature }.toSet()
    Column(Modifier.fillMaxSize()) {
        TopBar(R.string.open_outputs, actions.onUp)
        HeaderStrip(view, ui.frame.state.battery, ui.frame.state.headphonesIn, actions)
        Column(
            Modifier.weight(1f).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ControllerDrawing(ui, lockedFeatures, view.shown)
            SectionsAndSheets(view, ui, outputs)
        }
    }
}
