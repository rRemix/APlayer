package remix.myplayer.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import remix.myplayer.lyric.SimpleLyricLine
import remix.myplayer.lyric.formatWholeLrc

class MediaSessionUpdaterTest {

  @Test
  fun resolveMediaSessionText_fallsBackToSongMetadataWhenLyricMissingOrBlank() {
    assertEquals(
      ResolvedMediaSessionText(title = "晴天", artist = "周杰伦"),
      resolveMediaSessionText("晴天", "周杰伦", null)
    )
    assertEquals(
      ResolvedMediaSessionText(title = "晴天", artist = "周杰伦"),
      resolveMediaSessionText("晴天", "周杰伦", "   \n\t ")
    )
  }

  @Test
  fun resolveMediaSessionText_replacesTitleAndCombinesArtistWhenLyricPresent() {
    assertEquals(
      ResolvedMediaSessionText(title = "故事的小黄花", artist = "周杰伦 - 晴天"),
      resolveMediaSessionText("晴天", "周杰伦", "故事的小黄花")
    )
  }

  @Test
  fun resolveMediaSessionText_normalizesLineBreaksAndHandlesBlankArtist() {
    assertEquals(
      ResolvedMediaSessionText(title = "Line 1 Line 2", artist = "OnlyTitle"),
      resolveMediaSessionText("OnlyTitle", "  ", "  Line 1\nLine 2\r ")
    )
  }

  @Test
  fun formatWholeLrc_formatsTimestampsAndAppliesOffset() {
    val lines = listOf(
      SimpleLyricLine(12_340L, "第一句"),
      SimpleLyricLine(65_000L, "  第二句\n续行 "),
      SimpleLyricLine(70_000L, "   ")
    )
    assertEquals(
      "[00:12.34]第一句\n[01:05.00]第二句 续行",
      formatWholeLrc(lines)
    )
    assertEquals(
      "[00:11.34]第一句\n[01:04.00]第二句 续行",
      formatWholeLrc(lines, offset = 1_000L)
    )
    assertNull(formatWholeLrc(emptyList()))
  }

  @Test
  fun formatWholeLrc_respectsMaxLengthLimit() {
    val lines = listOf(
      SimpleLyricLine(1_000L, "First"),
      SimpleLyricLine(2_000L, "Second")
    )
    assertEquals("[00:01.00]First", formatWholeLrc(lines, maxLength = 20))
  }
}
