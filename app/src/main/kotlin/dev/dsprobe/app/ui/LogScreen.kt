package dev.dsprobe.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dsprobe.app.AppLimits
import dev.dsprobe.app.R
import dev.dsprobe.app.debug.DebugRunner
import dev.dsprobe.app.route.PadSession
import dev.dsprobe.app.route.boundary
import dev.dsprobe.app.ui.theme.BenchColors
import dev.dsprobe.app.ui.theme.NumberStyle

private const val TAG = "LogScreen"
private const val BYTES_PER_KB = 1_024
private val PREVIEW_STYLE = TextStyle(fontFamily = NumberStyle.fontFamily, fontSize = 11.sp)

@Composable
private fun LogActions(
    onShare: () -> Unit,
    onCopy: () -> Unit,
    onRefresh: () -> Unit,
    lines: Int,
    kb: Int,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PrimaryButton(onShare, Modifier.weight(1f)) { OneLine(R.string.debug_share) }
        TonalButton(onCopy, Modifier.weight(1f)) { OneLine(R.string.log_copy) }
    }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        QuietButton(onRefresh, Modifier.weight(1f)) { OneLine(R.string.log_refresh) }
        StatusBadge(
            text = stringResource(R.string.log_stats, lines, kb),
            containerColor = scheme.surfaceContainerHigh,
            contentColor = scheme.onSurface,
        )
    }
}

/**
 * The exportable plain-text bug report log with Share, Copy, Refresh, size stats, and preview.
 */
@Composable
fun LogScreen(session: PadSession, runner: DebugRunner, actions: ScreenActions) {
    val context = LocalContext.current
    val shareTitle = stringResource(R.string.debug_share)
    var text by remember { mutableStateOf(session.exportLog(runner.results)) }
    var copied by remember { mutableStateOf(false) }
    val lines = remember(text) { text.count { it == '\n' } + 1 }
    val kb = remember(text) { (text.length + BYTES_PER_KB - 1) / BYTES_PER_KB }
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize()) {
        TopBar(R.string.log_title, onUp = actions.onUp)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            LogActions(
                onShare = {
                    boundary("share log", {
                        Log.w(TAG, it)
                    }) { shareLog(context, session.exportLog(runner.results), shareTitle) }
                },
                onCopy = {
                    context.getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("dualsense probe log", text))
                    copied = true
                },
                onRefresh = {
                    text = session.exportLog(runner.results)
                    copied = false
                },
                lines = lines,
                kb = kb,
            )
            if (copied) {
                StatusBadge(
                    text = stringResource(R.string.log_copied),
                    containerColor = BenchColors.SuccessContainer,
                    contentColor = BenchColors.OnSuccessContainer,
                )
            }
            Text(
                stringResource(R.string.log_preview_note, AppLimits.LOG_PREVIEW_CHARS_MAX),
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
            )
            InstrumentWell(Modifier.fillMaxWidth()) {
                Text(text.take(AppLimits.LOG_PREVIEW_CHARS_MAX), style = PREVIEW_STYLE)
            }
        }
    }
}
