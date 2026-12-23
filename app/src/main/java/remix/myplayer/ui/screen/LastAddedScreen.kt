package remix.myplayer.ui.screen

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import remix.myplayer.R
import remix.myplayer.repo.SongQuery
import remix.myplayer.service.Command
import remix.myplayer.service.MusicService
import remix.myplayer.service.MusicServiceRemote.setPlayQueue
import remix.myplayer.ui.theme.LocalTheme
import remix.myplayer.ui.widget.app.MultiSelectBar
import remix.myplayer.ui.widget.common.CommonAppBar
import remix.myplayer.ui.widget.common.defaultAppBarActions
import remix.myplayer.ui.widget.library.SongListHeader
import remix.myplayer.ui.widget.library.list.ListItem
import remix.myplayer.util.MusicUtil
import remix.myplayer.viewmodel.MultiSelectState
import remix.myplayer.viewmodel.libraryViewModel
import remix.myplayer.viewmodel.mainViewModel
import remix.myplayer.viewmodel.playbackViewModel
import remix.myplayer.viewmodel.settingViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LastAddedScreen() {
  val libraryVM = libraryViewModel
  val mainVM = mainViewModel

  val settings by settingViewModel.settingsState.collectAsStateWithLifecycle()
  val playbackState by playbackViewModel.playbackUiState.collectAsStateWithLifecycle()
  val multiSelectState by mainVM.multiSelectState.collectAsStateWithLifecycle()
  val listState = rememberLazyListState()
  val recentSongs = remember(libraryVM) {
    libraryVM.observeSongs(SongQuery(
      addedAfter = System.currentTimeMillis() - 7 * 24 * 3600 * 1000L
    ))
  }
  val songs by recentSongs.collectAsStateWithLifecycle(emptyList())
  val context = LocalContext.current

  val showMultiSelect = multiSelectState.isShowInLastAdded()
  val popupEnabled = !showMultiSelect

  BackHandler(showMultiSelect) {
    mainVM.closeMultiSelect()
  }

  Scaffold(
    contentWindowInsets = WindowInsets.systemBars,
    topBar = {
      AnimatedContent(
        targetState = showMultiSelect,
        transitionSpec = {
          if (targetState) {
            slideInVertically() togetherWith slideOutVertically { height -> height / 2 }
          } else {
            slideInVertically { height -> height } togetherWith slideOutVertically()
          }
        }
      ) { isMultiSelect ->
        if (!isMultiSelect) {
          CommonAppBar(title = stringResource(R.string.recently), actions = defaultAppBarActions)
        } else {
          MultiSelectBar(
            state = multiSelectState,
            scrollBehavior = null,
            onSelectAll = {
              mainVM.updateMultiSelectModelsAll(songs)
            }
          )
        }
      }
    },
    containerColor = LocalTheme.current.mainBackground,
  ) { contentPadding ->

    Column(modifier = Modifier.padding(contentPadding)) {
      val selectedIds by remember {
        derivedStateOf {
          multiSelectState.selectedModels(MultiSelectState.Where.LastAdded)
        }
      }

      if (songs.isNotEmpty()) {
        SongListHeader(songs)
      }

      LazyColumn(state = listState, modifier = Modifier.weight(1f)) {
        itemsIndexed(songs, key = { _, song ->
          song.songIdentity
        }) { pos, song ->
          val selected = selectedIds.contains(song.getKey())
          val isPlayingSong = playbackState.song.songIdentity == song.songIdentity

          ListItem(
            modifier = Modifier.height(64.dp),
            model = song,
            text1 = song.showName(settings.common.showDisplayName),
            text2 = "${song.artist} · ${song.album}",
            selected = selected,
            playing = isPlayingSong,
            popupEnabled = popupEnabled,
            onClick = {
              if (songs.isEmpty()) {
                return@ListItem
              }

              if (multiSelectState.where == MultiSelectState.Where.LastAdded) {
                mainVM.updateMultiSelectModel(song)
                return@ListItem
              }

              setPlayQueue(
                songs, MusicUtil.makeCmdIntent(Command.PLAY_AT)
                  .putExtra(MusicService.EXTRA_POSITION, pos)
              )
            },
            onLongClick = {
              mainVM.showMultiSelect(context, MultiSelectState.Where.LastAdded, song)
            })
        }
      }
    }
  }

}
