package remix.myplayer.service.playback

import remix.myplayer.data.model.audio.APlayerModel
import remix.myplayer.data.model.audio.Folder
import remix.myplayer.data.model.audio.Song
import remix.myplayer.data.model.audio.SongIdentity
import kotlin.random.Random

/** 跟随范围：全部歌曲 */
internal const val FOLLOW_ALL = "*"

/** 队列来源对应的跟随范围："" 不跟随，[FOLLOW_ALL] 全部歌曲，否则为文件夹路径 */
internal fun followScopeOf(allSongs: Boolean, source: APlayerModel?): String = when {
  allSongs -> FOLLOW_ALL
  source is Folder -> source.path
  else -> ""
}

/** [song] 是否属于跟随范围，文件夹只匹配直接位于该目录下的歌曲（与 FolderRepository 一致） */
internal fun inFollowScope(scope: String, song: Song): Boolean = when (scope) {
  "" -> false
  FOLLOW_ALL -> true
  else -> song.data.substringBeforeLast('/', "") == scope
}

/** 只找出本次扫描新增且属于跟随范围的歌曲。 */
internal fun newLibrarySongs(old: List<Song>, new: List<Song>, scope: String): List<Song> {
  if (old == new) return emptyList()
  return new.excludingSongs(old).filter { inFollowScope(scope, it) }
}

internal fun List<Song>.excludingSongs(existing: List<Song>): List<Song> {
  val known = existing.mapTo(HashSet<SongIdentity>(existing.size)) { it.songIdentity }
  return filter { known.add(it.songIdentity) }
}

/**
 * 向队尾追加 [appendCount] 首歌后的随机顺序：
 * [shuffled] 中截至 [currentIndex] 的已播部分保持不变，其余歌曲（含新歌）重新打乱
 */
internal fun shuffleOrderAfterAppend(
  shuffled: IntArray,
  currentIndex: Int,
  appendCount: Int,
  random: Random = Random
): IntArray {
  val played = shuffled.take(shuffled.indexOf(currentIndex) + 1)
  val playedSet = played.toHashSet()
  val rest = (0 until shuffled.size + appendCount).filter { it !in playedSet }.shuffled(random)
  return (played + rest).toIntArray()
}
