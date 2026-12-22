package remix.myplayer.ui.screen.playing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.toColorInt
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.palette.graphics.Palette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import remix.myplayer.ui.theme.LocalTheme
import remix.myplayer.ui.widget.app.ProgressAware
import remix.myplayer.ui.widget.common.LineSlider
import remix.myplayer.ui.widget.common.defaultLineSliderProperties
import remix.myplayer.util.Util
import remix.myplayer.util.ext.clickableWithoutRipple
import remix.myplayer.viewmodel.playbackViewModel
import kotlin.math.roundToLong

@Composable
internal fun PlayingSeekbarWithText(
  swatch: Palette.Swatch
) {
  val playbackVM = playbackViewModel
  val scope = rememberCoroutineScope()
  // 右侧时间默认显示剩余时间，点击切换为总时长
  var showRemaining by rememberSaveable { mutableStateOf(true) }

  ProgressAware(interval = 200L) { progress, duration ->
    val seekBarUiState by playbackVM.seekBarUiState.collectAsStateWithLifecycle()

    val elapsed = seekBarUiState.uiProgress ?: progress
    val elapsedSec = elapsed / 1000L
    val durationSec = duration / 1000L
    val remainingSec = (duration - elapsed).coerceAtLeast(0L) / 1000L
    val hasDuration = duration > 0L
    val time = remember(elapsedSec, durationSec, remainingSec, hasDuration) {
      if (!hasDuration) {
        Time("00:00", "00:00", "00:00")
      } else {
        Time(
          Util.getTime(elapsedSec * 1000L),
          Util.getTime(remainingSec * 1000L),
          Util.getTime(durationSec * 1000L)
        )
      }
    }

    val playingTrackBackgroundColor = playingTrackBackgroundColor
    val baseProperties = defaultLineSliderProperties
    val sliderProperties = remember(swatch.rgb) {
      baseProperties.copy(
        trackBackgroundColor = playingTrackBackgroundColor,
        trackProgressColor = Color(swatch.rgb),
        trackHeight = 2.dp,
        thumbColor = Color(swatch.rgb),
        thumbWidth = 2.dp,
        thumbHeight = 6.dp,
        thumbShape = RectangleShape
      )
    }

    val textColor = remember {
      Color("#6b6b6b".toColorInt())
    }

    val tabularStyle = remember {
      TextStyle(
        fontSize = 12.sp,
        fontFeatureSettings = "tnum"
      )
    }

    Row(
      horizontalArrangement = Arrangement.spacedBy(20.dp),
      verticalAlignment = Alignment.CenterVertically,
      modifier = Modifier.padding(horizontal = 20.dp)
    ) {

      Text(
        text = time.elapsed,
        style = tabularStyle,
        maxLines = 1,
        color = textColor
      )

      LineSlider(
        value = if (seekBarUiState.interacting && seekBarUiState.uiProgress != null) {
          seekBarUiState.uiProgress!!.toFloat()
        } else {
          progress.toFloat()
        },
        onValueChange = { v ->
          playbackVM.setSeekbarUiState(v.roundToLong(), true)
        },
        onValueChangeFinished = {
          playbackVM.setProgress(playbackVM.seekBarUiState.value.uiProgress ?: progress)
          scope.launch {
            delay(400)
            playbackVM.setSeekbarUiState(null, false)
          }
        },
        valueRange = 0f..duration.toFloat(),
        modifier = Modifier
          .height(12.dp)
          .weight(1f),
        properties = sliderProperties,
        animateValue = false
      )

      Text(
        text = if (showRemaining) time.remaining else time.total,
        style = tabularStyle,
        maxLines = 1,
        color = textColor,
        modifier = Modifier
          .clickableWithoutRipple {
            showRemaining = !showRemaining
          }
      )
    }
  }
}

internal val playingTrackBackgroundColor: Color
  @Composable
  get() = Color(
    if (LocalTheme.current.isLight) {
      "#efeeed"
    } else {
      "#343438"
    }.toColorInt()
  )

private data class Time(val elapsed: String, val remaining: String, val total: String)
