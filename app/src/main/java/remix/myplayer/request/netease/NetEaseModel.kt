package remix.myplayer.request.netease

import kotlinx.serialization.Serializable

@Serializable
data class NetEaseSong(
  val id: Long,
  val name: String?,
  // 艺术家
  val ar: List<AR>?,
  // 专辑
  val al: AL?,
  // 时长
  val dt: Long
) {

  @Serializable
  data class AL(
    val id: Long,
    val name: String?,
    val picUrl: String?
  )

  @Serializable
  data class AR(
    val id: Long = 0,
    val name: String?,
//    val alias: List<String>?
  )
}

@Serializable
data class NetEaseAlbum(
  val id: Long,
  val name: String?,
  val picUrl: String?,
  // 专辑歌手信息，用于匹配和区分同名专辑
  val artist: NetEaseSong.AR? = null,
  val artists: List<NetEaseSong.AR>? = null
) {
  val artistName: String?
    get() = artists
      ?.mapNotNull { it.name?.takeIf(String::isNotBlank) }
      ?.takeIf { it.isNotEmpty() }
      ?.joinToString(", ")
      ?: artist?.name?.takeIf(String::isNotBlank)
}

@Serializable
data class NetEaseArtist(
  val id: Long,
  val name: String?,
  val picUrl: String?
)