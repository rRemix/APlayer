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
fun GenreScreen() {
  val genres by libraryViewModel.genres.collectAsStateWithLifecycle()
  LibraryGroupScreen(
    section = LibrarySection.GENRE,
    where = MultiSelectState.Where.Genre,
    models = genres,
    title = { it.genre },
    songCount = { it.count },
    detailRoute = { DetailScreenRoute(genre = it) },
    sectionText = SectionIndexer::genreSection
  )
}
