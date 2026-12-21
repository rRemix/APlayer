package remix.myplayer.data.prefs

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import remix.myplayer.data.model.audio.APlayerModel
import remix.myplayer.data.model.audio.Album
import remix.myplayer.data.model.audio.Artist
import remix.myplayer.data.model.audio.Folder
import remix.myplayer.data.model.audio.Genre
import remix.myplayer.data.model.audio.PlayList

fun SettingPrefs.observeSongSortOrderFor(item: APlayerModel): Flow<String?> {
  val keys = when (item) {
    is Album -> arrayOf(PrefKeys.Setting.CHILD_ALBUM_SONG_SORT_ORDER)
    is Artist -> arrayOf(PrefKeys.Setting.CHILD_ARTIST_SONG_SORT_ORDER)
    is Folder -> arrayOf(PrefKeys.Setting.CHILD_FOLDER_SONG_SORT_ORDER)
    is Genre -> arrayOf(PrefKeys.Setting.CHILD_GENRE_SONG_SORT_ORDER)
    is PlayList -> arrayOf(PrefKeys.Setting.CHILD_PLAYLIST_SONG_SORT_ORDER,
      PrefKeys.Setting.CHILD_PLAYLIST_SONG_SORT_ORDER_PREFIX + item.id)
    else -> return flowOf(null)
  }
  return observe(*keys) { songSortOrderFor(item) }
}

fun SettingPrefs.songSortOrderFor(item: APlayerModel): String? = when (item) {
  is Album -> albumDetailSortOrder
  is Artist -> artistDetailSortOrder
  is Folder -> folderDetailSortOrder
  is Genre -> genreDetailSortOrder
  is PlayList -> getPlayListDetailSortOrder(item.id)
  else -> null
}
