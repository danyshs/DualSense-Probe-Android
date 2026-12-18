package dev.dsprobe.app.ui

import android.Manifest
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dsprobe.app.AppLimits
import dev.dsprobe.app.R
import dev.dsprobe.app.audio.AndroidMic
import dev.dsprobe.app.audio.AndroidTone
import dev.dsprobe.app.audio.ClaimState
import dev.dsprobe.app.audio.ClaimUnderRecord
import dev.dsprobe.app.audio.DirectAudioState
import dev.dsprobe.app.audio.DuplexState
import dev.dsprobe.app.audio.MicState
import dev.dsprobe.app.audio.SuppressSfxWhile
import dev.dsprobe.app.audio.ToneState
import dev.dsprobe.app.debug.CardChallengeSnapshot
import dev.dsprobe.app.debug.CardKind
import dev.dsprobe.app.debug.Confidence
import dev.dsprobe.app.debug.Connection
import dev.dsprobe.app.debug.DebugRunner
import dev.dsprobe.app.debug.EndpointCard
import dev.dsprobe.app.debug.EndpointTour
import dev.dsprobe.app.debug.Readout
import dev.dsprobe.app.debug.ReadoutKind
import dev.dsprobe.app.debug.RowLines
import dev.dsprobe.app.debug.TryIt
import dev.dsprobe.app.debug.TryKind
import dev.dsprobe.app.debug.Verdict
import dev.dsprobe.app.debug.chevronBackShown
import dev.dsprobe.app.debug.chevronNextShown
import dev.dsprobe.app.debug.connectionOf
import dev.dsprobe.app.debug.guessText
import dev.dsprobe.app.debug.locationLines
import dev.dsprobe.app.debug.readoutKindOf
import dev.dsprobe.app.debug.sheetLines
import dev.dsprobe.app.pad.Transport
import dev.dsprobe.app.route.PadSession
import dev.dsprobe.app.route.RouteState
import dev.dsprobe.app.route.boundary
import dev.dsprobe.app.route.hidClaimFactory
import dev.dsprobe.app.ui.theme.BenchColors
import dev.dsprobe.app.ui.theme.NumberStyle

private const val TAG = "GuidedScreen"
private const val DRAG_PX_MIN = 12f
private const val HANDLE_WIDTH_DP = 40
private const val HANDLE_HEIGHT_DP = 4
private const val CHEVRON_SIZE_DP = 40
private const val TITLE_LINES_MAX = 2
private val FULL_READOUT_KINDS = setOf(ReadoutKind.MOTION, ReadoutKind.FINGER)
private val MONO_SMALL = TextStyle(fontFamily = NumberStyle.fontFamily, fontSize = 12.sp)

@Composable
private fun ConfidenceChip(card: EndpointCard) {
    val scheme = MaterialTheme.colorScheme
    if (card.kind == CardKind.INPUT_RANGE && card.confidence == Confidence.UNKNOWN) {
        StatusBadge(
            text = stringResource(R.string.hunt_badge),
            containerColor = scheme.tertiaryContainer,
            contentColor = scheme.onTertiaryContainer,
        )
        return
    }
    val (back, front, label) = when (card.confidence) {
        Confidence.PROVEN -> Triple(
            scheme.primaryContainer,
            scheme.onPrimaryContainer,
            R.string.tour_tag_proven,
        )

        Confidence.DOCUMENTED -> Triple(
            scheme.tertiaryContainer,
            scheme.onTertiaryContainer,
            R.string.tour_tag_documented,
        )

        Confidence.UNKNOWN -> Triple(
            scheme.errorContainer,
            scheme.onErrorContainer,
            R.string.tour_tag_unknown,
        )
    }
    StatusBadge(stringResource(label), back, front)
}

@Composable
private fun CardHead(
    card: EndpointCard,
    challenge: CardChallengeSnapshot?,
    onDetails: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            card.title,
            Modifier.weight(1f),
            style = MaterialTheme.typography.headlineSmall,
            maxLines = TITLE_LINES_MAX,
        )
        TextButton(onDetails, Modifier.heightIn(min = TOUCH_TARGET_DP.dp)) {
            OneLine(R.string.details_open)
        }
    }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ConfidenceChip(card)
        if (challenge != null && challenge.total > 0 && card.kind != CardKind.INPUT_RANGE) {
            val done = challenge.isComplete
            val badgeBg = if (done) BenchColors.SuccessContainer else scheme.surfaceContainerHigh
            val badgeFg = if (done) BenchColors.OnSuccessContainer else scheme.onSurfaceVariant
            StatusBadge(
                text = if (done) {
                    "✓ ${stringResource(R.string.guided_card_done)}"
                } else {
                    stringResource(R.string.guided_card_progress, challenge.done, challenge.total)
                },
                containerColor = badgeBg,
                contentColor = badgeFg,
            )
        }
        val facts = card.factsRow?.let { stringResource(R.string.tour_facts, it) }
            ?: stringResource(R.string.tour_no_facts)
        Text(
            facts,
            style = NumberStyle,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
        )
    }
}

private fun reactionLabel(v: Verdict?): Int? = when (v) {
    Verdict.WORKS -> R.string.reaction_yes
    Verdict.DOESNT -> R.string.reaction_no
    Verdict.NOT_SURE -> R.string.reaction_not_sure
    null -> null
}

@Composable
private fun Reaction(tour: EndpointTour, env: TryEnv, onAnswered: () -> Unit) {
    val answer = { verdict: Verdict ->
        tour.answer(verdict, "")
        onAnswered()
        when (verdict) {
            Verdict.WORKS -> env.outputs.answerChanged(true)
            Verdict.DOESNT -> env.outputs.answerChanged(false)
            Verdict.NOT_SURE -> env.outputs.dismissAsk()
        }
    }
    Text(stringResource(R.string.reaction_question), style = MaterialTheme.typography.titleMedium)
    ReactionRow(
        reactionLabel(tour.verdictNow),
        { answer(Verdict.WORKS) },
        { answer(Verdict.DOESNT) },
        { answer(Verdict.NOT_SURE) },
    )
}

@Composable
private fun ReactionOrAnswer(tour: EndpointTour, env: TryEnv, onAnswered: () -> Unit) {
    if (tour.reactionPending) {
        Reaction(tour, env, onAnswered)
        return
    }
    tour.verdictNow?.let { v ->
        StatusBadge(
            text = stringResource(
                R.string.reaction_answered,
                stringResource(checkNotNull(reactionLabel(v))),
            ),
            containerColor = if (v == Verdict.WORKS) {
                BenchColors.SuccessContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
            contentColor = if (v == Verdict.WORKS) {
                BenchColors.OnSuccessContainer
            } else {
                MaterialTheme.colorScheme.onSurface
            },
        )
    }
}

/** What a card's main area reads from the pad each frame, plus actions. */
private class CardLive(
    val readout: Readout?,
    val challenge: CardChallengeSnapshot?,
    val onResetGyro: () -> Unit,
    val onDetails: () -> Unit,
    val huntActions: HuntActions,
    val onAnswered: () -> Unit,
)

@Composable
private fun CardBody(tour: EndpointTour, card: EndpointCard, env: TryEnv, live: CardLive) {
    val isHunt = card.kind == CardKind.INPUT_RANGE
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        CardHead(card, live.challenge, live.onDetails)
        if (isHunt) {
            SignalHuntPanel(live.challenge?.hunt, env.state, live.huntActions)
        } else {
            ReadoutArea(
                card = card,
                readout = live.readout,
                route = routeOf(env.state),
                onResetGyro = live.onResetGyro,
                compact = true,
                challenge = live.challenge,
            )
            TryPanel(card, env, tour::markTried, live.onDetails)
        }
        ReactionOrAnswer(tour, env, live.onAnswered)
        ExpectedLine(card.id, connectionOf(env.state))
    }
}

@Composable
private fun DetailsSheet(
    card: EndpointCard,
    env: TryEnv,
    live: CardLive,
    onTried: () -> Unit,
    onClose: () -> Unit,
) {
    val route = routeOf(env.state)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    card.title,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge,
                )
                QuietButton(onClose) { OneLine(R.string.details_close) }
            }
            if (card.tryIt.let { it is TryIt.Action && it.kind == TryKind.RUMBLE }) {
                RumbleFullControls(env, onTried)
            }
            if (readoutKindOf(card) in FULL_READOUT_KINDS) {
                ReadoutArea(card, live.readout, route, live.onResetGyro, challenge = live.challenge)
            }
            val places = locationLines(
                card,
                env.shown.playerLeds,
                route,
                stringResource(R.string.tour_no_android_event),
            )
            InstrumentWell(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (place in places) {
                        Text(
                            place,
                            style = NumberStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Text(guessText(card, route), style = MaterialTheme.typography.bodyLarge)
            ExpectedHere(card.id, connectionOf(env.state))
        }
    }
}

@Composable
private fun TourProgressBar(connection: Connection, verified: Int, total: Int) {
    val scheme = MaterialTheme.colorScheme
    val ratio = if (total > 0) verified.toFloat() / total.toFloat() else 0f
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(connection.labelRes),
                style = MaterialTheme.typography.labelLarge,
                color = scheme.primary,
            )
            Text(
                stringResource(R.string.guided_verified_count, verified, total),
                style = NumberStyle,
                color = if (verified > 0) BenchColors.Success else scheme.onSurfaceVariant,
            )
        }
        LinearProgressIndicator(
            progress = { ratio.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(4.dp),
            color = BenchColors.Success,
            trackColor = scheme.surfaceContainerHigh,
        )
    }
}

@Composable
private fun SheetHandle(open: Boolean, onToggle: (Boolean) -> Unit) {
    val description = stringResource(R.string.tour_sheet_handle_cd)
    Column(
        Modifier.fillMaxWidth().heightIn(min = TOUCH_TARGET_DP.dp)
            .clickable { onToggle(!open) }
            .pointerInput(open) {
                detectVerticalDragGestures { _, dy ->
                    if (dy < -DRAG_PX_MIN) {
                        onToggle(true)
                    } else if (dy > DRAG_PX_MIN) {
                        onToggle(false)
                    }
                }
            }
            .semantics { contentDescription = description },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.width(HANDLE_WIDTH_DP.dp).height(HANDLE_HEIGHT_DP.dp)
                .background(MaterialTheme.colorScheme.outline, RoundedCornerShape(2.dp)),
        )
        Text(
            stringResource(R.string.tour_sheet_handle),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun LogSheet(lines: List<RowLines>, showAll: Boolean, onShowAll: (Boolean) -> Unit) {
    Surface(
        Modifier.fillMaxWidth().height(AppLimits.SHEET_HEIGHT_DP.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.tour_sheet_all),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                )
                Switch(showAll, onShowAll)
            }
            if (lines.isEmpty()) {
                Text(
                    stringResource(R.string.tour_sheet_empty),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            LazyColumn(Modifier.fillMaxWidth()) {
                items(lines) { line ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                        Text(line.headline, style = NumberStyle.copy(fontWeight = FontWeight.Bold))
                        Text(
                            line.location,
                            style = MONO_SMALL,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BottomBar(tour: EndpointTour) {
    val isOnCard = tour.current != null
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().background(scheme.surfaceContainerLow)) {
        HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            QuietButton(tour::back, enabled = tour.index > 0) { OneLine(R.string.tour_back) }
            Text(
                stringResource(
                    R.string.tour_progress_short,
                    tour.number.coerceAtMost(tour.cards.size),
                    tour.cards.size,
                ),
                Modifier.weight(1f),
                style = NumberStyle.copy(fontSize = MaterialTheme.typography.titleMedium.fontSize),
                maxLines = 1,
                softWrap = false,
                textAlign = TextAlign.Center,
            )
            TonalButton(tour::next, enabled = isOnCard) { OneLine(R.string.tour_next) }
        }
    }
}

@Composable
private fun Summary(tour: EndpointTour, onShare: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.tour_title), style = MaterialTheme.typography.headlineSmall)
        Text(
            stringResource(R.string.tour_finished, tour.answers.size),
            style = MaterialTheme.typography.bodyLarge,
        )
        PrimaryButton(tour::start, Modifier.fillMaxWidth()) { OneLine(R.string.tour_restart) }
        TonalButton(onShare, Modifier.fillMaxWidth()) { OneLine(R.string.debug_share) }
    }
}

@Composable
private fun rememberMicTap(mic: AndroidMic): () -> Unit {
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) mic.start() else mic.refuse()
        }
    return {
        if (mic.hasPermission()) mic.start() else launcher.launch(Manifest.permission.RECORD_AUDIO)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SyncPager(tour: EndpointTour, pager: PagerState, onSwipe: () -> Unit) {
    val target = tour.index.coerceIn(0, tour.pageCount - 1)
    LaunchedEffect(target) { if (pager.currentPage != target) pager.animateScrollToPage(target) }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { page ->
            if (page != tour.index.coerceIn(0, tour.pageCount - 1)) {
                onSwipe()
                tour.goTo(page)
            }
        }
    }
}

@Composable
private fun EdgeChevron(isShown: Boolean, isRight: Boolean, modifier: Modifier) {
    val alpha by animateFloatAsState(
        if (isShown) 1f else 0f,
        tween(AppLimits.CHEVRON_FADE_MS),
        label = "chevron",
    )
    if (alpha <= 0f) return
    val arrow = if (isRight) {
        Icons.AutoMirrored.Filled.KeyboardArrowRight
    } else {
        Icons.AutoMirrored.Filled.KeyboardArrowLeft
    }
    Icon(
        arrow,
        stringResource(if (isRight) R.string.chevron_next_cd else R.string.chevron_back_cd),
        modifier.alpha(alpha).size(CHEVRON_SIZE_DP.dp),
        tint = MaterialTheme.colorScheme.primary,
    )
}

private class GuidedPagesState(
    val env: TryEnv,
    val live: CardLive,
    val isLocked: Boolean,
    val onShare: () -> Unit,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GuidedPages(tour: EndpointTour, pager: PagerState, state: GuidedPagesState) {
    HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = !state.isLocked) { page ->
        val card = tour.cards.getOrNull(page)
        when {
            card == null -> Summary(tour, state.onShare)

            page == tour.index -> CardBody(tour, card, state.env, state.live)

            else -> Text(
                card.title,
                Modifier.padding(16.dp),
                style = MaterialTheme.typography.headlineSmall,
            )
        }
    }
}

/**
 * Guided bench tour: interactive verification on every control, Signal Hunt bit-scope on unknown
 * byte ranges, fast card jump/filter sheet, and pull-up trace log.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GuidedScreen(
    session: PadSession,
    runner: DebugRunner,
    view: RouteView,
    pump: FeedPump,
    actions: ScreenActions,
) {
    val hub = session.debug
    val tour = hub.tour
    val context = LocalContext.current
    val mic = remember(context) { AndroidMic(context.applicationContext) }
    val tone = remember(context) { AndroidTone(context.applicationContext) }
    val claim = rememberClaim(session)
    val micTap = rememberMicTap(mic)
    val claimTap = rememberClaimTap(session, mic, claim, view.state)
    val usbTry = DirectUsbTry(session.usbAudio, session.usbDuplex)
    SuppressSfxWhile(isAudioTestActive(mic, tone, claim, usbTry))
    val shareTitle = stringResource(R.string.debug_share)
    var sheetOpen by remember { mutableStateOf(false) }
    var showAll by remember { mutableStateOf(false) }
    var hasSwiped by remember { mutableStateOf(false) }
    var jumpOpen by remember { mutableStateOf(false) }
    val card = tour.current
    var detailsOpen by remember(card?.id) { mutableStateOf(false) }
    LaunchedEffect(tour) { if (!tour.isRunning && tour.answers.isEmpty()) tour.start() }
    StopAudioTestsOnMove(mic, tone, claim, card, usbTry)
    val env = TryEnv(
        view.state,
        view.locked,
        view.shown,
        session.outputs,
        mic,
        tone,
        TryTaps(micTap, claimTap),
        usbTry,
        claim,
    )
    val connection = connectionOf(view.state)
    NoteTourWiring(tour, card, connection)
    val share: () -> Unit = {
        boundary("share log", {
            Log.w(TAG, it)
        }) { shareLog(context, session.exportLog(runner.results), shareTitle) }
    }
    val pager = rememberPagerState(tour.index.coerceIn(0, tour.pageCount - 1)) { tour.pageCount }
    SyncPager(tour, pager) { hasSwiped = true }
    val live = CardLive(
        readout = pump.readout.value,
        challenge = pump.challenge.value,
        onResetGyro = pump::resetGyro,
        onDetails = { detailsOpen = true },
        huntActions = rememberHuntActions(tour, pump, actions),
        onAnswered = { card?.let { pump.markCardComplete(it.id) } },
    )
    val chrome = GuidedChrome(
        hasSwiped = hasSwiped,
        detailsOpen = detailsOpen,
        onDetailsOpen = { detailsOpen = it },
        jumpOpen = jumpOpen,
        onJumpOpen = { jumpOpen = it },
        sheetOpen = sheetOpen,
        onSheetOpen = { sheetOpen = it },
        showAll = showAll,
        onShowAll = { showAll = it },
    )
    val bundle = GuidedBundle(tour, pager, connection, pump, env, live, hub, share, actions.onUp)
    GuidedScaffold(bundle, chrome)
}

private fun isAudioTestActive(
    mic: AndroidMic,
    tone: AndroidTone,
    claim: ClaimUnderRecord,
    usbTry: DirectUsbTry,
): Boolean = mic.state is MicState.Recording ||
    tone.state == ToneState.Playing ||
    claim.state is ClaimState.Claimed ||
    usbTry.solo?.state is DirectAudioState.Running ||
    usbTry.duplex?.state is DuplexState.Running

@Composable
private fun rememberHuntActions(
    tour: EndpointTour,
    pump: FeedPump,
    actions: ScreenActions,
): HuntActions = remember(tour, pump, actions) {
    HuntActions(
        onReset = pump::resetCardChallenge,
        onVerdict = { verdict, note ->
            tour.answer(verdict, note)
            tour.current?.let { pump.markCardComplete(it.id) }
        },
        onSwitchDirectUsb = actions.onSwitch,
    )
}

private class GuidedChrome(
    val hasSwiped: Boolean,
    val detailsOpen: Boolean,
    val onDetailsOpen: (Boolean) -> Unit,
    val jumpOpen: Boolean,
    val onJumpOpen: (Boolean) -> Unit,
    val sheetOpen: Boolean,
    val onSheetOpen: (Boolean) -> Unit,
    val showAll: Boolean,
    val onShowAll: (Boolean) -> Unit,
)

@OptIn(ExperimentalFoundationApi::class)
private class GuidedBundle(
    val tour: EndpointTour,
    val pager: PagerState,
    val connection: Connection,
    val pump: FeedPump,
    val env: TryEnv,
    val live: CardLive,
    val hub: dev.dsprobe.app.debug.DebugHub,
    val share: () -> Unit,
    val onUp: () -> Unit,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GuidedScaffold(b: GuidedBundle, c: GuidedChrome) {
    val card = b.tour.current
    Column(Modifier.fillMaxSize()) {
        CloseBar(R.string.tour_title, R.string.tour_leave, b.onUp) {
            QuietButton({ c.onJumpOpen(!c.jumpOpen) }) { OneLine(R.string.guided_jump) }
        }
        TourProgressBar(b.connection, b.pump.completedCards.value.size, b.tour.cards.size)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            val locked = c.detailsOpen || c.jumpOpen
            GuidedPages(b.tour, b.pager, GuidedPagesState(b.env, b.live, locked, b.share))
            val page = b.pager.currentPage
            EdgeChevron(
                chevronNextShown(page, b.tour.pageCount, c.hasSwiped),
                isRight = true,
                Modifier.align(Alignment.BottomEnd).padding(8.dp),
            )
            EdgeChevron(
                chevronBackShown(page, c.hasSwiped),
                isRight = false,
                Modifier.align(Alignment.BottomStart).padding(8.dp),
            )
            if (c.detailsOpen && card != null) {
                DetailsSheet(card, b.env, b.live, b.tour::markTried) { c.onDetailsOpen(false) }
            }
            if (c.jumpOpen) {
                CardJumpSheet(
                    tour = b.tour,
                    completedIds = b.pump.completedCards.value,
                    signalIds = b.pump.signalFoundCards.value,
                    onPickIndex = { idx ->
                        b.tour.goTo(idx)
                        c.onJumpOpen(false)
                    },
                    onClose = { c.onJumpOpen(false) },
                )
            }
        }
        if (card != null && !c.jumpOpen) {
            val rows = remember(b.pump.traceVersion.longValue) { b.hub.trace.rows }
            SheetHandle(c.sheetOpen, c.onSheetOpen)
            if (c.sheetOpen) {
                LogSheet(sheetLines(rows, b.tour.seenNow, card, c.showAll), c.showAll, c.onShowAll)
            }
        }
        BottomBar(b.tour)
    }
}

// the tour's own bookkeeping as the card and the route change: what connection the card names,
// and that the raw cards need the Direct USB wire to be drivable at all
@Composable
private fun NoteTourWiring(tour: EndpointTour, card: EndpointCard?, connection: Connection) {
    LaunchedEffect(card?.id, connection) { tour.noteConnection(connection) }
    LaunchedEffect(connection) { tour.noteRawWire(connection == Connection.DIRECT_USB) }
}

// the claim card's driver: its steps also reach the trace, so its sheet shows its own run
@Composable
private fun rememberClaim(session: PadSession): ClaimUnderRecord = remember(session) {
    ClaimUnderRecord(log = { Log.w(TAG, it) }, trace = session::publishClaimStep)
}

// the claim card's tap: both permissions in, then the mic starts and the claim opens beside it
@Composable
private fun rememberClaimTap(
    session: PadSession,
    mic: AndroidMic,
    claim: ClaimUnderRecord,
    state: RouteState,
): () -> Unit {
    val context = LocalContext.current
    val usbManager = remember(context) {
        context.applicationContext.getSystemService(UsbManager::class.java)
    } ?: error("no UsbManager")
    var device by remember { mutableStateOf<UsbDevice?>(null) }

    fun beginClaim(pad: UsbDevice) {
        session.askUsbPermissionFor(pad) { granted ->
            if (!granted) {
                claim.deny("the USB permission was refused")
            } else if (mic.start()) {
                claim.begin(hidClaimFactory(usbManager, pad) { Log.w(TAG, it) }, mic)
            } else {
                claim.deny("the microphone would not start - the mic card says why")
            }
        }
    }

    val micPermission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val pad = device
            if (granted && pad != null) beginClaim(pad) else mic.refuse()
        }
    return {
        val pad = (state as? RouteState.AndroidMode)?.pad
        val usbPad = pad?.takeIf { it.transport == Transport.USB }?.usbDevice
        when {
            usbPad == null -> claim.deny("the pad is not on Android's USB route")

            // the mic card's own question, first: the claim's recording needs the same permission
            !mic.hasPermission() -> {
                device = usbPad
                micPermission.launch(Manifest.permission.RECORD_AUDIO)
            }

            else -> beginClaim(usbPad)
        }
    }
}

// every audio test stops when the card changes and when the screen goes away - the mic,
// Android's tone, the claim test and both Direct USB workers alike, so no test outlives its card
@Composable
private fun StopAudioTestsOnMove(
    mic: AndroidMic,
    tone: AndroidTone,
    claim: ClaimUnderRecord,
    card: EndpointCard?,
    usb: DirectUsbTry,
) {
    DisposableEffect(mic, tone, claim) {
        onDispose {
            mic.stop()
            tone.stop()
            claim.stop()
            usb.solo?.stop()
            usb.duplex?.stop()
        }
    }
    LaunchedEffect(card?.id) {
        mic.stop()
        tone.stop()
        claim.stop()
        usb.solo?.stop()
        usb.duplex?.stop()
    }
}
