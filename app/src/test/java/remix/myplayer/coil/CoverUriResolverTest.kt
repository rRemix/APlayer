package remix.myplayer.coil

import android.app.Application
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import remix.myplayer.data.model.audio.APlayerModel
import remix.myplayer.data.model.audio.Album
import remix.myplayer.data.model.audio.Artist
import remix.myplayer.data.model.audio.Genre
import remix.myplayer.data.model.audio.Song
import remix.myplayer.data.model.audio.SourceId
import remix.myplayer.data.model.audio.SongIdentity
import remix.myplayer.data.model.audio.SongMetadata
import remix.myplayer.helper.SortOrder
import remix.myplayer.repo.CustomCoverStore
import remix.myplayer.repo.SongRepoTestFixture
import remix.myplayer.util.Constants
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = Application::class)
class CoverUriResolverTest {
  private lateinit var f: SongRepoTestFixture
  private lateinit var resolver: CoverUriResolver

  @Before fun setup() = runBlocking {
    f = SongRepoTestFixture()
    f.start()
    f.settings.loadLocalEmbeddedCover = true
    f.settings.loadRemoteEmbeddedCover = true
    resolver = f.coverResolver()
  }
  @After fun close() {
    File(f.context.filesDir, "custom_covers").deleteRecursively()
    for (root in listOf(f.context.cacheDir) + f.context.externalCacheDirs.filterNotNull()) {
      File(root, "thumbnail").deleteRecursively()
    }
    f.close()
  }

  private suspend fun resolve(model: APlayerModel) = withContext(Dispatchers.IO) {
    resolver.resolveSources(model, "test-key")
  }

  private suspend fun saveCover(type: Int, id: Long, content: String) = withContext(Dispatchers.IO) {
    val source = File.createTempFile("custom-cover", ".jpg", f.context.cacheDir)
    source.writeText(content)
    f.customCovers.save(type, id, source)
  }

  @Test fun albumOverrideChangesSongAndCollectionDiskKeysAndRefreshesMemory() = runBlocking {
    val song = requireNotNull(f.songs.songByIdentity(SongIdentity.local(1)))
    val unrelated = song.copy(albumId = 2)
    val id = f.lists.insertPlayList("Custom cover")
    f.lists.addSongsToPlayList(listOf(song.songIdentity), "Custom cover")
    val playlist = requireNotNull(f.lists.getPlayList(id))
    val songKey = resolver.request(song).build().diskCacheKey
    val unrelatedKey = resolver.request(unrelated).build().diskCacheKey
    val collectionKey = resolve(playlist).diskKey
    val memoryVersion = resolver.memoryRevision(song)

    saveCover(Constants.ALBUM, song.albumId, "first")
    val firstKey = resolver.request(song).build().diskCacheKey
    assertNotEquals(songKey, firstKey)
    assertNotEquals(collectionKey, resolve(playlist).diskKey)
    assertNotEquals(memoryVersion, resolver.memoryRevision(song))
    assertEquals(unrelatedKey, resolver.request(unrelated).build().diskCacheKey)
    assertEquals(f.customCovers.file(song), resolve(song).candidates.first().fetch())

    saveCover(Constants.ALBUM, song.albumId, "other")
    assertNotEquals(firstKey, resolver.request(song).build().diskCacheKey)
    val version = f.customCovers.version(song)
    f.cover.invalidateAll()
    assertEquals(version, CustomCoverStore(f.context, f.cover).version(song))
    assertEquals("other", requireNotNull(f.customCovers.file(song)).readText())
  }

  @Test fun collectionOverridesComeFirstEvenForAnEmptyPlaylist() = runBlocking {
    val artist = Artist(1, "Artist", 2)
    val id = f.lists.insertPlayList("Empty")
    val playlist = requireNotNull(f.lists.getPlayList(id))
    saveCover(Constants.ARTIST, artist.artistId, "artist")
    saveCover(Constants.PLAYLIST, id, "playlist")

    assertEquals(f.customCovers.file(artist), resolve(artist).candidates.first().fetch())
    assertEquals(f.customCovers.file(playlist), resolve(playlist).candidates.single().fetch())
    assertFalse(resolver.hasCustomCover(f.remote("remote.flac").copy(albumId = artist.artistId)))
  }

  @Test fun legacyMigrationRunsOnceAndKeepsAlreadySavedCovers() = runBlocking {
    val album = Album(1, "Album", 1, "Artist")
    val artist = Artist(2, "Artist", 1)
    val internal = File(f.context.cacheDir, "thumbnail").apply { mkdirs() }
    val external = File(requireNotNull(f.context.externalCacheDir), "thumbnail").apply { mkdirs() }
    val oldAlbum = File(internal, "1-1.jpg").apply { writeText("old album") }
    val oldArtist = File(external, "2-2.jpg").apply { writeText("old artist") }
    val unrelated = File(internal, "unrelated.txt").apply { writeText("keep") }
    saveCover(Constants.ALBUM, album.albumId, "new album")
    val version = f.customCovers.version(album)

    withContext(Dispatchers.IO) { f.customCovers.migrateLegacy() }
    assertFalse(oldAlbum.exists())
    assertFalse(oldArtist.exists())
    assertEquals("new album", requireNotNull(f.customCovers.file(album)).readText())
    assertEquals(version, f.customCovers.version(album))
    assertEquals("old artist", requireNotNull(f.customCovers.file(artist)).readText())
    assertTrue(unrelated.exists())

    oldAlbum.writeText("left after migration")
    withContext(Dispatchers.IO) { CustomCoverStore(f.context, f.cover).migrateLegacy() }
    assertTrue(oldAlbum.exists())
    assertEquals("new album", requireNotNull(f.customCovers.file(album)).readText())
  }

  // Inspect lazy embedded candidates only. Network candidates must not be executed here.
  private suspend fun CoverUriResolver.CoverSources.embeddedKeys(): List<SongIdentity> =
    candidates.filterNot { it.network }.mapNotNull { (it.fetch() as? EmbeddedCover)?.song?.songIdentity }

  @Test fun singleLocalAndRemoteSongsDoNotLoadLibrary() = runBlocking {
    val local = Song(
      SourceId.MEDIASTORE, "1", "/music/one.flac", "one.flac", albumId = 1
    )
    val remote = f.remote("remote.flac")
    val localCover = resolve(local)
    assertEquals("test-key", localCover.diskKey)
    assertEquals(listOf(false, false, true), localCover.candidates.map { it.network })
    assertEquals(local.songIdentity, (localCover.candidates[0].fetch() as EmbeddedCover).song.songIdentity)
    assertEquals(local.artUri, localCover.candidates[1].fetch())
    val remoteCover = resolve(remote)
    assertEquals("test-key", remoteCover.diskKey)
    assertEquals(listOf(false, true), remoteCover.candidates.map { it.network })
    assertEquals(listOf(remote.songIdentity), remoteCover.embeddedKeys())
    assertEquals(0, f.media.calls)
  }

  @Test fun albumAndArtistUseSourceOrderAndAtMostFiveSongsDespiteUserSort() = runBlocking {
    f.media.ids = (1L..7L).toList()
    f.settings.albumDetailSortOrder = SortOrder.SONG_Z_A
    f.settings.artistDetailSortOrder = SortOrder.SONG_Z_A
    val expected = (1L..5L).map { SongIdentity.local(it) }
    val album = Album(1L, "Album", 1L, "Artist", 7)
    val artist = Artist(1L, "Artist", 7)
    val albumCover = resolve(album)
    val artistCover = resolve(artist)
    assertEquals(expected, albumCover.embeddedKeys())
    assertEquals(expected, artistCover.embeddedKeys())
    val perSong = List(5) { listOf(false, false, true) }.flatten()
    assertEquals(perSong + listOf(false, true), albumCover.candidates.map { it.network })
    assertEquals(album.artUri, albumCover.candidates[15].fetch())
    assertEquals(perSong + true, artistCover.candidates.map { it.network })
  }

  @Test fun genreUsesProviderOrderWithoutCollectionFallback() = runBlocking {
    f.media.genreMembers = listOf(2L, 999L, 1L)
    f.settings.genreDetailSortOrder = SortOrder.SONG_A_Z
    val sources = resolve(Genre(1, "Rock", 3))
    assertEquals(listOf(SongIdentity.local(2), SongIdentity.local(1)), sources.embeddedKeys())
    assertEquals(listOf(false, false, true, false, false, true), sources.candidates.map { it.network })
  }

  @Test fun playlistCoverUsesLatestSavedMembersAndUserSortBeforeTakingFive() = runBlocking {
    f.media.ids = (1L..7L).toList()
    val id = f.lists.insertPlayList("Cover")
    f.lists.addSongsToPlayList(listOf(SongIdentity.local(1)), "Cover")
    val stale = requireNotNull(f.lists.getPlayList(id))
    f.lists.removeSongs(id, setOf(SongIdentity.local(1)))
    f.lists.addSongsToPlayList((2L..7L).map { SongIdentity.local(it) }, "Cover")
    f.settings.setPlayListDetailSortOrder(id, SortOrder.SONG_Z_A)
    val resolved = resolve(stale)
    assertEquals((7L downTo 3L).map { SongIdentity.local(it) }, resolved.embeddedKeys())
    assertEquals(15, resolved.candidates.size)
    f.settings.setPlayListDetailSortOrder(id, SortOrder.PLAYLIST_SONG_CUSTOM)
    val custom = resolve(stale)
    assertEquals((2L..6L).map { SongIdentity.local(it) }, custom.embeddedKeys())
    assertNotEquals(resolved.diskKey, custom.diskKey)
  }

  @Test fun deletedPlaylistHasNoCandidatesAndDoesNotExpandStaleSnapshot() = runBlocking {
    val id = f.lists.insertPlayList("Deleted")
    f.lists.addSongsToPlayList(listOf(SongIdentity.local(1)), "Deleted")
    val stale = requireNotNull(f.lists.getPlayList(id))
    f.lists.deletePlayList(id)
    assertTrue(resolve(stale).candidates.isEmpty())
    assertEquals(0, f.media.calls)
  }

  @Test fun changedPlaylistMembershipChangesCandidateDiskKey() = runBlocking {
    val id = f.lists.insertPlayList("Membership")
    f.lists.addSongsToPlayList(listOf(SongIdentity.local(1)), "Membership")
    val stale = requireNotNull(f.lists.getPlayList(id))
    val before = resolve(stale)
    f.lists.removeSongs(id, setOf(SongIdentity.local(1)))
    f.lists.addSongsToPlayList(listOf(SongIdentity.local(2)), "Membership")
    val after = resolve(stale)
    assertEquals(listOf(SongIdentity.local(2)), after.embeddedKeys())
    assertNotEquals(before.diskKey, after.diskKey)
  }

  @Test fun cachedRemoteTagsDoNotChangeCoverDiskKeyForSameCandidate() = runBlocking {
    val remote = f.remote("remote.flac")
    val id = f.lists.insertPlayList("Remote")
    f.lists.addSongsToPlayList(listOf(remote.songIdentity), "Remote")
    val playlist = requireNotNull(f.lists.getPlayList(id))
    val before = resolve(playlist)
    assertTrue(f.metadata.cacheIfAbsent(remote, SongMetadata("New title", "New album", "New artist", 1000, "", "", null)))
    val after = resolve(playlist)
    assertEquals("New title", (after.candidates.first().fetch() as EmbeddedCover).song.title)
    assertEquals(before.diskKey, after.diskKey)
    assertEquals(0, f.media.calls)
  }

  @Test fun localAndRemoteEmbeddedFlagsAreIndependent() = runBlocking {
    val remote = f.remote("remote.flac")
    val local = f.songs.songByIdentity(SongIdentity.local(1))!!
    f.settings.loadLocalEmbeddedCover = false
    f.settings.loadRemoteEmbeddedCover = true
    assertEquals(listOf(false, true), resolve(local).candidates.map { it.network })
    assertEquals(listOf(false, true), resolve(remote).candidates.map { it.network })
    assertTrue(resolve(local).embeddedKeys().isEmpty())
    assertEquals(listOf(remote.songIdentity), resolve(remote).embeddedKeys())
    f.settings.loadLocalEmbeddedCover = true
    f.settings.loadRemoteEmbeddedCover = false
    assertEquals(listOf(local.songIdentity), resolve(local).embeddedKeys())
    assertEquals(listOf(true), resolve(remote).candidates.map { it.network })
  }

  private fun mockNetEaseHttp(
    songResponse: String = """{"code":200,"data":{"resources":[]}}""",
    albumResponse: String = """{"code":200,"result":{"albums":[]}}""",
    requestedPaths: MutableList<String>? = null
  ): OkHttpClient {
    return OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
      val req = chain.request()
      requestedPaths?.add(req.url.encodedPath)
      val (body, cookies) = when (req.url.encodedPath) {
        "/eapi/register/anonimous" ->
          """{"code":200,"userId":1}""" to listOf("MUSIC_A=test_token; Path=/")
        "/eapi/search/song/list/page" -> songResponse to emptyList()
        "/eapi/v1/search/album/get" -> albumResponse to emptyList()
        else -> error("Unexpected path: ${req.url.encodedPath}")
      }
      Response.Builder()
        .request(req)
        .protocol(Protocol.HTTP_1_1)
        .code(200)
        .message("OK")
        .apply { cookies.forEach { addHeader("Set-Cookie", it) } }
        .body(body.toResponseBody("application/json".toMediaType()))
        .build()
    }).build()
  }

  private suspend fun fetchNetworkCandidate(customResolver: CoverUriResolver, model: APlayerModel): Uri? =
    withContext(Dispatchers.IO) {
      customResolver.resolveSources(model, "test-key").candidates.last { it.network }.fetch() as? Uri
    }

  @Test fun songCoverIgnoresDurationGateAndPrefersCloserDurationOnTie() = runBlocking {
    f.settings.loadLocalEmbeddedCover = false
    val song = Song(
      sourceId = SourceId.MEDIASTORE,
      sourceKey = "10",
      data = "/music/friend.mp3",
      displayName = "朋友.mp3",
      title = "朋友",
      album = "冲入禁区",
      artist = "臧天朔",
      duration = 229486L
    )
    val songJson = """
      {"code":200,"data":{"resources":[
        {"baseInfo":{"simpleSongData":{"id":1,"name":"朋友","ar":[{"id":1,"name":"臧天朔"}],"al":{"id":1,"name":"世纪歌典","picUrl":"http://img/far.jpg"},"dt":319960}}},
        {"baseInfo":{"simpleSongData":{"id":2,"name":"朋友","ar":[{"id":1,"name":"臧天朔"}],"al":{"id":2,"name":"精选现场","picUrl":"http://img/close.jpg"},"dt":243880}}}
      ]}}
    """.trimIndent()
    val customResolver = f.coverResolver(mockNetEaseHttp(songResponse = songJson))
    assertEquals(Uri.parse("http://img/close.jpg"), fetchNetworkCandidate(customResolver, song))
  }

  @Test fun songCoverPrefersHighConfidenceAlbumWithoutQueryingSong() = runBlocking {
    f.settings.loadLocalEmbeddedCover = false
    val song = Song(
      sourceId = SourceId.MEDIASTORE,
      sourceKey = "11",
      data = "/music/friend.mp3",
      displayName = "朋友.mp3",
      title = "朋友",
      album = "冲入禁区",
      artist = "臧天朔",
      duration = 229486L
    )
    val albumJson = """
      {"code":200,"result":{"albums":[
        {"id":19743,"name":"冲入禁区","picUrl":"http://img/original_album.jpg","artist":{"id":6512,"name":"臧天朔"}}
      ]}}
    """.trimIndent()
    val requestedPaths = mutableListOf<String>()
    val customResolver = f.coverResolver(mockNetEaseHttp(albumResponse = albumJson, requestedPaths = requestedPaths))
    assertEquals(Uri.parse("http://img/original_album.jpg"), fetchNetworkCandidate(customResolver, song))
    assertFalse("/eapi/search/song/list/page" in requestedPaths)
    assertTrue("/eapi/v1/search/album/get" in requestedPaths)
  }

  @Test fun songCoverFallsBackToSongWhenAlbumSearchMisses() = runBlocking {
    f.settings.loadLocalEmbeddedCover = false
    val song = Song(
      sourceId = SourceId.MEDIASTORE,
      sourceKey = "12",
      data = "/music/daoxiang.mp3",
      displayName = "稻香.mp3",
      title = "稻香",
      album = "为日本加油",
      artist = "周杰伦",
      duration = 223504L
    )
    val songJson = """
      {"code":200,"data":{"resources":[
        {"baseInfo":{"simpleSongData":{"id":1,"name":"稻香","ar":[{"id":1,"name":"周杰伦"}],"al":{"id":1,"name":"魔杰座","picUrl":"http://img/song.jpg"},"dt":223000}}}
      ]}}
    """.trimIndent()
    val requestedPaths = mutableListOf<String>()
    val customResolver = f.coverResolver(mockNetEaseHttp(songResponse = songJson, requestedPaths = requestedPaths))
    assertEquals(Uri.parse("http://img/song.jpg"), fetchNetworkCandidate(customResolver, song))
    assertTrue("/eapi/v1/search/album/get" in requestedPaths)
    assertTrue("/eapi/search/song/list/page" in requestedPaths)
  }

  @Test fun songCoverSkipsOrRejectsUncertainAlbumAndFallsBackToSong() = runBlocking {
    f.settings.loadLocalEmbeddedCover = false
    val songJson = """
      {"code":200,"data":{"resources":[
        {"baseInfo":{"simpleSongData":{"id":1,"name":"朋友","ar":[{"id":1,"name":"周华健"}],"al":{"id":1,"name":"朋友","picUrl":"http://img/song_fallback.jpg"},"dt":312000}}}
      ]}}
    """.trimIndent()
    val sameNameAlbumJson = """
      {"code":200,"result":{"albums":[
        {"id":2,"name":"朋友","picUrl":"http://img/wrong_album.jpg","artist":{"id":10,"name":"其他歌手"}}
      ]}}
    """.trimIndent()

    // 1. 歌手为空或 <unknown> 时跳过专辑优先查询，避免同名专辑误匹配
    for (artist in listOf("", "<unknown>")) {
      val requestedPaths = mutableListOf<String>()
      val song = Song(
        sourceId = SourceId.MEDIASTORE,
        sourceKey = "13",
        data = "/music/friend.mp3",
        displayName = "朋友.mp3",
        title = "朋友",
        album = "朋友",
        artist = artist,
        duration = 312000L
      )
      val customResolver = f.coverResolver(
        mockNetEaseHttp(songResponse = songJson, albumResponse = sameNameAlbumJson, requestedPaths = requestedPaths)
      )
      assertEquals(Uri.parse("http://img/song_fallback.jpg"), fetchNetworkCandidate(customResolver, song))
      assertFalse("/eapi/v1/search/album/get" in requestedPaths)
      assertTrue("/eapi/search/song/list/page" in requestedPaths)
    }

    // 2. 歌手与专辑名有效但专辑歌手不匹配（得分 70 < 80）时拒绝专辑结果并回退单曲
    val requestedPaths = mutableListOf<String>()
    val validTagSong = Song(
      sourceId = SourceId.MEDIASTORE,
      sourceKey = "14",
      data = "/music/friend.mp3",
      displayName = "朋友.mp3",
      title = "朋友",
      album = "冲入禁区",
      artist = "臧天朔",
      duration = 229486L
    )
    val wrongArtistAlbumJson = """
      {"code":200,"result":{"albums":[
        {"id":3,"name":"冲入禁区","picUrl":"http://img/wrong_artist_album.jpg","artist":{"id":99,"name":"周华健"}}
      ]}}
    """.trimIndent()
    val validTagSongJson = """
      {"code":200,"data":{"resources":[
        {"baseInfo":{"simpleSongData":{"id":1,"name":"朋友","ar":[{"id":1,"name":"臧天朔"}],"al":{"id":1,"name":"世纪歌典","picUrl":"http://img/song_ok.jpg"},"dt":319960}}}
      ]}}
    """.trimIndent()
    val customResolver = f.coverResolver(
      mockNetEaseHttp(
        songResponse = validTagSongJson,
        albumResponse = wrongArtistAlbumJson,
        requestedPaths = requestedPaths
      )
    )
    assertEquals(Uri.parse("http://img/song_ok.jpg"), fetchNetworkCandidate(customResolver, validTagSong))
    assertTrue("/eapi/v1/search/album/get" in requestedPaths)
    assertTrue("/eapi/search/song/list/page" in requestedPaths)
  }

  @Test fun albumCoverUsesArtistFieldToDisambiguateSameNameAlbums() = runBlocking {
    val album = Album(1L, "朋友", 2L, "臧天朔", 1)
    val albumJson = """
      {"code":200,"result":{"albums":[
        {"id":1,"name":"朋友","picUrl":"http://img/other_artist.jpg","artist":{"id":10,"name":"周华健"}},
        {"id":2,"name":"朋友","picUrl":"http://img/target_artist.jpg","artists":[{"id":20,"name":"臧天朔"}]}
      ]}}
    """.trimIndent()
    val customResolver = f.coverResolver(mockNetEaseHttp(albumResponse = albumJson))
    assertEquals(Uri.parse("http://img/target_artist.jpg"), fetchNetworkCandidate(customResolver, album))
  }

  @Test fun songCoverStopsImmediatelyOnRateLimit405WithoutSongFallback() = runBlocking {
    f.settings.loadLocalEmbeddedCover = false
    val song = Song(
      sourceId = SourceId.MEDIASTORE,
      sourceKey = "15",
      data = "/music/heart.mp3",
      displayName = "The Heart Of Everything.mp3",
      title = "The Heart Of Everything",
      album = "The Heart Of Everything",
      artist = "Within Temptation",
      duration = 335000L
    )
    val requestedPaths = mutableListOf<String>()
    val customResolver = f.coverResolver(
      mockNetEaseHttp(
        albumResponse = """{"code":405,"message":"操作频繁，请稍候再试"}""",
        requestedPaths = requestedPaths
      )
    )
    assertNull(fetchNetworkCandidate(customResolver, song))
    assertTrue("/eapi/v1/search/album/get" in requestedPaths)
    assertFalse("/eapi/search/song/list/page" in requestedPaths)

    val callsAfter405 = requestedPaths.size
    assertNull(fetchNetworkCandidate(customResolver, song))
    assertEquals(callsAfter405, requestedPaths.size)
  }
}
