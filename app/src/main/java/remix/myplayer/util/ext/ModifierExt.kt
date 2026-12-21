package remix.myplayer.util.ext

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import remix.myplayer.ui.theme.LocalTheme
import remix.myplayer.util.ColorUtil
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds

/**
 * 为 LazyColumn 添加垂直滚动条，可选在拖拽时显示索引气泡
 */
@Composable
fun Modifier.verticalScrollbar(
  state: LazyListState,
  width: Dp = 8.dp,
  height: Dp = 48.dp,
  cornerRadius: Dp = width / 2,
  color: Color = LocalTheme.current.primary,
  sectionText: ((index: Int) -> String)? = null,
): Modifier {
  return verticalScrollbarImpl(
    isScrollInProgress = state.isScrollInProgress,
    width = width,
    height = height,
    cornerRadius = cornerRadius,
    color = color,
    canScroll = { state.canScrollForward || state.canScrollBackward },
    scrollFraction = {
      val info = state.layoutInfo
      val visibleItems = info.visibleItemsInfo
      val totalCount = info.totalItemsCount
      if (visibleItems.isEmpty() || totalCount <= 0 || (!state.canScrollForward && !state.canScrollBackward)) {
        null
      } else if (!state.canScrollBackward) {
        0f
      } else if (!state.canScrollForward) {
        1f
      } else {
        val avgSize = visibleItems.sumOf { it.size } / visibleItems.size.toFloat()
        val maxScroll = (avgSize * totalCount - info.viewportSize.height).coerceAtLeast(1f)
        val currentScroll = state.firstVisibleItemIndex * avgSize + state.firstVisibleItemScrollOffset
        (currentScroll / maxScroll).coerceIn(0f, 1f)
      }
    },
    onScrollToFraction = { fraction ->
      val info = state.layoutInfo
      val visibleItems = info.visibleItemsInfo
      val totalCount = info.totalItemsCount
      if (visibleItems.isNotEmpty() && totalCount > 0) {
        val avgSize = visibleItems.sumOf { it.size } / visibleItems.size.toFloat()
        if (avgSize > 0f) {
          val maxScroll = (avgSize * totalCount - info.viewportSize.height).coerceAtLeast(0f)
          val targetPx = fraction * maxScroll
          val index = (targetPx / avgSize).toInt().coerceIn(0, totalCount - 1)
          val offset = (targetPx - index * avgSize).roundToInt().coerceAtLeast(0)
          state.scrollToItem(index, offset)
        }
      }
    },
    currentSectionLabel = sectionText?.let { provider ->
      {
        val info = state.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull {
          it.offset + it.size / 2 >= info.viewportStartOffset
        } ?: info.visibleItemsInfo.firstOrNull()
        item?.let { provider(it.index) }.orEmpty()
      }
    }
  )
}

/**
 * 为 LazyVerticalGrid 添加垂直滚动条，可选在拖拽时显示索引气泡
 */
@Composable
fun Modifier.verticalScrollbar(
  state: LazyGridState,
  width: Dp = 8.dp,
  height: Dp = 40.dp,
  cornerRadius: Dp = width / 2,
  color: Color = LocalTheme.current.primary,
  sectionText: ((index: Int) -> String)? = null,
): Modifier {
  return verticalScrollbarImpl(
    isScrollInProgress = state.isScrollInProgress,
    width = width,
    height = height,
    cornerRadius = cornerRadius,
    color = color,
    canScroll = { state.canScrollForward || state.canScrollBackward },
    scrollFraction = {
      val info = state.layoutInfo
      val visibleItems = info.visibleItemsInfo
      val totalCount = info.totalItemsCount
      if (visibleItems.isEmpty() || totalCount <= 0 || (!state.canScrollForward && !state.canScrollBackward)) {
        null
      } else if (!state.canScrollBackward) {
        0f
      } else if (!state.canScrollForward) {
        1f
      } else {
        val avgHeight = visibleItems.sumOf { it.size.height } / visibleItems.size.toFloat()
        val avgWidth = visibleItems.sumOf { it.size.width } / visibleItems.size.toFloat()
        if (avgHeight <= 0f || avgWidth <= 0f) {
          null
        } else {
          val spanCount = (info.viewportSize.width / avgWidth).roundToInt().coerceAtLeast(1)
          val totalRows = (totalCount + spanCount - 1) / spanCount
          val maxScroll = (totalRows * avgHeight - info.viewportSize.height).coerceAtLeast(1f)
          val currentScroll = (state.firstVisibleItemIndex / spanCount) * avgHeight + state.firstVisibleItemScrollOffset
          (currentScroll / maxScroll).coerceIn(0f, 1f)
        }
      }
    },
    onScrollToFraction = { fraction ->
      val info = state.layoutInfo
      val visibleItems = info.visibleItemsInfo
      val totalCount = info.totalItemsCount
      if (visibleItems.isNotEmpty() && totalCount > 0) {
        val avgHeight = visibleItems.sumOf { it.size.height } / visibleItems.size.toFloat()
        val avgWidth = visibleItems.sumOf { it.size.width } / visibleItems.size.toFloat()
        if (avgHeight > 0f && avgWidth > 0f) {
          val spanCount = (info.viewportSize.width / avgWidth).roundToInt().coerceAtLeast(1)
          val totalRows = (totalCount + spanCount - 1) / spanCount
          val maxScroll = (totalRows * avgHeight - info.viewportSize.height).coerceAtLeast(0f)
          val targetPx = fraction * maxScroll
          val row = (targetPx / avgHeight).toInt().coerceIn(0, (totalRows - 1).coerceAtLeast(0))
          val offset = (targetPx - row * avgHeight).roundToInt().coerceAtLeast(0)
          state.scrollToItem((row * spanCount).coerceAtMost(totalCount - 1), offset)
        }
      }
    },
    currentSectionLabel = sectionText?.let { provider ->
      {
        val info = state.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull {
          it.offset.y + it.size.height / 2 >= info.viewportStartOffset
        } ?: info.visibleItemsInfo.firstOrNull()
        item?.let { provider(it.index) }.orEmpty()
      }
    }
  )
}

@Composable
private fun Modifier.verticalScrollbarImpl(
  isScrollInProgress: Boolean,
  width: Dp,
  height: Dp,
  cornerRadius: Dp,
  color: Color,
  canScroll: () -> Boolean,
  scrollFraction: () -> Float?,
  onScrollToFraction: suspend (Float) -> Unit,
  currentSectionLabel: (() -> String)?,
): Modifier {
  var isVisible by remember { mutableStateOf(false) }
  var dragFraction by remember { mutableStateOf<Float?>(null) }
  var displaySection by remember { mutableStateOf("") }
  val isDragging = dragFraction != null

  val currentCanScroll by rememberUpdatedState(canScroll)
  val currentScrollFraction by rememberUpdatedState(scrollFraction)
  val currentOnScroll by rememberUpdatedState(onScrollToFraction)
  val sectionLabelProvider by rememberUpdatedState(currentSectionLabel)

  val activeSection by remember {
    derivedStateOf {
      if (dragFraction != null) sectionLabelProvider?.invoke().orEmpty() else ""
    }
  }
  if (activeSection.isNotEmpty()) {
    displaySection = activeSection
  }

  LaunchedEffect(Unit) {
    snapshotFlow { dragFraction }
      .collectLatest { fraction ->
        if (fraction != null) {
          currentOnScroll(fraction)
        }
      }
  }

  LaunchedEffect(isScrollInProgress, isDragging) {
    if (isScrollInProgress || isDragging) {
      isVisible = true
    } else {
      delay(500.milliseconds)
      isVisible = false
    }
  }

  val scrollbarAlpha by animateFloatAsState(
    targetValue = if (isVisible) 1f else 0f,
    animationSpec = tween(durationMillis = 300),
    label = "ScrollbarAlpha"
  )
  val bubbleAlpha by animateFloatAsState(
    targetValue = if (isDragging && activeSection.isNotEmpty()) 1f else 0f,
    animationSpec = tween(durationMillis = 150),
    label = "ScrollbarBubbleAlpha"
  )

  val density = LocalDensity.current
  val textMeasurer = rememberTextMeasurer()
  val bubblePath = remember { Path() }
  val bubbleTextColor = remember(color) {
    if (ColorUtil.isColorCloseToWhite(color.toArgb())) Color.Black else Color.White
  }
  val bubbleTextStyle = remember(bubbleTextColor) {
    TextStyle(
      color = bubbleTextColor,
      fontSize = 24.sp,
      fontWeight = FontWeight.Medium
    )
  }

  return this
    .pointerInput(width, height) {
      val indicatorHeightPx = with(density) { height.toPx() }
      val touchWidthPx = with(density) { width.toPx() + 16.dp.toPx() }
      val touchSlop = viewConfiguration.touchSlop

      awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (!currentCanScroll() || down.position.x < size.width - touchWidthPx) {
          return@awaitEachGesture
        }

        var dragStarted = false
        try {
          while (true) {
            val event = awaitPointerEvent(pass = PointerEventPass.Initial)
            val change = event.changes.firstOrNull { it.id == down.id }
            if (change == null || !change.pressed) {
              break
            }

            if (!dragStarted) {
              val dy = change.position.y - down.position.y
              val dx = change.position.x - down.position.x
              if (abs(dy) < touchSlop || abs(dy) <= abs(dx)) {
                continue
              }
              dragStarted = true
            }

            val maxOffset = size.height - indicatorHeightPx
            if (maxOffset > 0f) {
              val thumbTop = (change.position.y - indicatorHeightPx / 2f).coerceIn(0f, maxOffset)
              dragFraction = thumbTop / maxOffset
            }
            change.consume()
          }
        } finally {
          dragFraction = null
        }
      }
    }
    .drawWithContent {
      drawContent()

      if (scrollbarAlpha <= 0f && bubbleAlpha <= 0f) return@drawWithContent
      val fraction = dragFraction ?: currentScrollFraction() ?: return@drawWithContent

      val widthPx = width.toPx()
      val heightPx = height.toPx()
      val viewportHeight = size.height
      val indicatorOffsetY = fraction * (viewportHeight - heightPx).coerceAtLeast(0f)

      if (scrollbarAlpha > 0f) {
        drawRoundRect(
          color = color,
          topLeft = Offset(size.width - widthPx, indicatorOffsetY),
          size = Size(widthPx, heightPx),
          cornerRadius = CornerRadius(cornerRadius.toPx()),
          alpha = scrollbarAlpha
        )
      }

      if (bubbleAlpha > 0f && displaySection.isNotEmpty()) {
        val bubbleSizePx = 56.dp.toPx()
        val marginEndPx = 16.dp.toPx()
        val verticalPaddingPx = 8.dp.toPx()
        val bubbleLeft = (size.width - widthPx - marginEndPx - bubbleSizePx).coerceAtLeast(0f)
        val maxBubbleTop = (viewportHeight - bubbleSizePx - verticalPaddingPx)
          .coerceAtLeast(verticalPaddingPx)
        val bubbleTop = (indicatorOffsetY - bubbleSizePx + heightPx / 2f)
          .coerceIn(verticalPaddingPx, maxBubbleTop)
        val radius = bubbleSizePx / 2f
        val tipRadius = 4.dp.toPx()

        bubblePath.reset()
        bubblePath.addRoundRect(
          RoundRect(
            left = bubbleLeft,
            top = bubbleTop,
            right = bubbleLeft + bubbleSizePx,
            bottom = bubbleTop + bubbleSizePx,
            topLeftCornerRadius = CornerRadius(radius, radius),
            topRightCornerRadius = CornerRadius(radius, radius),
            bottomLeftCornerRadius = CornerRadius(radius, radius),
            bottomRightCornerRadius = CornerRadius(tipRadius, tipRadius),
          )
        )
        drawPath(path = bubblePath, color = color, alpha = bubbleAlpha)

        val textLayout = textMeasurer.measure(
          text = displaySection,
          style = bubbleTextStyle,
          maxLines = 1
        )
        drawText(
          textLayoutResult = textLayout,
          color = bubbleTextColor.copy(alpha = bubbleAlpha),
          topLeft = Offset(
            x = bubbleLeft + (bubbleSizePx - textLayout.size.width) / 2f,
            y = bubbleTop + (bubbleSizePx - textLayout.size.height) / 2f
          )
        )
      }
    }
}


@Composable
fun Modifier.clickWithRipple(
  circle: Boolean = true,
  enabled: Boolean = true,
  onClick: () -> Unit
): Modifier {
  var modifier = this
  if (circle) {
    modifier = modifier.clip(CircleShape)
  }
  return modifier.clickable(
    enabled = enabled,
    interactionSource = remember { MutableInteractionSource() },
    indication = ripple(color = LocalTheme.current.ripple), onClick = onClick
  )
}

@Composable
fun Modifier.clickableWithoutRipple(
  interactionSource: MutableInteractionSource = MutableInteractionSource(),
  enabled: Boolean = true,
  onClick: () -> Unit
) = this.clickable(
  enabled = enabled,
  interactionSource = interactionSource,
  indication = null,
) {
  onClick()
}
