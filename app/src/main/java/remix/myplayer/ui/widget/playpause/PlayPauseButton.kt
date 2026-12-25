package remix.myplayer.ui.widget.playpause

import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.dp

private const val PlayPauseAnimationDuration = 250
private val DecelerateEasing = Easing { fraction ->
    1f - (1f - fraction) * (1f - fraction)
}

@Composable
fun PlayPauseButton(
    showPause: Boolean,
    backgroundColor: Color,
    modifier: Modifier = Modifier,
) {
    val progress by animateFloatAsState(
        targetValue = if (showPause) 0f else 1f,
        animationSpec = tween(
            durationMillis = PlayPauseAnimationDuration,
            easing = DecelerateEasing,
        ),
        label = "PlayPauseProgress",
    )

    Canvas(modifier = modifier) {
        val pauseBarWidth = 4.dp.toPx()
        val pauseBarDistance = 8.dp.toPx()
        val pauseBarHeight = 20.dp.toPx()

        val barDistance = lerp(pauseBarDistance, 0f, progress) - 1f
        val barWidth = lerp(pauseBarWidth, pauseBarHeight / 1.75f, progress)
        val firstBarTopLeft = lerp(0f, barWidth, progress)
        val secondBarTopRight = lerp(2 * barWidth + barDistance, barWidth + barDistance, progress)

        val leftBar = Path().apply {
            moveTo(0f, 0f)
            lineTo(firstBarTopLeft, -pauseBarHeight)
            lineTo(barWidth, -pauseBarHeight)
            lineTo(barWidth, 0f)
            close()
        }
        val rightBar = Path().apply {
            moveTo(barWidth + barDistance, 0f)
            lineTo(barWidth + barDistance, -pauseBarHeight)
            lineTo(secondBarTopRight, -pauseBarHeight)
            lineTo(2 * barWidth + barDistance, 0f)
            close()
        }

        drawCircle(
            color = backgroundColor,
            radius = minOf(size.width, size.height) / 2f,
        )

        val rotation = if (showPause) {
            lerp(90f, 180f, 1f - progress)
        } else {
            lerp(0f, 90f, progress)
        }

        withTransform({
            translate(left = lerp(0f, pauseBarHeight / 8f, progress))
            rotate(degrees = rotation, pivot = center)
            translate(
                left = size.width / 2f - (2 * barWidth + barDistance) / 2f,
                top = size.height / 2f + pauseBarHeight / 2f,
            )
        }) {
            drawPath(leftBar, Color.White)
            drawPath(rightBar, Color.White)
        }
    }
}

private fun lerp(start: Float, stop: Float, fraction: Float): Float =
    start + (stop - start) * fraction
