package remix.myplayer.repo

import android.app.Application
import kotlinx.coroutines.CompletableDeferred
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
import org.robolectric.annotation.Config
import remix.myplayer.data.model.audio.Song
import remix.myplayer.data.model.audio.SongIdentity
import remix.myplayer.data.model.audio.SongMetadata
import remix.myplayer.data.prefs.PlaybackRecordPrefs
import remix.myplayer.data.model.audio.PlayList
import remix.myplayer.helper.SortOrder
import remix.myplayer.service.PlayQueueStore
import remix.myplayer.service.playback.ProgressManager
import remix.myplayer.service.playback.Playback
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = Application::class)
class SongQueueObservationTest {
  private lateinit var f: SongRepoTestFixture
  @Before fun setup() = runBlocking { f = SongRepoTestFixture(); f.start() }
  @After fun close() { f.close() }

  @Test fun singleIdentityLookupAndEmptyLookup() = runBlocking {
    assertTrue(f.songs.songsByIdentity(emptyList()).isEmpty())
    assertEquals(0, f.media.calls)
    assertEquals(SongIdentity.local(1), f.songs.songByIdentity(SongIdentity.local(1))?.songIdentity)
    assertNull(f.songs.songByIdentity(SongIdentity.local(999)))
  }

  @Test fun mixedObservationTracksBothLibraryAndRemoteMetadataChanges() = runBlocking {
    val remote = f.remote("remote.flac")
    val keys = listOf(SongIdentity.local(1), remote.songIdentity, SongIdentity.local(2))
    val emissions = Channel<List<Song>>(Channel.UNLIMITED)
    val job = launch(Dispatchers.Default) { f.songs.observeSongsByIdentity(keys).collect { emissions.send(it) } }
    try {
      assertEquals(keys, withTimeout(5000) { emissions.receive() }.map { it.songIdentity })
      assertTrue(f.metadata.cacheIfAbsent(remote, SongMetadata("Cached", "Album", "Artist", 1000, "", "", null)))
      val cached = withTimeout(5000) { emissions.receive() }
      assertEquals(keys, cached.map { it.songIdentity })
      assertEquals("Cached", cached[1].title)
      f.media.ids = listOf(2L)
      f.library.refresh()
      assertEquals(keys.drop(1), withTimeout(5000) { emissions.receive() }.map { it.songIdentity })
      f.db.webDavDao().delete(f.dav)
      assertEquals(listOf(keys.last()), withTimeout(5000) { emissions.receive() }.map { it.songIdentity })
    } finally { job.cancelAndJoin(); emissions.close() }
  }

  @Test fun queueObservationTracksAppendReorderRemovalAndClear() = runBlocking {
    val one = f.remote("one.flac")
    val two = f.remote("two.flac")
    val emissions = Channel<List<SongIdentity>>(Channel.UNLIMITED)
    val job = launch(Dispatchers.Default) {
      f.queue.observeQueueSongs().collect { emissions.send(it.map { song -> song.songIdentity }) }
    }
    try {
      assertTrue(withTimeout(5000) { emissions.receive() }.isEmpty())
      f.queue.insert(listOf(one, two, one))
      assertEquals(listOf(one.songIdentity, two.songIdentity), withTimeout(5000) { emissions.receive() })
      f.queue.replace(listOf(two, one, two))
      assertEquals(listOf(two.songIdentity, one.songIdentity), withTimeout(5000) { emissions.receive() })
      f.queue.removeByIdentities(listOf(two.songIdentity))
      assertEquals(listOf(one.songIdentity), withTimeout(5000) { emissions.receive() })
      f.queue.clear()
      assertTrue(withTimeout(5000) { emissions.receive() }.isEmpty())
      assertEquals(0, f.media.calls)
    } finally { job.cancelAndJoin(); emissions.close() }
  }

  @Test fun queueObservationUpdatesCachedTagsAndSourceWithoutChangingSavedIdentities() = runBlocking {
    val remote = f.remote("remote.flac")
    f.queue.replace(listOf(remote))
    val emissions = Channel<List<Song>>(Channel.UNLIMITED)
    val job = launch(Dispatchers.Default) { f.queue.observeQueueSongs().collect { emissions.send(it) } }
    try {
      assertEquals(remote.songIdentity, withTimeout(5000) { emissions.receive() }.single().songIdentity)
      assertTrue(f.metadata.cacheIfAbsent(remote, SongMetadata("Cached title", "", "", 0, "", "", null)))
      assertEquals("Cached title", withTimeout(5000) { emissions.receive() }.single().title)
      f.db.webDavDao().delete(f.dav)
      assertTrue(withTimeout(5000) { emissions.receive() }.isEmpty())
      assertEquals(listOf(remote.songIdentity), f.queue.getIdentities())
      assertEquals(0, f.media.calls)
    } finally { job.cancelAndJoin(); emissions.close() }
  }

  @Test fun defaultQueueUsesGlobalSortAndMissingLastSongFallsBackToFirst() = runBlocking {
    f.settings.songSortOrder = SortOrder.SONG_Z_A
    f.settings.lastSong = "missing"
    val restored = PlayQueueStore(f.songs, f.queue, f.settings).restore()
    assertFalse(restored.hasSavedQueue)
    assertEquals(0, restored.position)
    assertEquals(listOf("2", "1"), restored.songs.map { it.sourceKey })
    assertEquals(restored.songs.map { it.songIdentity }, f.queue.getIdentities())
  }

  @Test fun playbackRecordMembershipUsesSuppliedPlaylistAndIdentityNotTitle() = runBlocking {
    val remote = f.remote("track.flac")
    val id = f.lists.insertPlayList("Progress")
    f.lists.addSongsToPlayList(listOf(remote.songIdentity), "Progress")
    val snapshot = requireNotNull(f.lists.getPlayList(id))
    val records = PlaybackRecordPrefs(f.context).apply { sp.edit().clear().commit() }
    val manager = ProgressManager(f.settings, records, f.getItemSongs, f.lists)
    try {
      assertFalse(manager.hasResumableRecord(snapshot))
      records.savePlaybackRecord("playlist:$id", PlaybackRecordPrefs.PlaybackRecord(remote.songIdentity, 1234))
      assertTrue(manager.hasResumableRecord(snapshot))
      f.lists.removeSongs(id, setOf(remote.songIdentity))
      assertTrue(manager.hasResumableRecord(snapshot))
      assertFalse(manager.hasResumableRecord(f.lists.getPlayList(id)!!))
      assertFalse(manager.hasResumableRecord(PlayList(id, "Progress", emptyList(), 0)))
      assertEquals(0, f.media.calls)
    } finally { manager.stop() }
  }
  @Test fun resumeUsesUserSortAndFindsRecordedIdentityInReorderedSongs() = runBlocking {
    val id = f.lists.insertPlayList("Resume")
    f.lists.addSongsToPlayList(listOf(SongIdentity.local(1), SongIdentity.local(2)), "Resume")
    f.settings.setPlayListDetailSortOrder(id, SortOrder.SONG_Z_A)
    val playlist = requireNotNull(f.lists.getPlayList(id))
    val records = PlaybackRecordPrefs(f.context).apply { sp.edit().clear().commit() }
    records.savePlaybackRecord("playlist:$id", PlaybackRecordPrefs.PlaybackRecord(SongIdentity.local(1), 1234))
    val manager = ProgressManager(f.settings, records, f.getItemSongs, f.lists)
    // No actual player is needed for a saved record; fail if unexpected playback I/O is invoked.
    val playback = Proxy.newProxyInstance(Playback::class.java.classLoader,
      arrayOf(Playback::class.java)) { _, method, _ ->
      if (method.name == "getCurrentSong") null else error("Unexpected playback call: ${method.name}")
    } as Playback
    val result = CompletableDeferred<Triple<List<Song>, Int, Long>>()
    try {
      manager.resumeFrom(this, playlist, playback, onContinue = { fail("Expected saved-record restore") },
        onRestore = { songs, index, position -> result.complete(Triple(songs, index, position)) })
      val (songs, index, position) = withTimeout(5000) { result.await() }
      assertEquals(listOf("2", "1"), songs.map { it.sourceKey })
      assertEquals(1, index)
      assertEquals(1234L, position)
    } finally { manager.stop() }
  }
}
