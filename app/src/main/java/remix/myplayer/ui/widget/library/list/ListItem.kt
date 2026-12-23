package remix.myplayer.ui.widget.library.list

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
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
fun ListItem(
  model: APlayerModel,
  text1: String,
  text2: String,
  selected: Boolean,
  modifier: Modifier = Modifier,
  playing: Boolean = false,
  popupEnabled: Boolean = true,
  modelParent: APlayerModel = model,
  playCount: Int? = null,
  onClick: () -> Unit,
  onLongClick: () -> Unit
) {
  val theme = LocalTheme.current
  val isSong = model is Song
  val coverSpacing = if (isSong) 16.dp else 8.dp
  Box(
    modifier = modifier
      .fillMaxWidth()
      .combinedClickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = ripple(color = theme.ripple),
        onClick = onClick,
        onLongClick = onLongClick
      )
      .background(if (selected) theme.select else theme.mainBackground),
    contentAlignment = Alignment.CenterStart
  ) {
    if (playing) {
      Spacer(
        modifier = Modifier
          .matchParentSize()
          .wrapContentWidth(Alignment.Start)
          .width(4.dp)
          .padding(vertical = 8.dp)
          .background(theme.highLightText())
      )
    }

    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically
    ) {
      if (playCount != null) {
        TextPrimary(
          text = if (playCount > 999) "999+" else playCount.toString(),
          textAlign = TextAlign.Center,
          modifier = Modifier
            .width(40.dp)
            .padding(horizontal = 4.dp)
        )
      } else {
        Spacer(modifier = Modifier.width(coverSpacing))
      }

      CoverImage(
        model = model,
        modifier = Modifier.size(42.dp),
        circle = isSong
      )

      Column(
        modifier = Modifier
          .weight(1f)
          .padding(start = coverSpacing, end = 8.dp)
      ) {
        TextPrimary(text = text1)
        Spacer(modifier = Modifier.height(4.dp))
        TextSecondary(text2)
      }

      if (model is Song) {
        SongPopupButton(song = model, parent = modelParent, enabled = popupEnabled)
      } else {
        LibraryItemPopupButton(model = model, enabled = popupEnabled)
      }
    }
  }
}
