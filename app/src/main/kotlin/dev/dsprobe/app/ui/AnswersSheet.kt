package dev.dsprobe.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.dsprobe.app.AppLimits
import dev.dsprobe.app.R
import dev.dsprobe.app.route.AndroidAnswers
import dev.dsprobe.app.route.AudioAnswer
import dev.dsprobe.app.route.GroupedAnswers
import dev.dsprobe.app.route.answerLines
import dev.dsprobe.app.route.audioDeviceTypeName
import dev.dsprobe.app.route.groupAnswers
import dev.dsprobe.app.ui.theme.BenchColors
import dev.dsprobe.app.ui.theme.CodeChipStyle
import dev.dsprobe.app.ui.theme.NumberStyle
import kotlinx.coroutines.delay
import java.util.Locale

private val PANEL_SHAPE = RoundedCornerShape(10.dp)

/** Kept for callers expecting a toggleable button + inspector pair. */
@Composable
fun AnswersSheet(answers: AndroidAnswers?, onRefresh: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    QuietButton(onClick = { open = !open }) { Text(stringResource(R.string.answers_toggle)) }
    if (open) AnswersInspectorPanel(answers, onRefresh)
}

/**
 * Categorized, low-noise inspector for raw Android API answers. Polls once a second while open,
 * keeps phone-wide audio and absent keys folded behind toggles, and supports one-tap copy.
 */
@Composable
fun AnswersInspectorPanel(answers: AndroidAnswers?, onRefresh: () -> Unit) {
    val refresh by rememberUpdatedState(onRefresh)
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    LaunchedEffect(Unit) {
        while (true) {
            refresh()
            delay(AppLimits.ANSWERS_POLL_INTERVAL_MS)
        }
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(PANEL_SHAPE)
            .background(scheme.surfaceContainer)
            .border(1.dp, scheme.outlineVariant, PANEL_SHAPE)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.answers_toggle),
                style = MaterialTheme.typography.titleMedium,
            )
            if (answers != null) {
                QuietButton({
                    val text = answerLines(answers).joinToString("\n")
                    context.getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("android answers", text))
                    copied = true
                }) {
                    OneLine(if (copied) R.string.answers_copied else R.string.answers_copy)
                }
            }
        }
        if (answers == null) {
            Text(
                stringResource(R.string.answers_none),
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
            )
            return
        }
        val grouped = remember(answers) { groupAnswers(answers) }
        PadSummaryBlock(grouped)
        HorizontalDivider(color = scheme.outlineVariant)
        KeysBlock(grouped)
        if (grouped.axes.isNotEmpty()) {
            HorizontalDivider(color = scheme.outlineVariant)
            AxesBlock(grouped)
        }
        HorizontalDivider(color = scheme.outlineVariant)
        AudioBlock(grouped)
        HorizontalDivider(color = scheme.outlineVariant)
        ProbeBlock(grouped)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PadSummaryBlock(g: GroupedAnswers) {
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            stringResource(R.string.answers_summary_title),
            style = MaterialTheme.typography.titleSmall,
            color = scheme.primary,
        )
        Text(g.deviceName, style = NumberStyle)
        if (g.sourceNames.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                for (src in g.sourceNames) {
                    StatusBadge(src, scheme.surfaceContainerHigh, scheme.onSurface)
                }
            }
        }
        val vibs = g.vibratorIds?.joinToString(", ")?.ifEmpty { "none" } ?: "no answer"
        val lightsCount = g.lights?.size?.toString() ?: "no answer"
        val battery = g.battery?.let {
            String.format(
                Locale.ROOT,
                "present=%s cap=%+.2f status=%d",
                it.isPresent,
                it.capacity,
                it.status,
            )
        } ?: "no answer"
        Text(
            "vibrators: $vibs  ·  lights: $lightsCount",
            style = CodeChipStyle,
            color = scheme.onSurfaceVariant,
        )
        Text(
            "battery: $battery  ·  touch pointers: ${g.touchPointersSeen}",
            style = CodeChipStyle,
            color = scheme.onSurfaceVariant,
        )
        for (sensor in g.sensors) {
            Text(
                "sensor: ${sensor.name} (range %.1f)".format(Locale.ROOT, sensor.maxRange),
                style = CodeChipStyle,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (g.failed.isNotEmpty()) {
            Text(
                "failed: ${g.failed.joinToString(", ")}",
                style = CodeChipStyle,
                color = scheme.error,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KeysBlock(g: GroupedAnswers) {
    val scheme = MaterialTheme.colorScheme
    var showAbsent by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            stringResource(R.string.answers_keys_title, g.presentKeys.size),
            style = MaterialTheme.typography.titleSmall,
            color = scheme.primary,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (k in g.presentKeys) {
                val short = k.name.removePrefix("KEYCODE_")
                StatusBadge(
                    "$short (${k.code})",
                    BenchColors.SuccessContainer,
                    BenchColors.OnSuccessContainer,
                )
            }
        }
        if (g.absentMappedKeys.isNotEmpty()) {
            val absentLabel = if (showAbsent) {
                R.string.answers_absent_keys_hide
            } else {
                R.string.answers_absent_keys_show
            }
            QuietButton({ showAbsent = !showAbsent }) {
                Text(
                    stringResource(absentLabel, g.absentMappedKeys.size),
                    maxLines = 1,
                    softWrap = false,
                )
            }
            if (showAbsent) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    for (k in g.absentMappedKeys) {
                        val short = k.name.removePrefix("KEYCODE_")
                        StatusBadge(
                            "$short (${k.code})",
                            scheme.surfaceContainerHigh,
                            scheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AxesBlock(g: GroupedAnswers) {
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(R.string.answers_axes_title, g.axes.size),
            style = MaterialTheme.typography.titleSmall,
            color = scheme.primary,
        )
        for (axis in g.axes) {
            val line = String.format(
                Locale.ROOT,
                "%-16s %+.2f..%+.2f  flat %.2f",
                axis.name,
                axis.min,
                axis.max,
                axis.flat,
            )
            Text(line, style = CodeChipStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun AudioBlock(g: GroupedAnswers) {
    val scheme = MaterialTheme.colorScheme
    var showOther by remember { mutableStateOf(false) }
    val otherTotal = g.otherAudioIn.size + g.otherAudioOut.size
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            stringResource(R.string.answers_audio_pad_title),
            style = MaterialTheme.typography.titleSmall,
            color = scheme.primary,
        )
        if (g.padAudioIn.isEmpty() && g.padAudioOut.isEmpty()) {
            Text(
                stringResource(R.string.answers_audio_none),
                style = CodeChipStyle,
                color = scheme.onSurfaceVariant,
            )
        } else {
            for (a in g.padAudioIn) Text("IN  ${formatAudio(a)}", style = CodeChipStyle)
            for (a in g.padAudioOut) Text("OUT ${formatAudio(a)}", style = CodeChipStyle)
        }
        if (otherTotal > 0) {
            val otherLabel = if (showOther) {
                R.string.answers_audio_other_hide
            } else {
                R.string.answers_audio_other_show
            }
            QuietButton({ showOther = !showOther }) {
                Text(
                    stringResource(otherLabel, otherTotal),
                    maxLines = 1,
                    softWrap = false,
                )
            }
            if (showOther) {
                for (a in g.otherAudioIn) {
                    Text(
                        "IN  ${formatAudio(a)}",
                        style = CodeChipStyle,
                        color = scheme.onSurfaceVariant,
                    )
                }
                for (a in g.otherAudioOut) {
                    Text(
                        "OUT ${formatAudio(a)}",
                        style = CodeChipStyle,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private fun formatAudio(a: AudioAnswer): String =
    "${audioDeviceTypeName(a.type)} ch=${a.channelCounts}"

@Composable
private fun ProbeBlock(g: GroupedAnswers) {
    val scheme = MaterialTheme.colorScheme
    var showMatches by remember { mutableStateOf(false) }
    val probe = g.probe
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            stringResource(R.string.answers_probe_title),
            style = MaterialTheme.typography.titleSmall,
            color = scheme.primary,
        )
        if (probe == null) {
            Text("no answer", style = CodeChipStyle, color = scheme.onSurfaceVariant)
            return
        }
        val matches = probe.matches()
        val summary = "API ${probe.apiLevel} · ${probe.methodCount} methods" +
            " · ${matches.size} keyword matches"
        Text(summary, style = CodeChipStyle, color = scheme.onSurfaceVariant)
        for (offer in g.mayOfferList) {
            StatusBadge(
                "may offer ${offer.feature}: ${offer.method}",
                scheme.tertiaryContainer,
                scheme.onTertiaryContainer,
            )
        }
        if (matches.isNotEmpty()) {
            val probeLabel = if (showMatches) {
                R.string.answers_probe_hide
            } else {
                R.string.answers_probe_show
            }
            QuietButton({ showMatches = !showMatches }) {
                Text(
                    stringResource(probeLabel, matches.size),
                    maxLines = 1,
                    softWrap = false,
                )
            }
            if (showMatches) {
                for (m in matches.take(AppLimits.PROBE_MATCHES_LISTED_MAX)) {
                    Text(
                        "${m.method} (${m.keyword})",
                        style = CodeChipStyle,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
