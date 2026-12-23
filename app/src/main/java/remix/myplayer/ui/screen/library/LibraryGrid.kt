package remix.myplayer.ui.screen.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import remix.myplayer.R
import remix.myplayer.data.model.audio.APlayerModel
import remix.myplayer.data.prefs.LibrarySection
import remix.myplayer.ui.nav.DetailScreenRoute
import remix.myplayer.ui.nav.LocalNavController
import remix.myplayer.ui.theme.LocalTheme
import remix.myplayer.ui.widget.library.list.GridItem
import remix.myplayer.ui.widget.library.list.ListItem
import remix.myplayer.util.ext.verticalScrollbar
import remix.myplayer.viewmodel.MultiSelectState
import remix.myplayer.viewmodel.mainViewModel
import remix.myplayer.viewmodel.settingViewModel

@Composable
internal fun LibraryGrid(
  columns: Int,
  modifier: Modifier = Modifier,
  state: LazyGridState = rememberLazyGridState(),
  sectionText: ((index: Int) -> String)? = null,
  header: @Composable () -> Unit = {},
  content: LazyGridScope.(columns: Int) -> Unit
) {
  Column(modifier.background(LocalTheme.current.libraryBackground)) {
    header()
    LazyVerticalGrid(
      columns = GridCells.Fixed(columns),
      state = state,
      modifier = Modifier.weight(1f).verticalScrollbar(state, columns, sectionText = sectionText)
    ) {
      content(columns)
    }
  }
}

@Composable
internal fun <T : APlayerModel> LibraryGroupScreen(
  section: LibrarySection,
  where: MultiSelectState.Where,
  models: List<T>,
  title: (T) -> String,
  songCount: (T) -> Int,
  detailRoute: (T) -> DetailScreenRoute,
  subtitle: ((T) -> String?)? = null,
  sectionText: ((T?, String?) -> String)? = null
) {
  val settings by settingViewModel.settingsState.collectAsStateWithLifecycle()
  val mainVM = mainViewModel
  val selection by mainVM.multiSelectState.collectAsStateWithLifecycle()
  val selectedIds = remember(selection, where) { selection.selectedModels(where) }
  val popupEnabled = !selection.isShowInLibrary()
  val context = LocalContext.current
  val nav = LocalNavController.current

  val sortOrder = when (section) {
    LibrarySection.SONG -> settings.library.songSortOrder
    LibrarySection.ALBUM -> settings.library.albumSortOrder
    LibrarySection.ARTIST -> settings.library.artistSortOrder
    LibrarySection.GENRE -> settings.library.genreSortOrder
    LibrarySection.PLAYLIST -> settings.library.playlistSortOrder
  }

  LibraryGrid(
    columns = settings.library.columns.getValue(section),
    sectionText = sectionText?.let { provider ->
      { index -> provider(models.getOrNull(index), sortOrder) }
    }
  ) { columns ->
    items(models, key = { it.getKey() }) { model ->
      val count = songCount(model)
      val countText = pluralStringResource(R.plurals.song_num, count, count)
      val subtitleText = subtitle?.invoke(model)?.takeIf { it.isNotBlank() }
      val selected = model.getKey() in selectedIds
      val onClick: () -> Unit = {
        if (selection.where == where) {
          mainVM.updateMultiSelectModel(model)
        } else {
          nav.navigate(detailRoute(model))
        }
      }
      val onLongClick = { mainVM.showMultiSelect(context, where, model) }

      if (columns == 1) {
        ListItem(
          modifier = Modifier.height(64.dp),
          model = model,
          text1 = title(model),
          text2 = if (subtitleText == null) countText else "$subtitleText · $countText",
          selected = selected,
          popupEnabled = popupEnabled,
          onClick = onClick,
          onLongClick = onLongClick
        )
      } else {
        GridItem(
          model = model,
          text1 = title(model),
          text2 = subtitleText ?: countText,
          trailingText = if (subtitleText != null) countText else null,
          columns = columns,
          selected = selected,
          popupEnabled = popupEnabled,
          onClick = onClick,
          onLongClick = onLongClick
        )
      }
    }
  }
}
