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
fun ArtistScreen() {
  val artists by libraryViewModel.artists.collectAsStateWithLifecycle()
  LibraryGroupScreen(
    section = LibrarySection.ARTIST,
    where = MultiSelectState.Where.Artist,
    models = artists,
    title = { it.artist },
    songCount = { it.count },
    detailRoute = { DetailScreenRoute(artist = it) },
    sectionText = SectionIndexer::artistSection
  )
}
