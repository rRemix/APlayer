package remix.myplayer.ui.screen.playing

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import remix.myplayer.lyric.LyricLine
import remix.myplayer.lyric.PerWordLyricLine
import remix.myplayer.ui.theme.LocalTheme
import remix.myplayer.ui.widget.common.TextSecondary
import remix.myplayer.ui.widget.lyric.LyricMultiLine
import remix.myplayer.util.ext.clickWithRipple
import remix.myplayer.viewmodel.playbackViewModel
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

const val DEFAULT_TEXT_SIZE = 15f
private val DEFAULT_ANIM_SPEC =
  tween<Float>(durationMillis = 400, easing = FastOutSlowInEasing)
private const val HIGHLIGHT_SCALE = 1.2f
private const val LYRIC_WIDTH_FRACTION = 1f / HIGHLIGHT_SCALE
private const val BOUNDS_UPDATE_EPSILON_PX = 0.5f

@Composable
internal fun LyricContainer(
  modifier: Modifier,
  lyrics: List<LyricLine>,
  progressProvider: () -> Long,
  rawDuration: Long,
  offset: Long,
  fontScale: Float,
  active: Boolean = true
) {
  val seekBarUiState by playbackViewModel.seekBarUiState.collectAsStateWithLifecycle()
  val currentSeekProgress = rememberUpdatedState(seekBarUiState.uiProgress)
  val currentOffset = rememberUpdatedState(offset)
  val duration = rawDuration + offset

  val playbackVM = playbackViewModel
  val scrollState = rememberScrollState()
  var highlightIndex by remember(lyrics) {
    mutableIntStateOf(0)
  }

  // 用户是否在滑动
  var dragging by remember {
    mutableStateOf(false)
  }
  // 是否允许外部更新进度
  var allowProgressUpdates by remember {
    mutableStateOf(true)
  }

  var viewportHeightPx by remember { mutableIntStateOf(0) }
  // 记录每行的布局的坐标和尺寸
  val lineBounds = remember(lyrics) {
    mutableStateListOf<LineBounds?>().apply { repeat(lyrics.size) { add(null) } }
  }
  val centerLineIndex by remember(lyrics, allowProgressUpdates, viewportHeightPx, scrollState) {
    derivedStateOf {
      if (allowProgressUpdates || viewportHeightPx == 0 || lyrics.isEmpty()) {
        return@derivedStateOf -1
      }
      val y = scrollState.value + viewportHeightPx / 2f
      findNearestLineIndex(y, lineBounds)
    }
  }

  val fontSize = (fontScale * DEFAULT_TEXT_SIZE).sp

  Box(modifier = modifier, contentAlignment = Alignment.CenterStart) {
    Column(
      modifier = modifier
        .fillMaxSize()
        .onSizeChanged { viewportHeightPx = it.height }
        .nestedScroll(remember {
          object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
              if (source == NestedScrollSource.UserInput && available.y != 0f) {
                dragging = true
              }
              return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
              // 惯性滚动结束后，认为不再滑动
              dragging = false
              return super.onPostFling(consumed, available)
            }
          }
        })
        .verticalScroll(scrollState),
      verticalArrangement = Arrangement.spacedBy(8.dp),
      horizontalAlignment = Alignment.CenterHorizontally
    ) {
      // 顶部占位，保证高亮行有空间滚动到视口中间
      Spacer(Modifier.height(with(LocalDensity.current) { (viewportHeightPx / 2).toDp() }))

      lyrics.forEachIndexed { index, line ->
        val isHighLight = index == highlightIndex
        val showSeek = !allowProgressUpdates && index == centerLineIndex
        val renderAsHighlight = isHighLight || showSeek
        val lineProgressProvider =
          if (allowProgressUpdates && isHighLight && line is PerWordLyricLine) {
            val endTime = max(line.time, lyrics.getOrNull(index + 1)?.time ?: duration)
            remember(line, endTime, progressProvider) {
              {
                val p = (currentSeekProgress.value ?: progressProvider()) + currentOffset.value
                line.getProgress(p.coerceIn(line.time, endTime), endTime)
              }
            }
          } else {
            null
          }

        LyricRow(
          line = line,
          isHighLight = isHighLight,
          renderAsHighlight = renderAsHighlight,
          fontSize = fontSize,
          lineProgressProvider = lineProgressProvider,
          onBoundsChanged = { newTop, newHeight ->
            val oldBound = lineBounds[index]
            if (oldBound == null ||
              abs(oldBound.top - newTop) > BOUNDS_UPDATE_EPSILON_PX ||
              abs(oldBound.height - newHeight) > BOUNDS_UPDATE_EPSILON_PX
            ) {
              lineBounds[index] = LineBounds(newTop, newHeight)
            }
          },
          onClick = {
            playbackVM.setProgress(line.time)
            allowProgressUpdates = true
          }
        )
      }

      // 底部占位，保证高亮行有空间滚动到视口中间
      Spacer(Modifier.height(with(LocalDensity.current) { (viewportHeightPx / 2).toDp() }))
    }

    if (!allowProgressUpdates && centerLineIndex in lyrics.indices) {
      TextSecondary(
        lyrics[centerLineIndex].formattedTime,
        modifier = Modifier
          .align(Alignment.CenterEnd)
          .padding(end = 8.dp)
      )
    }
  }

  // 离屏恢复可见时，首次同步直接无动画定位到当前行
  var snapNextScroll by remember { mutableStateOf(!active) }
  LaunchedEffect(active) {
    if (!active) {
      snapNextScroll = true
    } else if (snapNextScroll) {
      delay(150)
      snapNextScroll = false
    }
  }

  // 进度更新：用 derivedStateOf 过滤同句内的逐帧变化，仅在行号变化时更新状态
  val syncedHighlightIndex by remember(lyrics, progressProvider) {
    derivedStateOf {
      if (dragging || !allowProgressUpdates || lyrics.isEmpty()) {
        -1
      } else {
        val p = (currentSeekProgress.value ?: progressProvider()) + currentOffset.value
        lyrics.binarySearchBy(p) { it.time }
          .let { if (it < 0) -(it + 1) - 1 else it }
          .coerceAtLeast(0)
      }
    }
  }
  LaunchedEffect(syncedHighlightIndex) {
    if (syncedHighlightIndex >= 0 && syncedHighlightIndex != highlightIndex) {
      highlightIndex = syncedHighlightIndex
    }
  }

  // 滚动到视图中心
  LaunchedEffect(highlightIndex, viewportHeightPx, lineBounds.getOrNull(highlightIndex)) {
    // 手动拖动和惯性滚动期间，布局变化不能触发自动定位。
    if (dragging || lyrics.isEmpty() || viewportHeightPx == 0) return@LaunchedEffect
    val bound = lineBounds.getOrNull(highlightIndex) ?: return@LaunchedEffect
    val target = ((bound.top + bound.height / 2f) - viewportHeightPx / 2f).roundToInt()
    // 离屏、拖动进度条或刚恢复可见时直接定位，不播滚动动画
    if (!active || seekBarUiState.interacting || snapNextScroll) {
      scrollState.scrollTo(target)
      if (active && highlightIndex == syncedHighlightIndex) {
        snapNextScroll = false
      }
    } else {
      scrollState.animateScrollTo(target, DEFAULT_ANIM_SPEC)
    }
  }

  // 停止滑动2s后才能更新进度
  LaunchedEffect(dragging) {
    if (dragging) {
      allowProgressUpdates = false
      return@LaunchedEffect
    }
    delay(2000)
    allowProgressUpdates = true
  }

  // 滑动结束200ms后滚动到最近行
  LaunchedEffect(dragging) {
    if (viewportHeightPx == 0 || dragging) {
      return@LaunchedEffect
    }

    delay(DEFAULT_ANIM_SPEC.durationMillis.toLong())
    val y = scrollState.value + viewportHeightPx / 2f
    val targetLine = findNearestLineIndex(y, lineBounds)
    if (targetLine == -1) return@LaunchedEffect
    val targetBound = lineBounds.getOrNull(targetLine)

    // 如果高亮行改变直接滑动，否则计算下滑动距离
    if (highlightIndex != targetLine) {
      highlightIndex = targetLine
    } else if (targetBound != null) {
      scrollState.animateScrollTo(
        ((targetBound.top + targetBound.height / 2f) - viewportHeightPx / 2f).roundToInt(),
        DEFAULT_ANIM_SPEC
      )
    }
  }
}

@Composable
private fun LyricRow(
  line: LyricLine,
  isHighLight: Boolean,
  renderAsHighlight: Boolean,
  fontSize: TextUnit,
  lineProgressProvider: (() -> Double?)?,
  onBoundsChanged: (top: Float, height: Float) -> Unit,
  onClick: () -> Unit,
) {
  val scaleState = animateFloatAsState(
    targetValue = if (isHighLight) HIGHLIGHT_SCALE else 1.0f,
    animationSpec = DEFAULT_ANIM_SPEC
  )
  Box(
    modifier = Modifier
      .fillMaxWidth()
      .onGloballyPositioned { c ->
        onBoundsChanged(c.positionInParent().y, c.size.height.toFloat())
      }
      .clickWithRipple(circle = false, onClick = onClick)
      .padding(vertical = 2.dp),
    contentAlignment = Alignment.Center
  ) {
    Column(
      modifier = Modifier
        // 预留缩放后的空间，避免高亮时长句被裁切
        .fillMaxWidth(LYRIC_WIDTH_FRACTION)
        .graphicsLayer {
          val scale = scaleState.value
          scaleX = scale
          scaleY = scale
        },
      horizontalAlignment = Alignment.CenterHorizontally
    ) {
      if (renderAsHighlight) {
        LyricMultiLine(
          LocalTheme.current.textPrimary,
          LocalTheme.current.textSecondary,
          fontSize = fontSize,
          // 如果是逐字歌词并且允许更新进度则分开绘制，否则只绘制已唱
          progressProvider = lineProgressProvider,
          line = line,
        )
      } else {
        TextSecondary(
          line.content,
          fontSize = fontSize,
          maxLine = Int.MAX_VALUE,
          textAlign = TextAlign.Center
        )
      }

      if (!line.translation.isNullOrEmpty()) {
        TextSecondary(
          line.translation ?: "",
          fontSize = 15.sp,
          maxLine = Int.MAX_VALUE,
          textAlign = TextAlign.Center
        )
      }
    }
  }
}

private data class LineBounds(val top: Float, val height: Float) {

  val bottom = top + height
  val mid = top + height / 2
}

private fun findNearestLineIndex(y: Float, lineBounds: List<LineBounds?>): Int {
  var targetLine = -1
  var minDistance = Float.POSITIVE_INFINITY
  for (i in lineBounds.indices) {
    val bound = lineBounds[i] ?: continue
    if (y >= bound.top && y <= bound.bottom) {
      return i
    }

    val distance = if (y < bound.top) (bound.top - y) else (y - bound.bottom)
    if (distance < minDistance) {
      targetLine = i
      minDistance = distance
    }
  }
  return targetLine
}
