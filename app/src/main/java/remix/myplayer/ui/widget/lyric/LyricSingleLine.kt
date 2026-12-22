package remix.myplayer.ui.widget.lyric

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import remix.myplayer.data.prefs.DesktopLyricPrefs.Companion.ELLIPSIS
import remix.myplayer.lyric.LyricLine
import remix.myplayer.lyric.PerWordLyricLine
import remix.myplayer.ui.widget.lyric.PerWordLyricHelper.drawPerWordOverlay

/**
 * 单行歌词。
 *
 * @param horizontalAlignment 文本横向对齐方式，默认居中。文本宽度不超过可用宽度时生效；
 *   文本超宽时仍保持原有行为（普通歌词按 [progressProvider] 横向滚动，逐字歌词以当前进度字居中），
 *   此时对齐方式不生效。
 */
@Composable
fun LyricSingleLine(
  sungColor: Color,
  unSungColor: Color,
  fontSize: TextUnit,
  fontWeight: FontWeight = FontWeight.Bold,
  useShadow: Boolean = true,
  horizontalAlignment: Alignment.Horizontal = Alignment.CenterHorizontally,
  progressProvider: (() -> Double?)?,
  line: LyricLine?
) {
  val textMeasurer = rememberTextMeasurer()
  val content = (line?.content ?: "").ifBlank { ELLIPSIS }
  val baseStyle = remember(fontSize, fontWeight, useShadow) {
    TextStyle(
      fontSize = fontSize,
      fontWeight = fontWeight,
      shadow = if (useShadow) {
        Shadow(
          color = Color.Black,
          offset = Offset(1f, 1f),
          blurRadius = 2f
        )
      } else {
        null
      }
    )
  }
  val isPerWord = line is PerWordLyricLine && line.content.isNotBlank()
  val wordTexts = remember(line) {
    (line as? PerWordLyricLine)?.words?.map { it.content }.orEmpty()
  }

  Layout(
    modifier = Modifier.drawWithCache {
      val layoutSung = textMeasurer.measure(
        text = content,
        style = baseStyle.copy(color = sungColor),
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis
      )
      val layoutUnsung = if (isPerWord && progressProvider != null) {
        textMeasurer.measure(
          text = content,
          style = baseStyle.copy(color = unSungColor),
          maxLines = 1,
          softWrap = false,
          overflow = TextOverflow.Ellipsis
        )
      } else {
        null
      }

      val textWidth = layoutSung.size.width.toFloat()
      val textHeight = layoutSung.size.height.toFloat()
      val dy = ((size.height - textHeight) / 2f).coerceAtLeast(0f)
      val areaW = size.width
      val minDx = areaW - textWidth
      val textLength = content.length
      // 文本可完整放下时的绘制起点，由 horizontalAlignment 决定（默认居中）
      val alignedDx = horizontalAlignment
        .align(layoutSung.size.width, areaW.toInt(), layoutDirection)
        .toFloat()
      val wholePathCache = PerWordLyricHelper.WholePathCache(layoutSung)

      onDrawBehind {
        val progress = progressProvider?.invoke()
        // 外层整体裁剪，防止越界到父容器
        clipRect(left = 0f, top = 0f, right = size.width, bottom = size.height) {
          if (layoutUnsung == null || progress == null) {
            // 普通歌词：按对齐方式摆放，超宽时随进度滚动
            val p = (progress?.toFloat() ?: 0f).coerceIn(0f, 1f)

            val dx = if (areaW >= textWidth) {
              alignedDx
            } else {
              (minDx * p).coerceIn(minDx, 0f)
            }
            drawText(layoutSung, topLeft = Offset(dx, dy))
          } else {
            val p = PerWordLyricHelper.computeEndCharProgress(wordTexts, progress)
            val whole = p.endIndex.coerceIn(0, textLength)

            val cutX = when {
              p.endIndex <= 0 && p.fraction <= 0f -> 0f
              p.endIndex >= textLength && p.fraction <= 0f -> textWidth
              else -> {
                val rect = layoutSung.getBoundingBox(whole.coerceAtMost(textLength - 1))
                rect.left + rect.width * p.fraction
              }
            }

            // 文本超宽时，保持 cut 在视图中间；否则按对齐方式摆放
            val dx = if (textWidth > areaW) {
              (areaW / 2f - cutX).coerceIn(minDx, 0f)
            } else {
              alignedDx
            }

            translate(left = dx, top = dy) {
              drawPerWordOverlay(
                layoutUnsung = layoutUnsung,
                layoutSung = layoutSung,
                contentLength = textLength,
                endIndex = p.endIndex,
                endFraction = p.fraction,
                wholePath = wholePathCache.get(whole)
              )
            }
          }
        }
      }
    }
  ) { _, constraints ->
    // 仅测量不绘制
    val layoutResult = textMeasurer.measure(
      text = content,
      style = baseStyle,
      maxLines = 1,
      softWrap = false,
      overflow = TextOverflow.Ellipsis
    )

    // 占满可用宽度，横向摆放完全交给 horizontalAlignment（与 LyricMultiLine 一致）；
    // 宽度无界（如横向滚动容器）时退化为自适应文字宽度
    val width = if (constraints.hasBoundedWidth) {
      constraints.maxWidth
    } else {
      layoutResult.size.width.coerceAtLeast(constraints.minWidth)
    }
    val height = layoutResult.size.height.coerceIn(constraints.minHeight, constraints.maxHeight)

    layout(width, height) {
    }
  }
}
