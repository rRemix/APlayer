package remix.myplayer.helper

import android.icu.text.AlphabeticIndex
import android.os.Build
import androidx.annotation.RequiresApi
import remix.myplayer.data.model.audio.Album
import remix.myplayer.data.model.audio.Artist
import remix.myplayer.data.model.audio.Folder
import remix.myplayer.data.model.audio.Genre
import remix.myplayer.data.model.audio.PlayList
import remix.myplayer.data.model.audio.Song
import java.util.Locale

object SectionIndexer {
  @Volatile
  private var cachedLocale: Locale? = null

  @Volatile
  private var cachedIndex: Any? = null

  fun sectionLabel(text: String?): String {
    val trimmed = text?.trim().orEmpty()
    if (trimmed.isEmpty()) return ""
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
      val index = getImmutableIndex()
      return index.getBucket(index.getBucketIndex(trimmed))?.label.orEmpty()
    }
    val first = trimmed[0].uppercaseChar()
    return if (first in 'A'..'Z') first.toString() else "#"
  }

  @RequiresApi(Build.VERSION_CODES.N)
  private fun getImmutableIndex(): AlphabeticIndex.ImmutableIndex<Unit> {
    val locale = Locale.getDefault()
    if (cachedLocale == locale) {
      @Suppress("UNCHECKED_CAST")
      (cachedIndex as? AlphabeticIndex.ImmutableIndex<Unit>)?.let { return it }
    }
    synchronized(this) {
      if (cachedLocale == locale) {
        @Suppress("UNCHECKED_CAST")
        (cachedIndex as? AlphabeticIndex.ImmutableIndex<Unit>)?.let { return it }
      }
      val built = AlphabeticIndex<Unit>(locale)
        .setUnderflowLabel("#")
        .setOverflowLabel("#")
        .setInflowLabel("#")
        .buildImmutableIndex()
      cachedLocale = locale
      cachedIndex = built
      return built
    }
  }

  fun songSection(song: Song?, sortOrder: String?): String {
    song ?: return ""
    val key = when (sortOrder) {
      SortOrder.SONG_A_Z, SortOrder.SONG_Z_A -> song.title
      SortOrder.ARTIST_A_Z, SortOrder.ARTIST_Z_A -> song.artist
      SortOrder.ALBUM_A_Z, SortOrder.ALBUM_Z_A -> song.album
      SortOrder.DISPLAY_NAME_A_Z, SortOrder.DISPLAY_NAME_Z_A -> song.displayName
      else -> return ""
    }
    return sectionLabel(key)
  }

  fun albumSection(album: Album?, sortOrder: String?): String {
    album ?: return ""
    val key = when (sortOrder) {
      SortOrder.ALBUM_A_Z, SortOrder.ALBUM_Z_A -> album.album
      SortOrder.ARTIST_A_Z, SortOrder.ARTIST_Z_A -> album.artist
      else -> return ""
    }
    return sectionLabel(key)
  }

  fun artistSection(artist: Artist?, sortOrder: String?): String {
    artist ?: return ""
    val key = when (sortOrder) {
      SortOrder.ARTIST_A_Z, SortOrder.ARTIST_Z_A -> artist.artist
      else -> return ""
    }
    return sectionLabel(key)
  }

  fun genreSection(genre: Genre?, sortOrder: String?): String {
    genre ?: return ""
    val key = when (sortOrder) {
      SortOrder.GENRE_A_Z, SortOrder.GENRE_Z_A -> genre.genre
      else -> return ""
    }
    return sectionLabel(key)
  }

  fun playlistSection(playList: PlayList?, sortOrder: String?): String {
    playList ?: return ""
    val key = when (sortOrder) {
      SortOrder.PLAYLIST_A_Z, SortOrder.PLAYLIST_Z_A -> playList.name
      else -> return ""
    }
    return sectionLabel(key)
  }

  fun folderSection(folder: Folder?, sortOrder: String?): String {
    folder ?: return ""
    val key = when (sortOrder) {
      SortOrder.FOLDER_A_Z, SortOrder.FOLDER_Z_A -> folder.name ?: folder.path
      else -> return ""
    }
    return sectionLabel(key)
  }
}
