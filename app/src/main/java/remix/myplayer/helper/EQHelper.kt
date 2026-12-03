package remix.myplayer.helper

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.audiofx.AudioEffect
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.Virtualizer
import android.widget.Toast
import dagger.hilt.android.EntryPointAccessors
import remix.myplayer.App
import remix.myplayer.R
import remix.myplayer.data.prefs.SettingPrefsEntryPoint
import remix.myplayer.data.prefs.delegate
import remix.myplayer.service.MusicServiceRemote
import remix.myplayer.util.Util.isIntentAvailable
import timber.log.Timber

/**
 * created by Remix on 2019-05-06
 */
object EQHelper {
  private val settingPrefs = EntryPointAccessors.fromApplication(
    App.context,
    SettingPrefsEntryPoint::class.java
  ).settingPrefs()

  private var equalizer: Equalizer? = null
  private var bassBoost: BassBoost? = null
  private var virtualizer: Virtualizer? = null

  private val bandLevels = ArrayList<Short>()

  var bandNumber: Short = 0
  var maxLevel: Short = 0
  var minLevel: Short = 0

  var enable = false

  //  var systemSessionOpen = false
//  var builtIdSessionOpen = false
  var builtEqualizerInit = false
  private var equalizerAudioSessionId: Int = AudioManager.AUDIO_SESSION_ID_GENERATE
  private var currentAudioSessionId: Int = AudioManager.AUDIO_SESSION_ID_GENERATE

  val isBassBoostEnabled: Boolean
    get() = enable && bassBoost?.strengthSupported == true

  var bassBoostStrength: Int
    get() = settingPrefs.bassBoostStrength
    set(strength) {
      settingPrefs.bassBoostStrength = strength
      if (isBassBoostEnabled) {
        runCatching {
          bassBoost?.setStrength(strength.toShort())
        }.onFailure { e ->
          if (e !is Exception) throw e
          Timber.w(e)
          releaseBassBoost()
        }
      }
    }

//  val isVirtualizerEnabled: Boolean
//    get() = enable && virtualizer?.strengthSupported == true
//
//  var virtualizerStrength: Int
//    get() = SPUtil.getValue(App.getContext(), NAME, VIRTUALIZER_STRENGTH, 0)
//    set(strength) {
//      SPUtil.putValue(App.getContext(), NAME, VIRTUALIZER_STRENGTH, strength)
//      if (isVirtualizerEnabled) {
//        virtualizer?.setStrength(strength.toShort())
//      }
//    }

  fun init(context: Context, sessionId: Int, force: Boolean = false): Boolean {
    Timber.v("init, audioSessionId: $sessionId")

    if (!isValidAudioSessionId(sessionId)) {
      return false
    }

    //系统均衡器不可用 才初始化内置的
    if (isSystemEqualizerAvailable(context)) {
      return false
    }

    //是否启用音效设置
    enable = settingPrefs.enableEq
    // 页面重新进入时复用播放会话持有的音效。
    if (builtEqualizerInit && equalizer != null && equalizerAudioSessionId == sessionId) {
      return true
    }
    // 不需要初始化
    if (!enable && !force) {
      builtEqualizerInit = false
      return builtEqualizerInit
    }

    Timber.v("init start")

    runCatching {
      releaseEqualizer()
      equalizer = Equalizer(0, sessionId)
      equalizer?.also { equalizer ->
        //得到当前Equalizer引擎所支持的控制频率的标签数目。
        bandNumber = equalizer.numberOfBands

        //最小范围
        minLevel = equalizer.bandLevelRange[0]
        //最大范围
        maxLevel = equalizer.bandLevelRange[1]

        // 新实例必须恢复频段参数，不能只恢复开关和 UI 缓存。
        bandLevels.clear()
        for (i in 0 until bandNumber) {
          var bandLevel by settingPrefs.sp.delegate("band$i", 0)
          bandLevels.add(bandLevel.toShort())
          equalizer.setBandLevel(i.toShort(), if (enable) bandLevel.toShort() else 0)
        }
        equalizer.enabled = enable

        Timber.v("init finish")

        equalizerAudioSessionId = sessionId
        builtEqualizerInit = true
      }
    }.onFailure { e ->
      if (e !is Exception) throw e
      Timber.w(e)
      releaseEqualizer()
      Timber.v("init failed")
    }

    if (builtEqualizerInit) {
      runCatching {
        releaseBassBoost()
        bassBoost = BassBoost(0, sessionId)
        bassBoost?.also { bassBoost ->
          bassBoost.enabled = enable && bassBoost.strengthSupported
          if (bassBoost.enabled) {
            bassBoost.setStrength(bassBoostStrength.toShort())
          }
        }
      }.onFailure { e ->
        if (e !is Exception) throw e
        Timber.w(e)
        releaseBassBoost()
      }
    }

    return builtEqualizerInit
  }

  fun open(context: Context, audioSessionId: Int) {
    Timber.v("open, audioSessionId: $audioSessionId")

    if (!isValidAudioSessionId(audioSessionId)) {
      return
    }

    if (isSystemEqualizerAvailable(context)) {
      openSystemAudioEffectSession(context, audioSessionId)
    } else {
      Timber.v("open built-in")
      init(context, audioSessionId)


      //环绕声
//      virtualizer?.enabled = false
//      virtualizer?.canVirtualize()
//
//      virtualizer = Virtualizer(0, audioSessionId)
//      virtualizer?.also { virtualizer ->
//        try {
//          virtualizer.enabled = enable && virtualizer.strengthSupported
//          if (virtualizer.enabled) {
//            virtualizer.setStrength(virtualizerStrength.toShort())
//          }
//        } catch (e: Exception) {
//          Timber.w(e)
//        }
//      }

      Timber.v("min: $minLevel max: $maxLevel bandNumber: $bandNumber")
    }
  }

  fun close(context: Context, audioSessionId: Int) {
    Timber.v("close")

    if (!isValidAudioSessionId(audioSessionId)) {
      return
    }

    runCatching {
      releaseEqualizer()
    }.onFailure { e ->
      if (e !is Exception) throw e
      Timber.w(e)
    }

    runCatching {
      releaseBassBoost()
    }.onFailure { e ->
      if (e !is Exception) throw e
      Timber.w(e)
    }

    closeSystemAudioEffectSession(context, audioSessionId)
  }

  fun updateAudioSession(context: Context, audioSessionId: Int) {
    if (!isValidAudioSessionId(audioSessionId)) {
      return
    }
    if (currentAudioSessionId == audioSessionId) {
      return
    }

    if (isValidAudioSessionId(currentAudioSessionId)) {
      close(context, currentAudioSessionId)
    }

    Timber.v("updateAudioSession, from: $currentAudioSessionId to: $audioSessionId")
    open(context, audioSessionId)
    currentAudioSessionId = audioSessionId
  }

  fun releaseCurrentAudioSession(context: Context) {
    close(context, currentAudioSessionId)
    currentAudioSessionId = AudioManager.AUDIO_SESSION_ID_GENERATE
  }


  fun getCenterFreq(band: Int): Int {
    return equalizer?.getCenterFreq(band.toShort()) ?: 0
  }

  fun getBandLevel(band: Int): Short {
    return bandLevels[band]
  }

  fun setBandLevel(band: Int, level: Int) {
    runCatching {
      equalizer?.setBandLevel(band.toShort(), level.toShort())
    }.onFailure { e ->
      if (e !is Exception) throw e
      Timber.w(e)
      releaseEqualizer()
    }
    bandLevels[band] = level.toShort()
    var bandLevel by settingPrefs.sp.delegate("band${band}", 0)
    bandLevel = level
  }

  fun updateEnable(enable: Boolean) {
    this.enable = enable
    settingPrefs.enableEq = enable

    runCatching {
      equalizer?.enabled = enable
      for (band in 0 until bandNumber) {
        val bandLevel = if (enable) getBandLevel(band) else 0
        equalizer?.setBandLevel(band.toShort(), bandLevel)
      }
    }.onFailure { e ->
      if (e !is Exception) throw e
      Timber.w(e)
      releaseEqualizer()
    }

    runCatching {
      bassBoost?.enabled = isBassBoostEnabled
      bassBoost?.setStrength(if (isBassBoostEnabled) bassBoostStrength.toShort() else 0)
    }.onFailure { e ->
      if (e !is Exception) throw e
      Timber.w(e)
      releaseBassBoost()
    }

//    try {
//      virtualizer?.enabled = isVirtualizerEnabled
//      virtualizer?.setStrength(if (isVirtualizerEnabled) virtualizerStrength.toShort() else 0)
//    } catch (e: Exception) {
//      Timber.w(e)
//    }

  }

  private fun releaseBassBoost() {
    try {
      bassBoost?.release()
    } finally {
      bassBoost = null
    }
  }

  private fun releaseEqualizer() {
    try {
      equalizer?.release()
    } finally {
      equalizer = null
      builtEqualizerInit = false
      equalizerAudioSessionId = AudioManager.AUDIO_SESSION_ID_GENERATE
    }
  }

  fun reset() {
    for (i in 0 until bandNumber) {
      setBandLevel(i, 0)
    }

    bassBoostStrength = 0
//    virtualizerStrength = 0
  }

  private fun openSystemAudioEffectSession(context: Context, audioSessionId: Int) {
    val audioEffectsIntent = Intent(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
    audioEffectsIntent.putExtra(AudioEffect.EXTRA_AUDIO_SESSION, audioSessionId)
    audioEffectsIntent.putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.packageName)
    context.sendBroadcast(audioEffectsIntent)
  }

  private fun closeSystemAudioEffectSession(context: Context, audioSessionId: Int) {
    val audioEffectsIntent = Intent(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
    audioEffectsIntent.putExtra(AudioEffect.EXTRA_AUDIO_SESSION, audioSessionId)
    audioEffectsIntent.putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.packageName)
    context.sendBroadcast(audioEffectsIntent)
  }

  /**
   * 启动均衡器
   */
  @JvmStatic
  fun startEqualizer(activity: Activity, navigateToEq: () -> Unit) {
    val sessionId = MusicServiceRemote.getAudioSessionId() ?: return
    if (!isValidAudioSessionId(sessionId)) {
      Toast.makeText(
        activity,
        activity.resources.getString(R.string.no_audio_ID),
        Toast.LENGTH_LONG
      ).show()
      return
    }
    val audioEffectIntent = Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL)
    audioEffectIntent.putExtra(AudioEffect.EXTRA_AUDIO_SESSION, sessionId)
    audioEffectIntent.putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
    if (isSystemEqualizerAvailable(activity)) {
      activity.startActivityForResult(audioEffectIntent, REQUEST_EQ)
    } else {
      navigateToEq()
    }
  }

  private fun isSystemEqualizerAvailable(context: Context): Boolean {
    return isIntentAvailable(context, Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL))
  }

  private fun isValidAudioSessionId(sessionId: Int): Boolean {
    return sessionId != AudioEffect.ERROR_BAD_VALUE &&
        sessionId != AudioManager.AUDIO_SESSION_ID_GENERATE
  }

  const val REQUEST_EQ = 0


}
