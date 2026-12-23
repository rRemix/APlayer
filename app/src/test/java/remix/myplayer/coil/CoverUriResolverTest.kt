package remix.myplayer.coil

import android.app.Application
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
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
}
