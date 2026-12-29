package remix.myplayer.coil

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import remix.myplayer.data.model.audio.APlayerModel
import remix.myplayer.data.model.audio.Album
import remix.myplayer.data.model.audio.Artist
import remix.myplayer.data.model.audio.Song
import remix.myplayer.data.model.lastfm.Image
import remix.myplayer.lyric.provider.SearchScorer
import remix.myplayer.request.netease.NetEaseClient
import remix.myplayer.request.netease.NetEaseRateLimitException
import remix.myplayer.request.network.LastFMApi
import remix.myplayer.util.SearchKeyUtil
import timber.log.Timber
import javax.inject.Inject
import kotlin.math.abs

interface CoverProvider {
  val name: String
  suspend fun fetch(model: APlayerModel): String?
}

class LastFmCoverProvider @Inject constructor(
  private val lastFMApi: LastFMApi
) : CoverProvider {
  override val name = "lastfm"

  override suspend fun fetch(model: APlayerModel): String? {
    val images = when (model) {
      is Song -> lastFMApi.searchLastFMAlbum(model.album, model.artist, null).album?.image
      is Album -> lastFMApi.searchLastFMAlbum(model.album, model.artist, null).album?.image
      is Artist -> lastFMApi.searchLastFMArtist(model.artist, null).artist?.image
      else -> return null
    }
    return getLargestImageUrl(images)
  }

  private fun getLargestImageUrl(images: List<Image>?): String? {
    val imageUrls = images.orEmpty().associate { (it.size?.uppercase() ?: "UNKNOWN") to it.text }
    val size = IMAGE_SIZES.firstOrNull { it in imageUrls } ?: return null
    return imageUrls[size]
  }

  companion object {
    private val IMAGE_SIZES = listOf("MEGA", "EXTRALARGE", "LARGE", "MEDIUM", "SMALL", "UNKNOWN")
  }
}

class NetEaseCoverProvider @Inject constructor(
  private val neClient: NetEaseClient
) : CoverProvider {
  override val name = "netease"

  private val requestMutex = Mutex()
  private var lastRequestAtMs: Long = 0L

  // 协程串行节流并留出最小间隔，快速滑动时取消排队中的请求即可避免突发 405
  private suspend fun <T> throttled(block: () -> T): T = requestMutex.withLock {
    if (!neClient.isRateLimited()) {
      val waitMs = lastRequestAtMs + REQUEST_MIN_INTERVAL_MS - System.currentTimeMillis()
      if (waitMs > 0) delay(waitMs)
    }
    try {
      block()
    } finally {
      if (!neClient.isRateLimited()) {
        lastRequestAtMs = System.currentTimeMillis()
      }
    }
  }

  override suspend fun fetch(model: APlayerModel): String? = when (model) {
    is Song -> fetchSong(model)
    is Album -> fetchAlbum(model)
    is Artist -> fetchArtist(model)
    else -> null
  }

  private suspend fun fetchSong(song: Song): String? {
    // 仅当歌手和专辑名都有效时才优先查专辑，避免空或未知歌手误撞同名专辑
    val album = Album(song.albumId, song.album, song.artistId, song.artist)
    val albumKey = SearchKeyUtil.getSearchKeys(album).firstOrNull()
    if (albumKey?.kind == SearchKeyUtil.KeyKind.ARTIST_ALBUM) {
      val albumUrl = try {
        fetchAlbum(album, albumKey, minScore = SONG_ALBUM_MIN_SCORE)
      } catch (e: CancellationException) {
        throw e
      } catch (e: NetEaseRateLimitException) {
        // 触发 405 限流时直接停止，避免继续补发单曲搜索
        throw e
      } catch (e: Exception) {
        Timber.w(e, "NetEase album-first lookup failed: ${album.coverLogLabel()}")
        null
      }
      if (albumUrl != null) {
        Timber.d("NetEase song cover matched album directly: ${song.coverLogLabel()}")
        return albumUrl
      }
      Timber.d("NetEase song album lookup missed or below threshold, fallback to song: ${song.coverLogLabel()}")
    }

    val songKey = SearchKeyUtil.getSearchKeys(song).firstOrNull() ?: return null
    val candidates = throttled { neClient.searchSongList(songKey.value) }
    // 封面不依赖时长
    val scored = candidates
      .filter { !it.al?.picUrl.isNullOrEmpty() }
      .map { ne ->
        ne to SearchScorer.calculateSongScoreWithKeyKind(
          targetSong = song,
          candidateTitle = ne.name,
          candidateArtist = ne.ar?.joinToString(", ") { it.name ?: "" },
          candidateAlbum = ne.al?.name,
          candidateDuration = null,
          keyword = songKey.value,
          keyKind = songKey.kind
        )
      }
      .filter { it.second.isValid }
    val maxScore = scored.maxOfOrNull { it.second.score }
    // 得分接近时优先选时长更相近的版本
    val best = if (maxScore != null) {
      val nearBest = scored.filter { it.second.score >= maxScore - SCORE_TIE_EPSILON }
      if (song.duration > 0) {
        nearBest.minWithOrNull(
          compareBy(
            { if (it.first.dt > 0) abs(song.duration - it.first.dt) else Long.MAX_VALUE },
            { -it.second.score }
          )
        )
      } else {
        nearBest.maxByOrNull { it.second.score }
      }
    } else null

    Timber.d(
      "NetEase song cover: ${song.coverLogLabel()}, key=${songKey.value}, total=${candidates.size}, " +
          "valid=${scored.size}, best=${best?.first?.name}/${best?.first?.al?.name}(score=${best?.second?.score})"
    )
    return best?.first?.al?.picUrl
  }

  private suspend fun fetchAlbum(
    album: Album,
    key: SearchKeyUtil.SearchKey? = SearchKeyUtil.getSearchKeys(album).firstOrNull(),
    minScore: Float = 0f
  ): String? {
    if (key == null) return null
    val candidates = throttled { neClient.searchAlbumList(key.value) }
    val best = candidates
      .filter { !it.picUrl.isNullOrEmpty() }
      .map { ne -> ne to SearchScorer.calculateAlbumScore(album, ne.name, ne.artistName) }
      .filter { it.second.isValid && it.second.score >= minScore }
      .maxByOrNull { it.second.score }
    Timber.d(
      "NetEase album cover: ${album.coverLogLabel()}, key=${key.value}, total=${candidates.size}, " +
          "best=${best?.first?.name}/${best?.first?.artistName}(score=${best?.second?.score})"
    )
    return best?.first?.picUrl
  }

  private suspend fun fetchArtist(artist: Artist): String? {
    val key = SearchKeyUtil.getSearchKeys(artist).firstOrNull() ?: return null
    val candidates = throttled { neClient.searchArtistList(key.value) }
    val best = candidates
      .filter { !it.picUrl.isNullOrEmpty() }
      .map { ne -> ne to SearchScorer.calculateArtistScore(artist, ne.name) }
      .filter { it.second.isValid }
      .maxByOrNull { it.second.score }
    Timber.d(
      "NetEase artist cover: ${artist.coverLogLabel()}, key=${key.value}, total=${candidates.size}, " +
          "best=${best?.first?.name}(score=${best?.second?.score})"
    )
    return best?.first?.picUrl
  }

  companion object {
    private const val SCORE_TIE_EPSILON = 5f
    private const val SONG_ALBUM_MIN_SCORE = 80f
    private const val REQUEST_MIN_INTERVAL_MS = 200L
  }
}
