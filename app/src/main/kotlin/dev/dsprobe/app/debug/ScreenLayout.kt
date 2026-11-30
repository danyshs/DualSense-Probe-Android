package dev.dsprobe.app.debug

/**
 * The rows a screen's main area spends, one row about 48 dp, by part — the same layout budget the
 * guided cards have. The test keeps each total under its `*_MAIN_ROWS_MAX` in AppLimits, so a
 * screen never needs scrolling; a sheet's content is never in its screen's budget (it may scroll).
 */
data class LiveMainRows(
    val header: Int,
    val entries: Int,
    val triggers: Int,
    val sticks: Int,
    val touchpad: Int,
    val motion: Int,
) {
    val total: Int get() = header + entries + triggers + sticks + touchpad + motion
}

data class OutputsMainRows(
    val top: Int,
    val header: Int,
    val controller: Int,
    val osReports: Int,
    val sections: Int,
) {
    val total: Int get() = top + header + controller + osReports + sections
}

data class DebugMainRows(
    val top: Int,
    val buttons: Int,
    val checklist: Int,
    val actions: Int,
    val notices: Int,
) {
    val total: Int get() = top + buttons + checklist + actions + notices
}

/** The sections of the Outputs screen that become one tappable row each. */
const val OUTPUTS_SECTION_COUNT = 5

private const val HEADER_ROWS = 4 // route and battery, the pad line, the banner block, a notice
private const val LIVE_TRIGGER_CONTROLLER_ROWS = 3
private const val LIVE_STICK_ROWS = 2
private const val LIVE_TOUCHPAD_ROWS = 3
private const val LIVE_MOTION_BUTTON_ROWS = 1
private const val ENTRY_ROW_ROWS = 1
private const val TOPBAR_ROWS = 1
private const val OUTPUTS_CONTROLLER_ROWS = 3
private const val OUTPUTS_OS_BUTTON_ROWS = 1
private const val LOCKED_SECTION_ROWS = 2 // the title and the reason it shows instead of opening
private const val OUTPUTS_SECTION_ROWS = 1
private const val DEBUG_BUTTON_ROWS = 2
private const val DEBUG_CHECKLIST_ROWS = 3 // the group checkboxes wrap to about three FlowRow lines
private const val DEBUG_ACTIONS_ROWS = 1
private const val DEBUG_NOTICE_ROWS = 1

fun liveMainRows(): LiveMainRows = LiveMainRows(
    header = HEADER_ROWS,
    entries = ENTRY_ROW_ROWS,
    triggers = LIVE_TRIGGER_CONTROLLER_ROWS,
    sticks = LIVE_STICK_ROWS,
    touchpad = LIVE_TOUCHPAD_ROWS,
    motion = LIVE_MOTION_BUTTON_ROWS,
)

/**
 * [lockedSections] rows show their reason instead of opening, and a reason makes a row taller.
 * In practice at most one is locked (the mute LED has no light, FACTS P77), but the budget allows
 * two before the limit is breached.
 */
fun outputsMainRows(lockedSections: Int): OutputsMainRows {
    require(lockedSections in 0..OUTPUTS_SECTION_COUNT) { "locked sections: $lockedSections" }
    val sections = (OUTPUTS_SECTION_COUNT - lockedSections) * OUTPUTS_SECTION_ROWS +
        lockedSections * LOCKED_SECTION_ROWS
    return OutputsMainRows(
        top = TOPBAR_ROWS,
        header = HEADER_ROWS,
        controller = OUTPUTS_CONTROLLER_ROWS,
        osReports = OUTPUTS_OS_BUTTON_ROWS,
        sections = sections,
    )
}

fun debugMainRows(): DebugMainRows = DebugMainRows(
    top = TOPBAR_ROWS,
    buttons = DEBUG_BUTTON_ROWS,
    checklist = DEBUG_CHECKLIST_ROWS,
    actions = DEBUG_ACTIONS_ROWS,
    notices = DEBUG_NOTICE_ROWS,
)
