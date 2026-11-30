package dev.dsprobe.app.debug

import dev.dsprobe.app.AppLimits
import dev.dsprobe.app.route.Route

/**
 * The rows a guided card spends in its main area (one row is about 48 dp), by part. The sum has
 * to stay under [AppLimits.GUIDED_MAIN_ROWS_MAX] so a card never scrolls.
 */
data class MainArea(
    val head: Int,
    val readout: Int,
    val controls: Int,
    val reaction: Int,
    val expected: Int,
) {
    val total: Int get() = head + readout + controls + reaction + expected
}

private const val HEAD_ROWS = 2 // title with Details, then the confidence chip
private const val EXPECTED_ROWS = 2 // the one line of Expected here
private const val REACTION_ROWS = 2 // "Did the pad react?" and its three buttons
private const val REASON_ROWS = 1

// the rows each kind's readout spent when the cards were laid out
private const val READOUT_STICK_ROWS = 5
private const val READOUT_TRIGGER_ROWS = 3
private const val READOUT_BUTTONS_ROWS = 3
private const val READOUT_MOTION_ROWS = 5
private const val READOUT_FINGER_ROWS = 6
private const val READOUT_TEXT_ROWS = 1
private const val READOUT_BYTES_ROWS = 2
private const val READOUT_NONE_ROWS = 0

private fun readoutRows(kind: ReadoutKind): Int = when (kind) {
    ReadoutKind.STICK -> READOUT_STICK_ROWS
    ReadoutKind.TRIGGER -> READOUT_TRIGGER_ROWS
    ReadoutKind.BUTTONS -> READOUT_BUTTONS_ROWS
    ReadoutKind.MOTION -> READOUT_MOTION_ROWS
    ReadoutKind.FINGER -> READOUT_FINGER_ROWS
    ReadoutKind.TEXT -> READOUT_TEXT_ROWS
    ReadoutKind.BYTES -> READOUT_BYTES_ROWS
    ReadoutKind.NONE -> READOUT_NONE_ROWS
}

// the controls each action's try-it needs: bigger panels cost more rows
private const val CONTROL_LIGHTBAR_ROWS = 3
private const val CONTROL_PLAYER_LEDS_ROWS = 3
private const val CONTROL_MUTE_LED_ROWS = 2
private const val CONTROL_RUMBLE_ROWS = 3
private const val CONTROL_TRIGGERS_ROWS = 2
private const val CONTROL_ALL_OFF_ROWS = 5
private const val CONTROL_MIC_ROWS = 3
private const val CONTROL_AUDIO_ROWS = 2
// the raw cards' control rows: value text, slider, Try it / Back to safe; the unknown bits add
// one row of bit chips
private const val CONTROL_LIGHTBAR_FADE_ROWS = 3
private const val CONTROL_RAW_BITS_ROWS = 6

private fun controlRows(kind: TryKind): Int = when (kind) {
    TryKind.LIGHTBAR -> CONTROL_LIGHTBAR_ROWS
    TryKind.PLAYER_LEDS -> CONTROL_PLAYER_LEDS_ROWS
    TryKind.MUTE_LED -> CONTROL_MUTE_LED_ROWS
    TryKind.RUMBLE -> CONTROL_RUMBLE_ROWS
    TryKind.TRIGGERS -> CONTROL_TRIGGERS_ROWS
    TryKind.ALL_OFF -> CONTROL_ALL_OFF_ROWS
    TryKind.LIGHTBAR_FADE -> CONTROL_LIGHTBAR_FADE_ROWS
    TryKind.RAW_BITS -> CONTROL_RAW_BITS_ROWS
    TryKind.MIC -> CONTROL_MIC_ROWS
    // haptics plays like a tone: the button, then one status line
    TryKind.SPEAKER, TryKind.HEADPHONES, TryKind.HAPTICS -> CONTROL_AUDIO_ROWS
}

/** What a card declares for its main area. */
fun mainAreaOf(card: EndpointCard): MainArea {
    val tryIt = card.tryIt
    val isAction = tryIt is TryIt.Action
    return MainArea(
        head = HEAD_ROWS,
        readout = readoutRows(readoutKindOf(card)),
        controls = if (tryIt is TryIt.Action) controlRows(tryIt.kind) else REASON_ROWS,
        reaction = if (isAction) REACTION_ROWS else 0,
        expected = EXPECTED_ROWS,
    )
}

/**
 * The words the main area shows: the title and the one line of what to expect on the live
 * connection (none while no pad is connected).
 */
fun mainTextOf(card: EndpointCard, connection: Connection): List<String> {
    val expected =
<<<<<<< HEAD:app/src/main/kotlin/dev/dsprobe/app/debug/MainArea.kt
        if (connection == Connection.NONE) {
=======
        if (connection ==
            Connection.NONE
        ) {
>>>>>>> 75b5660 (Stream and record USB audio through native isochronous transfers):app/src/main/kotlin/dev/dsprobe/app/debug/GuidedLayout.kt
            emptyList()
        } else {
            listOf(expectationOn(card.id, connection).text)
        }
    return listOf(card.title) + expected
}

/** The words the Details sheet carries: every location line and the guess. */
fun detailsTextOf(
    card: EndpointCard,
    route: Route,
    playerLeds: Int,
    noAndroidEvent: String,
): List<String> = locationLines(card, playerLeds, route, noAndroidEvent) + guessText(card, route)

/** The Back chevron shows after the first card, until the user has swiped once. */
fun chevronBackShown(page: Int, hasSwiped: Boolean): Boolean = page > 0 && !hasSwiped

/** The Next chevron shows until the last page, until the user has swiped once. */
fun chevronNextShown(page: Int, pageCount: Int, hasSwiped: Boolean): Boolean {
    require(pageCount > 0 && page in 0 until pageCount) { "page $page of $pageCount" }
    return page < pageCount - 1 && !hasSwiped
}
