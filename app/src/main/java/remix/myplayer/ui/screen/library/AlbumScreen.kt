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
fun AlbumScreen() {
  val albums by libraryViewModel.albums.collectAsStateWithLifecycle()
  LibraryGroupScreen(
    section = LibrarySection.ALBUM,
    where = MultiSelectState.Where.Album,
    models = albums,
    title = { it.album },
    subtitle = { it.artist },
    songCount = { it.count },
    detailRoute = { DetailScreenRoute(album = it) },
    sectionText = SectionIndexer::albumSection
  )
}
