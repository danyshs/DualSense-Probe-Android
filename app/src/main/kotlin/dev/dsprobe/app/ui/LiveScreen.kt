package dev.dsprobe.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.dsprobe.app.R
import dev.dsprobe.app.audio.LocalSfx
import dev.dsprobe.app.audio.PadSfxDetector
import dev.dsprobe.app.live.LiveState
import dev.dsprobe.app.live.PadState
import dev.dsprobe.app.route.Feature
import dev.dsprobe.app.route.Route
import dev.dsprobe.app.route.RouteState
import dev.dsprobe.app.route.androidSourceOf
import dev.dsprobe.app.route.buttonControl
import dev.dsprobe.pad.Button
import dev.dsprobe.pad.Dpad
import dev.dsprobe.pad.INPUT_MAP

private val HERO_CARD_SHAPE = RoundedCornerShape(14.dp)
private const val BYTE_MASK_ALL = 0xff

private val BUTTON_HEX_HINTS: Map<Button, String> = INPUT_MAP
    .filter { it.id.startsWith("in.button.") }
    .associate { src ->
        val name = src.id.removePrefix("in.button.").uppercase()
        val mask = src.bitMask ?: BYTE_MASK_ALL
        Button.valueOf(name) to "B${src.byteOffset}:0x%02x".format(mask)
    }

/**
 * The newest frame and its effects, advanced once per display frame for as long as the screen is
 * composed. Emits tactile pad sound cues via [LocalSfx].
 */
@Composable
fun rememberLiveUi(live: LiveState): LiveUi {
    val sfx = LocalSfx.current
    val detector = remember { PadSfxDetector() }
    val ui by produceState(LiveUi.EMPTY, live, sfx) {
        var feel = FeelFrame.EMPTY
        detector.reset()
        while (true) {
            withFrameMillis { nowMs ->
                val frame = live.takeFrame()
                for (cue in detector.step(frame)) sfx.play(cue.effect, cue.rate, cue.volume)
                feel = advance(feel, frame, nowMs)
                value = LiveUi(frame, feel)
            }
        }
    }
    return ui
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActiveInputStrip(state: PadState, route: Route) {
    val scheme = MaterialTheme.colorScheme
    val chips = activeChips(state, route)
    if (chips.isEmpty()) {
        Text(
            stringResource(R.string.live_idle_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant,
        )
        return
    }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (chip in chips) {
            StatusBadge(
                text = chip,
                containerColor = scheme.primaryContainer,
                contentColor = scheme.onPrimaryContainer,
            )
        }
    }
}

private fun activeChips(state: PadState, route: Route): List<String> {
    val out = ArrayList<String>()
    for (b in state.held) {
        val hint = if (route == Route.DIRECT_USB) {
            BUTTON_HEX_HINTS[b] ?: ""
        } else {
            androidSourceOf(buttonControl(b))?.substringAfter("KeyEvent.")?.substringBefore(" =")
                ?: "unmapped"
        }
        out.add(if (hint.isEmpty()) b.name else "${b.name} · $hint")
    }
    if (state.dpad != Dpad.NONE) {
        val loc = if (route == Route.DIRECT_USB) "B8:0x0f" else "HAT"
        out.add("DPAD ${state.dpad.name} · $loc")
    }
    return out
}

@Composable
fun LiveScreen(view: RouteView, live: LiveState, actions: ScreenActions) {
    val state = view.state
    val locked = view.locked
    val shown = view.shown
    val ui = rememberLiveUi(live)
    val s = ui.frame.state
    val reasons = locked.associate { it.feature to it.reasonRes }
    val route = routeOf(state)
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        HeaderStrip(view, s.battery, s.headphonesIn, actions, showSoundToggle = true)
        Column(
            Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = HERO_CARD_SHAPE,
                border = BorderStroke(1.dp, scheme.outlineVariant),
                colors = CardDefaults.cardColors(containerColor = scheme.surfaceContainer),
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        TriggerBar(stringResource(R.string.label_l2), s.l2, ui.feel.l2Peak)
                        ControllerDrawing(ui, reasons.keys, shown, Modifier.weight(1f))
                        TriggerBar(stringResource(R.string.label_r2), s.r2, ui.feel.r2Peak)
                    }
                    ActiveInputStrip(s, route)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                InstrumentWell(Modifier.weight(1f)) {
                    StickView(
                        stringResource(R.string.label_left_stick),
                        s.leftX,
                        s.leftY,
                        ui.feel.leftTrail,
                        ui.feel.nowMs,
                        showRawByte = route == Route.DIRECT_USB,
                    )
                }
                InstrumentWell(Modifier.weight(1f)) {
                    StickView(
                        stringResource(R.string.label_right_stick),
                        s.rightX,
                        s.rightY,
                        ui.feel.rightTrail,
                        ui.feel.nowMs,
                        showRawByte = route == Route.DIRECT_USB,
                    )
                }
            }
            SectionCard(stringResource(R.string.label_touchpad)) {
                TouchpadView(
                    ui,
                    reasons[Feature.TOUCHPAD_TWO_FINGERS],
                    androidMode = state is RouteState.AndroidMode,
                    showTitle = false,
                )
            }
            SectionCard(stringResource(R.string.live_motion_title)) {
                MotionTraces(ui)
            }
        }
    }
}
