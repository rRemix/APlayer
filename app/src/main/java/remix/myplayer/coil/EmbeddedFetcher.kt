package remix.myplayer.coil

import android.media.MediaMetadataRetriever
import android.os.Build
import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okio.Buffer
import remix.myplayer.data.adapter.readSongMetadata
import remix.myplayer.data.model.audio.Song
import remix.myplayer.data.model.audio.SongMetadata
import remix.myplayer.repo.MusicSourceRepository
import remix.myplayer.repo.SongMetadataRepository
import remix.myplayer.service.playback.SmbMediaDataSource
import java.io.File
import java.io.IOException
import timber.log.Timber

/** Pass the song directly; source configuration is resolved when the media file is opened. */
data class EmbeddedCover(val song: Song)

class EmbeddedFetcher(
  private val song: Song,
  private val options: Options,
  private val imageLoader: ImageLoader,
  private val metadataRepository: SongMetadataRepository,
  private val musicSources: MusicSourceRepository
) : Fetcher {
  override suspend fun fetch(): SourceFetchResult {
    currentCoroutineContext().ensureActive()
    val bytes = withContext(Dispatchers.IO) { readBytes() }
    currentCoroutineContext().ensureActive()
    return SourceFetchResult(
      // Coil does not automatically persist bytes returned by this local fetcher.
      source = writeToDiskCache(bytes) ?: ImageSource(Buffer().write(bytes), options.fileSystem),
      mimeType = null,
      dataSource = DataSource.DISK
    )
  }

  private suspend fun readBytes(): ByteArray {
    val source = if (song.isRemote()) musicSources.resolve(song) else null
    var tags: SongMetadata? = null
    val retriever = MediaMetadataRetriever()
    var smb: SmbMediaDataSource? = null
    val embedded = try {
      if (source != null) {
        if (source.locator.startsWith("smb:") && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
          val dataSource = SmbMediaDataSource(source.locator)
          smb = dataSource
          retriever.setDataSource(dataSource)
        } else {
          retriever.setDataSource(source.locator, source.headers)
        }
      } else {
        retriever.setDataSource(song.data)
      }
      // Extract tags while this same retriever is open; failure must not break artwork.
      if (song.isRemote()) {
        tags = runCatching { retriever.readSongMetadata(song) }
          .onFailure { Timber.v(it) }.getOrNull()
      }
      retriever.embeddedPicture
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Timber.v(e)
      null
    } finally {
      runCatching { retriever.release() }
      runCatching { smb?.close() }
    }
    if (tags != null) {
      try {
        metadataRepository.cacheIfAbsent(song, tags)
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        Timber.v(e)
      }
    }
    return embedded ?: when {
      song.isRemote() -> throw IOException("No embedded artwork on remote file")
      else -> findDirectoryCover(song.data).readBytes()
    }
  }

  private fun findDirectoryCover(path: String): File {
    val directory = File(path).parentFile ?: throw IOException("Missing cover directory")
    for (name in FALLBACKS) {
      val file = File(directory, name)
      if (file.isFile) return file
    }
    throw IOException("No embedded or directory cover")
  }

  private fun writeToDiskCache(bytes: ByteArray): ImageSource? {
    if (!options.diskCachePolicy.writeEnabled) return null
    val key = options.diskCacheKey ?: return null
    val cache = imageLoader.diskCache ?: return null
    val editor = cache.openEditor(key) ?: return null
    return try {
      cache.fileSystem.write(editor.metadata) { }
      cache.fileSystem.write(editor.data) { write(bytes) }
      val snapshot = editor.commitAndOpenSnapshot() ?: return null
      ImageSource(
        file = snapshot.data,
        fileSystem = cache.fileSystem,
        diskCacheKey = key,
        closeable = snapshot
      )
    } catch (e: IOException) {
      runCatching { editor.abort() }
      Timber.v(e)
      null
    }
  }

  class Factory(
    private val metadataRepository: SongMetadataRepository,
    private val musicSources: MusicSourceRepository
  ) : Fetcher.Factory<EmbeddedCover> {
    override fun create(data: EmbeddedCover, options: Options, imageLoader: ImageLoader): Fetcher =
      EmbeddedFetcher(data.song, options, imageLoader, metadataRepository, musicSources)
  }

  companion object {
    private val FALLBACKS = listOf(
      "cover.jpg", "album.jpg", "folder.jpg", "cover.png", "album.png", "folder.png"
    )
  }
}
