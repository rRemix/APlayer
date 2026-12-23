package remix.myplayer.ui.widget.library.list

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import remix.myplayer.data.model.audio.APlayerModel
import remix.myplayer.data.model.audio.Song
import remix.myplayer.ui.theme.LocalTheme
import remix.myplayer.ui.theme.highLightText
import remix.myplayer.ui.widget.common.TextPrimary
import remix.myplayer.ui.widget.common.TextSecondary
import remix.myplayer.ui.widget.library.CoverImage
import remix.myplayer.ui.widget.popup.LibraryItemPopupButton
import remix.myplayer.ui.widget.popup.SongPopupButton

@Composable
fun GridItem(
  model: APlayerModel,
  text1: String,
  text2: String,
  columns: Int,
  selected: Boolean,
  modifier: Modifier = Modifier,
  playing: Boolean = false,
  popupEnabled: Boolean = true,
  trailingText: String? = null,
  onClick: () -> Unit,
  onLongClick: () -> Unit
) {
  val theme = LocalTheme.current
  Column(
    modifier = modifier
      .padding(start = 3.dp, top = 4.dp, end = 3.dp, bottom = 4.dp)
      .fillMaxWidth()
      .combinedClickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = ripple(color = theme.ripple),
        onClick = onClick,
        onLongClick = onLongClick
      )
      .background(if (selected) theme.select else theme.mainBackground)
  ) {
    Box {
      CoverImage(
        modifier = Modifier
          .fillMaxWidth()
          .aspectRatio(1f)
          .clip(RoundedCornerShape(2.dp)),
        model = model,
        circle = false
      )
      if (playing) {
        Box(
          Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .height(4.dp)
            .background(theme.highLightText())
        )
      }
    }

    val compact = columns >= 3
    val titleSize = when {
      columns >= 4 -> 11
      columns == 3 -> 13
      else -> 14
    }
    val subtitleSize = when {
      columns >= 4 -> 10
      columns == 3 -> 11
      else -> 12
    }
    Row(
      modifier = Modifier.height(if (compact) 50.dp else 58.dp),
      verticalAlignment = Alignment.CenterVertically
    ) {
      Column(
        modifier = Modifier
          .weight(1f)
          .fillMaxHeight()
          .padding(start = if (compact) 4.dp else 10.dp, end = if (compact) 4.dp else 0.dp),
        verticalArrangement = Arrangement.Center
      ) {
        TextPrimary(
          text = text1,
          color = if (playing) theme.highLightText() else theme.textPrimary,
          fontSize = titleSize.sp
        )
        if (trailingText != null) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            TextSecondary(
              text2,
              modifier = Modifier.weight(1f, fill = false),
              fontSize = subtitleSize.sp
            )
            TextSecondary(
              " · $trailingText",
              fontSize = subtitleSize.sp
            )
          }
        } else {
          TextSecondary(text2, fontSize = subtitleSize.sp)
        }
      }

      // 3、4 列时隐藏更多按钮
      if (!compact) {
        GridPopupButton(model = model, enabled = popupEnabled, modifier = Modifier.size(48.dp))
      }
    }
  }
}

@Composable
private fun GridPopupButton(model: APlayerModel, enabled: Boolean, modifier: Modifier = Modifier) {
  if (model is Song) {
    SongPopupButton(modifier = modifier, song = model, parent = model, enabled = enabled)
  } else {
    LibraryItemPopupButton(modifier = modifier, model = model, enabled = enabled)
  }
}
