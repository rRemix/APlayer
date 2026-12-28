package remix.myplayer.lyric

import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.charset.Charset

class LrcParserTest {
  private fun parse(data: ByteArray) = LyricParser.parse(data).map { it.time to it.content }

  @Test fun utf8WithEmojiIsDecoded() {
    val lyric = "[00:01.00]Good night 😴\n[00:02.50]I love you"

    assertEquals(
      listOf(1000L to "Good night 😴", 2500L to "I love you"),
      parse(lyric.toByteArray())
    )
  }

  @Test fun utf8BomDoesNotHideFirstLine() {
    val lyric = "\uFEFF[00:01.00]第一行\n[00:02.50]第二行"

    assertEquals(listOf(1000L to "第一行", 2500L to "第二行"), parse(lyric.toByteArray()))
  }

  @Test fun legacyEncodingsAreStillDetected() {
    mapOf(
      "GBK" to "让我们荡起双桨 小船儿推开波浪",
      "Big5" to "讓我們盪起雙槳 小船兒推開波浪",
      "Shift_JIS" to "さくら さくら 野山も里も",
      "ISO-2022-JP" to "さくら さくら 野山も里も",
      "EUC-KR" to "나의 살던 고향은 꽃피는 산골",
      "UTF-16" to "让我们荡起双桨 小船儿推开波浪"
    ).forEach { (charset, text) ->
      val lyric = "[00:01.00]$text\n[00:02.50]$text"

      assertEquals(
        charset,
        listOf(1000L to text, 2500L to text),
        parse(lyric.toByteArray(Charset.forName(charset)))
      )
    }
  }
}
