package remix.myplayer.viewmodel

import android.app.Application
import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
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
import org.robolectric.util.ReflectionHelpers
import remix.myplayer.App
import remix.myplayer.data.model.audio.Song
import remix.myplayer.data.model.audio.SongIdentity
import remix.myplayer.data.model.audio.SongMetadata
import remix.myplayer.helper.SortOrder
import remix.myplayer.repo.AlbumRepoImpl
import remix.myplayer.repo.ArtistRepoImpl
import remix.myplayer.repo.FolderRepoImpl
import remix.myplayer.repo.SongQuery
import remix.myplayer.repo.SongRepoTestFixture
import remix.myplayer.repo.usecase.ExportPlayListUseCase
import remix.myplayer.repo.usecase.PlayFromUriUseCase

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = Application::class)
class LibraryViewModelTest {
  private lateinit var f: SongRepoTestFixture
  private lateinit var vm: LibraryViewModel
  private var previousApp: App? = null

  @Before fun setup() = runBlocking {
    f = SongRepoTestFixture()
    f.start()
    // PermissionUtil uses App.context. Attach a lightweight App to the test context without
    // running production onCreate (Hilt, app migration, networking or shortcut setup).
    previousApp = ReflectionHelpers.getStaticField<App?>(App::class.java, "context")
    val app = App()
    ReflectionHelpers.setField(app, "mBase", f.context)
    ReflectionHelpers.setStaticField(App::class.java, "context", app)
    vm = LibraryViewModel(SavedStateHandle(), f.context, f.songs, f.getItemSongs, f.library,
      AlbumRepoImpl(f.songs, f.settings), ArtistRepoImpl(f.songs, f.settings), f.genres,
      f.lists, FolderRepoImpl(f.songs, f.settings), f.coverResolver(), f.histories, f.settings,
      ExportPlayListUseCase(f.context, f.getItemSongs), PlayFromUriUseCase(f.context, f.songs, f.library),
      f.customCovers)
  }

  @After fun close() {
    try {
      if (::vm.isInitialized) vm.viewModelScope.cancel()
      shadowOf(Looper.getMainLooper()).idle()
    } finally {
      ReflectionHelpers.setStaticField(App::class.java, "context", previousApp)
      if (::f.isInitialized) f.close()
    }
  }

  @Test fun explicitQueryOrderOverridesGlobalOrderAndStillAppliesFilters() = runBlocking {
    f.settings.songSortOrder = SortOrder.SONG_Z_A
    assertEquals(listOf("2", "1"), vm.observeSongs().first().map { it.sourceKey })
    val explicit = SongQuery(albumId = 1L, sortOrder = SortOrder.SONG_A_Z)
    assertEquals(listOf("1", "2"), vm.observeSongs(explicit).first().map { it.sourceKey })
    assertTrue(vm.observeSongs(explicit.copy(albumId = 99)).first().isEmpty())
    val calls = f.media.calls
    f.settings.songSortOrder = SortOrder.DATE_DESC
    assertEquals(listOf("1", "2"), vm.observeSongs(explicit).first().map { it.sourceKey })
    assertEquals(calls, f.media.calls)
  }

  @Test fun activeDefaultQueryReordersOnPreferenceChangeWithoutRescanning() = runBlocking {
    val emissions = Channel<List<String>>(Channel.UNLIMITED)
    val job = launch(Dispatchers.Default) { vm.observeSongs().collect { emissions.send(it.map { song -> song.sourceKey }) } }
    try {
      assertEquals(listOf("1", "2"), withTimeout(5000) { emissions.receive() })
      val calls = f.media.calls
      f.settings.songSortOrder = SortOrder.SONG_Z_A
      shadowOf(Looper.getMainLooper()).idle()
      assertEquals(listOf("2", "1"), withTimeout(5000) { emissions.receive() })
      assertEquals(calls, f.media.calls)
    } finally { job.cancelAndJoin(); emissions.close() }
  }

  // stateIn uses viewModelScope/Main. Pump Robolectric's main looper until its published
  // state matches the expected transition, with a bounded timeout and no unbounded sleeps.
  private suspend fun awaitHistory(predicate: (List<Pair<Song, Int>>) -> Boolean): List<Pair<Song, Int>> =
    withTimeout(10000) {
      while (true) {
        shadowOf(Looper.getMainLooper()).idle()
        val value = vm.historySongs.value
        if (predicate(value)) return@withTimeout value
        delay(10)
      }
      @Suppress("UNREACHABLE_CODE")
      error("unreachable")
    }

  @Test fun historiesKeepCountsPairedWithIdentitiesAndFollowRemoteAndLocalChanges() = runBlocking {
    val remote = f.remote("history.flac")
    val missing = SongIdentity.local(999)
    val local = SongIdentity.local(1)
    f.histories.update(remote.songIdentity, checkDuplicate = false)
    repeat(2) { f.histories.update(local, checkDuplicate = false) }
    repeat(4) { f.histories.update(missing, checkDuplicate = false) }
    val job = launch(Dispatchers.Default) { vm.historySongs.collect { } }
    try {
      val first = awaitHistory { it.size == 2 }
      assertEquals(mapOf(local to 2, remote.songIdentity to 1), first.associate { it.first.songIdentity to it.second })
      f.histories.update(remote.songIdentity, checkDuplicate = false)
      val updated = awaitHistory { rows -> rows.any { it.first.songIdentity == remote.songIdentity && it.second == 2 } }
      assertEquals(2, updated.size)
      assertTrue(f.metadata.cacheIfAbsent(remote, SongMetadata("Updated title", "Album", "Artist", 1000, "", "", null)))
      val cached = awaitHistory { rows -> rows.any { it.first.songIdentity == remote.songIdentity && it.first.title == "Updated title" } }
      assertEquals(2, cached.single { it.first.songIdentity == remote.songIdentity }.second)
      f.db.webDavDao().delete(f.dav)
      val remaining = awaitHistory { it.size == 1 && it.single().first.songIdentity == local }
      assertEquals(2, remaining.single().second)
      f.media.ids = listOf(2L)
      f.library.refresh()
      assertTrue(awaitHistory { it.isEmpty() }.isEmpty())
      f.histories.update(SongIdentity.local(2), checkDuplicate = false)
      val added = awaitHistory { it.size == 1 && it.single().first.songIdentity == SongIdentity.local(2) }
      assertEquals(1, added.single().second)
      f.histories.clear()
      assertTrue(awaitHistory { it.isEmpty() }.isEmpty())
    } finally { job.cancelAndJoin() }
  }
}
