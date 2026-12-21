package remix.myplayer.service.notification

import android.annotation.TargetApi
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationCompat.PRIORITY_MAX
import remix.myplayer.R
import remix.myplayer.service.Command
import remix.myplayer.service.MusicService

/**
 * Created by Remix on 2017/11/22.
 */
@TargetApi(Build.VERSION_CODES.O)
class
NotifyImpl24(context: MusicService) : Notify(context) {

  private val defaultBitmap =
    BitmapFactory.decodeResource(service.resources, R.drawable.album_empty_bg_night)

  override fun updateWithCover(bitmap: Bitmap?) {
    val song = playbackState.song
    val playPauseIcon =
      if (playbackState.isPlaying) R.drawable.ic_pause_black_24dp else R.drawable.ic_play_arrow_black_24dp

    val desktopLyricLock = lyricManager.isDesktopLyricLocked

    val notification = NotificationCompat.Builder(service, PLAYING_NOTIFICATION_CHANNEL_ID)
      .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
      .setSmallIcon(R.drawable.icon_notifbar)
      .addAction(
        R.drawable.ic_skip_previous_black_24dp, service.getString(R.string.previous),
        buildPendingIntent(service, Command.SKIP_TO_PREVIOUS)
      )
      .addAction(
        playPauseIcon, service.getString(R.string.play_pause),
        buildPendingIntent(service, Command.PLAY_PAUSE)
      )
      .addAction(
        R.drawable.ic_skip_next_black_24dp, service.getString(R.string.next),
        buildPendingIntent(service, Command.SKIP_TO_NEXT)
      )
      // 根据当前桌面歌词的状态判断是显示开关桌面歌词还是解锁桌面歌词
      // 当前显示了桌面歌词并且已经锁定,显示解锁的按钮
      .addAction(
        if (desktopLyricLock) R.drawable.ic_lock_open_black_24dp else R.drawable.ic_desktop_lyric_black_24dp,
        service.getString(if (desktopLyricLock) R.string.desktop_lyric__unlock else R.string.desktop_lyric_lock),
        buildPendingIntent(
          service,
          if (desktopLyricLock) Command.UNLOCK_DESKTOP_LYRIC else Command.TOGGLE_DESKTOP_LYRIC
        )
      )
      .setDeleteIntent(buildPendingIntent(service, Command.CLOSE_NOTIFY))
      .setContentIntent(contentIntent)
      .setContentTitle(song.title)
      .setLargeIcon(bitmap ?: defaultBitmap)
      .setShowWhen(false)
      .setOngoing(playbackState.isPlaying)
      .setPriority(PRIORITY_MAX)
      .setContentText(song.artist + " - " + song.album)
      .setStyle(
        androidx.media.app.NotificationCompat.MediaStyle()
          .setShowActionsInCompactView(0, 1, 2, 3)
          .setMediaSession(service.mediaSession.sessionToken)
      )
      .build()

    startForegroundOrNotify(notification)
  }
}
