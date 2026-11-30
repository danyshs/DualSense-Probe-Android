package dev.dsprobe.app.debug

/**
 * The font sizes (sp) a compact pill's label steps down through when it will not fit, largest
 * first. The top is Material 3's titleLarge: a pill that fits stays at the style it had, a wider
 * one steps down, and the bottom of the table is the floor. The pairing is by measured text width,
 * never by a fixed two-pill chunk.
 */
val PILL_FONT_SP_TABLE = floatArrayOf(22f, 16f, 14f, 12f)

private const val PILL_ROW_ITEMS = 2 // a sharing pill shares with exactly one neighbour

/**
 * The first style of [PILL_FONT_SP_TABLE] whose measured width fits [availablePx], or -1 when none
 * does. [widthsPx] holds the label's text width at each style of the table, in its order.
 */
fun pillStyleIndex(widthsPx: FloatArray, availablePx: Float): Int {
    require(widthsPx.size == PILL_FONT_SP_TABLE.size) {
        "width per style, got ${widthsPx.size} of ${PILL_FONT_SP_TABLE.size}"
    }
    for (style in widthsPx.indices) {
        if (widthsPx[style] <= availablePx) return style
    }
    return -1
}

/** Where one pill label sits: a style of the table, and whether it shares its row. */
data class PillPlace(val styleIndex: Int, val fullRow: Boolean)

fun pillPlace(widthsPx: FloatArray, halfAvailablePx: Float, fullAvailablePx: Float): PillPlace {
    val sharing = pillStyleIndex(widthsPx, halfAvailablePx)
    if (sharing >= 0) return PillPlace(sharing, fullRow = false)
    val alone = pillStyleIndex(widthsPx, fullAvailablePx)
    // even the full row fits nowhere: the smallest style is the floor, there is no smaller one
    val floor = if (alone >= 0) alone else widthsPx.lastIndex
    return PillPlace(floor, fullRow = true)
}

/**
 * Rows of item numbers: sharing pills pair in order, [PILL_ROW_ITEMS] a row; a full-row pill
 * flushes the pair it interrupts and stands alone. Pills are never clipped, ellipsized or wrapped.
 */
fun pillRows(fullRow: List<Boolean>): List<List<Int>> {
    val rows = ArrayList<List<Int>>(fullRow.size)
    var pair = ArrayList<Int>(PILL_ROW_ITEMS)
    for (item in fullRow.indices) {
        if (!fullRow[item]) {
            pair.add(item)
            if (pair.size == PILL_ROW_ITEMS) {
                rows.add(pair)
                pair = ArrayList(PILL_ROW_ITEMS)
            }
        } else {
            if (pair.isNotEmpty()) {
                rows.add(pair)
                pair = ArrayList(PILL_ROW_ITEMS)
            }
            rows.add(listOf(item))
        }
    }
    if (pair.isNotEmpty()) rows.add(pair)
    check(rows.flatten().size == fullRow.size) { "a pill is on no row or two" }
    return rows
}

/** Every label a compact pill row can show: the button-group fields and the two state words. */
fun livePillLabels(): List<String> {
    val labels = buildEndpointCards()
        .filter { readoutKindOf(it) == ReadoutKind.BUTTONS }
        .flatMap { card -> card.fields.map { it.label } }
    check(labels.isNotEmpty()) { "no live pill label" }
    return labels
}
