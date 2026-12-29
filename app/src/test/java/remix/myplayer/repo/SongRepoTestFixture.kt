package remix.myplayer.repo

import android.Manifest
import android.app.Application
import android.content.pm.ProviderInfo
import androidx.room.Room
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import okhttp3.OkHttpClient
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowContentResolver
import remix.myplayer.coil.CoverUriResolver
import remix.myplayer.coil.LastFmCoverProvider
import remix.myplayer.coil.NetEaseCoverProvider
import remix.myplayer.data.adapter.musicSource
import remix.myplayer.data.adapter.song
import remix.myplayer.data.db.room.AppDatabase
import remix.myplayer.data.db.room.entity.WebDav
import remix.myplayer.data.model.audio.Song
import remix.myplayer.data.model.lastfm.LastFmAlbum
import remix.myplayer.data.model.lastfm.LastFmArtist
import remix.myplayer.data.prefs.CoverPrefs
import remix.myplayer.data.prefs.SettingPrefs
import remix.myplayer.data.remote.RemoteFileSystemFactory
import remix.myplayer.repo.usecase.GetItemSongsUseCase
import remix.myplayer.repo.usecase.ObserveItemSongsUseCase
import remix.myplayer.request.netease.NetEaseClient
import remix.myplayer.request.network.LastFMApi

/** Real Room/MediaStore repositories, with remote reads and cover HTTP forbidden. */
internal class SongRepoTestFixture : AutoCloseable {
  val context: Application = RuntimeEnvironment.getApplication()
  val settings = SettingPrefs(context).apply { sp.edit().clear().commit() }
  val cover = run {
    CoverPrefs(context).sp.edit().clear().commit()
    CoverPrefs(context)
  }
  val customCovers = CustomCoverStore(context, cover).apply { sp.edit().clear().commit() }
  val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
  val media = SourceSongsTest.TestMediaProvider()
  val sources = MusicSourceRepository(db.webDavDao(), db.smbDao(), RemoteFileSystemFactory())
  private val metadataScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  val metadata = SongMetadataRepository(db.metaDataCacheDao(), SongMetadataReader {
    throw AssertionError("Song lookup must not read remote media")
  }, metadataScope)
  val library = MediaStoreLibrary(context, settings, db.playListDao(), db.playQueueDao(), cover)
  val songs = SongRepoImpl(library, sources, metadata)
  val lists = PlayListRepoImpl(db.playListDao(), settings, cover)
  val genres = GenreRepoImpl(context, library, settings)
  val queue = PlayQueueRepoImpl(songs, db.playQueueDao())
  val getItemSongs = GetItemSongsUseCase(songs, genres, settings)
  val observeItemSongs = ObserveItemSongsUseCase(songs, lists, genres, settings)
  val histories = HistoryRepoImpl(db.historyDao(), settings)
  val dav = WebDav("DAV", "user", "password", "https://dav.test/Music", "https://dav.test/Music")

  suspend fun start() {
    shadowOf(context).grantPermissions(Manifest.permission.READ_EXTERNAL_STORAGE)
    media.attachInfo(context, ProviderInfo().apply { authority = "media" })
    ShadowContentResolver.registerProviderInternal("media", media)
    dav.id = db.webDavDao().insertOrReplace(dav).toInt()
  }

  fun remote(name: String): Song = dav.musicSource().song(name, name)

  fun coverResolver(
    http: OkHttpClient = OkHttpClient.Builder().addInterceptor {
      throw AssertionError("Cover candidates must not fetch HTTP during resolution")
    }.build()
  ): CoverUriResolver {
    val lastFM = object : LastFMApi {
      override suspend fun searchLastFMAlbum(albumName: String?, artistName: String?, language: String?): LastFmAlbum =
        throw AssertionError("Unexpected LastFM album request")
      override suspend fun searchLastFMArtist(artistName: String?, language: String?): LastFmArtist =
        throw AssertionError("Unexpected LastFM artist request")
    }
    return CoverUriResolver(
      context,
      NetEaseCoverProvider(NetEaseClient(context, http)),
      LastFmCoverProvider(lastFM),
      settings,
      cover,
      getItemSongs,
      metadata,
      lists,
      customCovers
    )
  }

  override fun close() {
    metadataScope.cancel()
    db.close()
  }
}
