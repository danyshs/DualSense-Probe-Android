package dev.dsprobe.app.ui.theme

import androidx.compose.ui.graphics.Color

/** Paired X/Y/Z axis hues for one sensor, kept distinct across Gyro and Accel. */
data class AxisColors(val x: Color, val y: Color, val z: Color) {
    fun forAxis(axis: String): Color = when (axis) {
        "X" -> x
        "Y" -> y
        else -> z
    }
}

/**
 * Axis hues for sensor plots, 3D stage vectors, and directional bars (all >= 5.1:1 contrast on
 * dark surfaces). Gyro uses coral/emerald/sky-blue; Accel uses orange/yellow/lavender.
 */
object ChartColors {
    val AxisX = Color(0xFFFF7582)
    val AxisY = Color(0xFF4ADE80)
    val AxisZ = Color(0xFF60A5FA)

    val AccelX = Color(0xFFFB923C)
    val AccelY = Color(0xFFFDE047)
    val AccelZ = Color(0xFFD8B4FE)

    val Gyro = AxisColors(AxisX, AxisY, AxisZ)
    val Accel = AxisColors(AccelX, AccelY, AccelZ)
}
