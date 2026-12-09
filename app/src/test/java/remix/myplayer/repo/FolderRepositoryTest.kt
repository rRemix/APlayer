package remix.myplayer.repo

import android.app.Application
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import remix.myplayer.data.model.audio.Folder
import remix.myplayer.helper.ItemsSorter
import remix.myplayer.helper.SortOrder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = Application::class)
class FolderRepositoryTest {
  private lateinit var f: SongRepoTestFixture

  @Before fun setup() = runBlocking { f = SongRepoTestFixture(); f.start() }
  @After fun close() { f.close() }

  @Test fun timeSortUsesLatestSongModificationInBothDirections() = runBlocking {
    f.media.ids = listOf(1L, 3L, 2L)
    f.media.paths = mapOf(
      1L to "/music/Z/old.flac",
      3L to "/music/Z/new.flac",
      2L to "/music/A/song.flac"
    )
    val folders = FolderRepoImpl(f.songs, f.settings)
    val older = Folder("A", 1, "/music/A", dateModified = 2000L)
    val newer = Folder("Z", 2, "/music/Z", dateModified = 3000L)

    f.settings.folderSortOrder = SortOrder.DATE
    assertEquals(listOf(older, newer), folders.observeFolders().first())
    f.settings.folderSortOrder = SortOrder.DATE_DESC
    assertEquals(listOf(newer, older), folders.observeFolders().first())
  }

  @Test fun equalModificationTimesUseNaturalPathOrderInBothDirections() {
    val two = Folder("Same", 1, "/music/2", dateModified = 1000L)
    val ten = Folder("Same", 1, "/music/10", dateModified = 1000L)
    val unknown = Folder("Unknown", 1, "/music/unknown")
    val folders = listOf(ten, unknown, two)

    assertEquals(listOf(unknown, two, ten), ItemsSorter.sortedFolders(folders, SortOrder.DATE))
    assertEquals(listOf(two, ten, unknown), ItemsSorter.sortedFolders(folders, SortOrder.DATE_DESC))
  }

  @Test fun defaultSortStillUsesFolderNames() = runBlocking {
    f.media.paths = mapOf(
      1L to "/music/10/song.flac",
      2L to "/music/2/song.flac"
    )
    val folders = FolderRepoImpl(f.songs, f.settings).observeFolders().first()

    assertEquals(listOf("2", "10"), folders.map { it.name })
  }
}
