package remix.myplayer.repo.usecase

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import remix.myplayer.data.model.audio.APlayerModel
import remix.myplayer.data.model.audio.Genre
import remix.myplayer.data.model.audio.PlayList
import remix.myplayer.data.model.audio.Song
import remix.myplayer.data.prefs.SettingPrefs
import remix.myplayer.data.prefs.songSortOrderFor
import remix.myplayer.helper.ItemsSorter
import remix.myplayer.repo.GenreRepository
import remix.myplayer.repo.SongRepository
import javax.inject.Inject

/** Expand the supplied items; playlist membership comes from the supplied snapshot, not its saved row. */
class GetItemSongsUseCase @Inject constructor(
  private val songRepo: SongRepository,
  private val genreRepo: GenreRepository,
  private val settings: SettingPrefs
) {
  suspend operator fun invoke(
    item: APlayerModel,
    sortPolicy: SongSortPolicy = SongSortPolicy.USER_PREFERENCE
  ): List<Song> = withContext(Dispatchers.Default) {
    val songs = when (item) {
      is Song -> listOf(item)
      is PlayList -> songRepo.songsByIdentity(item.songIdentities)
      is Genre -> genreRepo.getSongs(item.id)
      else -> item.toSongQuery()?.let { songRepo.localSongs(it) }.orEmpty()
    }
    when (sortPolicy) {
      SongSortPolicy.ORIGINAL -> songs
      SongSortPolicy.USER_PREFERENCE -> ItemsSorter.sortedSongs(songs, settings.songSortOrderFor(item))
    }
  }

  /** Preserve input item order; sort each item's songs separately and retain duplicates. */
  suspend operator fun invoke(
    items: List<APlayerModel>,
    sortPolicy: SongSortPolicy = SongSortPolicy.USER_PREFERENCE
  ): List<Song> = items.flatMap { invoke(it, sortPolicy) }
}
