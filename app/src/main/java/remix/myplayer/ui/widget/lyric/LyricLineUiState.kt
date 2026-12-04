package remix.myplayer.ui.widget.lyric

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import remix.myplayer.lyric.LyricLine
import remix.myplayer.lyric.LyricManager
import remix.myplayer.service.playback.MusicStateSource
import remix.myplayer.ui.widget.app.rememberSmoothPosition

/**
 * 当前歌词行的展示状态。
 *
 * [progress] 为逐帧平滑后的已唱进度，可直接传给 [LyricSingleLine] / [LyricMultiLine]；
 * 非高亮行不需要进度时传 null。
 */
@Immutable
data class LyricLineUiState(
  val line: LyricLine? = null,
  val nextLine: LyricLine? = null,
  val progress: Double? = null
) {
  /** 第二行文本：优先当前行翻译，其次下一行原文 */
  val secondText: String
    get() = line?.translation?.takeIf { it.isNotBlank() } ?: nextLine?.content.orEmpty()

  /** [secondText] 是否来自翻译，用于决定第二行的配色 */
  val isTranslation: Boolean
    get() = !line?.translation.isNullOrBlank()
}

/**
 * 订阅当前歌词行与平滑播放位置，返回可直接消费的状态。
 *
 * 把「当前行 + 下一行 + offset 修正 + 逐帧平滑」这套拼装收口在一处，
 * 各歌词 UI 不必再各自计算 `position + offset` / `duration + offset`。
 */
@Composable
fun rememberLyricLineState(lyricManager: LyricManager): LyricLineUiState {
  val currentLyric by lyricManager.currentNextLyricsLine.collectAsStateWithLifecycle()
  val playbackState by MusicStateSource.playbackUiState.collectAsStateWithLifecycle()
  val progressState by MusicStateSource.progressState.collectAsStateWithLifecycle()

  val smoothPosition = rememberSmoothPosition(
    position = progressState.position,
    duration = progressState.duration,
    isPlaying = playbackState.isPlaying,
    speed = playbackState.speed
  )

  val line = currentLyric.currentLine
  val nextLine = currentLyric.nextLine
  // offset 是歌词时间轴相对播放进度的修正量，需要同时作用在起点和终点上
  val offset = lyricManager.offset
  return LyricLineUiState(
    line = line,
    nextLine = nextLine,
    progress = line?.let {
      LyricManager.computeLineProgress(
        line = it,
        time = smoothPosition + offset,
        endTime = nextLine?.time ?: (progressState.duration + offset)
      )
    }
  )
}
