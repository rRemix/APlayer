package remix.myplayer.data.model.audio

import kotlinx.serialization.Serializable
import java.io.Serial

/**
 * Created by Remix on 2018/1/9.
 */
@Serializable
data class Folder(
  val name: String?,
  val count: Int,
  val path: String,
  /** Latest modification time among this folder's songs, in epoch milliseconds. */
  val dateModified: Long = 0
) : APlayerModel {

  override fun getKey(): String {
    return path
  }

  companion object {

    @Serial
    private const val serialVersionUID: Long = -7333769143033322264L
  }
}
