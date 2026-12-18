package dev.dsprobe.app.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.dsprobe.app.R
import dev.dsprobe.app.audio.LocalSfx
import dev.dsprobe.app.audio.SoundEffect
import dev.dsprobe.app.debug.CardKind
import dev.dsprobe.app.debug.EndpointCard
import dev.dsprobe.app.debug.EndpointTour
import dev.dsprobe.app.debug.Verdict
import dev.dsprobe.app.ui.theme.BenchColors
import dev.dsprobe.app.ui.theme.CodeChipStyle
import dev.dsprobe.app.ui.theme.NumberStyle

private enum class CardFilter(@param:StringRes val labelRes: Int) {
    ALL(R.string.guided_filter_all),
    INPUTS(R.string.guided_filter_inputs),
    OUTPUTS(R.string.guided_filter_outputs),
    HUNT(R.string.guided_filter_hunt),
}

private val ROW_SHAPE = RoundedCornerShape(10.dp)

private fun matchesFilter(card: EndpointCard, filter: CardFilter): Boolean = when (filter) {
    CardFilter.ALL -> true

    CardFilter.INPUTS -> card.kind == CardKind.INPUT_FIELD

    CardFilter.OUTPUTS ->
        card.kind == CardKind.OUTPUT || card.kind == CardKind.RAW_OUTPUT ||
            card.kind == CardKind.AUDIO || card.kind == CardKind.FEATURE

    CardFilter.HUNT -> card.kind == CardKind.INPUT_RANGE
}

/**
 * Inline overlay sheet to jump straight to any card or filter by Inputs / Outputs / Signal Hunt.
 * Lives in the layout (not a Dialog) so controller inputs keep arriving while open.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CardJumpSheet(
    tour: EndpointTour,
    completedIds: Set<String>,
    signalIds: Set<String>,
    onPickIndex: (Int) -> Unit,
    onClose: () -> Unit,
) {
    var filter by remember { mutableStateOf(CardFilter.ALL) }
    val sfx = LocalSfx.current
    val scheme = MaterialTheme.colorScheme
    val verdicts = tour.answers.associate { it.cardId to it.verdict }
    val indexed = tour.cards.mapIndexedNotNull { idx, card ->
        if (matchesFilter(card, filter)) idx to card else null
    }
    Surface(Modifier.fillMaxSize(), color = scheme.surfaceContainerHigh) {
        Column(
            Modifier.fillMaxSize().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.guided_jump_title),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge,
                )
                QuietButton(onClose) { OneLine(R.string.details_close) }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (f in CardFilter.entries) {
                    val count = tour.cards.count { matchesFilter(it, f) }
                    val label = "${stringResource(f.labelRes)} ($count)"
                    if (filter == f) {
                        TonalButton({ filter = f }) { Text(label, maxLines = 1, softWrap = false) }
                    } else {
                        QuietButton({ filter = f }) { Text(label, maxLines = 1, softWrap = false) }
                    }
                }
            }
            LazyColumn(
                Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(indexed, key = { (_, c) -> c.id }) { (idx, card) ->
                    val status = JumpRowStatus(
                        isCurrent = idx == tour.index,
                        isDone = card.id in completedIds,
                        hasSignal = card.id in signalIds,
                        verdict = verdicts[card.id],
                    )
                    JumpCardRow(idx, card, status) {
                        sfx.play(SoundEffect.UI_TAP)
                        onPickIndex(idx)
                    }
                }
            }
        }
    }
}

private data class JumpRowStatus(
    val isCurrent: Boolean,
    val isDone: Boolean,
    val hasSignal: Boolean,
    val verdict: Verdict?,
)

@Composable
private fun JumpCardRow(
    index: Int,
    card: EndpointCard,
    status: JumpRowStatus,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val bg = if (status.isCurrent) scheme.surfaceContainerHighest else scheme.surfaceContainer
    val border = if (status.isCurrent) scheme.primary else scheme.outlineVariant
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = TOUCH_TARGET_DP.dp)
            .clip(ROW_SHAPE)
            .background(bg)
            .border(1.dp, border, ROW_SHAPE)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            "%02d".format(index + 1),
            style = NumberStyle,
            color = if (status.isCurrent) scheme.primary else scheme.onSurfaceVariant,
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(card.title, style = MaterialTheme.typography.titleSmall, maxLines = 1)
            Text(
                card.factsRow?.let { "FACTS $it" } ?: stringResource(R.string.hunt_badge),
                style = CodeChipStyle,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        CardRowBadge(card, status.isDone, status.hasSignal, status.verdict)
    }
}

@Composable
private fun CardRowBadge(
    card: EndpointCard,
    isDone: Boolean,
    hasSignal: Boolean,
    verdict: Verdict?,
) {
    val scheme = MaterialTheme.colorScheme
    when {
        hasSignal -> StatusBadge(
            "Signal",
            BenchColors.SuccessContainer,
            BenchColors.OnSuccessContainer,
        )

        verdict == Verdict.WORKS || isDone -> StatusBadge(
            stringResource(R.string.guided_card_done),
            BenchColors.SuccessContainer,
            BenchColors.OnSuccessContainer,
        )

        verdict == Verdict.DOESNT -> StatusBadge(
            stringResource(R.string.reaction_no),
            scheme.errorContainer,
            scheme.onErrorContainer,
        )

        card.kind == CardKind.INPUT_RANGE -> StatusBadge(
            stringResource(R.string.hunt_badge),
            scheme.tertiaryContainer,
            scheme.onTertiaryContainer,
        )

        else -> Unit
    }
}
