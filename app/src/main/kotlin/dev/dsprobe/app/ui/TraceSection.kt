package dev.dsprobe.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LongState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dsprobe.app.AppLimits
import dev.dsprobe.app.R
import dev.dsprobe.app.audio.LocalSfx
import dev.dsprobe.app.audio.SoundEffect
import dev.dsprobe.app.debug.DebugHub
import dev.dsprobe.app.debug.TRACE_GROUPS
import dev.dsprobe.app.debug.TraceRow
import dev.dsprobe.app.debug.filterByGroups
import dev.dsprobe.app.debug.rowLines
import dev.dsprobe.app.route.Route
import dev.dsprobe.app.ui.theme.NumberStyle

private val HEADLINE_STYLE =
    TextStyle(fontFamily = NumberStyle.fontFamily, fontSize = 13.sp, fontWeight = FontWeight.Bold)
private val LOCATION_STYLE = TextStyle(fontFamily = NumberStyle.fontFamily, fontSize = 11.sp)
private val LIST_SHAPE = RoundedCornerShape(10.dp)
private const val TRACE_PANEL_HEIGHT_DP = 420

/**
 * The checklist that picks which groups of rows the trace shows. The choice lives in the hub, so it
 * survives leaving the screen.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TraceChecklist(checked: Set<String>, onChange: (Set<String>) -> Unit) {
    val sfx = LocalSfx.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuietButton({
                onChange(TRACE_GROUPS.map { it.id }.toSet())
            }) { OneLine(R.string.debug_all) }
            QuietButton({ onChange(emptySet()) }) { OneLine(R.string.debug_none) }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            for (group in TRACE_GROUPS) {
                val on = group.id in checked
                Row(
                    Modifier.heightIn(min = TOUCH_TARGET_DP.dp).clickable {
                        sfx.play(SoundEffect.UI_TAP)
                        onChange(if (on) checked - group.id else checked + group.id)
                    },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(on, null)
                    Text(
                        stringResource(group.labelRes),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

@Composable
private fun TraceRowView(row: TraceRow, onCopy: (String) -> Unit) {
    val lines = rowLines(row)
    val scheme = MaterialTheme.colorScheme
    val isOut = row.control.startsWith("out.")
    val tagText = when {
        isOut -> "OUT"
        row.route == Route.DIRECT_USB -> "USB"
        else -> "AND"
    }
    val tagBg = when {
        isOut -> scheme.tertiaryContainer
        row.route == Route.DIRECT_USB -> scheme.primaryContainer
        else -> scheme.secondaryContainer
    }
    val tagFg = when {
        isOut -> scheme.onTertiaryContainer
        row.route == Route.DIRECT_USB -> scheme.onPrimaryContainer
        else -> scheme.onSecondaryContainer
    }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = TOUCH_TARGET_DP.dp)
            .clickable { onCopy(lines.copyText().take(AppLimits.TRACE_COPY_CHARS_MAX)) }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        StatusBadge(tagText, tagBg, tagFg, Modifier.padding(top = 2.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(lines.headline, style = HEADLINE_STYLE)
            Text(lines.location, style = LOCATION_STYLE, color = scheme.onSurfaceVariant)
        }
    }
}

private fun filterTraceRows(
    rows: List<TraceRow>,
    checked: Set<String>,
    query: String,
): List<TraceRow> {
    val groupFiltered = filterByGroups(rows, checked)
    val needle = query.trim().lowercase()
    if (needle.isEmpty()) return groupFiltered
    return groupFiltered.filter { r ->
        r.control.lowercase().contains(needle) ||
            r.headline.lowercase().contains(needle) ||
            r.location.lowercase().contains(needle)
    }
}

/** Searchable, group-filterable live route trace with Pause / Clear / Save and tap-to-copy. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TraceSection(hub: DebugHub, traceVersion: LongState, modifier: Modifier = Modifier) {
    var checked by remember { mutableStateOf(hub.checkedGroups) }
    var groupsOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var paused by remember { mutableStateOf(false) }
    var frozen by remember { mutableStateOf<List<TraceRow>>(emptyList()) }
    var copied by remember { mutableStateOf(false) }
    val live = remember(traceVersion.longValue) { hub.trace.rows }
    val source = if (paused) frozen else live
    val shown = filterTraceRows(source, checked, query)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(stringResource(R.string.trace_filter_hint)) },
            textStyle = NumberStyle,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            QuietButton({ groupsOpen = !groupsOpen }) {
                Text(
                    stringResource(
                        R.string.trace_filter_groups_show,
                        checked.size,
                        TRACE_GROUPS.size,
                    ),
                    maxLines = 1,
                    softWrap = false,
                )
            }
            QuietButton(onClick = {
                if (!paused) frozen = live
                paused = !paused
            }) {
                OneLine(if (paused) R.string.trace_resume else R.string.trace_pause)
            }
            QuietButton(onClick = { hub.trace.clear() }) { OneLine(R.string.trace_clear) }
            QuietButton(onClick = { hub.save(shown) }) { OneLine(R.string.trace_save) }
        }
        if (groupsOpen) {
            InstrumentWell(Modifier.fillMaxWidth()) {
                TraceChecklist(checked) {
                    checked = it
                    hub.checkedGroups = it
                }
            }
        }
        TraceStatusRow(shown.size, source.size, paused, copied)
        TraceListBox(shown) { copied = true }
    }
}

@Composable
private fun TraceStatusRow(shownCount: Int, totalCount: Int, paused: Boolean, copied: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.trace_count, shownCount, totalCount),
            style = NumberStyle,
            color = scheme.onSurfaceVariant,
        )
        if (paused) {
            StatusBadge(
                stringResource(R.string.trace_pause),
                scheme.tertiaryContainer,
                scheme.onTertiaryContainer,
            )
        } else if (copied) {
            StatusBadge(
                stringResource(R.string.trace_copied),
                scheme.primaryContainer,
                scheme.onPrimaryContainer,
            )
        }
    }
}

@Composable
private fun TraceListBox(shown: List<TraceRow>, onCopied: () -> Unit) {
    val context = LocalContext.current
    val sfx = LocalSfx.current
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .height(TRACE_PANEL_HEIGHT_DP.dp)
            .clip(LIST_SHAPE)
            .background(scheme.surfaceContainerLow)
            .border(1.dp, scheme.outlineVariant, LIST_SHAPE),
    ) {
        if (shown.isEmpty()) {
            Text(
                stringResource(R.string.trace_empty),
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(14.dp),
            )
            return
        }
        LazyColumn(Modifier.fillMaxWidth()) {
            items(shown) { row ->
                TraceRowView(row) { text ->
                    sfx.play(SoundEffect.UI_TAP)
                    context.getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("trace row", text))
                    onCopied()
                }
                HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)
            }
        }
    }
}
