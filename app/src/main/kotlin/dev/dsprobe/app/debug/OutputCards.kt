package dev.dsprobe.app.debug

import dev.dsprobe.pad.OutputField

private const val OUTPUT_REPORT = "output report 0x02"

/** One output field on a card: its [label] on the card's lines and its [place] in the report. */
private class OutField(val field: OutputField, val label: String, val place: String)

/** One output card: the fields it covers, in the order its lines list them. */
private class OutputSpec(
    val id: String,
    val title: String,
    val fields: List<OutField>,
    val what: String,
    val lines: List<String>,
    val move: String,
    val rows: List<String>,
    val listens: List<String>,
    val tryIt: TryIt,
)

private fun fieldId(field: OutputField): String = "out.${field.name.lowercase()}"

private val OUTPUT_SPECS: List<OutputSpec> = listOf(
    OutputSpec(
        "out.rumble", "Rumble motors",
        listOf(
            OutField(OutputField.RUMBLE, "Rumble motors", "bytes 3-4"),
        ),
        "The two vibration motors, left and right.",
        listOf("0 = still, 255 = full strength for each."),
        "Set each motor, or tap a pattern to play it; Stop ends it.",
        listOf("P31"), listOf("out.rumble"), TryIt.Action(TryKind.RUMBLE),
    ),
    OutputSpec(
        "out.rumble_both_modes", "Everything off",
        listOf(OutField(OutputField.RUMBLE_BOTH_MODES, "Everything off", "the whole report")),
        "The all-off report: rumble in both modes, both triggers, the lightbar, the LEDs and the " +
            "mute LED back to nothing.",
        listOf("Every value 0."),
        "Tap Turn everything on, check the pad, then Everything off. " +
            "The table shows what each output was last sent.",
        listOf("P45"), listOf("out.release"), TryIt.Action(TryKind.ALL_OFF),
    ),
    OutputSpec(
        "out.triggers", "Trigger resistance",
        listOf(
            OutField(OutputField.RIGHT_TRIGGER, "R2", "bytes 11-21"),
            OutField(OutputField.LEFT_TRIGGER, "L2", "bytes 22-32"),
        ),
        "A push-back effect on each trigger: mode 1 resists from a start position with a force.",
        listOf(
            "Start position 0-255 and force 0-255; all zeros = off. The bytes 01 30 c0 gave " +
                "clear resistance.",
        ),
        "Tap Try it for R2 or L2, then squeeze that trigger.",
        listOf("P39"), listOf("out.trigger"), TryIt.Action(TryKind.TRIGGERS),
    ),
    OutputSpec(
        "out.lightbar", "Lightbar colour",
        listOf(
            OutField(OutputField.LIGHTBAR, "Lightbar colour", "bytes 45-47"),
        ),
        "The red, green and blue of the light strip beside the touchpad.",
        listOf("0 = dark, 255 = full for each of the three."),
        "Tap Try it and watch the strip change colour.",
        listOf("P43"), listOf("out.lightbar"), TryIt.Action(TryKind.LIGHTBAR),
    ),
    OutputSpec(
        "out.player_leds", "Player LEDs",
        listOf(
            OutField(OutputField.PLAYER_LEDS, "Player LEDs", "byte 44"),
        ),
        "The five small lights under the touchpad.",
        listOf("Five bits: LED 1 is bit 0, up to LED 5 as bit 4 (0x10)."),
        "Tap the dots to light each LED in turn.",
        listOf("P42"), listOf("out.led.player"), TryIt.Action(TryKind.PLAYER_LEDS),
    ),
    OutputSpec(
        "out.mute_led", "Mute LED",
        listOf(
            OutField(OutputField.MUTE_LED, "Mute LED", "byte 9"),
        ),
        "The light on the Mute button.", listOf("0 = off, 1 = on, 2 = pulsing."),
        "Tap Try it and pick off, on or pulse.",
        listOf("P37"), listOf("out.led.mute"), TryIt.Action(TryKind.MUTE_LED),
    ),
    OutputSpec(
        "out.audio", "Audio route and microphone volume",
        listOf(
            OutField(OutputField.AUDIO_ROUTE, "route", "byte 8, bits 4-5"),
            OutField(OutputField.MIC_VOLUME, "microphone volume", "byte 7"),
        ),
        "Which output the audio goes to (the headphones or the speaker), and how loud the pad's " +
            "microphone is.",
        listOf(
            "route: 0 = both channels to the headphones with the speaker muted; 3 = right " +
                "channel to the speaker with the headphones muted.",
            "microphone volume: 0 to 0x40.",
        ),
        "Set by the speaker, headphones and microphone cards.",
        // nothing to fire here: the audio tests write these bytes themselves
        listOf("P35", "P36"),
        listOf("out.audio"),
        TryIt.Reason(
            "The speaker, headphones and microphone tests set these bytes themselves; " +
                "there is nothing to fire.",
        ),
    ),
)

private fun outputCard(spec: OutputSpec): EndpointCard {
    val where = if (spec.fields.size == 1) {
        listOf("$OUTPUT_REPORT · ${spec.fields.single().place}")
    } else {
        spec.fields.map { "${it.label}: $OUTPUT_REPORT · ${it.place}" }
    }
    return EndpointCard(
        id = spec.id,
        kind = CardKind.OUTPUT,
        title = spec.title,
        where = where,
        guess = cardText(spec.what, spec.lines, spec.move),
        factsRow = factsRowText(spec.rows),
        confidence = confidenceOfRows(spec.rows),
        tryIt = spec.tryIt,
        fields = spec.fields.map { CardField(fieldId(it.field), it.label) },
        listens = spec.listens,
    )
}

/**
 * One card per output you can set, merging fields that are one thing. Every OutputField is on
 * exactly one card; one that is on none, or two, fails here at start.
 */
fun outputCards(): List<EndpointCard> {
    val cards = OUTPUT_SPECS.map(::outputCard)
    val covered = cards.flatMap { card -> card.fields.map { it.id } }
    check(covered.sorted() == OutputField.entries.map(::fieldId).sorted()) {
        "an output field is on no card or two"
    }
    return cards
}

/**
 * The raw valid-flag cards (Direct USB only; the tour hides them in Android mode). P41 gets its
 * own card; the bits no FACTS row covers share one Unknown card. Their sends go out byte-for-byte,
 * so their rows all listen to "out.raw".
 */
fun rawOutputCards(): List<EndpointCard> = listOf(
    EndpointCard(
        id = "out.lightbar_setup",
        kind = CardKind.RAW_OUTPUT,
        title = "Lightbar fade (byte 42)",
        where = listOf("$OUTPUT_REPORT · byte 42 · flag byte 39 (flag2) bit 0x02"),
        guess = cardText(
            "The lightbar's setup byte.",
            listOf("Byte 42 with flag 2 bit 1 set; FACTS P41 says bit 1 fades the light out."),
            "Pick a value for byte 42 and send it; 0 is the safe value. Watch the light strip.",
        ),
        factsRow = "P41",
        confidence = confidenceOfRows(listOf("P41")),
        tryIt = TryIt.Action(TryKind.LIGHTBAR_FADE),
        listens = listOf("out.raw"),
    ),
    EndpointCard(
        id = "out.raw_bits",
        kind = CardKind.RAW_OUTPUT,
        title = "Unknown output bits",
        where = UNKNOWN_OUTPUT_BITS.map {
            "$OUTPUT_REPORT · ${it.label} · value byte ${it.valueByte}"
        },
        guess = cardText(
            "Nobody has decoded these output flag bits.",
            UNKNOWN_OUTPUT_BITS.map {
                "Byte ${it.valueByte} rides ${it.label}; no FACTS row says what either does."
            },
            "Pick one bit, give its value byte a number (0 is the safe value) and send it. " +
                "Back to safe resends the standard all-off report.",
        ),
        factsRow = null,
        confidence = Confidence.UNKNOWN,
        tryIt = TryIt.Action(TryKind.RAW_BITS),
        listens = listOf("out.raw"),
    ),
)

private class AudioText(val title: String, val what: String, val ends: String, val move: String)

private fun audioCard(
    id: String,
    where: String,
    text: AudioText,
    rows: List<String>,
    tryIt: TryIt,
): EndpointCard = EndpointCard(
    id = id,
    kind = CardKind.AUDIO,
    title = text.title,
    where = listOf(where),
    guess = cardText(text.what, listOf(text.ends), text.move),
    factsRow = factsRowText(rows),
    confidence = confidenceOfRows(rows),
    tryIt = tryIt,
    // the run's steps are published under the card's own id, so its sheet shows its run alone
    listens = listOf(id),
)

// Android mode cannot reach the haptics channels at all (P44); only the Direct USB claim does,
// and the live panel shows the same wording
const val ANDROID_NO_HAPTICS =
    "Android offers no way to play the pad's HD haptics (P44); the Direct USB route does."

fun audioCards(): List<EndpointCard> = singleStreamAudioCards() + researchAudioCards()

// the four proven single-direction tests, one claim at a time
private fun singleStreamAudioCards(): List<EndpointCard> = listOf(
    audioCard(
        "audio.mic",
        "USB audio interface 2 · IN endpoint 0x82",
        AudioText(
            "Microphone",
            "The pad's built-in microphone, two channels at 48 kHz.",
            "Loud input clips at full scale.",
            "Tap Try it and talk or tap near the pad for 5 seconds; the level meter moves.",
        ),
        listOf("P62"),
        TryIt.Action(TryKind.MIC),
    ),
    audioCard(
        "audio.speaker",
        "USB audio interface 1 · OUT endpoint 0x01 · channels 1-2",
        AudioText(
            "Speaker tone",
            "The pad's small speaker, fed a 440 Hz tone.",
            "A one-second tone, loud.",
            "Tap Try it and listen to the pad.",
        ),
        listOf("P61"),
        TryIt.Action(TryKind.SPEAKER),
    ),
    audioCard(
        "audio.headphones",
        "USB audio interface 1 · OUT endpoint 0x01 · channels 1-2",
        AudioText(
            "Headphones tone",
            "The pad's headphone jack, fed a quiet 440 Hz tone.",
            "A one-second tone, kept quiet on purpose.",
            "Plug headphones into the pad, tap Try it and listen.",
        ),
        listOf("P61"),
        TryIt.Action(TryKind.HEADPHONES),
    ),
    audioCard(
        "audio.haptics",
        "USB audio interface 1 · OUT endpoint 0x01 · channels 3-4",
        AudioText(
            "HD haptics",
            "A buzz driven as sound on channels 3 and 4 (150 Hz was felt).",
            "It plays only while compatible rumble is off.",
            "Feel the pad while it plays.",
        ),
        listOf("P44"),
        TryIt.Action(TryKind.HAPTICS),
    ),
)

// the two research tests: what one claim does to Android's own stream, and both streams at once
private fun researchAudioCards(): List<EndpointCard> = listOf(
    audioCard(
        "audio.claim_under_record",
        "Android's mic (USB audio interface 2) · force-claim of HID interface 3",
        AudioText(
            "Microphone under the HID claim",
            "While Android is recording the mic, a force-claim takes interface 3 away from the " +
                "kernel's driver for a few seconds, then gives it back.",
            "What the claim does to the recording is not yet measured: the frames may keep " +
                "flowing or stop. After the release the pad returns to Android within 1 s.",
            "Tap Try it and talk for the whole 5 seconds; the answer says whether the frames " +
                "kept flowing through the claim.",
        ),
        listOf("P4", "P80"),
        TryIt.Action(TryKind.CLAIM_UNDER_RECORD),
    ),
    audioCard(
        "audio.full_duplex",
        "USB audio interfaces 1 (OUT 0x01) and 2 (IN 0x82) at once",
        AudioText(
            "Raw full duplex",
            "The speaker tone streams out on interface 1 while the mic records on interface 2, " +
                "each on its own claim, at the same time.",
            "Each stream ran clean on its own; together is not yet measured - the answer says " +
                "whether the mic kept receiving through the tone.",
            "Tap Try it, talk during the 5-second tone, then read both packet counts in the " +
                "answer.",
        ),
        listOf("P61", "P62"),
        TryIt.Action(TryKind.FULL_DUPLEX),
    ),
)

val FIRMWARE_CARD = EndpointCard(
    id = "feature.0x20",
    kind = CardKind.FEATURE,
    title = "Firmware report",
    where = listOf("feature report 0x20 · 64 bytes"),
    guess = "The build date (bytes 1-19, text), hardware version (24-27), firmware version " +
        "(28-31) and update version (44-45). Read once when Direct USB claims the pad; the log " +
        "header shows it.",
    factsRow = "P51",
    confidence = confidenceOfRows(listOf("P51")),
    tryIt = TryIt.Reason("Read once when Direct USB claims the pad; there is nothing to fire."),
    listens = listOf("in.feature"),
)
