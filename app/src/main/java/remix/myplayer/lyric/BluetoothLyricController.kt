package remix.myplayer.lyric

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import androidx.annotation.UiThread
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import remix.myplayer.data.prefs.LyricPrefs
import remix.myplayer.service.MusicServiceRemote
import remix.myplayer.service.playback.MusicStateSource
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BluetoothLyricController @Inject constructor(
  @param:ApplicationContext
  private val context: Context,
  private val lyricPrefs: LyricPrefs
) {

  private val audioManager by lazy {
    context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
  }
  private val _shouldSend = MutableStateFlow(false)
  val shouldSend: Boolean
    get() = _shouldSend.value

  private var deviceCallback: AudioDeviceCallback? = null
  private var onNeedProgressRefresh: (() -> Unit)? = null
  private var started = false

  var isEnabled: Boolean
    get() = lyricPrefs.bluetoothLyricEnabled
    @UiThread set(value) {
      if (lyricPrefs.bluetoothLyricEnabled == value) {
        return
      }
      lyricPrefs.bluetoothLyricEnabled = value
      updateDeviceMonitoring()
    }

  fun activeLyric(currentLine: LyricLine?, isPlaying: Boolean): String? {
    return if (shouldSend && isPlaying) {
      currentLine.toBluetoothLyricText()
    } else {
      null
    }
  }

  @OptIn(FlowPreview::class)
  fun start(
    scope: CoroutineScope,
    currentNextLyricsLine: StateFlow<CurrentNextLyricsLine>,
    wholeLyric: StateFlow<String?>,
    onNeedProgressRefresh: () -> Unit
  ) {
    if (started) return
    started = true
    this.onNeedProgressRefresh = onNeedProgressRefresh

    scope.launch {
      updateDeviceMonitoring()
    }

    // 监听车载蓝牙歌词开关/连接状态、播放状态与当前歌词行变化，驱动 MediaSession 刷新
    combine(
      _shouldSend,
      MusicStateSource.playbackUiState.map { it.isPlaying }.distinctUntilChanged(),
      currentNextLyricsLine.map { it.currentLine.toBluetoothLyricText() }.distinctUntilChanged()
    ) { shouldSend, playing, lyric ->
      if (shouldSend && playing) lyric else null
    }
      .distinctUntilChanged()
      // 回退原歌名（null）立即生效；歌词切行防抖 100ms，避免拖动进度条时高频刷 MediaSession
      .debounce { lyric -> if (lyric == null) 0L else BLUETOOTH_LYRIC_DEBOUNCE_MS }
      // 防抖期间切走又切回同一句时不再重复刷新
      .distinctUntilChanged()
      // 跳过冷启动初始值，避免无意义刷新
      .drop(1)
      .onEach {
        MusicServiceRemote.service?.updateBluetoothLyric()
      }
      .launchIn(scope)

    // 整首歌词加载或偏移调整后刷新一次 MediaSession，供 Carlink / UCar 读取 LYRICS_WHOLE
    wholeLyric
      .drop(1)
      .onEach {
        MusicServiceRemote.service?.updateBluetoothLyric()
      }
      .launchIn(scope)
  }

  @UiThread
  private fun updateDeviceMonitoring() {
    if (!isEnabled) {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        deviceCallback?.let { audioManager.unregisterAudioDeviceCallback(it) }
        deviceCallback = null
      }
      updateBluetoothAudioConnected(false)
      return
    }
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
      updateBluetoothAudioConnected(true)
      return
    }
    refreshBluetoothAudioConnected()
    if (deviceCallback == null) {
      val callback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
          refreshBluetoothAudioConnected()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
          refreshBluetoothAudioConnected()
        }
      }
      deviceCallback = callback
      audioManager.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
    }
  }

  @RequiresApi(Build.VERSION_CODES.M)
  @UiThread
  private fun refreshBluetoothAudioConnected() {
    val connected = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
      .any { isBluetoothAudioOutputType(it.type) }
    updateBluetoothAudioConnected(connected)
  }

  @UiThread
  private fun updateBluetoothAudioConnected(connected: Boolean) {
    val shouldSend = isEnabled && connected
    if (_shouldSend.value != shouldSend) {
      _shouldSend.value = shouldSend
      if (shouldSend) {
        onNeedProgressRefresh?.invoke()
      }
      MusicServiceRemote.service?.onBluetoothLyricSettingChanged()
    }
  }

  private companion object {
    private const val BLUETOOTH_LYRIC_DEBOUNCE_MS = 100L
  }
}

private const val MAX_WHOLE_LRC_LENGTH = 64 * 1024

internal fun formatWholeLrc(
  lyrics: List<LyricLine>?,
  offset: Long = 0L,
  maxLength: Int = MAX_WHOLE_LRC_LENGTH
): String? {
  if (lyrics.isNullOrEmpty() || maxLength <= 0) return null
  val sb = StringBuilder()
  for (line in lyrics) {
    val text = line.content
      .replace('\r', ' ')
      .replace('\n', ' ')
      .trim()
      .takeIf { it.isNotEmpty() }
      ?: continue
    val timeMs = (line.time - offset).coerceAtLeast(0L)
    val minutes = TimeUnit.MILLISECONDS.toMinutes(timeMs)
    val seconds = TimeUnit.MILLISECONDS.toSeconds(timeMs) - TimeUnit.MINUTES.toSeconds(minutes)
    val centis = (timeMs % 1000) / 10
    val formattedLine = String.format(Locale.US, "[%02d:%02d.%02d]%s", minutes, seconds, centis, text)
    val needed = if (sb.isEmpty()) formattedLine.length else formattedLine.length + 1
    if (sb.length + needed > maxLength) {
      break
    }
    if (sb.isNotEmpty()) {
      sb.append('\n')
    }
    sb.append(formattedLine)
  }
  return sb.takeIf { it.isNotEmpty() }?.toString()
}

private fun LyricLine?.toBluetoothLyricText(): String? {
  if (this == null || this === LyricLine.LYRICS_LINE_NO_LRC || this === LyricLine.LYRICS_LINE_SEARCHING) {
    return null
  }
  return content.takeIf { it.isNotBlank() }
}

internal fun isBluetoothAudioOutputType(type: Int): Boolean {
  if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return false
  return type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
    type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
      (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER)) ||
    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
      type == AudioDeviceInfo.TYPE_BLE_BROADCAST)
}
