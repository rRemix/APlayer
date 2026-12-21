package remix.myplayer.repo

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import remix.myplayer.data.model.audio.APlayerModel
import remix.myplayer.data.model.audio.Album
import remix.myplayer.data.model.audio.Artist
import remix.myplayer.data.model.audio.PlayList
import remix.myplayer.data.model.audio.Song
import remix.myplayer.data.prefs.AbstractPref
import remix.myplayer.data.prefs.CoverPrefs
import remix.myplayer.util.Constants
import java.io.File
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CustomCoverStore @Inject constructor(
  @ApplicationContext private val context: Context,
  private val coverPrefs: CoverPrefs
) : AbstractPref(context, "CustomCovers") {
  private val directory = File(context.filesDir, "custom_covers")

  fun version(model: APlayerModel): String? = fileName(model)?.let {
    sp.getString(it, null)
  }

  fun file(model: APlayerModel): File? = fileName(model)?.takeIf { sp.contains(it) }?.let {
    File(directory, it)
  }

  @Synchronized
  fun save(type: Int, id: Long, source: File) {
    write(source, "$type-$id.jpg")
    source.delete()
    coverPrefs.refreshMemory()
  }

  @Synchronized
  fun migrateLegacy() {
    if (sp.getBoolean("legacy_migrated", false)) return

    var changed = false
    for (root in listOf(context.cacheDir) + context.externalCacheDirs.filterNotNull()) {
      val legacy = File(root, "thumbnail")
      for (source in legacy.listFiles().orEmpty()) {
        if (!source.isFile || !LEGACY_NAME.matches(source.name)) continue
        // Prefer an already saved cover when multiple legacy directories contain the same id.
        if (!sp.contains(source.name)) write(source, source.name)
        source.delete()
        changed = true
      }
      legacy.delete() // Only removes an empty directory.
    }
    sp.edit(commit = true) { putBoolean("legacy_migrated", true) }
    if (changed) coverPrefs.refreshMemory()
  }

  private fun write(source: File, name: String) {
    if (!directory.isDirectory && !directory.mkdirs()) {
      throw IOException("Cannot create custom cover directory")
    }
    val pending = File(directory, "$name.tmp")
    try {
      source.copyTo(pending, overwrite = true)
      if (!pending.renameTo(File(directory, name))) {
        throw IOException("Cannot replace custom cover")
      }
    } finally {
      pending.delete()
    }
    if (!sp.edit().putString(name, UUID.randomUUID().toString()).commit()) {
      throw IOException("Cannot save custom cover version")
    }
  }

  private fun fileName(model: APlayerModel): String? = when (model) {
    is Song -> if (model.isLocal() && model.albumId > 0) "${Constants.ALBUM}-${model.albumId}.jpg" else null
    is Album -> "${Constants.ALBUM}-${model.albumId}.jpg"
    is Artist -> "${Constants.ARTIST}-${model.artistId}.jpg"
    is PlayList -> "${Constants.PLAYLIST}-${model.id}.jpg"
    else -> null
  }

  private companion object {
    val LEGACY_NAME = Regex("[124]-[0-9]+\\.jpg")
  }
}
