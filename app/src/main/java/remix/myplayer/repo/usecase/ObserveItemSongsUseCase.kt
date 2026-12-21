package remix.myplayer.repo.usecase

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import remix.myplayer.data.model.audio.APlayerModel
import remix.myplayer.data.model.audio.Genre
import remix.myplayer.data.model.audio.PlayList
import remix.myplayer.data.model.audio.Song
import remix.myplayer.data.prefs.SettingPrefs
import remix.myplayer.data.prefs.observeSongSortOrderFor
import remix.myplayer.helper.ItemsSorter
import remix.myplayer.repo.GenreRepository
import remix.myplayer.repo.PlayListRepository
import remix.myplayer.repo.SongRepository
import javax.inject.Inject

/** Observe current item contents; playlists follow their saved row, including deletion. */
class ObserveItemSongsUseCase @Inject constructor(
  private val songRepo: SongRepository,
  private val playlistRepo: PlayListRepository,
  private val genreRepo: GenreRepository,
  private val settings: SettingPrefs
) {
  @OptIn(ExperimentalCoroutinesApi::class)
  operator fun invoke(
    item: APlayerModel,
    sortPolicy: SongSortPolicy = SongSortPolicy.USER_PREFERENCE
  ): Flow<List<Song>> {
    val songs = when (item) {
      is Song -> flowOf(listOf(item))
      is PlayList -> playlistRepo.observePlayList(item.id)
        .map { it?.songIdentities.orEmpty() }
        .distinctUntilChanged()
        .flatMapLatest(songRepo::observeSongsByIdentity)
      is Genre -> genreRepo.observeSongs(item.id)
      else -> item.toSongQuery()?.let { songRepo.observeLocalSongs(it) } ?: flowOf(emptyList())
    }
    return when (sortPolicy) {
      SongSortPolicy.ORIGINAL -> songs
      SongSortPolicy.USER_PREFERENCE -> songs.combine(settings.observeSongSortOrderFor(item)) { items, order ->
        ItemsSorter.sortedSongs(items, order)
      }.flowOn(Dispatchers.Default)
    }
  }
}
