package dev.dsprobe.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.dsprobe.app.R
import dev.dsprobe.app.audio.SoundEffect
import dev.dsprobe.app.debug.Confirm
import dev.dsprobe.app.debug.DebugRunner
import dev.dsprobe.app.debug.Outcome
import dev.dsprobe.app.debug.Phase
import dev.dsprobe.app.route.PadSession
import dev.dsprobe.app.ui.theme.BenchColors
import dev.dsprobe.app.ui.theme.NumberStyle

private const val CRASH_PREVIEW_CHARS = 600
private const val CRASH_PREVIEW_LINES = 8
private const val RESULTS_SHOWN_MAX = 60

private enum class DebugTab { TRACE, OUTPUTS, CHECKS }

private val DEBUG_TABS = listOf(
    DebugTab.TRACE to R.string.debug_tab_trace,
    DebugTab.OUTPUTS to R.string.debug_tab_outputs,
    DebugTab.CHECKS to R.string.debug_tab_checks,
)

@Composable
private fun CurrentCheck(runner: DebugRunner) {
    val test = runner.current
    when {
        test != null -> {
            val progress = if (runner.testCount > 0) {
                runner.results.size.toFloat() / runner.testCount.toFloat()
            } else {
                0f
            }
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(4.dp),
            )
            Text(
                stringResource(
                    R.string.debug_progress,
                    runner.results.size + 1,
                    runner.testCount,
                    test.id,
                ),
                style = NumberStyle,
                maxLines = 1,
                softWrap = false,
            )
            Text(
                stringResource(test.promptRes, test.promptArg),
                style = MaterialTheme.typography.titleMedium,
            )
            if (runner.phase == Phase.WAITING_CONFIRM) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val each = Modifier.weight(1f)
                    TonalButton(
                        { runner.confirm(Confirm.YES) },
                        each,
                        sound = SoundEffect.VERDICT_YES,
                    ) { OneLine(R.string.yes) }
                    QuietButton(
                        { runner.confirm(Confirm.NO) },
                        each,
                        sound = SoundEffect.VERDICT_NO,
                    ) { OneLine(R.string.no) }
                    QuietButton({ runner.confirm(Confirm.CANT_TELL) }, each) {
                        OneLine(R.string.debug_cant_tell)
                    }
                }
            }
        }

        runner.phase == Phase.DONE -> {
            val passed = runner.results.count { it.outcome == Outcome.PASSED }
            Text(stringResource(R.string.debug_done, runner.results.size))
            StatusBadge(
                stringResource(R.string.debug_outcome_totals, passed, runner.results.size),
                BenchColors.SuccessContainer,
                BenchColors.OnSuccessContainer,
            )
        }

        else -> Text(
            stringResource(R.string.debug_idle),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AutoChecks(runner: DebugRunner) {
    val running = runner.phase != Phase.IDLE && runner.phase != Phase.DONE
    val scheme = MaterialTheme.colorScheme
    SectionCard(stringResource(R.string.debug_auto_title)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (running) {
                TonalButton(runner::stop) { OneLine(R.string.debug_stop) }
                QuietButton(runner::skip) { OneLine(R.string.debug_skip) }
            } else {
                PrimaryButton(runner::start) { OneLine(R.string.debug_run) }
            }
        }
        runner.notice?.let { Text(it, color = scheme.tertiary) }
        CurrentCheck(runner)
        for (r in runner.results.asReversed().take(RESULTS_SHOWN_MAX)) {
            val colour = when (r.outcome) {
                Outcome.PASSED -> BenchColors.Success

                Outcome.CROSS_TALK, Outcome.API_REJECTED, Outcome.ACCEPTED_NO_EFFECT ->
                    scheme.error

                Outcome.NOT_SEEN, Outcome.CANT_TELL -> scheme.tertiary

                else -> scheme.onSurfaceVariant
            }
            Text(
                stringResource(R.string.debug_result, r.outcome.name, r.id, r.detail),
                style = NumberStyle,
                color = colour,
            )
        }
    }
}

@Composable
private fun CrashRecord(record: String) {
    var shown by remember { mutableStateOf(false) }
    QuietButton({ shown = !shown }) {
        OneLine(if (shown) R.string.details_close else R.string.debug_crash_record)
    }
    if (shown) {
        Text(stringResource(R.string.debug_crash_record), fontWeight = FontWeight.Bold)
        Text(
            record.take(CRASH_PREVIEW_CHARS),
            style = NumberStyle,
            maxLines = CRASH_PREVIEW_LINES,
            color = MaterialTheme.colorScheme.tertiary,
        )
    }
}

/**
 * Debug workbench organized into three focused tabs (Trace, Quick Outputs, Automatic Checks)
 * with one-tap access to the Guided Test and Log export.
 */
@Composable
fun DebugScreen(session: PadSession, runner: DebugRunner, pump: FeedPump, actions: ScreenActions) {
    val routeState by session.controller.state.collectAsState()
    val shown by session.outputs.shown.collectAsState()
    var tab by remember { mutableStateOf(DebugTab.TRACE) }
    Column(Modifier.fillMaxSize()) {
        TopBar(R.string.debug_title) {
            QuietButton({ actions.onOpen(Screen.LOG) }) { OneLine(R.string.debug_open_log) }
        }
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Segmented(DEBUG_TABS, tab, enabled = true, onPick = { tab = it })
            when (tab) {
                DebugTab.TRACE -> SectionCard(stringResource(R.string.debug_trace_title)) {
                    TraceSection(session.debug, pump.traceVersion)
                }

                DebugTab.OUTPUTS -> SectionCard(stringResource(R.string.try_title)) {
                    TryOutputPanel(canSendOutputs(routeState), shown, session.outputs)
                }

                DebugTab.CHECKS -> {
                    AutoChecks(runner)
                    session.crashRecord()?.let { CrashRecord(it) }
                }
            }
        }
    }
}
