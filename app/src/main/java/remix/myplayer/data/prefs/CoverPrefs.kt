package remix.myplayer.data.prefs

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import remix.myplayer.data.model.audio.APlayerModel
import remix.myplayer.data.model.audio.Album
import remix.myplayer.data.model.audio.Artist
import remix.myplayer.data.model.audio.Folder
import remix.myplayer.data.model.audio.Genre
import remix.myplayer.data.model.audio.PlayList
import remix.myplayer.data.model.audio.Song
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Stores cover cache revisions. Changing a revision makes Coil use a new cache key,
 * without clearing the image cache itself.
 *
 * Global and per-cover revisions survive app restarts. The memory refresh count does not.
 */
@Singleton
class CoverPrefs @Inject constructor(
  @ApplicationContext context: Context
) : AbstractPref(context, "CoverCache") {

  data class RevisionState(
    val global: Long = 0L,
    val keys: Map<String, Long> = emptyMap(),
    val memory: Long = 0L
  ) {
    fun diskRevision(key: String): String = "$global:${keys[key] ?: 0L}"

    fun memoryRevision(key: String): String = "${diskRevision(key)}:$memory"

    fun revision(key: String): Revision {
      val disk = diskRevision(key)
      return Revision(disk = disk, memory = "$disk:$memory")
    }
  }

  data class Revision(
    val disk: String,
    val memory: String
  )

  private val _revisions = MutableStateFlow(loadPersistedState())
  val revisions = _revisions.asStateFlow()

  fun revision(key: String): Revision = _revisions.value.revision(key)

  fun memoryRevision(key: String): String = _revisions.value.memoryRevision(key)

  fun diskRevision(key: String): String = _revisions.value.diskRevision(key)

  fun observeRevision(key: String): Flow<Revision> = revisions
    .map { it.revision(key) }
    .distinctUntilChanged()

  /** Invalidates the specified cover in both memory and disk caches. */
  fun invalidate(key: String) = invalidate(listOf(key))

  /** Invalidates the specified covers in both memory and disk caches. */
  @Synchronized
  fun invalidate(keys: Collection<String>) {
    val distinctKeys = keys.toSet()
    if (distinctKeys.isEmpty()) return

    val current = _revisions.value
    val updatedKeys = distinctKeys.associateWith { key ->
      (current.keys[key] ?: 0L) + 1
    }
    sp.edit {
      updatedKeys.forEach { (key, revision) -> putLong(key, revision) }
    }
    _revisions.value = current.copy(keys = current.keys + updatedKeys)
  }

  /** Invalidates all covers in both memory and disk caches. */
  @Synchronized
  fun invalidateAll() {
    val nextGlobal = _revisions.value.global + 1
    sp.edit {
      clear()
      putLong(GLOBAL_REVISION_KEY, nextGlobal)
    }
    _revisions.value = RevisionState(global = nextGlobal)
  }

  /** Invalidates all memory cache keys while preserving disk cache keys. */
  @Synchronized
  fun refreshMemory() {
    val current = _revisions.value
    _revisions.value = current.copy(memory = current.memory + 1)
  }

  private fun loadPersistedState(): RevisionState {
    val persisted = sp.all.filterValues { it is Long }.mapValues { it.value as Long }
    return RevisionState(
      global = persisted[GLOBAL_REVISION_KEY] ?: 0L,
      keys = persisted - GLOBAL_REVISION_KEY
    )
  }

  companion object {
    private const val GLOBAL_REVISION_KEY = "*"

    fun playlistKey(id: Long): String = "playlist:$id"

    fun keyOf(model: APlayerModel): String = when (model) {
      is Song -> "song:${model.getKey()}"
      is Album -> "album:${model.albumId}"
      is Artist -> "artist:${model.artistId}"
      is PlayList -> playlistKey(model.id)
      is Genre -> "genre:${model.id}"
      // Folder headers observe revisions, but load their individual song covers.
      is Folder -> "folder:${model.path}"
      else -> error("unknown model")
    }
  }
}
