package app.dsh.mobile.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * A face is one number: body shape, eyes and mouth are its digits in mixed
 * radix, so every value in `0 until Faces.COUNT` is a distinct face and a
 * random one is a single `Random.nextInt`.
 */
object Faces {
    const val SHAPES = 5
    const val EYES = 6
    const val MOUTHS = 3
    const val COUNT = SHAPES * EYES * MOUTHS

    fun random(random: Random = Random.Default) = random.nextInt(COUNT)

    /** The face of a chat pinned before faces existed: stable per session, still varied. */
    fun of(face: Int, seed: String) = if (face in 0 until COUNT) face else seed.hashCode().mod(COUNT)

    fun shape(face: Int) = face % SHAPES
    fun eyes(face: Int) = face / SHAPES % EYES
    fun mouth(face: Int) = face / (SHAPES * EYES) % MOUTHS
}

private val Feature = Color(0xE6000000)

/** A pinned chat's face: a coloured body with eyes, and sometimes a mouth. */
@Composable
fun Avatar(color: Int, face: Int = 0, size: Dp = 44.dp, modifier: Modifier = Modifier) {
    val fill = Ink.Avatars[color.mod(Ink.Avatars.size)]
    val index = face.mod(Faces.COUNT)
    Canvas(modifier.size(size)) {
        val side = this.size.minDimension
        body(Faces.shape(index), fill, side)
        eyes(Faces.eyes(index), side)
        mouth(Faces.mouth(index), side)
    }
}

private fun DrawScope.body(shape: Int, fill: Color, side: Float) {
    when (shape) {
        0 -> drawRoundRect(fill, size = Size(side, side), cornerRadius = CornerRadius(side * 0.36f))
        1 -> drawCircle(fill, radius = side / 2, center = Offset(side / 2, side / 2))
        2 -> {
            // A cloud: a wide base and three bumps on top.
            drawRoundRect(fill, Offset(0f, side * 0.3f), Size(side, side * 0.7f), CornerRadius(side * 0.3f))
            drawCircle(fill, side * 0.24f, Offset(side * 0.26f, side * 0.38f))
            drawCircle(fill, side * 0.3f, Offset(side * 0.52f, side * 0.32f))
            drawCircle(fill, side * 0.22f, Offset(side * 0.77f, side * 0.42f))
        }
        3 -> drawPath(drop(side), fill)
        else -> drawPath(hexagon(side), fill)
    }
}

/** A drop standing on its round end, the point slightly tilted. */
private fun drop(side: Float) = Path().apply {
    val r = side * 0.4f
    val cx = side / 2
    val cy = side - r - side * 0.04f
    moveTo(cx + side * 0.06f, side * 0.02f)
    cubicTo(cx + r * 0.9f, cy - r * 1.1f, cx + r, cy - r * 0.35f, cx + r, cy)
    arcTo(Rect(cx - r, cy - r, cx + r, cy + r), 0f, 180f, false)
    cubicTo(cx - r, cy - r * 0.55f, cx - r * 0.3f, cy - r * 1.3f, cx + side * 0.06f, side * 0.02f)
    close()
}

/** A hexagon with softened corners, flat sides left and right. */
private fun hexagon(side: Float) = Path().apply {
    val c = side / 2
    val r = side * 0.52f
    val corners = (0 until 6).map { i ->
        val angle = PI / 3 * i - PI / 2
        Offset(c + r * cos(angle).toFloat(), c + r * sin(angle).toFloat())
    }
    // Start between the last and first corner and round each corner with a quadratic curve.
    fun mid(a: Offset, b: Offset, t: Float) = Offset(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)
    val start = mid(corners[5], corners[0], 0.5f)
    moveTo(start.x, start.y)
    for (i in 0 until 6) {
        val corner = corners[i]
        val next = corners[(i + 1) % 6]
        val prev = corners[(i + 5) % 6]
        val inPoint = mid(prev, corner, 0.78f)
        val outPoint = mid(corner, next, 0.22f)
        lineTo(inPoint.x, inPoint.y)
        quadraticTo(corner.x, corner.y, outPoint.x, outPoint.y)
    }
    close()
}

private fun DrawScope.eyes(style: Int, side: Float) {
    val y = side * 0.46f
    val left = side * 0.38f
    val right = side * 0.62f
    val stroke = Stroke(width = side * 0.065f, cap = StrokeCap.Round)
    when (style) {
        0 -> for (x in listOf(left, right)) {
            // Tall ovals, the original look.
            val eye = Size(side * 0.09f, side * 0.17f)
            drawRoundRect(Feature, Offset(x - eye.width / 2, y - eye.height / 2), eye, CornerRadius(eye.width / 2))
        }
        1 -> for (x in listOf(left, right)) drawCircle(Feature, side * 0.06f, Offset(x, y))
        2 -> for (x in listOf(left, right)) {
            // Happy: upward arcs.
            drawArc(Feature, 200f, 140f, false, Offset(x - side * 0.07f, y - side * 0.03f), Size(side * 0.14f, side * 0.12f), style = stroke)
        }
        3 -> for (x in listOf(left, right)) {
            // Calm: short flat lines.
            drawLine(Feature, Offset(x - side * 0.06f, y), Offset(x + side * 0.06f, y), stroke.width, StrokeCap.Round)
        }
        4 -> {
            // A wink.
            val eye = Size(side * 0.09f, side * 0.17f)
            drawRoundRect(Feature, Offset(left - eye.width / 2, y - eye.height / 2), eye, CornerRadius(eye.width / 2))
            drawArc(Feature, 200f, 140f, false, Offset(right - side * 0.07f, y - side * 0.03f), Size(side * 0.14f, side * 0.12f), style = stroke)
        }
        else -> for (x in listOf(side * 0.34f, side * 0.66f)) {
            // Big round eyes with a highlight.
            drawCircle(Feature, side * 0.09f, Offset(x, y))
            drawCircle(Color.White.copy(alpha = 0.85f), side * 0.028f, Offset(x + side * 0.03f, y - side * 0.03f))
        }
    }
}

private fun DrawScope.mouth(style: Int, side: Float) {
    val stroke = Stroke(width = side * 0.055f, cap = StrokeCap.Round)
    when (style) {
        1 -> drawArc(Feature, 20f, 140f, false, Offset(side * 0.42f, side * 0.56f), Size(side * 0.16f, side * 0.1f), style = stroke)
        2 -> drawCircle(Feature, side * 0.035f, Offset(side * 0.5f, side * 0.66f))
        else -> Unit
    }
}
