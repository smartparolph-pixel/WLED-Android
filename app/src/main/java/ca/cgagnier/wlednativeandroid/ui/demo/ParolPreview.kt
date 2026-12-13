package ca.cgagnier.wlednativeandroid.ui.demo

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ca.cgagnier.wlednativeandroid.R
import ca.cgagnier.wlednativeandroid.service.demo.DemoPreview
import ca.cgagnier.wlednativeandroid.service.demo.ParolColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private const val STAR_POINTS = 5
private const val INNER_RADIUS = 0.42f
private const val LIGHT_COUNT = 60
private const val NANOS_PER_SECOND = 1_000_000_000f
private const val STAR_SIZE = 0.38f
private const val GLOW_SIZE = 0.95f
private const val GLOW_ALPHA = 0.55f
private const val TAIL_COUNT = 3
private const val TAIL_LENGTH = 0.28f
private const val TAIL_SPREAD = 0.12f
private const val LIGHT_RADIUS_DP = 3.2f
private const val OUTLINE_DP = 2f
private const val OFF_GREY = 0x3A4466
private const val NIGHT_SKY = 0xFF0E1B3D
private const val PERCENT = 100
private const val HALF = 0.5f
private const val FULL_TURN = 2 * PI
private const val OPAQUE = -0x1000000

/** The demo lantern drawn as a parol, lit like the demo lantern is right now. */
@Composable
fun DemoParolPreview(modifier: Modifier = Modifier, viewModel: DemoModeViewModel = hiltViewModel()) {
    val preview by viewModel.preview.collectAsStateWithLifecycle()
    var seconds by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (true) {
            withFrameNanos { seconds = (it - start) / NANOS_PER_SECOND }
        }
    }
    val description = stringResource(
        R.string.demo_preview_description,
        stringResource(if (preview.on) R.string.demo_mode_on else R.string.demo_mode_off),
        (preview.brightness * PERCENT).roundToInt(),
        preview.effectName,
    )
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Color(NIGHT_SKY), RoundedCornerShape(16.dp))
            .padding(8.dp)
            .semantics { contentDescription = description },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(modifier = Modifier.fillMaxWidth().height(150.dp)) {
            Canvas(modifier = Modifier.fillMaxWidth().height(150.dp)) { drawParol(preview, seconds) }
        }
        Text(
            text = stringResource(R.string.demo_preview_caption, preview.effectName),
            style = MaterialTheme.typography.labelMedium,
            color = Color.White,
        )
    }
}

private fun DrawScope.drawParol(preview: DemoPreview, seconds: Float) {
    val radius = size.minDimension * STAR_SIZE
    val center = Offset(size.width * HALF, size.height * HALF - radius * TAIL_LENGTH * HALF)
    val glow = color(ParolColors.glow(preview))
    if (preview.on) {
        drawCircle(
            brush = Brush.radialGradient(
                listOf(glow.copy(alpha = GLOW_ALPHA), Color.Transparent),
                center = center,
                radius = size.minDimension * GLOW_SIZE * HALF,
            ),
            radius = size.minDimension * GLOW_SIZE * HALF,
            center = center,
        )
    }
    val corners = starCorners(center, radius)
    val outline = Path().apply {
        moveTo(corners[0].x, corners[0].y)
        corners.drop(1).forEach { lineTo(it.x, it.y) }
        close()
    }
    val frame = if (preview.on) glow else color(OFF_GREY)
    drawPath(outline, color = frame.copy(alpha = HALF), style = Stroke(width = OUTLINE_DP.dp.toPx()))
    for (tail in 0 until TAIL_COUNT) {
        val x = center.x + (tail - 1) * radius * TAIL_SPREAD
        val top = center.y + radius * INNER_RADIUS
        drawLine(
            color = frame,
            start = Offset(x, top),
            end = Offset(x, top + radius + radius * TAIL_LENGTH),
            strokeWidth = OUTLINE_DP.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }
    pointsAlong(corners, LIGHT_COUNT).forEachIndexed { index, point ->
        val dot = ParolColors.dot(preview, index, LIGHT_COUNT, seconds)
        drawCircle(
            color = if (dot ==
                0
            ) {
                color(OFF_GREY)
            } else {
                color(dot)
            },
            radius = LIGHT_RADIUS_DP.dp.toPx(),
            center = point,
        )
    }
}

/** The star's outline, outer and inner corners alternating, starting at the top point. */
private fun starCorners(center: Offset, radius: Float): List<Offset> = (0 until STAR_POINTS * 2).map { i ->
    val r = if (i % 2 == 0) radius else radius * INNER_RADIUS
    val angle = -PI / 2 + i * FULL_TURN / (STAR_POINTS * 2)
    Offset(center.x + (r * cos(angle)).toFloat(), center.y + (r * sin(angle)).toFloat())
}

/** [count] points evenly spaced along the closed outline through [corners]. */
private fun pointsAlong(corners: List<Offset>, count: Int): List<Offset> {
    val edges = corners.indices.map { corners[it] to corners[(it + 1) % corners.size] }
    val lengths = edges.map { (a, b) -> hypot(b.x - a.x, b.y - a.y) }
    val step = lengths.sum() / count
    return (0 until count).map { n ->
        var distance = n * step
        var edge = 0
        while (edge < edges.lastIndex && distance > lengths[edge]) {
            distance -= lengths[edge]
            edge++
        }
        val (a, b) = edges[edge]
        val t = if (lengths[edge] == 0f) 0f else distance / lengths[edge]
        Offset(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)
    }
}

private fun color(rgb: Int) = Color(rgb or OPAQUE)
