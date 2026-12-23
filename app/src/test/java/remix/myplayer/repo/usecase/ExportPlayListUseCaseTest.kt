package remix.myplayer.repo.usecase

import android.app.Application
import android.net.Uri
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import remix.myplayer.R
import remix.myplayer.data.model.audio.SongIdentity
import remix.myplayer.helper.SortOrder
import remix.myplayer.repo.SongRepoTestFixture
import remix.myplayer.ui.nav.MessageNotifier
import java.io.File

// The file format, ordering and filtering are tested with the real exporter. Only the
// user notification is replaced, so no production App/Hilt startup or string resources are needed.
@Implements(value = MessageNotifier::class, isInAndroidSdk = false)
class ShadowExportMessageNotifier {
  @Implementation
  fun show(resId: Int, vararg formatArgs: Any) {
    notifications.add(resId)
  }

  companion object {
    val notifications = java.util.Collections.synchronizedList(mutableListOf<Int>())
  }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = Application::class,
  shadows = [ShadowExportMessageNotifier::class], instrumentedPackages = ["remix.myplayer.ui.nav"])
class ExportPlayListUseCaseTest {
  private lateinit var f: SongRepoTestFixture
  private lateinit var file: File
  @Before fun setup() = runBlocking {
    f = SongRepoTestFixture()
    f.start()
    ShadowExportMessageNotifier.notifications.clear()
    file = File.createTempFile("playlist", ".m3u", f.context.cacheDir)
  }
  @After fun close() {
    try { if (::file.isInitialized) file.delete() } finally { if (::f.isInitialized) f.close() }
  }

  @Test fun exportUsesUserSortAndFiltersRemoteSongs() = runBlocking {
    val id = f.lists.insertPlayList("Export")
    val remote = f.remote("remote.flac")
    f.lists.addSongsToPlayList(listOf(SongIdentity.local(2), remote.songIdentity, SongIdentity.local(1)), "Export")
    f.settings.setPlayListDetailSortOrder(id, SortOrder.SONG_A_Z)
    ExportPlayListUseCase(f.context, f.getItemSongs)(f.lists.getPlayList(id), Uri.fromFile(file))
    assertEquals(listOf(R.string.export_success), ShadowExportMessageNotifier.notifications.toList())
    val lines = file.readLines()
    assertEquals("#EXTM3U", lines.first())
    assertEquals(5, lines.size)
    assertTrue(lines[1].startsWith("#EXTINF:"))
    assertTrue(lines[3].startsWith("#EXTINF:"))
    assertEquals(listOf("/music/song1.flac", "/music/song2.flac"), listOf(lines[2], lines[4]))
    assertTrue(lines.none { it.contains("remote.flac") })
  }

  @Test fun customOrderAndSuppliedSnapshotRemainExportableAfterPlaylistDeletion() = runBlocking {
    val id = f.lists.insertPlayList("Snapshot")
    f.lists.addSongsToPlayList(listOf(SongIdentity.local(2), SongIdentity.local(1)), "Snapshot")
    f.settings.setPlayListDetailSortOrder(id, SortOrder.PLAYLIST_SONG_CUSTOM)
    val saved = requireNotNull(f.lists.getPlayList(id))
    f.lists.deletePlayList(id)
    ExportPlayListUseCase(f.context, f.getItemSongs)(saved, Uri.fromFile(file))
    assertEquals(listOf(R.string.export_success), ShadowExportMessageNotifier.notifications.toList())
    val lines = file.readLines()
    assertEquals(listOf("/music/song2.flac", "/music/song1.flac"), listOf(lines[2], lines[4]))
  }
}
