package remix.myplayer.baselineprofile

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.provider.MediaStore.Audio.Media
import androidx.annotation.RequiresApi
import androidx.test.platform.app.InstrumentationRegistry
import com.kyant.taglib.Picture
import com.kyant.taglib.TagLib
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

/** Publish silent test tracks before collection, keeping real media out of the test APK. */
internal class ProfileMedia {
  private val resolver = InstrumentationRegistry.getInstrumentation().context.contentResolver
  private val inserted = mutableListOf<Uri>()
  val seeded get() = inserted.isNotEmpty()

  @RequiresApi(Build.VERSION_CODES.Q)
  fun insertTracks() {
    profileTracks.forEachIndexed { index, track ->
      // Four equally sized groups: neither, both, cover only, lyrics only.
      val hasCover = index % 4 == 1 || index % 4 == 2
      val hasLyrics = index % 2 == 1
      val values = ContentValues().apply {
        put(Media.DISPLAY_NAME, "${track.artist} - ${track.title}.mp3")
        put(Media.RELATIVE_PATH, "Music/APlayer/Album $index/")
        put(Media.MIME_TYPE, "audio/mpeg")
        put(Media.IS_PENDING, 1)
      }
      val uri = checkNotNull(resolver.insert(Media.EXTERNAL_CONTENT_URI, values))
      inserted += uri
      checkNotNull(resolver.openOutputStream(uri)).use { it.write(silentMp3(track.durationMs)) }

      val tags = hashMapOf(
        "TITLE" to arrayOf(track.title),
        "ARTIST" to arrayOf(track.artist),
        "ALBUMARTIST" to arrayOf(track.artist),
        "ALBUM" to arrayOf(track.album),
        "DATE" to arrayOf(track.year.toString()),
        "TRACKNUMBER" to arrayOf(track.number.toString())
      )
      if (hasLyrics) tags["LYRICS"] = arrayOf(TEST_LYRICS)
      check(TagLib.savePropertyMap(openFd(uri), tags)) { "Failed to tag ${track.title}" }
      if (hasCover) {
        check(TagLib.savePictures(openFd(uri), arrayOf(cover(index)))) {
          "Failed to embed artwork for ${track.title}"
        }
      }

      values.clear()
      values.put(Media.IS_PENDING, 0)
      check(resolver.update(uri, values, null, null) == 1) { "Failed to publish $uri" }
    }
  }

  // TagLib takes ownership of each detached file descriptor.
  private fun openFd(uri: Uri) = checkNotNull(resolver.openFileDescriptor(uri, "rw")).detachFd()

  fun clear() {
    inserted.forEach { resolver.delete(it, null, null) }
    inserted.clear()
  }

  // MPEG-1 Layer III, 64 kbps, 48 kHz mono. Each 192-byte frame holds 24 ms of silence.
  // Match the catalog duration because SearchScorer rejects differences over four seconds.
  private fun silentMp3(durationMs: Int): ByteArray {
    val frames = (durationMs + 12) / 24
    val buffer = ByteBuffer.allocate(frames * 192)
    repeat(frames) { buffer.putInt(it * 192, 0xFFFB54C0.toInt()) }
    return buffer.array()
  }

  private fun cover(index: Int): Picture {
    val bitmap = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val hue = index * 15f
    canvas.drawColor(Color.HSVToColor(floatArrayOf(hue, 0.56f, 0.76f)))
    paint.color = Color.HSVToColor(floatArrayOf((hue + 90f) % 360, 0.42f, 0.98f))
    canvas.drawCircle(192f, 192f, 152f, paint)
    paint.color = Color.HSVToColor(floatArrayOf((hue + 210f) % 360, 0.62f, 0.45f))
    canvas.drawCircle(390f, 512f, 288f, paint)
    val bytes = ByteArrayOutputStream()
    check(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, bytes))
    bitmap.recycle()
    return Picture(bytes.toByteArray(), "Profile fixture", "Front Cover", "image/jpeg")
  }
}

// Original test text for ordinary and word-synced lines, unrelated to the catalog recordings.
internal const val LYRIC_MARKER = "沿着河岸慢慢走"
private const val TEST_LYRICS = """[00:00.00]晨雾<00:01.00>落在<00:02.00>石桥上
[00:03.00]一只<00:04.00>纸船<00:05.00>迎着光
[00:06.00]$LYRIC_MARKER
[00:09.00]把风装进旧衣袖
[00:12.00]水面铺开金色的路
[00:15.00]一路伸向小城深处
[00:18.00]转过街角听见清晨
[00:21.00]窗台上的花开了"""

internal data class ProfileTrack(
  val title: String,
  val artist: String,
  val album: String,
  val durationMs: Int,
  val number: Int,
  val year: Int
)

// iTunes Search API catalog metadata only. Use separate albums to avoid sharing MediaStore art.
// The first two tracks are adjacent in the default A-Z queue and exercise network then local data.
internal val profileTracks = listOf(
  ProfileTrack("A Sky Full of Stars", "Coldplay", "Ghost Stories", 268466, 8, 2014),
  ProfileTrack("Bad Habits", "Ed Sheeran", "Bad Habits - Single", 230747, 1, 2021),
  ProfileTrack("Fix You", "Coldplay", "X&Y", 294992, 4, 2005),
  ProfileTrack("Perfect", "Ed Sheeran", "÷ (Deluxe)", 263400, 5, 2017),
  ProfileTrack("Paradise", "Coldplay", "Mylo Xyloto", 277610, 3, 2011),
  ProfileTrack("Shivers", "Ed Sheeran", "=", 207853, 2, 2021),
  ProfileTrack("The Scientist", "Coldplay", "A Rush of Blood to the Head", 308930, 4, 2002),
  ProfileTrack("Yellow", "Coldplay", "Parachutes", 269208, 5, 2000),
  ProfileTrack("搁浅", "周杰伦", "七里香", 238133, 6, 2004),
  ProfileTrack("晴天", "周杰伦", "叶惠美", 269747, 3, 2003),
  ProfileTrack("稻香", "周杰伦", "魔杰座", 223453, 11, 2008),
  ProfileTrack("青花瓷", "周杰伦", "我很忙", 239347, 3, 2007),
  ProfileTrack("简单爱", "周杰伦", "范特西", 270987, 3, 2001),
  ProfileTrack("半岛铁盒", "周杰伦", "八度空间", 317400, 2, 2002),
  ProfileTrack("告白气球", "周杰伦", "周杰伦的床边故事", 215590, 8, 2016),
  ProfileTrack("遇见", "孙燕姿", "这一刻", 209760, 2, 2003),
  ProfileTrack("我怀念的", "孙燕姿", "逆光", 289067, 5, 2007),
  ProfileTrack("绿光", "孙燕姿", "风筝", 191560, 1, 2001),
  ProfileTrack("第一天", "孙燕姿", "完美的一天", 253960, 5, 2005),
  ProfileTrack("倔强", "五月天", "神的孩子都在跳舞", 261560, 2, 2004),
  ProfileTrack("突然好想你", "五月天", "后 青春期的诗", 265867, 1, 2008),
  ProfileTrack("后来的我们", "五月天", "自传", 346282, 6, 2016),
  ProfileTrack("浮夸", "陈奕迅", "U 87", 283520, 5, 2005),
  ProfileTrack("孤独患者", "陈奕迅", "?", 273467, 1, 2011)
)