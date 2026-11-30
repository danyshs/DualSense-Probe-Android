package dev.dsprobe.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.dsprobe.app.R
import dev.dsprobe.app.debug.RAW_OUTPUT_BITS
import dev.dsprobe.app.debug.UNKNOWN_OUTPUT_BITS
import dev.dsprobe.app.route.RouteState
import dev.dsprobe.pad.Limits
import kotlin.math.roundToInt

// P41's bit, from the table so the card and this panel cannot drift apart
private val LIGHTBAR_SETUP = checkNotNull(RAW_OUTPUT_BITS.singleOrNull { it.factsRow == "P41" }) {
    "no P41 raw bit in the table"
}

/** The raw wire is Direct USB only: its cards' version of the no-route reason. */
@Composable
private fun RawWireReason(env: TryEnv) {
    if (env.state is RouteState.AndroidMode) {
        ReasonLine(stringResource(R.string.raw_needs_direct_usb))
    } else if (!canSendOutputs(env.state)) {
        ReasonLine(stringResource(R.string.tour_no_route))
    }
}

@Composable
private fun RawValuePicker(valueByte: Int, value: Int, enabled: Boolean, onValue: (Int) -> Unit) {
    Text(
        stringResource(R.string.raw_byte_value, valueByte, value),
        style = MaterialTheme.typography.bodyMedium,
        maxLines = 1,
        softWrap = false,
    )
    Slider(
        value.toFloat(),
        { onValue(it.roundToInt()) },
        enabled = enabled,
        valueRange = 0f..Limits.OUTPUT_VALUE_MAX.toFloat(),
    )
}

@Composable
private fun RawSendRow(env: TryEnv, enabled: Boolean, onSend: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PrimaryButton(onSend, Modifier.weight(1f), enabled) { OneLine(R.string.tour_try_it) }
        TonalButton(
            { env.outputs.backToSafe() },
            Modifier.weight(1f),
            enabled,
        ) { OneLine(R.string.raw_back_to_safe) }
    }
}

/**
 * The lightbar fade card's Try it: one value for byte 42 sent with its own flag bit (P41), and the
 * standard all-off as the way back.
 */
@Composable
fun LightbarFadeTry(env: TryEnv, onTried: () -> Unit) {
    var value by remember { mutableIntStateOf(0) }
    val enabled = env.state is RouteState.DirectUsb
    RawValuePicker(LIGHTBAR_SETUP.valueByte, value, enabled) {
        value = it.coerceIn(0, Limits.OUTPUT_VALUE_MAX)
    }
    RawSendRow(env, enabled) {
        env.outputs.sendRawBit(
            LIGHTBAR_SETUP.flagByte,
            LIGHTBAR_SETUP.flagBit,
            LIGHTBAR_SETUP.valueByte,
            value,
        )
        onTried()
    }
    RawWireReason(env)
}

/**
 * The unknown bits card's Try it: pick one bit from the table, give its value byte a number, send
 * the one report; Back to safe resends the standard all-off.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RawBitsTry(env: TryEnv, onTried: () -> Unit) {
    var picked by remember { mutableIntStateOf(0) }
    var value by remember { mutableIntStateOf(0) }
    val enabled = env.state is RouteState.DirectUsb
    check(picked in UNKNOWN_OUTPUT_BITS.indices) { "no unknown bit picked" }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for ((index, bit) in UNKNOWN_OUTPUT_BITS.withIndex()) {
            val selected = index == picked
            // picked stands out by its filled colour; the rest stay quiet
            FilledTonalButton(
                { picked = index },
                Modifier.heightIn(min = TOUCH_TARGET_DP.dp),
                enabled,
                colors = if (selected) {
                    ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    )
                } else {
                    ButtonDefaults.filledTonalButtonColors()
                },
            ) {
                Text(
                    "byte %d bit 0x%02x".format(bit.flagByte, bit.flagBit),
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
    val bit = UNKNOWN_OUTPUT_BITS[picked]
    RawValuePicker(bit.valueByte, value, enabled) {
        value = it.coerceIn(0, Limits.OUTPUT_VALUE_MAX)
    }
    RawSendRow(env, enabled) {
        env.outputs.sendRawBit(bit.flagByte, bit.flagBit, bit.valueByte, value)
        onTried()
    }
    RawWireReason(env)
}
