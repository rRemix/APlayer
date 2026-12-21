package remix.myplayer.repo.usecase

import remix.myplayer.data.model.audio.APlayerModel
import remix.myplayer.data.model.audio.Album
import remix.myplayer.data.model.audio.Artist
import remix.myplayer.data.model.audio.Folder
import remix.myplayer.repo.SongQuery

internal fun APlayerModel.toSongQuery(): SongQuery? = when (this) {
  is Album -> SongQuery(albumId = albumId)
  is Artist -> SongQuery(artistId = artistId)
  is Folder -> SongQuery(folderPath = path)
  else -> null
}
