package remix.myplayer.ui.widget.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.StateFlow
import remix.myplayer.service.playback.MusicStateSource

/**
 * 感知进度变化
 */

@Composable
fun ProgressAware(
  interval: Long = 0,
  enabled: Boolean = true,
  content: @Composable (Long, Long) -> Unit
) {
  ProgressStateAware(interval = interval, enabled = enabled) { progressProvider, duration ->
    content(progressProvider(), duration)
  }
}

/**
 * 以读取 lambda 的形式提供平滑进度，方便将高频状态读取下推到 derivedStateOf 或绘制阶段。
 */
@Composable
fun ProgressStateAware(
  interval: Long = 0,
  enabled: Boolean = true,
  content: @Composable (() -> Long, Long) -> Unit
) {
  val playbackState by MusicStateSource.playbackUiState.collectAsStateWithLifecycle()
  val progressState = MusicStateSource.progressState.collectValueWhen(enabled)

  val smoothPositionState = rememberSmoothPositionState(
    position = progressState.position,
    duration = progressState.duration,
    isPlaying = playbackState.isPlaying,
    speed = playbackState.speed,
    intervalMs = interval,
    enabled = enabled
  )
  val progressProvider = remember(smoothPositionState) { { smoothPositionState.value } }

  if (playbackState.song.valid()) {
    content(progressProvider, progressState.duration)
  }
}

@Composable
internal fun <T> StateFlow<T>.collectValueWhen(enabled: Boolean): T =
  if (enabled) collectAsStateWithLifecycle().value else remember(this) { value }
