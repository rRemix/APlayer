package remix.myplayer.lyric

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import dagger.hilt.android.qualifiers.ApplicationContext
import remix.myplayer.data.model.audio.Song
import remix.myplayer.data.model.misc.LyricOrder
import remix.myplayer.lyric.provider.LyricsResult
import timber.log.Timber
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LyricStorage @Inject constructor(
  @param:ApplicationContext
  private val context: Context
) {

  fun saveIfNeeded(song: Song, result: LyricsResult, overwrite: Boolean = false) {
    if (song == Song.EMPTY_SONG || result.data.isEmpty()) return
    if (result.providerId !in NETWORK_PROVIDER_IDS) return

    val merged = LyricParser.mergeTranslations(result.data, translationEnabled = true)
    val lrcContent = LyricParser.format(
      lyrics = merged,
      includeTranslation = true
    ) ?: return

    val fileName = buildLrcFileName(song)
    runCatching {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        saveViaMediaStore(fileName, lrcContent, overwrite)
      } else {
        saveLegacyFile(fileName, lrcContent, overwrite)
      }
    }.onFailure {
      Timber.tag(TAG).w(it, "Failed to save lrc file: $fileName")
    }
  }

  @RequiresApi(Build.VERSION_CODES.Q)
  private fun saveViaMediaStore(fileName: String, content: String, overwrite: Boolean) {
    val resolver = context.contentResolver
    val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
    val existingUri = resolver.query(
      collection,
      arrayOf(MediaStore.MediaColumns._ID),
      "${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND ${MediaStore.MediaColumns.DISPLAY_NAME} = ?",
      arrayOf(RELATIVE_PATH, fileName),
      null
    )?.use { cursor ->
      if (cursor.moveToFirst()) {
        val id = cursor.getLong(0)
        ContentUris.withAppendedId(collection, id)
      } else {
        null
      }
    }

    if (existingUri != null) {
      if (!overwrite) return
      resolver.openOutputStream(existingUri, "wt")?.use { out ->
        out.write(content.toByteArray(Charsets.UTF_8))
      }
      return
    }

    val values = ContentValues().apply {
      put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
      // 使用 application/octet-stream 避免 MediaProvider 对 text/plain 自动追加 .txt 后缀
      put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
      put(MediaStore.MediaColumns.RELATIVE_PATH, RELATIVE_PATH)
      put(MediaStore.MediaColumns.IS_PENDING, 1)
    }

    val insertedUri = resolver.insert(collection, values) ?: return
    try {
      resolver.openOutputStream(insertedUri, "wt")?.use { out ->
        out.write(content.toByteArray(Charsets.UTF_8))
      }
      values.clear()
      values.put(MediaStore.MediaColumns.IS_PENDING, 0)
      resolver.update(insertedUri, values, null, null)
    } catch (t: Throwable) {
      resolver.delete(insertedUri, null, null)
      throw t
    }
  }

  @Suppress("DEPRECATION")
  private fun saveLegacyFile(fileName: String, content: String, overwrite: Boolean) {
    val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
    val targetDir = File(downloadsDir, "APlayer/Lyrics")
    if (!targetDir.exists() && !targetDir.mkdirs()) {
      return
    }
    val file = File(targetDir, fileName)
    if (file.exists() && !overwrite) return
    file.writeText(content, Charsets.UTF_8)
  }

  private companion object {
    private const val TAG = "LyricStorage"
    private val RELATIVE_PATH = "${Environment.DIRECTORY_DOWNLOADS}/APlayer/Lyrics/"
    private val NETWORK_PROVIDER_IDS = setOf(
      LyricOrder.Netease.toString(),
      LyricOrder.Kugou.toString(),
      LyricOrder.Qq.toString()
    )
  }
}

internal fun buildLrcFileName(song: Song): String {
  val localBase = if (song.isLocal()) {
    song.data
      .substringAfterLast(File.separatorChar)
      .substringBeforeLast('.')
      .trim()
      .takeIf { it.isNotEmpty() }
  } else {
    null
  }
  val fallbackBase = listOf(song.artist.trim(), song.title.trim())
    .filter { it.isNotEmpty() }
    .joinToString(" - ")
  val rawBase = localBase ?: fallbackBase.ifEmpty { "lyric" }
  val sanitized = sanitizeFileName(rawBase)
    .take(120)
    .trim(' ', '.')
    .ifEmpty { "lyric" }
  return "$sanitized.lrc"
}

private fun sanitizeFileName(name: String): String {
  return buildString(name.length) {
    for (c in name) {
      val invalid = c.code in 0x00..0x1f || c.code == 0x7f || c in INVALID_FILENAME_CHARS
      append(if (invalid) '_' else c)
    }
  }
}

private val INVALID_FILENAME_CHARS = setOf('"', '*', '/', ':', '<', '>', '?', '\\', '|')
