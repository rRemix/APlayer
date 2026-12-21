package remix.myplayer.coil

import android.content.Context
import android.graphics.Bitmap
import androidx.annotation.MainThread
import coil3.Image
import coil3.imageLoader
import coil3.request.Disposable
import coil3.request.allowHardware
import coil3.size.Scale
import coil3.toBitmap
import remix.myplayer.data.model.audio.Song
import remix.myplayer.util.ext.checkMainThread

/**
 * Keeps one cover for a manually rendered consumer with a fixed size and scale.
 * Replacement and Coil callbacks run on Main, so disposing a request prevents stale delivery.
 */
class CoverLoader(
  context: Context,
  private val resolver: CoverUriResolver,
  private val size: Int,
  private val scale: Scale = Scale.FIT
) {
  private val imageLoader = context.applicationContext.imageLoader
  private var request: Disposable? = null
  private var requestKey: String? = null
  private var onChanged: (() -> Unit)? = null

  var bitmap: Bitmap? = null
    private set

  var isLoading = false
    private set

  /** Returns the current cover immediately; later results invoke the latest callback. */
  @MainThread
  fun load(song: () -> Song, onChanged: () -> Unit): Bitmap? {
    checkMainThread()
    val currentSong = song()
    if (!currentSong.valid()) {
      clear()
      return null
    }

    val imageRequest = resolver.request(currentSong)
      .size(size, size)
      .scale(scale)
      .allowHardware(false)
      .build()
    this.onChanged = onChanged
    if (imageRequest.memoryCacheKey == requestKey) return bitmap

    clear()
    requestKey = imageRequest.memoryCacheKey
    this.onChanged = onChanged
    isLoading = true

    // Memory-cache hits can finish inside enqueue. The caller renders the returned bitmap.
    var enqueuing = true
    fun complete(image: Image?) {
      checkMainThread()
      if (imageRequest.memoryCacheKey != resolver.request(song()).build().memoryCacheKey) {
        clear()
        return
      }
      bitmap = image?.toBitmap()?.takeUnless { it.isRecycled }
      isLoading = false
      // A later UI update can retry failures; successful and pending requests are reused.
      if (bitmap == null) requestKey = null
      if (!enqueuing) this.onChanged?.invoke()
    }
    request = imageLoader.enqueue(
      imageRequest.newBuilder()
        .target(
          onSuccess = { complete(it) },
          onError = { complete(null) }
        )
        .build()
    )
    enqueuing = false
    return bitmap
  }

  @MainThread
  fun clear() {
    checkMainThread()
    request?.dispose()
    request = null
    requestKey = null
    onChanged = null
    bitmap = null
    isLoading = false
  }
}
