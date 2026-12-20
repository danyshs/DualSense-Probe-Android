package dev.dsprobe.app

/**
 * App-side limits; the report and protocol ones live in :pad's Limits. Units in the names,
 * qualifiers last.
 */
object AppLimits {
    // a guess: a fresh plug's input devices appear well within it
    const val STRANDED_GRACE_MS = 3_000L
    const val ANDROID_REBIND_TIMEOUT_MS = 5_000L
    const val PERMISSION_BACKGROUND_WAIT_MS = 30_000L
    const val ROUTE_EVENTS_PER_DRAIN_MAX = 64
    const val FEED_EVENTS_MAX = 4_096
    const val BATTERY_POLL_INTERVAL_MS = 5_000L

    const val ANSWERS_POLL_INTERVAL_MS = 1_000L
    const val PLAYER_LED_COUNT = 5
    const val RUMBLE_STEPS_MAX = 512 // 5 s of 10 ms steps, the writer's minimum gap
    const val RUMBLE_PATTERN_DURATION_MS_MIN = 1_000
    const val RUMBLE_PULSE_RATE_HZ_MIN = 1
    const val RUMBLE_PULSE_RATE_HZ_MAX = 10
    const val RUMBLE_PULSE_RATE_HZ_DEFAULT = 4

    // a guess: strong but not full, so full is a visible step up
    const val RUMBLE_INTENSITY_DEFAULT = 200
    const val RUMBLE_TRACE_SAMPLES_MAX = 120
    const val TRIGGER_START_MAX = 255 // the start position is one byte
    const val TRIGGER_START_DEFAULT = 0x30 // the start of the proven effect 01 30 c0

    // a guess: about 30 colour updates a second; tune on the phone
    const val COLOUR_SEND_INTERVAL_MS_MIN = 33L

    const val READ_TIMEOUT_MS = 100
    const val FEATURE_READ_TIMEOUT_MS = 100 // a guess: same as the read wait
    const val OUTPUT_WRITE_TIMEOUT_MS = 100 // a guess: same as the read wait
    const val RELEASE_JOIN_TIMEOUT_MS = 500L
    const val CRASH_RECORD_BYTES_MAX = 64_000
    const val SEND_FAILURES_IN_A_ROW_MAX = 5

    // taps can outpace the writer's 10 ms minimum send gap; extra taps are counted and dropped
    const val RAW_SENDS_PENDING_MAX = 4
    const val REJECTED_REPORTS_LOGGED_MAX = 20

    const val ROUTE_TRACE_ROWS_MAX = 500
    const val TOUR_CARDS_MAX = 64
    const val TOUR_NOTE_CHARS_MAX = 200
    const val TOUR_ROWS_PER_CARD_MAX = 100
    const val SHEET_ROWS_MAX = 60
    const val SHEET_HEIGHT_DP = 320

    // a guess: about 600 dp is left for the card after the bars, in rows of about 48 dp; confirm
    // with a phone screenshot
    const val GUIDED_MAIN_ROWS_MAX = 12

    // the same row budget for the three screen main areas (one row about 48 dp); like the guided
    // one they are guesses until a phone screenshot confirms the fits
    const val LIVE_MAIN_ROWS_MAX = 14
    const val OUTPUTS_MAIN_ROWS_MAX = 16
    const val DEBUG_MAIN_ROWS_MAX = 8
    const val CHEVRON_FADE_MS = 300
    const val SCREEN_STACK_DEPTH_MAX = 8
    const val LOG_PREVIEW_CHARS_MAX = 8_000
    const val MIC_RECORD_MS = 5_000L
    const val MIC_READ_SAMPLES = 1_024
    const val MIC_SAMPLE_RATE_HZ = 48_000
    const val MIC_SAMPLE_PEAK = 32_768f
    const val TONE_MS = 1_000L
    const val TONE_TAIL_MS = 150L // lets the last samples leave before the track is released
    const val TONE_FREQUENCY_HZ = 440
    const val TONE_SAMPLE_RATE_HZ = 48_000
    const val TONE_SPEAKER_AMPLITUDE_RATIO = 0.4f // a guess: clearly audible, not at full scale

    // quiet on purpose: the pad's headphone jack is loud
    const val TONE_HEADPHONES_AMPLITUDE_RATIO = 0.1f
    const val TRACE_COPY_CHARS_MAX = 2_000
    const val NOTICE_SHOW_MS = 2_500L // long enough to read one line

    // a guess: 10 rows a second per axis stays readable
    const val ROUTE_TRACE_AXIS_INTERVAL_MS_MIN = 100L
    const val INPUT_TEST_TIMEOUT_MS = 10_000L
    const val CONFIRM_TAP_TIMEOUT_MS = 60_000L
    const val DEBUG_RUN_MS_MAX = 1_800_000L

    // a guess: long enough for the USB permission dialog
    const val ROUTE_SWITCH_TIMEOUT_MS = 30_000L
    const val CROSS_TALK_THRESHOLD_COUNTS = 8
    const val STICK_EDGE_TOLERANCE_COUNTS = 16
    const val TRIGGER_REACHED_COUNTS_MIN = 247
    const val COUNTS_PER_BYTE_MAX = 255f

    // a guess: a still pad shows 1-2 values, a tilted one many
    const val MOTION_DISTINCT_VALUES_MIN = 8
    const val LOG_BYTES_MAX = 2_000_000
    const val LOG_FOOTER_BYTES_RESERVED = 4_000
    const val LOG_LINE_CHARS_MAX = 2_000
    const val RAW_REPORTS_PER_TEST_MAX = 50
    const val RESULT_DETAIL_CHARS_MAX = 300
    const val REFLECTED_METHODS_PER_CLASS_MAX = 2_000
    const val PROBE_MATCHES_LISTED_MAX = 60
    const val KEY_CODES_PROBED_MAX = 1_024
    const val APK_HASH_BUFFER_BYTES = 65_536

    const val PRESS_GLOW_FADE_MS = 120L // a guess: tune by eye
    const val STICK_TRAIL_MS = 300L // a guess: tune by eye
    const val STICK_TRAIL_POINTS_MAX = 32
    const val STICK_FULL_DEFLECTION_RATIO_MIN = 0.97f
    const val TRIGGER_PEAK_HOLD_MS = 1_000L
    const val CLICK_RIPPLE_MS = 400L
    const val CLICK_RIPPLES_MAX = 4
    const val MOTION_TRACE_SAMPLES_MAX = 120
    const val GYRO_SAMPLES_PER_FRAME_MAX = 64

    // a guess: a still pad's noise should not fill the bars; tune on the phone
    const val MOTION_RAW_SCALE_FLOOR_COUNTS = 256f
    const val MOTION_SI_SCALE_FLOOR = 1f
    const val ACCEL_TILT_DEGREES_MAX = 8f

    // a guess: a frame gap longer than this (a stall, a paused app) counts as this much
    const val GYRO_STEP_MS_MAX = 100L
    const val GYRO_RATE_DEG_PER_S_MAX = 2_000f // a guess: past any hand-held turn

    // a guess: a pad lying on a table reads well below these
    const val GYRO_STILL_RAD_PER_S = 0.05f
    const val GYRO_STILL_RAW_COUNTS = 16f

    // a guess: the raw scale is untested (P16), so the needle says so
    const val GYRO_RAW_DEG_PER_S_PER_COUNT = 0.05f
    const val ACCEL_REST_M_PER_S2 = 9.8f

    // a guess: moderate, felt but not harsh; the controller adds the time limit
    const val ALL_ON_RUMBLE_INTENSITY = 100
}
