package remix.myplayer.repo

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import remix.myplayer.data.db.room.dao.PlayQueueDao
import remix.myplayer.data.db.room.entity.PlayQueue
import remix.myplayer.data.model.audio.Song
import remix.myplayer.data.model.audio.SongIdentity
import javax.inject.Inject

interface PlayQueueRepository {
  fun observeQueueSongs(): Flow<List<Song>>
  suspend fun getIdentities(): List<SongIdentity>
  suspend fun removeByIdentities(keys: List<SongIdentity>): Int
  suspend fun insert(queue: List<Song>): LongArray
  suspend fun replace(queue: List<Song>)
  suspend fun clear()
}

class PlayQueueRepoImpl @Inject constructor(
  private val songRepo: SongRepository,
  private val playQueueDao: PlayQueueDao
) : PlayQueueRepository {
  @OptIn(ExperimentalCoroutinesApi::class)
  override fun observeQueueSongs(): Flow<List<Song>> = playQueueDao.selectAll()
    .map { rows -> rows.map { it.identity() } }
    .distinctUntilChanged()
    .flatMapLatest(songRepo::observeSongsByIdentity)
  override suspend fun getIdentities(): List<SongIdentity> = playQueueDao.get().map { it.identity() }
  override suspend fun removeByIdentities(keys: List<SongIdentity>): Int = playQueueDao.remove(keys)
  override suspend fun insert(queue: List<Song>): LongArray =
    playQueueDao.append(queue.filter { it.valid() }.map { it.songIdentity })
  override suspend fun replace(queue: List<Song>) = playQueueDao.replace(
    queue.filter { it.valid() }.distinctBy { it.songIdentity }.mapIndexed { index, song ->
      PlayQueue(song.sourceId.value, song.sourceKey, index)
    }
  )
  override suspend fun clear() { playQueueDao.clear() }
}
