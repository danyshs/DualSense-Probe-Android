package dev.dsprobe.app.debug

/**
 * The panel sheets the Outputs screen can show, one at a time. The OS-reports sheet opens like a
 * section's own but no section row owns it.
 */
enum class OutputsSheet { OS_REPORTS, LIGHTBAR, RUMBLE, PLAYER_LEDS, MUTE_LED, TRIGGERS }

/** The sheets the Debug screen can show, one at a time. */
enum class DebugSheet { TRY_OUTPUT, AUTO_CHECKS, CRASH_RECORD }

/** One sheet at a time: the button of the open sheet closes it, any other opens that one. */
fun <T> sheetAfterTap(current: T?, tapped: T): T? = if (current == tapped) null else tapped

/**
 * The sheet a section row opens, or null when it opens nothing: a locked section shows its reason
 * on the row instead.
 */
fun sheetOfSection(section: OutputsSheet, locked: Boolean): OutputsSheet? =
    if (locked) null else section

/** The crash record's row and sheet exist only while there is a record. */
fun debugSheetShown(sheet: DebugSheet, crashRecordExists: Boolean): Boolean =
    sheet != DebugSheet.CRASH_RECORD || crashRecordExists
