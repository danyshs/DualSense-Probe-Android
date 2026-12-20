package dev.dsprobe.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.dsprobe.app.R
import dev.dsprobe.app.audio.LocalSfx
import dev.dsprobe.app.audio.SoundEffect
import dev.dsprobe.app.debug.AxisDirectionCue
import dev.dsprobe.app.debug.AxisSign
import dev.dsprobe.app.debug.MotionPose
import dev.dsprobe.app.debug.Point2
import dev.dsprobe.app.debug.Vec3
import dev.dsprobe.app.debug.projectPoint
import dev.dsprobe.app.debug.rotatePose
import dev.dsprobe.app.debug.topFaceTowardCamera
import dev.dsprobe.app.ui.theme.AxisColors
import dev.dsprobe.app.ui.theme.ChartColors
import dev.dsprobe.app.ui.theme.CodeChipStyle
import dev.dsprobe.app.ui.theme.NumberStyle
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private val STAGE_SHAPE = RoundedCornerShape(10.dp)
private val ZERO_BTN_SHAPE = RoundedCornerShape(8.dp)
private val AXIS_PILL_SHAPE = RoundedCornerShape(6.dp)
private val BAR_SHAPE = RoundedCornerShape(5.dp)

private const val DEFAULT_STAGE_HEIGHT_DP = 188
private const val STAGE_SCALE_RATIO = 0.38f
private const val BODY_HALF_THICK = 0.10f
private const val RING_STEPS = 32
private const val RING_RADIUS = 0.90f
private const val RING_Z = -0.30f
private const val TICK_IN = 0.84f
private const val TICK_OUT = 0.96f
private const val FULL_CIRCLE_RAD = (2.0 * PI).toFloat()
private const val ARROW_HEAD_LEN = 11f
private const val ARROW_SPREAD_RAD = 0.48f
private const val GYRO_STUB_LENGTH = 0.50f
private const val GYRO_STUB_IDLE_ALPHA = 0.52f
private const val FORCE_LENGTH = 0.85f
private const val ACCEL_ARROW_SCALE = 0.78f
private const val ACCEL_COMP_STROKE_PX = 3.2f
private const val ACCEL_COMP_MIN = 0.08f
private const val SHIFT_ACTIVE_MIN = 0.02f
private const val ANCHOR_CROSS_RADIUS = 0.14f
private const val SHADOW_DOT_RADIUS_PX = 5f
private const val TETHER_ALPHA = 0.72f
private const val ARC_RADIUS = 0.25f
private const val ARC_OFFSET = 0.50f
private const val ARC_STEPS = 10
private const val ARC_MIN_RATE = 0.08f
private const val ARC_SPAN_MAX_RAD = 3.8f
private const val AXIS_STROKE_PX = 2.6f
private const val RING_STROKE_PX = 1.5f
private const val SHELL_STROKE_PX = 2.2f
private const val SPIN_STROKE_PX = 3.2f
private const val FORCE_STROKE_PX = 4.2f
private const val STAGE_CENTER_Y_RATIO = 0.52f
private const val AXIS_PILL_BG_ALPHA = 0.16f
private const val PILLAR_ALPHA = 0.45f
private const val FACE_TOP_ALPHA = 0.90f
private const val FACE_BOTTOM_ALPHA = 0.65f
private const val LIGHTBAR_ALPHA = 0.95f
private const val TOUCHPAD_ALPHA = 0.26f
private const val RING_ALPHA = 0.38f
private const val FRONT_TICK_ALPHA = 0.75f
private const val AXIS_PILL_WIDTH_DP = 24
private const val VALUE_WIDTH_DP = 56
private const val DIR_BAR_HEIGHT_DP = 14
private const val CENTER_TICK_PX = 2f
private const val BAR_CORNER_PX = 5f
private const val LEGEND_DOT_DP = 8
private const val BUTTON_DOT_RADIUS = 4f
private const val ZERO_BTN_PAD_H = 12
private const val ACTIVE_BAR_MIN_FILL = 2f
private const val HALF_RATIO = 0.5f

private val PAD_PERIMETER = listOf(
    Vec3(-0.68f, 0.36f, 0f),
    Vec3(-0.24f, 0.42f, 0f),
    Vec3(0.24f, 0.42f, 0f),
    Vec3(0.68f, 0.36f, 0f),
    Vec3(0.84f, 0.02f, 0f),
    Vec3(0.76f, -0.56f, 0f),
    Vec3(0.46f, -0.58f, 0f),
    Vec3(0.32f, -0.22f, 0f),
    Vec3(-0.32f, -0.22f, 0f),
    Vec3(-0.46f, -0.58f, 0f),
    Vec3(-0.76f, -0.56f, 0f),
    Vec3(-0.84f, 0.02f, 0f),
)

private val TOUCHPAD_RECT = listOf(
    Vec3(-0.25f, 0.35f, BODY_HALF_THICK),
    Vec3(0.25f, 0.35f, BODY_HALF_THICK),
    Vec3(0.23f, 0.05f, BODY_HALF_THICK),
    Vec3(-0.23f, 0.05f, BODY_HALF_THICK),
)

private val LIGHTBAR_LEFT = Vec3(-0.24f, 0.42f, BODY_HALF_THICK)
private val LIGHTBAR_RIGHT = Vec3(0.24f, 0.42f, BODY_HALF_THICK)
private val PAD_DPAD_CENTER = Vec3(-0.45f, 0.14f, BODY_HALF_THICK)
private val PAD_FACE_CENTER = Vec3(0.45f, 0.14f, BODY_HALF_THICK)

enum class MotionStageMode { COMBINED, GYRO, ACCEL }

private class StagePalette(
    val ring: Color,
    val shellFillTop: Color,
    val shellFillBottom: Color,
    val shellStroke: Color,
    val pillar: Color,
    val front: Color,
    val force: Color,
    val axisDim: Color,
)

/** Live 3D wireframe + solid DualSense orientation canvas with color-coded X/Y/Z axis vectors. */
@Composable
fun Motion3dStage(
    pose: MotionPose,
    mode: MotionStageMode,
    statusText: String?,
    modifier: Modifier = Modifier,
    stageHeightDp: Int = DEFAULT_STAGE_HEIGHT_DP,
    onReset: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val c = drawColors()
    val sfx = LocalSfx.current
    val cd = stringResource(R.string.motion_stage_cd)
    val palette = StagePalette(
        ring = scheme.outline.copy(alpha = RING_ALPHA),
        shellFillTop = scheme.surfaceContainerHigh.copy(alpha = FACE_TOP_ALPHA),
        shellFillBottom = scheme.surfaceContainerLow.copy(alpha = FACE_BOTTOM_ALPHA),
        shellStroke = c.outline,
        pillar = c.outline.copy(alpha = PILLAR_ALPHA),
        front = scheme.primary,
        force = scheme.tertiary,
        axisDim = scheme.onSurfaceVariant,
    )
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(stageHeightDp.dp)
                .clip(STAGE_SHAPE)
                .background(scheme.surfaceContainerHighest)
                .border(1.dp, scheme.outlineVariant, STAGE_SHAPE)
                .semantics { contentDescription = cd },
        ) {
            Canvas(Modifier.matchParentSize()) {
                drawStageScene(pose, mode, palette)
            }
            StageOverlayBar(
                statusText = statusText ?: stringResource(R.string.motion_waiting),
                isRaw = pose.isRaw,
                onReset = onReset?.let { cb ->
                    {
                        sfx.play(SoundEffect.UI_TAP)
                        cb()
                    }
                },
            )
        }
        StageLegend(mode)
    }
}

@Composable
private fun StageOverlayBar(statusText: String, isRaw: Boolean, onReset: (() -> Unit)?) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusBadge(
                text = statusText,
                containerColor = scheme.surfaceContainer,
                contentColor = scheme.primary,
            )
            if (isRaw) {
                StatusBadge(
                    text = stringResource(R.string.motion_raw_badge),
                    containerColor = scheme.surfaceContainer,
                    contentColor = scheme.tertiary,
                )
            }
        }
        if (onReset != null) {
            Row(
                Modifier
                    .heightIn(min = TOUCH_TARGET_DP.dp)
                    .clip(ZERO_BTN_SHAPE)
                    .background(scheme.surfaceContainer)
                    .border(1.dp, scheme.outline, ZERO_BTN_SHAPE)
                    .clickable(role = Role.Button, onClick = onReset)
                    .padding(horizontal = ZERO_BTN_PAD_H.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.motion_zero_button),
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.onSurface,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun StageLegend(mode: MotionStageMode) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (mode != MotionStageMode.ACCEL) {
            AxisLegendRow(
                prefix = stringResource(R.string.motion_legend_gyro),
                colors = ChartColors.Gyro,
                trailingLabel = stringResource(R.string.motion_legend_front),
                trailingColor = scheme.primary,
            )
        }
        if (mode != MotionStageMode.GYRO) {
            AxisLegendRow(
                prefix = stringResource(R.string.motion_legend_accel),
                colors = ChartColors.Accel,
                trailingLabel = stringResource(R.string.motion_legend_force),
                trailingColor = scheme.tertiary,
            )
        }
    }
}

@Composable
private fun AxisLegendRow(
    prefix: String,
    colors: AxisColors,
    trailingLabel: String,
    trailingColor: Color,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            prefix,
            style = CodeChipStyle,
            color = scheme.onSurface,
            maxLines = 1,
            softWrap = false,
        )
        LegendDot("X", colors.x)
        LegendDot("Y", colors.y)
        LegendDot("Z", colors.z)
        LegendDot(trailingLabel, trailingColor)
    }
}

@Composable
private fun LegendDot(label: String, color: Color) {
    val scheme = MaterialTheme.colorScheme
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(LEGEND_DOT_DP.dp)) { drawCircle(color) }
        Text(
            label,
            style = CodeChipStyle,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
        )
    }
}

private class StageCamera(val cx: Float, val cy: Float, val scale: Float)

private fun DrawScope.drawStageScene(pose: MotionPose, mode: MotionStageMode, p: StagePalette) {
    val cam = StageCamera(
        cx = size.width * HALF_RATIO,
        cy = size.height * STAGE_CENTER_Y_RATIO,
        scale = size.minDimension * STAGE_SCALE_RATIO,
    )
    val shift = if (mode == MotionStageMode.GYRO) Vec3(0f, 0f, 0f) else pose.linearShift
    fun toScreen(local: Vec3): Point2 {
        val r = rotatePose(pose, local)
        val shifted = Vec3(r.x + shift.x, r.y + shift.y, r.z + shift.z)
        return projectPoint(shifted, cam.cx, cam.cy, cam.scale)
    }
    drawReferenceRing(cam, p)
    if (mode != MotionStageMode.GYRO) drawTranslationShadow(shift, cam, p)
    val topPts = PAD_PERIMETER.map { toScreen(Vec3(it.x, it.y, BODY_HALF_THICK)) }
    val botPts = PAD_PERIMETER.map { toScreen(Vec3(it.x, it.y, -BODY_HALF_THICK)) }
    val faceUp = topFaceTowardCamera(pose) >= 0f
    drawControllerShell(topPts, botPts, faceUp, p)
    drawTopFeatures(::toScreen, faceUp, p)
    if (mode != MotionStageMode.ACCEL) {
        drawGyroStubs(pose.gyroRates, ::toScreen)
        pose.gyroRates?.let { drawSpinArcs(it, ::toScreen) }
    }
    if (mode != MotionStageMode.GYRO) {
        pose.accelVec?.let { drawForceVector(it, shift, pose.isYUp, cam, p) }
    }
}

private fun DrawScope.drawTranslationShadow(shift: Vec3, cam: StageCamera, p: StagePalette) {
    val home = projectPoint(Vec3(0f, 0f, RING_Z), cam.cx, cam.cy, cam.scale)
    val floorPt = projectPoint(Vec3(shift.x, shift.y, RING_Z), cam.cx, cam.cy, cam.scale)
    val bodyOrigin = projectPoint(shift, cam.cx, cam.cy, cam.scale)
    val cL = projectPoint(Vec3(-ANCHOR_CROSS_RADIUS, 0f, RING_Z), cam.cx, cam.cy, cam.scale)
    val cR = projectPoint(Vec3(ANCHOR_CROSS_RADIUS, 0f, RING_Z), cam.cx, cam.cy, cam.scale)
    val cB = projectPoint(Vec3(0f, -ANCHOR_CROSS_RADIUS, RING_Z), cam.cx, cam.cy, cam.scale)
    val cF = projectPoint(Vec3(0f, ANCHOR_CROSS_RADIUS, RING_Z), cam.cx, cam.cy, cam.scale)
    drawLine(p.ring, Offset(cL.x, cL.y), Offset(cR.x, cR.y), strokeWidth = RING_STROKE_PX)
    drawLine(p.ring, Offset(cB.x, cB.y), Offset(cF.x, cF.y), strokeWidth = RING_STROKE_PX)
    val shiftMag = hypot(hypot(shift.x, shift.y), shift.z)
    if (shiftMag >= SHIFT_ACTIVE_MIN) {
        val tether = p.force.copy(alpha = TETHER_ALPHA)
        drawLine(tether, Offset(home.x, home.y), Offset(floorPt.x, floorPt.y), RING_STROKE_PX)
        drawLine(
            tether,
            Offset(floorPt.x, floorPt.y),
            Offset(bodyOrigin.x, bodyOrigin.y),
            RING_STROKE_PX,
        )
        drawCircle(p.force, SHADOW_DOT_RADIUS_PX, Offset(floorPt.x, floorPt.y))
    }
}

private fun DrawScope.drawReferenceRing(cam: StageCamera, p: StagePalette) {
    val pts = (0 until RING_STEPS).map { i ->
        val a = FULL_CIRCLE_RAD * i / RING_STEPS
        val v = Vec3(RING_RADIUS * cos(a), RING_RADIUS * sin(a), RING_Z)
        projectPoint(v, cam.cx, cam.cy, cam.scale)
    }
    val ringPath = Path().apply {
        moveTo(pts.first().x, pts.first().y)
        for (pt in pts.drop(1)) lineTo(pt.x, pt.y)
        close()
    }
    drawPath(ringPath, p.ring, style = Stroke(width = RING_STROKE_PX))
    // front, left, and right ground ticks give a fixed frame of reference
    val frontA = projectPoint(Vec3(0f, TICK_IN, RING_Z), cam.cx, cam.cy, cam.scale)
    val frontB = projectPoint(Vec3(0f, TICK_OUT, RING_Z), cam.cx, cam.cy, cam.scale)
    drawLine(
        p.front.copy(alpha = FRONT_TICK_ALPHA),
        Offset(frontA.x, frontA.y),
        Offset(frontB.x, frontB.y),
        strokeWidth = AXIS_STROKE_PX,
    )
    for (dir in listOf(-1f, 1f)) {
        val a = projectPoint(Vec3(dir * TICK_IN, 0f, RING_Z), cam.cx, cam.cy, cam.scale)
        val b = projectPoint(Vec3(dir * TICK_OUT, 0f, RING_Z), cam.cx, cam.cy, cam.scale)
        drawLine(p.ring, Offset(a.x, a.y), Offset(b.x, b.y), strokeWidth = RING_STROKE_PX)
    }
}

private fun DrawScope.drawControllerShell(
    topPts: List<Point2>,
    botPts: List<Point2>,
    faceUp: Boolean,
    p: StagePalette,
) {
    val backPts = if (faceUp) botPts else topPts
    val frontPts = if (faceUp) topPts else botPts
    val backFill = if (faceUp) p.shellFillBottom else p.shellFillTop
    val frontFill = if (faceUp) p.shellFillTop else p.shellFillBottom
    val backPath = polygonPath(backPts)
    drawPath(backPath, backFill)
    drawPath(backPath, p.pillar, style = Stroke(width = RING_STROKE_PX))
    for (i in topPts.indices) {
        drawLine(
            p.pillar,
            Offset(botPts[i].x, botPts[i].y),
            Offset(topPts[i].x, topPts[i].y),
            strokeWidth = RING_STROKE_PX,
        )
    }
    val frontPath = polygonPath(frontPts)
    drawPath(frontPath, frontFill)
    drawPath(frontPath, p.shellStroke, style = Stroke(width = SHELL_STROKE_PX))
}

private fun polygonPath(pts: List<Point2>): Path = Path().apply {
    if (pts.isEmpty()) return@apply
    moveTo(pts.first().x, pts.first().y)
    for (pt in pts.drop(1)) lineTo(pt.x, pt.y)
    close()
}

private fun DrawScope.drawTopFeatures(
    toScreen: (Vec3) -> Point2,
    faceUp: Boolean,
    p: StagePalette,
) {
    val lb0 = toScreen(LIGHTBAR_LEFT)
    val lb1 = toScreen(LIGHTBAR_RIGHT)
    drawLine(
        p.front.copy(alpha = if (faceUp) LIGHTBAR_ALPHA else HALF_RATIO),
        Offset(lb0.x, lb0.y),
        Offset(lb1.x, lb1.y),
        strokeWidth = FORCE_STROKE_PX,
        cap = StrokeCap.Round,
    )
    if (!faceUp) return
    val touchPath = polygonPath(TOUCHPAD_RECT.map(toScreen))
    drawPath(touchPath, p.front.copy(alpha = TOUCHPAD_ALPHA))
    drawPath(touchPath, p.shellStroke, style = Stroke(width = RING_STROKE_PX))
    val dpad = toScreen(PAD_DPAD_CENTER)
    val face = toScreen(PAD_FACE_CENTER)
    drawCircle(p.axisDim, BUTTON_DOT_RADIUS, Offset(dpad.x, dpad.y))
    drawCircle(p.axisDim, BUTTON_DOT_RADIUS, Offset(face.x, face.y))
}

private fun DrawScope.drawGyroStubs(rates: Vec3?, toScreen: (Vec3) -> Point2) {
    val origin = toScreen(Vec3(0f, 0f, 0f))
    val items = listOf(
        Triple(Vec3(GYRO_STUB_LENGTH, 0f, 0f), ChartColors.AxisX, abs(rates?.x ?: 0f)),
        Triple(Vec3(0f, GYRO_STUB_LENGTH, 0f), ChartColors.AxisY, abs(rates?.y ?: 0f)),
        Triple(Vec3(0f, 0f, GYRO_STUB_LENGTH), ChartColors.AxisZ, abs(rates?.z ?: 0f)),
    )
    for ((tipVec, baseColor, mag) in items) {
        val alpha = if (mag >= ARC_MIN_RATE) 1f else GYRO_STUB_IDLE_ALPHA
        val tip = toScreen(tipVec)
        drawArrow2d(
            baseColor.copy(alpha = alpha),
            Offset(origin.x, origin.y),
            Offset(tip.x, tip.y),
            AXIS_STROKE_PX,
        )
    }
}

private fun DrawScope.drawSpinArcs(rates: Vec3, toScreen: (Vec3) -> Point2) {
    drawAxisSpinArc(rates.x, ChartColors.AxisX, toScreen) { a ->
        Vec3(ARC_OFFSET, ARC_RADIUS * cos(a), ARC_RADIUS * sin(a))
    }
    drawAxisSpinArc(rates.y, ChartColors.AxisY, toScreen) { a ->
        Vec3(-ARC_RADIUS * sin(a), ARC_OFFSET, ARC_RADIUS * cos(a))
    }
    drawAxisSpinArc(rates.z, ChartColors.AxisZ, toScreen) { a ->
        Vec3(ARC_RADIUS * cos(a), ARC_RADIUS * sin(a), ARC_OFFSET)
    }
}

private fun DrawScope.drawAxisSpinArc(
    rateRatio: Float,
    color: Color,
    toScreen: (Vec3) -> Point2,
    pointOnRing: (Float) -> Vec3,
) {
    if (abs(rateRatio) < ARC_MIN_RATE) return
    val span = rateRatio.coerceIn(-1f, 1f) * ARC_SPAN_MAX_RAD
    val pts = (0..ARC_STEPS).map { i -> toScreen(pointOnRing(span * i / ARC_STEPS)) }
    val path = Path().apply {
        moveTo(pts.first().x, pts.first().y)
        for (pt in pts.drop(1)) lineTo(pt.x, pt.y)
    }
    drawPath(path, color, style = Stroke(width = SPIN_STROKE_PX, cap = StrokeCap.Round))
    val prev = pts[pts.size - 2]
    val end = pts.last()
    drawArrowHead(color, Offset(prev.x, prev.y), Offset(end.x, end.y), SPIN_STROKE_PX)
}

private fun DrawScope.drawForceVector(
    vec: Vec3,
    shift: Vec3,
    isYUp: Boolean,
    cam: StageCamera,
    p: StagePalette,
) {
    fun screenAt(offset: Vec3): Offset {
        val pt = projectPoint(
            Vec3(shift.x + offset.x, shift.y + offset.y, shift.z + offset.z),
            cam.cx,
            cam.cy,
            cam.scale,
        )
        return Offset(pt.x, pt.y)
    }
    val origin = screenAt(Vec3(0f, 0f, 0f))
    val yColor = if (isYUp) ChartColors.AccelZ else ChartColors.AccelY
    val zColor = if (isYUp) ChartColors.AccelY else ChartColors.AccelZ
    val components = listOf(
        Vec3(vec.x * ACCEL_ARROW_SCALE, 0f, 0f) to ChartColors.AccelX,
        Vec3(0f, vec.y * ACCEL_ARROW_SCALE, 0f) to yColor,
        Vec3(0f, 0f, vec.z * ACCEL_ARROW_SCALE) to zColor,
    )
    for ((comp, color) in components) {
        val mag = hypot(hypot(comp.x, comp.y), comp.z)
        if (mag >= ACCEL_COMP_MIN) {
            drawArrow2d(color, origin, screenAt(comp), ACCEL_COMP_STROKE_PX)
        }
    }
    val forceTip = screenAt(
        Vec3(vec.x * FORCE_LENGTH, vec.y * FORCE_LENGTH, vec.z * FORCE_LENGTH),
    )
    drawArrow2d(p.force, origin, forceTip, FORCE_STROKE_PX)
}

private fun DrawScope.drawArrow2d(color: Color, from: Offset, to: Offset, strokeWidth: Float) {
    drawLine(color, from, to, strokeWidth = strokeWidth, cap = StrokeCap.Round)
    drawArrowHead(color, from, to, strokeWidth)
}

private fun DrawScope.drawArrowHead(color: Color, from: Offset, to: Offset, strokeWidth: Float) {
    val dx = from.x - to.x
    val dy = from.y - to.y
    if (hypot(dx, dy) < 1f) return
    val base = atan2(dy, dx)
    for (offset in listOf(-ARROW_SPREAD_RAD, ARROW_SPREAD_RAD)) {
        val wing = Offset(
            to.x + ARROW_HEAD_LEN * cos(base + offset),
            to.y + ARROW_HEAD_LEN * sin(base + offset),
        )
        drawLine(color, to, wing, strokeWidth = strokeWidth, cap = StrokeCap.Round)
    }
}

/** Three center-zero directional bars showing which physical way each X/Y/Z axis moves. */
@Composable
fun AxisDirectionList(
    cues: List<AxisDirectionCue>,
    modifier: Modifier = Modifier,
    colors: AxisColors = ChartColors.Gyro,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (cue in cues) AxisDirectionRow(cue, colors.forAxis(cue.axis))
    }
}

@Composable
private fun AxisDirectionRow(cue: AxisDirectionCue, color: Color) {
    val scheme = MaterialTheme.colorScheme
    val bg = color.copy(alpha = AXIS_PILL_BG_ALPHA)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                Modifier
                    .widthIn(min = AXIS_PILL_WIDTH_DP.dp)
                    .clip(AXIS_PILL_SHAPE)
                    .background(bg)
                    .border(1.dp, color, AXIS_PILL_SHAPE)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(cue.axis, style = CodeChipStyle, color = color, maxLines = 1)
            }
            val negLabel = if (cue.sign == AxisSign.NEG) "◀ ${cue.negLabel}" else cue.negLabel
            val posLabel = if (cue.sign == AxisSign.POS) "${cue.posLabel} ▶" else cue.posLabel
            Text(
                text = negLabel,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelSmall,
                color = if (cue.sign == AxisSign.NEG) color else scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = posLabel,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelSmall,
                color = if (cue.sign == AxisSign.POS) color else scheme.onSurfaceVariant,
                textAlign = TextAlign.End,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = signed(cue.value),
                modifier = Modifier.widthIn(min = VALUE_WIDTH_DP.dp),
                style = NumberStyle,
                textAlign = TextAlign.End,
                maxLines = 1,
                softWrap = false,
            )
        }
        DirectionBar(cue.ratio, color)
    }
}

@Composable
private fun DirectionBar(ratio: Float, color: Color) {
    val c = drawColors()
    Canvas(Modifier.fillMaxWidth().height(DIR_BAR_HEIGHT_DP.dp).clip(BAR_SHAPE)) {
        val corner = CornerRadius(BAR_CORNER_PX, BAR_CORNER_PX)
        drawRoundRect(c.surfaceHigh, Offset.Zero, size, corner)
        val half = size.width * HALF_RATIO
        val span = (ratio.coerceIn(-1f, 1f) * half)
        if (abs(span) >= ACTIVE_BAR_MIN_FILL) {
            val startX = if (span >= 0f) half else half + span
            drawRect(color, Offset(startX, 0f), Size(abs(span), size.height))
        }
        drawRect(
            c.outline,
            Offset(half - CENTER_TICK_PX * HALF_RATIO, 0f),
            Size(CENTER_TICK_PX, size.height),
        )
        drawRoundRect(c.outline, Offset.Zero, size, corner, style = Stroke(width = 1f))
    }
}
