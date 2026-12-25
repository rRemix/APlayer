package remix.myplayer.ui.widget.common

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds

@Composable
internal fun Modifier.titleMarquee(
  initialDelayMillis: Long = 1800,
  repeatDelayMillis: Long = 1800,
  velocity: Dp = 26.dp,
  spacing: Dp = 40.dp,
  fadeWidth: Dp = 16.dp
): Modifier {
  var viewportWidth by remember { mutableIntStateOf(0) }
  var textWidth by remember { mutableIntStateOf(0) }
  val measure = Modifier
    .onSizeChanged { viewportWidth = it.width }
    .wrapContentWidth(Alignment.Start, unbounded = true)
    .onSizeChanged { textWidth = it.width }
  if (viewportWidth == 0 || textWidth <= viewportWidth) return this
    .clipToBounds()
    .then(measure)

  val density = LocalDensity.current
  val contentWidth = textWidth
  val distance = contentWidth + with(density) { spacing.toPx() }
  val duration = (1000f * distance / with(density) { velocity.toPx() }).roundToInt()
  val offset = remember(distance, viewportWidth, duration, initialDelayMillis, repeatDelayMillis) {
    Animatable(0f)
  }
  LaunchedEffect(offset) {
    delay(initialDelayMillis.milliseconds)
    while (true) {
      offset.animateTo(distance, tween(duration, easing = LinearEasing))
      offset.snapTo(0f)
      delay(repeatDelayMillis.milliseconds)
    }
  }

  return this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithCache {
      val rtl = layoutDirection == LayoutDirection.Rtl
      val direction = if (rtl) -1f else 1f
      val fade = minOf(fadeWidth.toPx(), size.width / 2)
      val strip = Size(fade, size.height)
      val left = Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), endX = fade)
      val right = Brush.horizontalGradient(
        listOf(Color.Transparent, Color.Black), startX = size.width - fade, endX = size.width
      )
      onDrawWithContent {
        val x = offset.value
        if (x < contentWidth) {
          translate(left = -direction * x) { this@onDrawWithContent.drawContent() }
        }
        if (distance - x < size.width) {
          translate(left = direction * (distance - x)) { this@onDrawWithContent.drawContent() }
        }

        // Ease the leading mask in and out so the first character is clear at rest.
        val leadingAlpha = (minOf(x, distance - x) / fade).coerceIn(0f, 1f)
        drawRect(left, size = strip, alpha = if (rtl) 1f else leadingAlpha, blendMode = BlendMode.DstOut)
        drawRect(
          right, topLeft = Offset(size.width - fade, 0f), size = strip,
          alpha = if (rtl) leadingAlpha else 1f, blendMode = BlendMode.DstOut
        )
      }
    }
    .then(measure)
}
