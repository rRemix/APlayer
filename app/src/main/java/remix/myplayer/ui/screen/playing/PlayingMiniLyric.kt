package remix.myplayer.ui.screen.playing

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.palette.graphics.Palette
import kotlinx.coroutines.launch
import remix.myplayer.ui.theme.LocalTheme
import remix.myplayer.ui.widget.lyric.LyricSingleLine
import remix.myplayer.ui.widget.lyric.rememberLyricLineState
import remix.myplayer.util.ext.clickableWithoutRipple
import remix.myplayer.viewmodel.settingViewModel

@Composable
internal fun PlayingMiniLyric(
  modifier: Modifier = Modifier,
  pagerState: PagerState,
  swatch: Palette.Swatch,
  active: Boolean = true
) {
  val scope = rememberCoroutineScope()
  val theme = LocalTheme.current
  val titleColor = if (theme.isLight) Color(swatch.titleTextColor) else theme.textPrimary
  val lyric = rememberLyricLineState(settingViewModel.lyricManager, enabled = active)

  Box(
    modifier = modifier
      .clickableWithoutRipple {
        scope.launch {
          pagerState.animateScrollToPage(1)
        }
      }
  ) {
    LyricSingleLine(
      sungColor = titleColor,
      unSungColor = titleColor.copy(alpha = 0.45f),
      fontSize = 14.sp,
      fontWeight = FontWeight.Medium,
      useShadow = false,
      horizontalAlignment = Alignment.Start,
      progressProvider = lyric.progressProvider,
      line = lyric.line
    )
  }
}
