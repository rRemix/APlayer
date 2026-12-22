package remix.myplayer.ui.widget.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.time.Duration.Companion.milliseconds

@Composable
fun rememberSmoothPositionState(
  position: Long,
  duration: Long,
  isPlaying: Boolean,
  speed: Float,
  intervalMs: Long = 0,
  enabled: Boolean = true
): State<Long> {
  val lifecycleOwner = LocalLifecycleOwner.current
  val anchor = remember { SmoothAnchor(position) }
  // 上次按间隔发布的时间（0 表示需要立即同步）
  val lastEmitNs = remember { mutableLongStateOf(0L) }
  // 平滑后的进度
  val smoothPosition = remember { mutableLongStateOf(position) }
  val latestPosition = rememberUpdatedState(position)
  val latestPlaying = rememberUpdatedState(isPlaying)
  val latestEnabled = rememberUpdatedState(enabled)

  fun sync(pos: Long, nowNs: Long, emitNs: Long = nowNs) {
    anchor.position = pos
    anchor.timeNs = nowNs
    smoothPosition.longValue = pos
    lastEmitNs.longValue = emitNs
  }

  // 收到真实进度时重置基准
  LaunchedEffect(position, isPlaying, speed, intervalMs, enabled) {
    if (!enabled) {
      lastEmitNs.longValue = 0L
      return@LaunchedEffect
    }
    if (!isPlaying) {
      sync(position, System.nanoTime(), emitNs = 0L)
      return@LaunchedEffect
    }
    if (intervalMs == 0L) {
      sync(position, withFrameNanos { it })
    } else {
      val now = System.nanoTime()
      anchor.position = position
      anchor.timeNs = now
      val jumped = position < smoothPosition.longValue ||
        (position - smoothPosition.longValue) > maxOf(intervalMs * 2L, 300L)
      if (lastEmitNs.longValue == 0L || jumped) {
        smoothPosition.longValue = position
        lastEmitNs.longValue = now
      }
    }
  }

  // 逐帧或按固定间隔外推平滑进度；不可见、暂停或退后台时不唤醒
  LaunchedEffect(isPlaying, speed, duration, intervalMs, enabled, lifecycleOwner) {
    if (!enabled) return@LaunchedEffect
    if (!isPlaying) {
      smoothPosition.longValue = latestPosition.value
      lastEmitNs.longValue = 0L
      return@LaunchedEffect
    }

    lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
      val startNow = if (intervalMs == 0L) withFrameNanos { it } else System.nanoTime()
      sync(latestPosition.value, startNow)

      while (isActive) {
        val nowNs = if (intervalMs > 0L) {
          delay(intervalMs.milliseconds)
          System.nanoTime()
        } else {
          withFrameNanos { it }
        }

        val elapsedMs = ((nowNs - anchor.timeNs) / 1_000_000L).coerceAtLeast(0L)
        val estimated = anchor.position + (elapsedMs * speed).toLong()
        smoothPosition.longValue = if (duration > 0L) {
          estimated.coerceIn(0L, duration)
        } else {
          maxOf(0L, estimated)
        }
        lastEmitNs.longValue = nowNs
      }
    }
  }

  return remember {
    derivedStateOf {
      if (latestEnabled.value && (!latestPlaying.value || lastEmitNs.longValue == 0L)) {
        latestPosition.value
      } else {
        smoothPosition.longValue
      }
    }
  }
}

private class SmoothAnchor(
  var position: Long,
  var timeNs: Long = System.nanoTime()
)
