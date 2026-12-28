package remix.myplayer.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import remix.myplayer.data.model.audio.Song
import remix.myplayer.data.model.audio.SourceId
import remix.myplayer.lyric.LyricParser
import remix.myplayer.lyric.SimpleLyricLine
import remix.myplayer.lyric.buildLrcFileName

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
  fun lrcParser_format_formatsTimestampsOffsetAndTranslations() {
    val lines = listOf(
      SimpleLyricLine(12_340L, "Hello", "你好"),
      SimpleLyricLine(65_000L, "  Line 2\nnext "),
      SimpleLyricLine(70_000L, "   ")
    )
    assertEquals(
      "[00:12.34]Hello\n[01:05.00]Line 2 next",
      LyricParser.format(lines)
    )
    assertEquals(
      "[00:11.34]Hello\n[01:04.00]Line 2 next",
      LyricParser.format(lines, offset = 1_000L)
    )
    assertEquals(
      "[00:12.34]Hello\n[00:12.34]你好\n[01:05.00]Line 2 next",
      LyricParser.format(lines, includeTranslation = true)
    )
    assertNull(LyricParser.format(emptyList()))
  }

  @Test
  fun lrcParser_format_respectsMaxLengthLimit() {
    val lines = listOf(
      SimpleLyricLine(1_000L, "First"),
      SimpleLyricLine(2_000L, "Second")
    )
    assertEquals("[00:01.00]First", LyricParser.format(lines, maxLength = 20))
  }

  @Test
  fun buildLrcFileName_usesLocalFileStemOrSanitizedArtistTitle() {
    val localSong = Song(
      sourceId = SourceId.MEDIASTORE,
      sourceKey = "1",
      data = "/storage/emulated/0/Music/周杰伦 - 晴天.flac",
      displayName = "周杰伦 - 晴天.flac",
      title = "晴天",
      artist = "周杰伦"
    )
    assertEquals("周杰伦 - 晴天.lrc", buildLrcFileName(localSong))

    val remoteSong = Song(
      sourceId = SourceId("webdav:1"),
      sourceKey = "remote-1",
      data = "https://example.com/song.mp3",
      displayName = "song.mp3",
      title = "A/B:C",
      artist = "Singer*1"
    )
    assertEquals("Singer_1 - A_B_C.lrc", buildLrcFileName(remoteSong))
  }
}
