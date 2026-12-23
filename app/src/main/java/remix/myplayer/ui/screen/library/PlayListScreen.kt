package remix.myplayer.ui.screen.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import remix.myplayer.data.prefs.LibrarySection
import remix.myplayer.helper.SectionIndexer
import remix.myplayer.ui.nav.DetailScreenRoute
import remix.myplayer.viewmodel.MultiSelectState
import remix.myplayer.viewmodel.libraryViewModel

@Composable
fun PlayListScreen() {
  val playLists by libraryViewModel.playLists.collectAsStateWithLifecycle()
  LibraryGroupScreen(
    section = LibrarySection.PLAYLIST,
    where = MultiSelectState.Where.PlayList,
    models = playLists,
    title = { it.name },
    songCount = { it.songIdentities.size },
    detailRoute = { DetailScreenRoute(playList = it, openFromLibrary = true) },
    sectionText = SectionIndexer::playlistSection
  )
}
