package remix.myplayer.service.playback

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import remix.myplayer.data.model.audio.Folder
import remix.myplayer.data.model.audio.PlayList
import remix.myplayer.data.model.audio.Song
import remix.myplayer.data.model.audio.SourceId
import kotlin.random.Random

class QueueAppendTest {

  private fun song(key: String, dir: String = "/music") = Song(
    sourceId = SourceId.MEDIASTORE,
    sourceKey = key,
    data = "$dir/$key.mp3",
    displayName = "$key.mp3",
    title = key,
    artist = "artist"
  )

  private fun keys(songs: List<Song>) = songs.map { it.sourceKey }

  @Test
  fun followScopeOf_resolvesAllSongsFolderOrNone() {
    val folder = Folder(name = "A", count = 1, path = "/music/A")

    assertEquals(FOLLOW_ALL, followScopeOf(allSongs = true, source = null))
    assertEquals(FOLLOW_ALL, followScopeOf(allSongs = true, source = folder))
    assertEquals("/music/A", followScopeOf(allSongs = false, source = folder))
    assertEquals("", followScopeOf(allSongs = false, source = null))
    assertEquals("", followScopeOf(allSongs = false, source = PlayList(id = 1, name = "fav", songIdentities = emptyList(), date = 0)))
  }

  @Test
  fun inFollowScope_matchesAllSongsOrDirectChildrenOfFolder() {
    assertFalse(inFollowScope("", song("a")))
    assertTrue(inFollowScope(FOLLOW_ALL, song("a")))

    assertTrue(inFollowScope("/music/A", song("a", dir = "/music/A")))
    // 子目录和同前缀目录都不属于该文件夹
    assertFalse(inFollowScope("/music/A", song("b", dir = "/music/A/sub")))
    assertFalse(inFollowScope("/music/A", song("c", dir = "/music/AB")))
    assertFalse(inFollowScope("/music/A", song("d", dir = "/music")))
  }

  @Test
  fun newLibrarySongs_returnsOnlySongsNewToLibraryInLibraryOrder() {
    val old = listOf(song("a"), song("b"))
    val new = listOf(song("c"), song("a"), song("b"), song("d"))

    assertEquals(listOf("c", "d"), keys(newLibrarySongs(old, new, FOLLOW_ALL)))
  }

  @Test
  fun newLibrarySongs_onlyIncludesAdditionsInFollowedFolder() {
    val old = listOf(song("a"))
    val new = old + listOf(song("b"), song("c", "/music/sub"))

    assertEquals(listOf("b"), keys(newLibrarySongs(old, new, "/music")))
  }

  @Test
  fun newLibrarySongs_skipsSongsAlreadyQueued() {
    // UI 可能已经用较新的快照建立了队列
    val old = listOf(song("a"))
    val new = listOf(song("a"), song("b"), song("c"))

    val added = newLibrarySongs(old, new, FOLLOW_ALL)
    assertEquals(listOf("c"), keys(added.excludingSongs(listOf(song("a"), song("b")))))
  }

  @Test
  fun newLibrarySongs_doesNotRestoreSongsRemovedFromQueue() {
    // 用户手动从队列移除了 b，媒体库再次更新时不应加回
    val old = listOf(song("a"), song("b"))
    val new = listOf(song("a"), song("b"), song("c"))

    val added = newLibrarySongs(old, new, FOLLOW_ALL)
    assertEquals(listOf("c"), keys(added.excludingSongs(listOf(song("a")))))
  }

  @Test
  fun newLibrarySongs_returnsEmptyWhenNothingAddedOrSongsRemoved() {
    val old = listOf(song("a"), song("b"))

    assertTrue(newLibrarySongs(old, old, FOLLOW_ALL).isEmpty())
    assertTrue(newLibrarySongs(old, listOf(song("a")), FOLLOW_ALL).isEmpty())
  }

  @Test
  fun shuffleOrderAfterAppend_keepsPlayedPartAndPutsNewSongsAfterCurrent() {
    // 原随机顺序 2 -> 0 -> 4 -> 1 -> 3，已播 2、0，正在播 4，追加 3 首（索引 5、6、7）
    val shuffled = intArrayOf(2, 0, 4, 1, 3)

    repeat(50) { seed ->
      val result = shuffleOrderAfterAppend(shuffled, currentIndex = 4, appendCount = 3, random = Random(seed))

      assertArrayEquals(intArrayOf(2, 0, 4), result.copyOfRange(0, 3))
      assertEquals((0 until 8).toSet(), result.toSet())
      assertEquals(8, result.size)
    }
  }

  @Test
  fun shuffleOrderAfterAppend_whenCurrentIsLast_appendsOnlyNewSongsAfterIt() {
    // 队列已经播放到随机顺序末尾（例如播放结束后扫描出新歌）
    val shuffled = intArrayOf(1, 2, 0)

    val result = shuffleOrderAfterAppend(shuffled, currentIndex = 0, appendCount = 2, random = Random(1))

    assertArrayEquals(intArrayOf(1, 2, 0), result.copyOfRange(0, 3))
    assertEquals(setOf(3, 4), result.copyOfRange(3, 5).toSet())
  }

  @Test
  fun shuffleOrderAfterAppend_reshufflesUnplayedSongsTogetherWithNewSongs() {
    val shuffled = intArrayOf(0, 1, 2, 3, 4, 5, 6, 7)

    // 未播放的旧歌和新歌一起打乱，至少有一种随机种子会让新歌排到旧歌前面
    val newSongBeforeOld = (0 until 50).any { seed ->
      val rest = shuffleOrderAfterAppend(shuffled, currentIndex = 0, appendCount = 4, random = Random(seed))
        .drop(1)
      rest.indexOfFirst { it >= 8 } < rest.indexOfFirst { it in 1..7 }
    }
    assertTrue(newSongBeforeOld)
  }

  @Test
  fun shuffleOrderAfterAppend_whenCurrentMissing_returnsFullPermutation() {
    val result = shuffleOrderAfterAppend(intArrayOf(1, 0), currentIndex = 5, appendCount = 1, random = Random(0))

    assertEquals(setOf(0, 1, 2), result.toSet())
    assertEquals(3, result.size)
  }
}
