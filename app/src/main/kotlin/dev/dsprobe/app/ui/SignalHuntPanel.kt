package dev.dsprobe.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.dsprobe.app.R
import dev.dsprobe.app.audio.LocalSfx
import dev.dsprobe.app.audio.SoundEffect
import dev.dsprobe.app.debug.ByteCell
import dev.dsprobe.app.debug.HuntProbe
import dev.dsprobe.app.debug.SignalHuntState
import dev.dsprobe.app.debug.Verdict
import dev.dsprobe.app.pad.Transport
import dev.dsprobe.app.route.RouteState
import dev.dsprobe.app.ui.theme.BenchColors
import dev.dsprobe.app.ui.theme.CodeChipStyle
import dev.dsprobe.app.ui.theme.NumberStyle

private val TILE_SHAPE = RoundedCornerShape(8.dp)
private val BIT_SHAPE = RoundedCornerShape(4.dp)
private val CHIP_SHAPE = RoundedCornerShape(6.dp)
private const val BITS_PER_BYTE = 8
private const val BYTE_TILE_MIN_DP = 52
private const val BIT_BOX_MIN_DP = 36

/** Callbacks for the Signal Hunt panel so actions log verdicts or switch to Direct USB. */
class HuntActions(
    val onReset: () -> Unit,
    val onVerdict: (Verdict, String) -> Unit,
    val onSwitchDirectUsb: () -> Unit,
)

/**
 * Interactive Signal Hunt playground for unclaimed/unknown HID report bytes: live byte grid,
 * per-bit activity scope, auto-ticking control provocation chips, and quick discovery logging.
 */
@Composable
fun SignalHuntPanel(hunt: SignalHuntState?, routeState: RouteState, actions: HuntActions) {
    val scheme = MaterialTheme.colorScheme
    if (routeState !is RouteState.DirectUsb) {
        val canSwitch = routeState is RouteState.AndroidMode &&
            routeState.pad.transport == Transport.USB
        val msgRes = if (canSwitch) R.string.hunt_need_usb else R.string.hunt_need_usb_cable
        InstrumentWell(Modifier.fillMaxWidth(), borderColor = scheme.tertiary) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    stringResource(msgRes),
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurface,
                )
                if (canSwitch) {
                    PrimaryButton(actions.onSwitchDirectUsb, Modifier.fillMaxWidth()) {
                        OneLine(R.string.switch_to_direct_usb)
                    }
                }
            }
        }
        return
    }
    if (hunt == null || hunt.cells.isEmpty()) {
        Text(
            stringResource(R.string.tour_no_raw),
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant,
        )
        return
    }
    var selectedIdx by remember(hunt.cells.first().offset) { mutableIntStateOf(0) }
    val latestChanged = hunt.cells.indexOfFirst { it.justChangedBits != 0 }
    LaunchedEffect(latestChanged) {
        if (latestChanged >= 0) selectedIdx = latestChanged
    }
    val safeIdx = selectedIdx.coerceIn(0, hunt.cells.lastIndex)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HuntStatusBanner(hunt)
        ByteTileGrid(hunt.cells, safeIdx) { selectedIdx = it }
        BitScopeRow(hunt.cells[safeIdx])
        ProbeChecklist(hunt.triedProbes)
        HuntActionRow(hunt, actions)
    }
}

@Composable
private fun HuntStatusBanner(hunt: SignalHuntState) {
    val scheme = MaterialTheme.colorScheme
    val style = when {
        hunt.hasSignal -> BannerStyle(
            BenchColors.SuccessContainer,
            BenchColors.Success,
            BenchColors.OnSuccessContainer,
            stringResource(
                R.string.hunt_signal_found,
                hunt.totalChanges,
                hunt.lastTriggerHint ?: "-",
            ),
        )

        hunt.isQuietConfirmed -> BannerStyle(
            scheme.primaryContainer,
            scheme.primary,
            scheme.onPrimaryContainer,
            stringResource(R.string.hunt_quiet_done),
        )

        else -> BannerStyle(
            scheme.surfaceContainerLow,
            scheme.outlineVariant,
            scheme.onSurface,
            stringResource(
                R.string.hunt_mash_prompt,
                hunt.triedProbes.size,
                HuntProbe.entries.size,
            ),
        )
    }
    Box(
        Modifier
            .fillMaxWidth()
            .clip(TILE_SHAPE)
            .background(style.bg)
            .border(1.dp, style.border, TILE_SHAPE)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Text(style.text, style = MaterialTheme.typography.bodyMedium, color = style.fg)
    }
}

private data class BannerStyle(
    val bg: androidx.compose.ui.graphics.Color,
    val border: androidx.compose.ui.graphics.Color,
    val fg: androidx.compose.ui.graphics.Color,
    val text: String,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ByteTileGrid(cells: List<ByteCell>, selectedIdx: Int, onPick: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val sfx = LocalSfx.current
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        cells.forEachIndexed { idx, cell ->
            val hot = cell.justChangedBits != 0
            val spotted = cell.everChangedBits != 0
            val selected = idx == selectedIdx
            val bg = when {
                hot -> BenchColors.Success
                spotted -> BenchColors.SuccessContainer
                selected -> scheme.surfaceContainerHighest
                else -> scheme.surfaceContainerLow
            }
            val border = when {
                hot || spotted -> BenchColors.Success
                selected -> scheme.primary
                else -> scheme.outlineVariant
            }
            val fg = when {
                hot -> BenchColors.OnSuccess
                spotted -> BenchColors.OnSuccessContainer
                else -> scheme.onSurface
            }
            Column(
                modifier = Modifier
                    .widthIn(min = BYTE_TILE_MIN_DP.dp)
                    .heightIn(min = TOUCH_TARGET_DP.dp)
                    .clip(TILE_SHAPE)
                    .background(bg)
                    .border(if (selected || spotted) 1.5.dp else 1.dp, border, TILE_SHAPE)
                    .clickable(role = Role.Button) {
                        sfx.play(SoundEffect.UI_TAP)
                        onPick(idx)
                    }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    "B${cell.offset}",
                    style = CodeChipStyle,
                    color = if (hot) BenchColors.OnSuccess else scheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
                Text(
                    "%02X".format(cell.value),
                    style = NumberStyle.copy(fontWeight = FontWeight.Bold),
                    color = fg,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun BitScopeRow(cell: ByteCell) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(R.string.hunt_bit_inspector, cell.offset, cell.mask),
            style = CodeChipStyle,
            color = scheme.onSurfaceVariant,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (bit in (BITS_PER_BYTE - 1) downTo 0) {
                val bitFlag = 1 shl bit
                val inMask = (cell.mask and bitFlag) != 0
                val isOne = (cell.value and bitFlag) != 0
                val flipped = (cell.everChangedBits and bitFlag) != 0
                val bg = when {
                    !inMask -> BenchColors.BitMasked
                    flipped && isOne -> BenchColors.Success
                    flipped -> BenchColors.SuccessContainer
                    isOne -> scheme.primary
                    else -> BenchColors.BitOff
                }
                val fg = when {
                    !inMask -> scheme.outline
                    flipped && isOne -> BenchColors.OnSuccess
                    flipped -> BenchColors.OnSuccessContainer
                    isOne -> scheme.onPrimary
                    else -> scheme.onSurfaceVariant
                }
                val border = if (flipped) BenchColors.Success else scheme.outlineVariant
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = BIT_BOX_MIN_DP.dp)
                        .clip(BIT_SHAPE)
                        .background(bg)
                        .border(1.dp, border, BIT_SHAPE)
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text("b$bit", style = CodeChipStyle, color = fg, maxLines = 1, softWrap = false)
                    Text(
                        if (!inMask) {
                            "·"
                        } else if (isOne) {
                            "1"
                        } else {
                            "0"
                        },
                        style = NumberStyle.copy(fontWeight = FontWeight.Bold),
                        color = fg,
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
private fun ProbeChecklist(tried: Set<HuntProbe>) {
    val scheme = MaterialTheme.colorScheme
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (probe in HuntProbe.entries) {
            val done = probe in tried
            val bg = if (done) BenchColors.SuccessContainer else scheme.surfaceContainerLow
            val border = if (done) BenchColors.Success else scheme.outlineVariant
            val fg = if (done) BenchColors.OnSuccessContainer else scheme.onSurfaceVariant
            Box(
                Modifier
                    .clip(CHIP_SHAPE)
                    .background(bg)
                    .border(1.dp, border, CHIP_SHAPE)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Text(
                    text = if (done) "✓ ${probe.label}" else probe.label,
                    style = CodeChipStyle,
                    color = fg,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun HuntActionRow(hunt: SignalHuntState, actions: HuntActions) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (hunt.hasSignal) {
            val note = "changes=${hunt.totalChanges}, last=${hunt.lastTriggerHint ?: "-"}"
            PrimaryButton(
                onClick = { actions.onVerdict(Verdict.WORKS, note) },
                modifier = Modifier.weight(1f),
                sound = SoundEffect.VERDICT_YES,
            ) { OneLine(R.string.hunt_mark_signal) }
        } else if (hunt.isQuietConfirmed) {
            TonalButton(
                onClick = { actions.onVerdict(Verdict.DOESNT, "0 changes across all 6 probes") },
                modifier = Modifier.weight(1f),
                sound = SoundEffect.VERDICT_NO,
            ) { OneLine(R.string.hunt_mark_quiet) }
        }
        QuietButton(onClick = actions.onReset) { OneLine(R.string.hunt_reset) }
    }
}
