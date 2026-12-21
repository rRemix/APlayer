package remix.myplayer.coil

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import coil3.request.ImageRequest
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import okio.ByteString.Companion.encodeUtf8
import remix.myplayer.data.model.audio.APlayerModel
import remix.myplayer.data.model.audio.Album
import remix.myplayer.data.model.audio.Artist
import remix.myplayer.data.model.audio.Genre
import remix.myplayer.data.model.audio.PlayList
import remix.myplayer.data.model.audio.Song
import remix.myplayer.data.model.audio.SourceId
import remix.myplayer.data.model.lastfm.Image
import remix.myplayer.data.prefs.CoverPrefs
import remix.myplayer.data.prefs.SettingPrefs
import remix.myplayer.data.prefs.SettingPrefs.Companion.DOWNLOAD_COVER_ALWAYS
import remix.myplayer.data.prefs.SettingPrefs.Companion.DOWNLOAD_COVER_WIFI_ONLY
import remix.myplayer.data.prefs.SettingPrefs.Companion.DOWNLOAD_LASTFM
import remix.myplayer.lyric.provider.SearchScorer
import remix.myplayer.repo.CustomCoverStore
import remix.myplayer.repo.PlayListRepository
import remix.myplayer.repo.SongMetadataRepository
import remix.myplayer.repo.usecase.GetItemSongsUseCase
import remix.myplayer.repo.usecase.SongSortPolicy
import remix.myplayer.request.netease.NetEaseClient
import remix.myplayer.request.network.LastFMApi
import remix.myplayer.util.SearchKeyUtil
import remix.myplayer.util.Util
import remix.myplayer.util.ext.checkWorkerThread
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * created by Remix on 2021/4/20
 */
@Singleton
class CoverUriResolver @Inject constructor(
  @param:ApplicationContext private val context: Context,
  private val neClient: NetEaseClient,
  private val lastFMApi: LastFMApi,
  private val settingPrefs: SettingPrefs,
  private val coverPrefs: CoverPrefs,
  private val getItemSongs: GetItemSongsUseCase,
  private val songMetadataRepository: SongMetadataRepository,
  private val playListRepo: PlayListRepository,
  private val customCovers: CustomCoverStore
) {

  class CoverCandidate(val network: Boolean = false, private val load: suspend () -> Any?) {
    suspend fun fetch(): Any? = load()
  }

  data class CoverSources(
    val diskKey: String,
    val candidates: List<CoverCandidate>
  )

  val revisions = coverPrefs.revisions

  fun revision(key: String): CoverPrefs.Revision = coverPrefs.revision(key)

  fun observeRevision(key: String) = coverPrefs.observeRevision(key)

  fun memoryRevision(model: APlayerModel): String = coverPrefs.memoryRevision(CoverPrefs.keyOf(model))

  fun invalidate(key: String) = coverPrefs.invalidate(key)

  fun invalidateAll() = coverPrefs.invalidateAll()

  fun refreshMemory() = coverPrefs.refreshMemory()

  fun hasCustomCover(model: APlayerModel): Boolean = customCovers.version(model) != null

  fun request(
    model: APlayerModel,
    revision: CoverPrefs.Revision? = null
  ): ImageRequest.Builder {
    val keyParts = when (model) {
      is Song -> songCacheKeyParts(model)
      is Album -> listOf(model.album, model.artist, model.count)
      is Artist -> listOf(model.artist, model.count)
      is PlayList -> model.songIdentities.toList()
      is Genre -> listOf(model.genre, model.count)
      else -> error("Unsupported cover model")
    }
    val embeddedCoverFlags = when (model) {
      is Song -> listOf(shouldLoadEmbeddedCover(model))
      is PlayList -> buildList {
        if (model.songIdentities.any { it.sourceId == SourceId.MEDIASTORE }) {
          add(settingPrefs.loadLocalEmbeddedCover)
        }
        if (model.songIdentities.any { it.sourceId.isRemote }) {
          add(settingPrefs.loadRemoteEmbeddedCover)
        }
      }

      else -> listOf(settingPrefs.loadLocalEmbeddedCover)
    }
    // Auto-download permission is intentionally excluded so existing covers still work offline.
    val sourceHash = hashKeyParts(
      keyParts + embeddedCoverFlags + settingPrefs.downloadSource + listOfNotNull(customCovers.version(model))
    )
    val key = CoverPrefs.keyOf(model)
    val currentRevision = revision ?: coverPrefs.revision(key)
    return ImageRequest.Builder(context)
      .data(model)
      .memoryCacheKey("cover:$key:${currentRevision.memory}:$sourceHash")
      .diskCacheKey("cover:$key:${currentRevision.disk}:$sourceHash")
  }

  // Only called when Coil misses the memory cache. For collections, the disk key also
  // depends on the actual songs being tried.
  suspend fun resolveSources(model: APlayerModel, diskKey: String): CoverSources {
    checkWorkerThread()
    if (model is Song) return CoverSources(diskKey, songCandidates(model))

    val songs = when (model) {
      is Album, is Artist, is Genre ->
        getItemSongs(model, SongSortPolicy.ORIGINAL)

      is PlayList -> playListRepo.getPlayList(model.id)?.let {
        getItemSongs(it, SongSortPolicy.USER_PREFERENCE)
      }.orEmpty()

      else -> error("Unsupported cover model")
    }.take(MAX_CANDIDATE_SONGS)

    // Try the collection's custom cover first, then keep each song's candidates together.
    // A successful candidate stops resolution in CoverInterceptor before the next song.
    val candidates = buildList {
      customCovers.file(model)?.let { add(CoverCandidate { it }) }
      for (song in songs) addAll(songCandidates(song))
      when (model) {
        is Album -> {
          add(CoverCandidate { model.artUri })
          add(CoverCandidate(network = true) { fetchNetwork(model) })
        }

        is Artist -> add(CoverCandidate(network = true) { fetchNetwork(model) })
        else -> Unit // Playlists and genres have no collection-level artwork source.
      }
    }

    val songsHash = hashKeyParts(songs.flatMap {
      songCacheKeyParts(it) + listOfNotNull(customCovers.version(it))
    })
    return CoverSources("$diskKey:$songsHash", candidates)
  }

  private fun songCacheKeyParts(song: Song): List<Any> = if (song.isRemote()) {
    // The first embedded read publishes tags. Those tags must not change the artwork
    // key and force an immediate second remote file open on the next list refresh.
    listOf(song.songIdentity, song.data, song.dateModified, song.size)
  } else {
    listOf(
      song.songIdentity, song.data, song.albumId, song.title, song.album, song.artist,
      song.dateModified, song.size
    )
  }

  private fun hashKeyParts(parts: List<Any>): String = buildString {
    for (part in parts) {
      val value = part.toString()
      append(value.length).append(':').append(value)
    }
  }.encodeUtf8().sha256().hex()

  private fun songCandidates(song: Song): List<CoverCandidate> = buildList {
    customCovers.file(song)?.let { add(CoverCandidate { it }) }
    if (shouldLoadEmbeddedCover(song) && song.data.isNotEmpty()) {
      add(CoverCandidate { EmbeddedCover(song) })
    }
    // Album art provider only knows local MediaStore albums.
    if (song.isLocal()) add(CoverCandidate { song.artUri })
    add(CoverCandidate(network = true) { fetchNetwork(song) })
  }

  private suspend fun fetchNetwork(initialModel: APlayerModel): Uri? {
    if (!canDownloadCover()) return null

    return try {
      val model = if (initialModel is Song && initialModel.isRemote()) {
        songMetadataRepository.getOrFetch(initialModel)
      } else initialModel
      val url = if (downloadFromLastFM()) fetchLastFM(model) else fetchNetEase(model)
      url?.takeIf { it.isNotEmpty() }?.toUri()
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Timber.v(e)
      null
    }
  }

  private suspend fun fetchLastFM(model: APlayerModel): String? {
    val images = when (model) {
      is Song -> lastFMApi.searchLastFMAlbum(model.album, model.artist, null).album?.image
      is Album -> lastFMApi.searchLastFMAlbum(model.album, model.artist, null).album?.image
      is Artist -> lastFMApi.searchLastFMArtist(model.artist, null).artist?.image
      else -> return null
    }
    return getLargestImageUrl(images)
  }

  private suspend fun fetchNetEase(model: APlayerModel): String? {
    for (key in SearchKeyUtil.getSearchKeys(model).take(CANDIDATE_KEY_NUMBER)) {
      val url = when (model) {
        is Song -> neClient.searchSongList(key.value)
          .map { ne ->
            ne to SearchScorer.calculateSongScoreWithKeyKind(
              targetSong = model,
              candidateTitle = ne.name,
              candidateArtist = ne.ar?.joinToString(", ") { it.name ?: "" },
              candidateAlbum = ne.al?.name,
              candidateDuration = ne.dt,
              keyword = key.value,
              keyKind = key.kind
            )
          }
          .filter { it.second.isValid }
          .maxByOrNull { it.second.score }
          ?.first?.al?.picUrl

        is Album -> neClient.searchAlbumList(key.value)
          .map { ne -> ne to SearchScorer.calculateAlbumScore(model, ne.name, null) }
          .filter { it.second.isValid }
          .maxByOrNull { it.second.score }
          ?.first?.picUrl

        is Artist -> neClient.searchArtistList(key.value)
          .map { ne -> ne to SearchScorer.calculateArtistScore(model, ne.name) }
          .filter { it.second.isValid }
          .maxByOrNull { it.second.score }
          ?.first?.picUrl

        else -> return null
      }
      if (!url.isNullOrEmpty()) return url
    }
    return null
  }

  private fun shouldLoadEmbeddedCover(song: Song): Boolean =
    if (song.isRemote()) settingPrefs.loadRemoteEmbeddedCover else settingPrefs.loadLocalEmbeddedCover

  private fun downloadFromLastFM() = settingPrefs.downloadSource == DOWNLOAD_LASTFM

  private fun canDownloadCover(): Boolean {
    return when (settingPrefs.autoDownloadCover) {
      DOWNLOAD_COVER_ALWAYS -> true
      DOWNLOAD_COVER_WIFI_ONLY -> Util.isWifi(context)
      else -> false
    }
  }

  private fun getLargestImageUrl(images: List<Image>?): String? {
    val imageUrls = images.orEmpty().associate { (it.size?.uppercase() ?: "UNKNOWN") to it.text }
    val size = LASTFM_IMAGE_SIZES.firstOrNull { it in imageUrls } ?: return null
    return imageUrls[size]
  }

  companion object {

    private val LASTFM_IMAGE_SIZES = listOf("MEGA", "EXTRALARGE", "LARGE", "MEDIUM", "SMALL", "UNKNOWN")

    private const val CANDIDATE_KEY_NUMBER = 1

    private const val MAX_CANDIDATE_SONGS = 5
  }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface CoverUriResolverEntryPoint {

  fun coverUriResolver(): CoverUriResolver
}

fun Context.coverUriResolver(): CoverUriResolver =
  EntryPointAccessors.fromApplication(applicationContext, CoverUriResolverEntryPoint::class.java)
    .coverUriResolver()
