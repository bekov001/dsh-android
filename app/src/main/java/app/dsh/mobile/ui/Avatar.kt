package app.dsh.mobile.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** A pinned chat's face: a soft square in its colour with two eyes. */
@Composable
fun Avatar(color: Int, size: Dp = 44.dp, modifier: Modifier = Modifier) {
    val fill = Ink.Avatars[color.mod(Ink.Avatars.size)]
    Canvas(modifier.size(size)) {
        val side = this.size.minDimension
        drawRoundRect(fill, size = Size(side, side), cornerRadius = CornerRadius(side * 0.36f))
        val eye = Size(side * 0.09f, side * 0.17f)
        val y = side * 0.38f
        for (x in listOf(0.36f, 0.58f)) {
            drawRoundRect(Color(0xE6000000), Offset(side * x, y), eye, CornerRadius(eye.width / 2))
        }
    }
}
