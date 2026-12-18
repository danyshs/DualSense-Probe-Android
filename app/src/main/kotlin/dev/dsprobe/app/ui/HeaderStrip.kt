package dev.dsprobe.app.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.dsprobe.app.R
import dev.dsprobe.app.audio.LocalSfx
import dev.dsprobe.app.audio.SoundEffect
import dev.dsprobe.app.live.Battery
import dev.dsprobe.app.pad.FoundPad
import dev.dsprobe.app.pad.PRODUCT_DUALSENSE_EDGE
import dev.dsprobe.app.pad.Transport
import dev.dsprobe.app.route.Feature
import dev.dsprobe.app.route.NoticeKind
import dev.dsprobe.app.route.Reduction
import dev.dsprobe.app.route.Route
import dev.dsprobe.app.route.RouteState
import dev.dsprobe.app.ui.theme.BenchColors

private val CHIP_SHAPE = RoundedCornerShape(8.dp)
private val CALLOUT_SHAPE = RoundedCornerShape(10.dp)
private const val STATUS_DOT_DP = 10

@StringRes
fun featureNameRes(feature: Feature): Int = when (feature) {
    Feature.BUTTONS -> R.string.feature_buttons
    Feature.MUTE_BUTTON -> R.string.feature_mute_button
    Feature.STICKS -> R.string.feature_sticks
    Feature.TRIGGERS_ANALOG -> R.string.feature_triggers_analog
    Feature.TOUCHPAD_POINTER -> R.string.feature_touchpad_pointer
    Feature.TOUCHPAD_TWO_FINGERS -> R.string.feature_touchpad_two_fingers
    Feature.MOTION_SENSORS -> R.string.feature_motion_sensors
    Feature.RUMBLE -> R.string.feature_rumble
    Feature.LIGHTBAR -> R.string.feature_lightbar
    Feature.PLAYER_LEDS -> R.string.feature_player_leds
    Feature.BATTERY -> R.string.feature_battery
    Feature.MUTE_LED -> R.string.feature_mute_led
    Feature.ADAPTIVE_TRIGGERS -> R.string.feature_adaptive_triggers
    Feature.MICROPHONE -> R.string.feature_microphone
    Feature.SPEAKER -> R.string.feature_speaker
    Feature.HEADPHONES -> R.string.feature_headphones
    Feature.HD_HAPTICS -> R.string.feature_hd_haptics
}

@StringRes
private fun noticeRes(kind: NoticeKind): Int = when (kind) {
    NoticeKind.PERMISSION_DENIED -> R.string.notice_permission_denied
    NoticeKind.PERMISSION_TIMED_OUT -> R.string.notice_permission_timed_out
    NoticeKind.NO_PERMISSION -> R.string.notice_no_permission
    NoticeKind.WRONG_LAYOUT -> R.string.notice_wrong_layout
    NoticeKind.CLAIM_FAILED -> R.string.notice_claim_failed
}

@StringRes
private fun stateMessageRes(state: RouteState): Int? = when (state) {
    is RouteState.NoPad -> R.string.state_no_pad
    is RouteState.Stranded -> R.string.state_stranded
    is RouteState.AskingUsbPermission -> R.string.state_asking
    is RouteState.Releasing -> R.string.state_releasing
    is RouteState.WaitingForAndroid -> R.string.state_waiting
    is RouteState.AndroidMode, is RouteState.DirectUsb, is RouteState.TooMany -> null
}

@Composable
private fun padName(pad: FoundPad?): String = when {
    pad == null -> stringResource(R.string.pad_none)
    pad.productId == PRODUCT_DUALSENSE_EDGE -> stringResource(R.string.pad_edge)
    else -> stringResource(R.string.pad_dualsense)
}

@Composable
private fun batteryText(battery: Battery?): String = when (battery) {
    is Battery.Percent -> stringResource(R.string.battery_percent, battery.percent)

    is Battery.RawNibble -> stringResource(
        R.string.battery_raw,
        battery.levelNibble,
        battery.chargingNibble,
    )

    is Battery.AndroidRaw -> stringResource(
        R.string.battery_android_raw,
        signed(battery.capacity),
        battery.status,
    )

    null -> stringResource(R.string.battery_unknown)
}

@Composable
private fun headphonesText(headphonesIn: Boolean?): String = when (headphonesIn) {
    true -> stringResource(R.string.headphones_in)
    false -> stringResource(R.string.headphones_out)
    null -> stringResource(R.string.headphones_unknown)
}

@Composable
private fun statusDotColor(state: RouteState): Color = when (state) {
    is RouteState.DirectUsb -> MaterialTheme.colorScheme.primary

    is RouteState.AndroidMode -> BenchColors.Success

    is RouteState.Stranded, is RouteState.AskingUsbPermission,
    is RouteState.Releasing, is RouteState.WaitingForAndroid,
    -> MaterialTheme.colorScheme.tertiary

    is RouteState.NoPad, is RouteState.TooMany -> MaterialTheme.colorScheme.outline
}

@Composable
private fun ReducedList(reduced: List<Reduction>) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(CALLOUT_SHAPE)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CALLOUT_SHAPE)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (r in reduced) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stringResource(featureNameRes(r.feature)),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    reasonText(r),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ToggleChip(label: String, active: Boolean, accent: Color, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val sfx = LocalSfx.current
    val bg = if (active) scheme.surfaceContainerHighest else scheme.surfaceContainer
    val border = if (active) accent else scheme.outline
    Row(
        modifier = Modifier
            .heightIn(min = TOUCH_TARGET_DP.dp)
            .clip(CHIP_SHAPE)
            .background(bg)
            .border(1.dp, border, CHIP_SHAPE)
            .clickable(role = Role.Button) {
                sfx.play(SoundEffect.UI_TAP)
                onClick()
            }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = if (active) accent else scheme.onSurface,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** Compact instrument status bar: route, pad, battery, SFX toggle, route switch, and inspector. */
@Composable
fun HeaderStrip(
    view: RouteView,
    battery: Battery?,
    headphonesIn: Boolean?,
    actions: ScreenActions,
    modifier: Modifier = Modifier,
    showSoundToggle: Boolean = false,
) {
    val state = view.state
    val pad = padOf(state)
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        HeaderTitleRow(state, pad, battery, showSoundToggle)
        if (state is RouteState.AndroidMode) {
            AndroidHeaderActions(state, view, actions)
        }
        if (state is RouteState.DirectUsb) {
            DirectUsbControls(state, headphonesIn, actions.onBack, actions.onCrashNow)
        }
        stateMessageRes(state)?.let { msgRes ->
            StatusCallout(stringResource(msgRes), scheme.tertiary)
        }
    }
}

@Composable
private fun HeaderTitleRow(
    state: RouteState,
    pad: FoundPad?,
    battery: Battery?,
    showSoundToggle: Boolean,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val dotColor = statusDotColor(state)
        Canvas(Modifier.size(STATUS_DOT_DP.dp)) { drawCircle(dotColor) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val routeName = if (routeOf(state) == Route.ANDROID) {
                R.string.route_android
            } else {
                R.string.route_direct_usb
            }
            Text(
                stringResource(routeName),
                style = MaterialTheme.typography.headlineSmall,
                maxLines = 1,
            )
            Text(
                padLine(pad),
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        if (pad != null) {
            StatusBadge(
                text = stringResource(R.string.battery_label, batteryText(battery)),
                containerColor = scheme.surfaceContainerHigh,
                contentColor = scheme.onSurface,
            )
        }
        if (showSoundToggle) SoundToggleButton()
    }
}

@Composable
private fun StatusCallout(text: String, accent: Color) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .clip(CALLOUT_SHAPE)
            .background(scheme.surfaceContainer)
            .border(1.dp, accent, CALLOUT_SHAPE)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = accent)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DirectUsbControls(
    state: RouteState.DirectUsb,
    headphonesIn: Boolean?,
    onBack: () -> Unit,
    onCrashNow: (() -> Unit)?,
) {
    val scheme = MaterialTheme.colorScheme
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TonalButton(onClick = onBack) { OneLine(R.string.back_to_android) }
        StatusBadge(
            text = headphonesText(headphonesIn).trim(),
            containerColor = scheme.surfaceContainerHigh,
            contentColor = scheme.onSurface,
            modifier = Modifier.align(Alignment.CenterVertically),
        )
        if (onCrashNow != null) {
            QuietButton(onClick = onCrashNow) { OneLine(R.string.crash_now) }
        }
    }
    if (state.secondPadIgnored) {
        StatusCallout(stringResource(R.string.second_pad_ignored), scheme.tertiary)
    }
}

@Composable
private fun padLine(pad: FoundPad?): String {
    if (pad == null) return padName(null)
    val transport = stringResource(
        if (pad.transport == Transport.USB) {
            R.string.transport_usb
        } else {
            R.string.transport_bluetooth
        },
    )
    val line = stringResource(R.string.pad_line, padName(pad), transport)
    val also = stringResource(R.string.also_paired)
    return if (pad.alsoPairedBluetooth) "$line · $also" else line
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AndroidHeaderActions(
    state: RouteState.AndroidMode,
    view: RouteView,
    actions: ScreenActions,
) {
    var showReduced by remember { mutableStateOf(false) }
    var showAnswers by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.pad.transport == Transport.BLUETOOTH) {
            StatusCallout(
                stringResource(R.string.banner_bluetooth) + ". " +
                    stringResource(R.string.banner_bluetooth_detail),
                scheme.tertiary,
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (state.pad.transport == Transport.USB) {
                PrimaryButton(onClick = actions.onSwitch) { OneLine(R.string.switch_to_direct_usb) }
            }
            if (view.locked.isNotEmpty()) {
                ToggleChip(
                    label = stringResource(R.string.header_reduced_chip, view.locked.size),
                    active = showReduced,
                    accent = scheme.tertiary,
                    onClick = { showReduced = !showReduced },
                )
            }
            ToggleChip(
                label = stringResource(R.string.header_android_api_chip),
                active = showAnswers,
                accent = scheme.primary,
                onClick = { showAnswers = !showAnswers },
            )
        }
        if (showReduced && view.locked.isNotEmpty()) ReducedList(view.locked)
        if (showAnswers) AnswersInspectorPanel(view.answers, actions.onRefreshAnswers)
        state.notice?.let { notice ->
            StatusCallout(stringResource(noticeRes(notice.kind), notice.detail), scheme.tertiary)
        }
    }
}
