package remix.myplayer.repo

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.withContext
import remix.myplayer.data.adapter.RemotePaths
import remix.myplayer.data.model.audio.Song
import remix.myplayer.data.model.audio.SongIdentity
import remix.myplayer.data.model.audio.SourceId
import javax.inject.Inject

interface SongRepository {
  fun observeLocalSongs(query: SongQuery = SongQuery()): Flow<List<Song>>
  suspend fun localSongs(query: SongQuery = SongQuery()): List<Song>

  /** Observe a fixed list of identities as their library, source or cached metadata changes. */
  fun observeSongsByIdentity(identities: List<SongIdentity>): Flow<List<Song>>

  /** Return songs in request order, retaining duplicates and skipping missing identities. No network I/O. */
  suspend fun songsByIdentity(identities: List<SongIdentity>): List<Song>

  suspend fun songByIdentity(identity: SongIdentity): Song? =
    songsByIdentity(listOf(identity)).firstOrNull()
}

class SongRepoImpl @Inject constructor(
  private val library: MediaStoreLibrary,
  private val sources: MusicSourceRepository,
  private val metadata: SongMetadataRepository
) : SongRepository {
  override fun observeLocalSongs(query: SongQuery): Flow<List<Song>> = library.snapshots
    .onStart { library.ensureLoaded() }
    .map { query.applyTo(it.songs) }
    .flowOn(Dispatchers.Default)

  override suspend fun localSongs(query: SongQuery): List<Song> = withContext(Dispatchers.Default) {
    library.ensureLoaded()
    query.applyTo(library.snapshots.value.songs)
  }

  override fun observeSongsByIdentity(identities: List<SongIdentity>): Flow<List<Song>> {
    val keys = identities.toList()
    val hasLocal = keys.any { it.sourceId == SourceId.MEDIASTORE }
    val hasRemote = keys.any { it.sourceId.isRemote }
    val changes = when {
      hasLocal && hasRemote -> combine(library.snapshots, metadata.revision, sources.observeSources()) { _, _, _ -> Unit }
      hasLocal -> library.snapshots.map { Unit }
      hasRemote -> combine(metadata.revision, sources.observeSources()) { _, _ -> Unit }
      else -> return flowOf(emptyList())
    }
    // The first emission loads local songs when needed. Later emissions resolve the latest snapshot.
    return changes.map { songsByIdentity(keys) }.distinctUntilChanged()
  }

  override suspend fun songsByIdentity(identities: List<SongIdentity>): List<Song> = withContext(Dispatchers.IO) {
    if (identities.isEmpty()) return@withContext emptyList()
    val requested = identities.toSet()
    val found = if (requested.any { it.sourceId == SourceId.MEDIASTORE }) {
      library.ensureLoaded()
      library.snapshots.value.songs.filter { it.songIdentity in requested }
        .associateBy { it.songIdentity }.toMutableMap()
    } else {
      mutableMapOf()
    }
    val remoteSongs = mutableListOf<Song>()
    identities.filter { it.sourceId.isRemote }.distinct().groupBy { it.sourceId }.forEach { (id, keys) ->
      val source = sources.get(id) ?: return@forEach
      keys.forEach { key ->
        val name = key.sourceKey.substringAfterLast('/')
        remoteSongs += Song(id, key.sourceKey, RemotePaths.resolve(source.root, key.sourceKey), name,
          title = name.substringBeforeLast('.', name))
      }
    }
    metadata.withCachedMetadata(remoteSongs).forEach { found[it.songIdentity] = it }
    identities.mapNotNull(found::get)
  }
}
