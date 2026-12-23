package remix.myplayer.repo.usecase

import android.app.Application
import android.os.Looper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import remix.myplayer.data.model.audio.APlayerModel
import remix.myplayer.data.model.audio.Album
import remix.myplayer.data.model.audio.Artist
import remix.myplayer.data.model.audio.Folder
import remix.myplayer.data.model.audio.Genre
import remix.myplayer.data.model.audio.PlayList
import remix.myplayer.data.model.audio.SongIdentity
import remix.myplayer.data.prefs.PrefKeys
import remix.myplayer.data.prefs.observeSongSortOrderFor
import remix.myplayer.data.prefs.songSortOrderFor
import remix.myplayer.helper.SortOrder
import remix.myplayer.repo.SongRepoTestFixture

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = Application::class)
class ItemSongsUseCaseTest {
  private lateinit var f: SongRepoTestFixture
  private val original = SongSortPolicy.ORIGINAL

  @Before fun setup() = runBlocking { f = SongRepoTestFixture(); f.start() }
  @After fun close() { f.close() }

  @Test fun singleSongIsReturnedUnchangedByBothUseCases() = runBlocking {
    val song = f.remote("single.flac").copy(title = "Supplied title")
    assertSame(song, f.getItemSongs(song).single())
    assertSame(song, f.observeItemSongs(song).first().single())
    assertEquals(0, f.media.calls)
  }

  @Test fun emptyAndUnsupportedItemsDoNotLoadLibrary() = runBlocking {
    val unknown = object : APlayerModel { override fun getKey() = "unknown" }
    assertTrue(f.getItemSongs(emptyList<APlayerModel>()).isEmpty())
    assertTrue(f.getItemSongs(unknown).isEmpty())
    assertTrue(f.observeItemSongs(unknown).first().isEmpty())
    assertEquals(0, f.media.calls)
  }

  @Test fun artistAndAlbumQueriesMatchIdsRatherThanNames() = runBlocking {
    val local = f.songs.localSongs()
    val expected = local.map { it.songIdentity }
    val artist = Artist(1L, "Stale artist name", 0)
    val album = Album(1L, "Stale album name", 1L, "Unknown", 0)
    assertEquals(expected, f.getItemSongs(artist, original).map { it.songIdentity })
    assertEquals(expected, f.observeItemSongs(artist, original).first().map { it.songIdentity })
    assertEquals(expected, f.getItemSongs(album, original).map { it.songIdentity })
    assertEquals(expected, f.observeItemSongs(album, original).first().map { it.songIdentity })
    assertTrue(f.getItemSongs(artist.copy(artistId = 99), original).isEmpty())
    assertTrue(f.observeItemSongs(album.copy(albumId = 99), original).first().isEmpty())
  }

  @Test fun folderQueryUsesExactParentPathNotPrefixOrDisplayName() = runBlocking {
    f.media.paths = mapOf(1L to "/music/live/one.flac", 2L to "/music/live/sub/two.flac")
    val folder = Folder("Unrelated display name", 2, "/music/live")
    val expected = listOf(SongIdentity.local(1))
    assertEquals(expected, f.getItemSongs(folder, original).map { it.songIdentity })
    assertEquals(expected, f.observeItemSongs(folder, original).first().map { it.songIdentity })
    assertTrue(f.getItemSongs(folder.copy(path = "/music"), original).isEmpty())
  }

  @Test fun genreUsesProviderMembershipAndIgnoresMissingAndDuplicateMembers() = runBlocking {
    f.media.genreMembers = listOf(2L, 999L, 2L, 1L)
    val genre = Genre(1, "Rock", 4)
    f.settings.genreDetailSortOrder = SortOrder.SONG_A_Z
    assertEquals(listOf("2", "1"), f.getItemSongs(genre, original).map { it.sourceKey })
    assertEquals(listOf("1", "2"), f.getItemSongs(genre).map { it.sourceKey })
    assertEquals(listOf("2", "1"), f.observeItemSongs(genre, original).first().map { it.sourceKey })
  }

  @Test fun remotePlaylistExpansionRetainsDuplicatesAcrossItemsWithoutLocalScan() = runBlocking {
    val remote = f.remote("one.flac")
    val other = f.remote("two.flac")
    val snapshot = PlayList(77, "Unsaved", listOf(other.songIdentity, remote.songIdentity, other.songIdentity), 0)
    assertEquals(listOf(other.songIdentity, remote.songIdentity, other.songIdentity, remote.songIdentity),
      f.getItemSongs(listOf(snapshot, remote), original).map { it.songIdentity })
    assertEquals(0, f.media.calls)
  }

  @Test fun playlistRepositoryReturnsLatestMembershipAndNullAfterDeletion() = runBlocking {
    val id = f.lists.insertPlayList("Current")
    val one = SongIdentity.local(1)
    val two = f.remote("two.flac").songIdentity
    f.lists.addSongsToPlayList(listOf(one, two), "Current")
    val snapshot = requireNotNull(f.lists.getPlayList(id))
    assertEquals(f.lists.observePlayList(id).first(), snapshot)
    f.lists.updateSongOrder(id, listOf(two, one))
    assertEquals(listOf(two, one), f.lists.getPlayList(id)!!.songIdentities)
    assertEquals(listOf(one, two), snapshot.songIdentities)
    f.lists.deletePlayList(id)
    assertNull(f.lists.getPlayList(id))
    assertEquals(0, f.media.calls)
  }

  @Suppress("DEPRECATION")
  @Test fun playlistObservationTracksGlobalOverrideAndFallbackWithoutRescan() = runBlocking {
    val id = f.lists.insertPlayList("Sort")
    val keys = listOf(SongIdentity.local(2), SongIdentity.local(1))
    f.lists.addSongsToPlayList(keys, "Sort")
    val playlist = requireNotNull(f.lists.getPlayList(id))
    val emissions = Channel<List<String>>(Channel.UNLIMITED)
    val job = launch(Dispatchers.Default) {
      f.observeItemSongs(playlist).collect { emissions.send(it.map { song -> song.sourceKey }) }
    }
    suspend fun expect(vararg keys: String) = withTimeout(5000) {
      // Ignore a possible identical Room re-emission during initial scan.
      while (emissions.receive() != keys.toList()) { }
    }
    try {
      expect("1", "2")
      val calls = f.media.calls
      f.settings.playListDetailSortOrder = SortOrder.SONG_Z_A
      shadowOf(Looper.getMainLooper()).idle()
      expect("2", "1")
      assertTrue(f.settings.setPlayListDetailSortOrder(id, SortOrder.SONG_A_Z))
      shadowOf(Looper.getMainLooper()).idle()
      expect("1", "2")
      f.settings.playListDetailSortOrder = SortOrder.PLAYLIST_SONG_CUSTOM
      f.settings.setPlayListDetailSortOrder(id + 1, SortOrder.SONG_Z_A)
      shadowOf(Looper.getMainLooper()).idle()
      assertEquals(SortOrder.SONG_A_Z, f.settings.songSortOrderFor(playlist))
      assertEquals(listOf("1", "2"), f.getItemSongs(playlist).map { it.sourceKey })
      assertEquals(keys, f.getItemSongs(playlist, original).map { it.songIdentity })
      assertEquals(keys, f.observeItemSongs(playlist, original).first().map { it.songIdentity })
      f.settings.remove(PrefKeys.Setting.CHILD_PLAYLIST_SONG_SORT_ORDER_PREFIX + id)
      shadowOf(Looper.getMainLooper()).idle()
      expect("2", "1")
      assertEquals(calls, f.media.calls)
    } finally { job.cancelAndJoin(); emissions.close() }
  }

  @Test fun allCollectionTypesReadTheirOwnSortPreference() = runBlocking {
    val pairs = listOf(
      Album(1, "Album", 1, "Artist") to SortOrder.TRACK_NUMBER,
      Artist(1, "Artist", 2) to SortOrder.SONG_Z_A,
      Folder("Folder", 2, "/music") to SortOrder.DATE_DESC,
      Genre(1, "Rock", 2) to SortOrder.SONG_A_Z
    )
    f.settings.albumDetailSortOrder = SortOrder.TRACK_NUMBER
    f.settings.artistDetailSortOrder = SortOrder.SONG_Z_A
    f.settings.folderDetailSortOrder = SortOrder.DATE_DESC
    f.settings.genreDetailSortOrder = SortOrder.SONG_A_Z
    for ((item, expected) in pairs) {
      assertEquals(expected, f.settings.songSortOrderFor(item))
      assertEquals(expected, f.settings.observeSongSortOrderFor(item).first())
    }
    val song = f.remote("one.flac")
    assertNull(f.settings.songSortOrderFor(song))
    assertNull(f.settings.observeSongSortOrderFor(song).first())
    assertEquals(0, f.media.calls)
  }
}
