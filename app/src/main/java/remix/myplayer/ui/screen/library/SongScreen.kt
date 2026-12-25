package remix.myplayer.ui.screen.library

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.SharedFlow
import remix.myplayer.data.prefs.LibrarySection
import remix.myplayer.helper.SectionIndexer
import remix.myplayer.service.Command
import remix.myplayer.service.MusicService
import remix.myplayer.service.MusicServiceRemote.setPlayQueue
import remix.myplayer.ui.nav.LocalNavController
import remix.myplayer.ui.nav.openPlayingScreen
import remix.myplayer.ui.widget.library.SongListHeader
import remix.myplayer.ui.widget.library.list.GridItem
import remix.myplayer.ui.widget.library.list.ListItem
import remix.myplayer.util.MusicUtil
import remix.myplayer.viewmodel.MultiSelectState
import remix.myplayer.viewmodel.libraryViewModel
import remix.myplayer.viewmodel.mainViewModel
import remix.myplayer.viewmodel.playbackViewModel
import remix.myplayer.viewmodel.settingViewModel

@Composable
fun SongScreen(scrollToCurrentEvent: SharedFlow<Unit>? = null) {
  val libraryVM = libraryViewModel
  val mainVM = mainViewModel

  val playbackState by playbackViewModel.playbackUiState.collectAsStateWithLifecycle()
  val multiSelectState by mainVM.multiSelectState.collectAsStateWithLifecycle()
  val settings by settingViewModel.settingsState.collectAsStateWithLifecycle()
  val gridState = rememberLazyGridState()
  val songs by libraryVM.songs.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val nav = LocalNavController.current
  val popupEnabled = !multiSelectState.isShowInLibrary()

  LaunchedEffect(scrollToCurrentEvent) {
    scrollToCurrentEvent?.collect {
      val index = libraryVM.songs.value.indexOfFirst { it.songIdentity == playbackState.song.songIdentity }
      if (index != -1) {
        gridState.scrollToItem(index)
      }
    }
  }

  val selectedIds = remember(multiSelectState) {
    multiSelectState.selectedModels(MultiSelectState.Where.Song)
  }

  LibraryGrid(
    columns = settings.library.columns.getValue(LibrarySection.SONG),
    state = gridState,
    sectionText = { index ->
      SectionIndexer.songSection(songs.getOrNull(index), settings.library.songSortOrder)
    },
    header = { SongListHeader(songs, followLibrary = true) }
  ) { columns ->
    itemsIndexed(songs, key = { _, song -> song.getKey() }) { pos, song ->
      val selected = song.getKey() in selectedIds
      val isPlayingSong = playbackState.song.songIdentity == song.songIdentity
      val onClick: () -> Unit = {
        when {
          multiSelectState.where == MultiSelectState.Where.Song -> mainVM.updateMultiSelectModel(song)
          playbackState.isPlaying && isPlayingSong -> nav.openPlayingScreen()
          songs.isNotEmpty() -> setPlayQueue(
            songs, MusicUtil.makeCmdIntent(Command.PLAY_AT)
              .putExtra(MusicService.EXTRA_POSITION, pos)
              .putExtra(MusicService.EXTRA_FOLLOW_LIBRARY, true)
          )
        }
      }
      val onLongClick = {
        mainVM.showMultiSelect(context, MultiSelectState.Where.Song, song)
      }

      val title = song.showName(settings.common.showDisplayName)
      val subtitle = if (columns >= 3) song.artist else "${song.artist} · ${song.album}"
      if (columns == 1) {
        ListItem(
          modifier = Modifier.height(64.dp),
          model = song,
          text1 = title,
          text2 = subtitle,
          selected = selected,
          playing = isPlayingSong,
          popupEnabled = popupEnabled,
          onClick = onClick,
          onLongClick = onLongClick
        )
      } else {
        GridItem(
          model = song,
          text1 = title,
          text2 = subtitle,
          columns = columns,
          selected = selected,
          playing = isPlayingSong,
          popupEnabled = popupEnabled,
          onClick = onClick,
          onLongClick = onLongClick
        )
      }
    }
  }
}
