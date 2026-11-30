package dev.dsprobe.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.dsprobe.app.R
import dev.dsprobe.app.live.LiveState
import dev.dsprobe.app.route.Feature
import dev.dsprobe.app.route.RouteState

/**
 * The newest frame and its effects, advanced once per display frame for as long as the screen is
 * composed.
 */
@Composable
fun rememberLiveUi(live: LiveState): LiveUi {
    val ui by produceState(LiveUi.EMPTY, live) {
        var feel = FeelFrame.EMPTY
        while (true) {
            withFrameMillis { nowMs ->
                val frame = live.takeFrame()
                feel = advance(feel, frame, nowMs)
                value = LiveUi(frame, feel)
            }
        }
    }
    return ui
}

/** One of the three compact doors on the home screen: icon and label, the whole card the target. */
@Composable
private fun EntryCard(
    icon: ImageVector,
    labelRes: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // the label beside it names the icon, so the icon itself carries no description
    Card(
        modifier
            .heightIn(min = TOUCH_TARGET_DP.dp)
            .clickable(role = Role.Button, onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                stringResource(labelRes),
                Modifier.padding(start = 8.dp).weight(1f),
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/**
 * The live pad on one screen: the three doors in one row, then the triggers and controller, the
 * sticks, the touchpad. The motion traces wait behind the Motion button's sheet.
 */
@Composable
fun LiveScreen(view: RouteView, live: LiveState, actions: ScreenActions) {
    val state = view.state
    val locked = view.locked
    val shown = view.shown
    val ui = rememberLiveUi(live)
    val s = ui.frame.state
    val reasons = locked.associate { it.feature to it.reasonRes }
    var motionOpen by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        HeaderStrip(view, s.battery, s.headphonesIn, actions)
        Column(
            Modifier.weight(1f).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EntryCard(
                    Icons.Filled.Settings,
                    R.string.open_outputs,
                    { actions.onOpen(Screen.OUTPUTS) },
                    Modifier.weight(1f),
                )
                EntryCard(
                    Icons.Filled.PlayArrow,
                    R.string.live_guided_title,
                    { actions.onOpen(Screen.GUIDED) },
                    Modifier.weight(1f),
                )
                EntryCard(
                    Icons.Filled.Build,
                    R.string.live_debug_title,
                    { actions.onOpen(Screen.DEBUG) },
                    Modifier.weight(1f),
                )
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TriggerBar(stringResource(R.string.label_l2), s.l2, ui.feel.l2Peak)
                ControllerDrawing(ui, reasons.keys, shown, Modifier.weight(1f))
                TriggerBar(stringResource(R.string.label_r2), s.r2, ui.feel.r2Peak)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                StickView(
                    stringResource(R.string.label_left_stick),
                    s.leftX,
                    s.leftY,
                    ui.feel.leftTrail,
                    ui.feel.nowMs,
                    Modifier.weight(1f),
                )
                StickView(
                    stringResource(R.string.label_right_stick),
                    s.rightX,
                    s.rightY,
                    ui.feel.rightTrail,
                    ui.feel.nowMs,
                    Modifier.weight(1f),
                )
            }
            TouchpadView(
                ui,
                reasons[Feature.TOUCHPAD_TWO_FINGERS],
                androidMode = state is RouteState.AndroidMode,
            )
            QuietButton({ motionOpen = !motionOpen }) { OneLine(R.string.group_motion) }
            if (motionOpen) {
                PanelSheet(stringResource(R.string.group_motion)) { MotionTraces(ui) }
            }
        }
    }
}
