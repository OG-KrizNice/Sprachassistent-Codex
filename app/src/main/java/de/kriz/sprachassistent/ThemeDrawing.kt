package de.kriz.sprachassistent

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

internal val LocalSharedPalette = staticCompositionLocalOf<SharedPalette?> { null }

internal fun contrastForeground(background: Color): Color =
    if (background.luminance() > 0.179f) Color.Black else Color.White

@Composable
internal fun Modifier.sharedHeader(): Modifier {
    val palette = LocalSharedPalette.current ?: return this
    return drawWithCache {
        val gradient = palette.gradient
        val brush = gradient?.let {
            val radians = Math.toRadians(it.angle.toDouble())
            val x = sin(radians).toFloat()
            val y = -cos(radians).toFloat()
            val radius = (abs(x) * size.width + abs(y) * size.height) / 2f
            val offset = Offset(x * radius, y * radius)
            val center = Offset(size.width / 2f, size.height / 2f)
            if (radius > 0f) Brush.linearGradient(*it.stops.toTypedArray(), start = center - offset, end = center + offset)
            else null
        }
        onDrawBehind {
            if (brush != null) drawRect(brush) else palette["surface"]?.let { drawRect(it) }
        }
    }
}

@Composable
internal fun SharedSystemBars(palette: SharedPalette, modifier: Modifier) {
    val statusInsets = WindowInsets.statusBars
    val navInsets = WindowInsets.navigationBars
    Canvas(modifier) {
        val status = palette["statusBar"]
        val nav = palette["navigationBar"]
        val top = statusInsets.getTop(this).toFloat()
        if (status != null && top > 0) drawRect(status, size = Size(size.width, top))
        if (nav != null) {
            val left = navInsets.getLeft(this, layoutDirection).toFloat()
            val right = navInsets.getRight(this, layoutDirection).toFloat()
            val bottom = navInsets.getBottom(this).toFloat()
            val navTop = navInsets.getTop(this).toFloat()
            if (left > 0) drawRect(nav, size = Size(left, size.height))
            if (right > 0) drawRect(nav, topLeft = Offset(size.width - right, 0f), size = Size(right, size.height))
            if (bottom > 0) drawRect(nav, topLeft = Offset(0f, size.height - bottom), size = Size(size.width, bottom))
            if (navTop > 0) drawRect(nav, size = Size(size.width, navTop))
        }
    }
}
