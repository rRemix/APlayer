package remix.myplayer.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import remix.myplayer.R
import remix.myplayer.coil.CoverLoader
import remix.myplayer.coil.CoverUriResolver
import remix.myplayer.data.model.audio.Song
import remix.myplayer.data.model.audio.Song.Companion.EMPTY_SONG
import remix.myplayer.data.prefs.SettingPrefs.Companion.LOCKSCREEN_CLOSE
import remix.myplayer.service.playback.Playback
import remix.myplayer.ui.nav.MessageNotifier
import remix.myplayer.ui.theme.ThemeController
import remix.myplayer.util.ext.checkMainThread
import remix.myplayer.util.ext.tryLaunch
import timber.log.Timber
import javax.inject.Inject

class MediaSessionUpdater @Inject constructor(
  private val themeController: ThemeController,
  private val coverResolver: CoverUriResolver
) {

  private var coverLoader: CoverLoader? = null
  private var defaultCover: Pair<Int, Bitmap?>? = null
  private var copiedBitmapSource: Bitmap? = null
  private var copiedBitmap: Bitmap? = null
  private var bluetoothLyricProvider: () -> String? = { null }
  private var wholeLyricProvider: () -> String? = { null }

  fun clear(mediaSession: MediaSessionCompat) {
    checkMainThread()
    coverLoader?.clear()
    coverLoader = null
    defaultCover = null
    copiedBitmapSource = null
    copiedBitmap = null
    bluetoothLyricProvider = { null }
    wholeLyricProvider = { null }
    mediaSession.setMetadata(MediaMetadataCompat.Builder().build())
    mediaSession.setPlaybackState(
      PlaybackStateCompat.Builder().setState(PlaybackStateCompat.STATE_NONE, 0, 1f).build()
    )
  }

  fun updateMediaSessionQueue(
    scope: CoroutineScope,
    mediaSession: MediaSessionCompat,
    playlist: List<Song>,
    title: String?
  ) {
    Timber.v("updateQueueItem")
    scope.tryLaunch(block = {
      val queue = withContext(Dispatchers.Default) {
        ArrayList(playlist)
          .mapIndexed { index, song ->
            return@mapIndexed MediaSessionCompat.QueueItem(
              MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID, song.getKey())
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, song.title)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, song.artist)
                .build().description, index.toLong()
            )
          }
      }
      Timber.v("updateQueueItem, queue: ${queue.size}")
      mediaSession.setQueueTitle(title)
      mediaSession.setQueue(queue)
    }, catch = {
      MessageNotifier.show(it.toString())
      Timber.w(it)
    })
  }

  fun updateMetadata(
    context: Context,
    mediaSession: MediaSessionCompat,
    playback: Playback,
    lockScreen: Int,
    desktopLyricLocked: Boolean,
    bluetoothLyricProvider: () -> String? = { null },
    wholeLyricProvider: () -> String? = { null }
  ) {
    checkMainThread()
    this.bluetoothLyricProvider = bluetoothLyricProvider
    this.wholeLyricProvider = wholeLyricProvider
    val currentSong = playback.currentSong ?: EMPTY_SONG
    if (currentSong == EMPTY_SONG) {
      clear(mediaSession)
      return
    }

    val shouldLoadAlbumArt =
      lockScreen != LOCKSCREEN_CLOSE || Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val loader = if (shouldLoadAlbumArt) {
      coverLoader ?: CoverLoader(context, coverResolver, 512).also { coverLoader = it }
    } else {
      coverLoader?.clear()
      null
    }

    loader?.load(song = { playback.currentSong ?: EMPTY_SONG }) {
      publishMetadata(context, mediaSession, playback, loader)
    }
    publishMetadata(context, mediaSession, playback, loader)
    updatePlaybackState(context, mediaSession, playback, desktopLyricLocked)
  }

  fun updateBluetoothLyric(
    context: Context,
    mediaSession: MediaSessionCompat,
    playback: Playback,
    lockScreen: Int,
    bluetoothLyricProvider: () -> String? = { null },
    wholeLyricProvider: () -> String? = { null }
  ) {
    checkMainThread()
    this.bluetoothLyricProvider = bluetoothLyricProvider
    this.wholeLyricProvider = wholeLyricProvider
    val currentSong = playback.currentSong ?: EMPTY_SONG
    if (currentSong == EMPTY_SONG) {
      return
    }

    val shouldLoadAlbumArt =
      lockScreen != LOCKSCREEN_CLOSE || Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val loader = if (shouldLoadAlbumArt) coverLoader else null
    publishMetadata(context, mediaSession, playback, loader)
  }

  private fun publishMetadata(
    context: Context,
    mediaSession: MediaSessionCompat,
    playback: Playback,
    loader: CoverLoader?
  ) {
    val song = playback.currentSong ?: return
    if (song == EMPTY_SONG) {
      return
    }
    val bitmap = loader?.bitmap ?: if (loader != null && !loader.isLoading) {
      val placeholder =
        if (themeController.appTheme.isLight) R.drawable.album_empty_bg_day else R.drawable.album_empty_bg_night
      if (defaultCover?.first != placeholder) {
        defaultCover = placeholder to BitmapFactory.decodeResource(context.resources, placeholder)
      }
      defaultCover?.second
    } else null
    val resolvedText = resolveMediaSessionText(song.title, song.artist, bluetoothLyricProvider())
    val builder = MediaMetadataCompat.Builder()
      .putString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID, song.getKey())
      .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, song.album)
      .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, resolvedText.artist)
      .putString(MediaMetadataCompat.METADATA_KEY_ALBUM_ARTIST, song.artist)
      .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, song.duration)
      .putLong(MediaMetadataCompat.METADATA_KEY_TRACK_NUMBER, (playback.currentIndex + 1).toLong())
      .putString(MediaMetadataCompat.METADATA_KEY_TITLE, resolvedText.title)
      .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_TITLE, resolvedText.title)
      .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_SUBTITLE, resolvedText.artist)
      .putLong(MediaMetadataCompat.METADATA_KEY_NUM_TRACKS, playback.itemCount.toLong())
      .putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, copy(bitmap))
      .putString(METADATA_KEY_UCAR_TITLE, song.title)
      .putString(METADATA_KEY_UCAR_ARTIST, song.artist)
    wholeLyricProvider()?.let { wholeLyric ->
      builder.putString(METADATA_KEY_UCAR_LYRICS_WHOLE, wholeLyric)
    }
    mediaSession.setMetadata(builder.build())
  }

  fun updatePlaybackState(
    context: Context,
    mediaSession: MediaSessionCompat,
    playback: Playback,
    desktopLyricLocked: Boolean
  ) {
    val builder = PlaybackStateCompat.Builder()
    builder.setActiveQueueItemId(playback.currentIndex.toLong())
      .setState(
        if (playback.isPlaying) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
        playback.position,
        playback.speed
      )
      .setActions(MEDIA_SESSION_ACTIONS)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      builder.addCustomAction(
        PlaybackStateCompat.CustomAction.Builder(
          if (desktopLyricLocked) MusicService.ACTION_UNLOCK_DESKTOP_LYRIC else MusicService.ACTION_TOGGLE_DESKTOP_LYRIC,
          context.getString(if (desktopLyricLocked) R.string.desktop_lyric__unlock else R.string.desktop_lyric_lock),
          if (desktopLyricLocked) R.drawable.ic_lock_open_black_24dp else R.drawable.ic_desktop_lyric_black_24dp
        ).build()
      )
    }
    mediaSession.setPlaybackState(builder.build())
  }

  private fun copy(bitmap: Bitmap?): Bitmap? {
    if (bitmap == null || bitmap.isRecycled) {
      return null
    }
    if (bitmap === copiedBitmapSource) return copiedBitmap
    val config: Bitmap.Config = bitmap.config ?: return null
    copiedBitmapSource = bitmap
    copiedBitmap = try {
      bitmap.copy(config, false)
    } catch (e: OutOfMemoryError) {
      Timber.tag("APlayer").e(e, "Error")
      null
    }
    return copiedBitmap
  }

  private companion object {
    private const val METADATA_KEY_UCAR_TITLE = "ucar.media.metadata.UCAR_TITLE"
    private const val METADATA_KEY_UCAR_ARTIST = "ucar.media.metadata.UCAR_ARTIST"
    private const val METADATA_KEY_UCAR_LYRICS_WHOLE = "ucar.media.metadata.LYRICS_WHOLE"

    private const val MEDIA_SESSION_ACTIONS = (PlaybackStateCompat.ACTION_PLAY
        or PlaybackStateCompat.ACTION_PAUSE
        or PlaybackStateCompat.ACTION_PLAY_PAUSE
        or PlaybackStateCompat.ACTION_SKIP_TO_NEXT
        or PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS
        or PlaybackStateCompat.ACTION_STOP
        or PlaybackStateCompat.ACTION_SEEK_TO)
  }
}

internal data class ResolvedMediaSessionText(
  val title: String,
  val artist: String
)

internal fun resolveMediaSessionText(
  songTitle: String,
  songArtist: String,
  bluetoothLyric: String?
): ResolvedMediaSessionText {
  val sanitizedLyric = bluetoothLyric
    ?.replace('\r', ' ')
    ?.replace('\n', ' ')
    ?.trim()
    ?.takeIf { it.isNotEmpty() }
  return if (sanitizedLyric != null) {
    val combinedArtist = listOf(songArtist.trim(), songTitle.trim())
      .filter { it.isNotEmpty() }
      .joinToString(" - ")
    ResolvedMediaSessionText(
      title = sanitizedLyric,
      artist = combinedArtist.ifEmpty { songArtist }
    )
  } else {
    ResolvedMediaSessionText(title = songTitle, artist = songArtist)
  }
}
