package remix.myplayer.request.qq

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import org.brotli.dec.BrotliInputStream
import org.json.JSONArray
import org.json.JSONObject
import remix.myplayer.lyric.LyricParser
import remix.myplayer.lyric.decrypt.QrcDecrypt.qrcDecrypt
import timber.log.Timber
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.math.BigInteger
import java.security.SecureRandom
import java.util.Calendar
import java.util.zip.Deflater
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

@Singleton
class QQClient internal constructor(
  private val okHttpClient: OkHttpClient,
  private val identityStore: QmDeviceIdentityStore,
) {

  @Inject
  constructor(
    @ApplicationContext context: Context,
    okHttpClient: OkHttpClient,
  ) : this(
    okHttpClient = okHttpClient,
    identityStore = SharedPreferencesQmDeviceIdentityStore(context),
  )

  companion object {
    private const val QIMEI_API_URL = "https://api.tencentmusic.com/tme/trpc/proxy"
    private const val QM_BUSINESS_URL = "https://u.y.qq.com/cgi-bin/musics.fcg"
    private const val SEARCH_PAGE_SIZE = 30
    private const val DEVICE_REJECTION_COOLDOWN_MS = 1000L
    private val RETRY_BACKOFF_MS = longArrayOf(500L, 1500L)
    private val QIMEI_RETRYABLE_STATUS_CODES = setOf(408, 429, 500, 502, 503, 504)
    private val ALNUM_REGEX = Regex("^[a-zA-Z0-9]+$")
    private val SEARCH_HIGHLIGHT_REGEX = Regex("</?em>", RegexOption.IGNORE_CASE)
    private val FORM_MEDIA_TYPE = "application/x-www-form-urlencoded".toMediaType()
    private val JSON_MEDIA_TYPE = "application/json".toMediaType()
  }

  private val profile = QmDeviceProfile()
  private val secureRandom = SecureRandom()
  private val stateLock = Any()
  private val comm = linkedMapOf<String, Any?>()

  @Volatile
  private var inited = false

  @Volatile
  private var activeIdentity: QmDeviceIdentity? = null

  private var qimeiRuntime: QimeiRegisterRuntime? = null

  private val sessionUid: String
    get() = synchronized(stateLock) { comm["uid"]?.toString().orEmpty() }

  private fun initIfNeeded(refresh: Boolean = false) {
    synchronized(stateLock) {
      if (refresh) {
        inited = false
      }
      if (inited) return
      runInitializationLocked(allowDeviceRefresh = true)
    }
  }

  private fun runInitializationLocked(allowDeviceRefresh: Boolean) {
    var identity = identityStore.loadOrCreate(profile)
    identity = ensureQimeiWithFallbackLocked(identity)
    applyIdentityLocked(identity)
    try {
      initializeSessionLocked()
    } catch (e: QmDeviceRejectedException) {
      if (!allowDeviceRefresh) {
        throw IllegalStateException(e.message, e)
      }
      val (replacement, _) = identityStore.replaceIfGeneration(profile, identity.generation)
      Timber.w(
        "QQ GetSession 返回 2001，替换设备身份 oldGen=%d newGen=%d",
        identity.generation,
        replacement.generation,
      )
      identity = ensureQimeiWithFallbackLocked(replacement)
      applyIdentityLocked(identity)
      try {
        initializeSessionLocked()
      } catch (retryError: QmDeviceRejectedException) {
        throw IllegalStateException(retryError.message, retryError)
      }
    }
  }

  private fun ensureQimeiWithFallbackLocked(identity: QmDeviceIdentity): QmDeviceIdentity {
    if (hasValidCachedQimei(identity, profile)) {
      return identity
    }
    return try {
      val result = requestQimeiLocked(identity)
      identityStore.saveQimeiIfMatching(
        profile = profile,
        expectedGeneration = identity.generation,
        expectedAndroidId = identity.androidId,
        qimei16 = result.qimei16,
        qimei36 = result.qimei36,
      )
    } catch (e: Exception) {
      Timber.w(e, "QIMEI36 获取失败，使用运行时默认值")
      identity
    }
  }

  private fun applyIdentityLocked(identity: QmDeviceIdentity) {
    val generator = QmParamGenerator(profile = profile, identity = identity, random = secureRandom)
    val qimei = if (hasValidCachedQimei(identity, profile)) identity.qimei36 else DEFAULT_QIMEI36
    comm.clear()
    comm.putAll(
      linkedMapOf(
        "tyt_exp_env" to "0",
        "OpenUDID" to generator.openUdid,
        "udid" to generator.openUdid,
        "ct" to "11",
        "cv" to profile.appCode,
        "v" to profile.appCode,
        "chid" to profile.qimeiChannel,
        "os_ver" to profile.androidVersion,
        "aid" to generator.aid,
        "phonetype" to profile.model,
        "OpenUDID2" to generator.openUdid2,
        "devicelevel" to "50",
        "newdevicelevel" to "20",
        "deviceScore" to "616.14",
        "QIMEI36" to qimei,
        "tmeAppID" to "qqmusic",
        "modeSwitch" to "6",
        "teenMode" to "0",
        "M-Value" to generator.mValue,
        "ui_mode" to "1",
        "nettype" to "1030",
        "wid" to null,
        "rom" to profile.rom,
        "uid" to null,
        "sid" to null,
        "tmeLoginType" to "0",
        "tmeLoginMethod" to "0",
        "fPersonality" to "0",
        "v4ip" to null,
        "hotfix" to "200000000",
        "br" to "1",
      )
    )
    activeIdentity = identity
    inited = false
  }

  private fun initializeSessionLocked() {
    val data = requestWithSameIdentityRetry(
      method = "GetSession",
      module = "music.getSession.session",
      param = mapOf("caller" to 0, "uid" to "0", "vkey" to 0),
    )
    val session = data.optJSONObject("session") ?: JSONObject()
    val uid = session.opt("uid")?.toString().orEmpty()
    comm["wid"] = uid
    comm["uid"] = uid
    comm["sid"] = session.opt("sid")?.toString()
    comm["v4ip"] = session.opt("userip")?.toString()
    inited = true
  }

  private fun requestQimeiLocked(identity: QmDeviceIdentity): QimeiResult {
    val runtime = runtimeForIdentityLocked(identity)
    val baseState = QimeiPayloadState(
      cacheQ16 = identity.qimei16,
      cacheQ36 = identity.qimei36,
      headDeviceToken = runtime.headToken,
      dataLocalSnapshot = identity.dataLocalSnapshot,
      preauditEnabled = profile.qimeiPreauditEnabled,
    )
    for (attempt in 0 until 3) {
      if (attempt > 0) {
        Thread.sleep(RETRY_BACKOFF_MS[attempt - 1])
      }
      val payload = buildQimeiRegisterPayload(
        profile = profile,
        state = baseState.copy(registerCounter = runtime.nextCounter()),
        random = secureRandom,
      )
      val artifacts = buildGetQimei36Request(
        packedPayload = payload,
        userAgent = profile.userAgent,
        random = secureRandom,
      )
      val requestBuilder = Request.Builder()
        .url(QIMEI_API_URL)
        .post(artifacts.requestBodyJson.toRequestBody(JSON_MEDIA_TYPE))
      artifacts.headers.forEach { (k, v) -> requestBuilder.header(k, v) }

      try {
        okHttpClient.newCall(requestBuilder.build()).execute().use { response ->
          val code = response.code
          if (code !in 200..299) {
            if (code !in QIMEI_RETRYABLE_STATUS_CODES || attempt == 2) {
              throw IllegalStateException("QIMEI HTTP 错误: $code")
            }
            return@use
          }
          val bodyText = response.body?.string()
            ?: throw QimeiProtocolException("QIMEI 响应体为空")
          val responseJson = try {
            JSONObject(bodyText)
          } catch (_: Exception) {
            throw QimeiProtocolException("QIMEI 响应不是有效 JSON")
          }
          return parseQimeiResponse(
            response = responseJson,
            requestKey = artifacts.requestKey,
            requestIv = artifacts.requestIv,
          )
        }
      } catch (e: IOException) {
        if (attempt == 2) throw e
      }
    }
    throw IllegalStateException("QIMEI36 重试循环异常结束")
  }

  private fun runtimeForIdentityLocked(identity: QmDeviceIdentity): QimeiRegisterRuntime {
    val current = qimeiRuntime
    if (current != null &&
      current.generation == identity.generation &&
      current.androidId == identity.androidId
    ) {
      return current
    }
    val runtime = QimeiRegisterRuntime(
      generation = identity.generation,
      androidId = identity.androidId,
      headToken = nativeQimeiHeadToken(System.currentTimeMillis() / 1000L),
    )
    qimeiRuntime = runtime
    return runtime
  }

  private fun request(method: String, module: String, param: Map<String, Any?>): JSONObject {
    if (!inited) {
      initIfNeeded()
    }
    val requestGeneration = activeIdentity?.generation ?: -1
    return try {
      requestWithSameIdentityRetry(method, module, param)
    } catch (_: QmDeviceRejectedException) {
      recoverDevice(requestGeneration)
      try {
        requestWithSameIdentityRetry(method, module, param)
      } catch (retryError: QmDeviceRejectedException) {
        throw IllegalStateException(retryError.message, retryError)
      }
    }
  }

  private fun recoverDevice(requestGeneration: Int) {
    synchronized(stateLock) {
      val (replacement, _) = identityStore.replaceIfGeneration(profile, requestGeneration)
      if (activeIdentity?.generation != replacement.generation ||
        activeIdentity?.androidId != replacement.androidId
      ) {
        inited = false
      }
      Timber.w(
        "QQ 开始 2001 设备恢复 requestGen=%d currentGen=%d",
        requestGeneration,
        replacement.generation,
      )
      if (!inited) {
        runInitializationLocked(allowDeviceRefresh = false)
      }
    }
  }

  private fun requestWithSameIdentityRetry(
    method: String,
    module: String,
    param: Map<String, Any?>,
  ): JSONObject {
    return try {
      requestOnce(method, module, param)
    } catch (_: QmDeviceRejectedException) {
      Thread.sleep(DEVICE_REJECTION_COOLDOWN_MS)
      requestOnce(method, module, param)
    }
  }

  private fun requestOnce(
    method: String,
    module: String,
    param: Map<String, Any?>,
  ): JSONObject {
    val reqName = "$module.$method"
    val (payload, maskData) = synchronized(stateLock) {
      buildPayloadLocked(reqName, module, method, param) to buildMaskDataLocked()
    }
    val sign = calcQmParamSign(body = payload, headers = maskData, random = secureRandom)
    val requestBody = buildRequestBody(payload)

    val httpRequest = Request.Builder()
      .url(QM_BUSINESS_URL)
      .post(requestBody.toRequestBody(FORM_MEDIA_TYPE))
      .header("Cookie", "")
      .header("Accept", "*/*")
      .header("sign", sign.p1)
      .header("User-Agent", profile.userAgent)
      .header("M-Encoding", "m1")
      .header("Accept-Encoding", "")
      .header("x-sign-data-type", "json")
      .header("mask", sign.p2)
      .header("Content-Type", "application/x-www-form-urlencoded")
      .header("Connection", "Keep-Alive")
      .build()

    var lastIoError: IOException? = null
    for (attempt in 0 until 3) {
      try {
        okHttpClient.newCall(httpRequest).execute().use { response ->
          if (!response.isSuccessful) {
            throw IllegalStateException("QQ API请求错误,HTTP状态码:${response.code}")
          }
          val rawBody = response.body?.bytes()
            ?: throw IllegalStateException("QQ API响应体为空")
          val decompressed = try {
            decodeBrotli(rawBody)
          } catch (e: Exception) {
            throw IllegalStateException("QQ API响应Brotli解压失败:${e.message}", e)
          }
          val responseData = try {
            JSONObject(String(decompressed, Charsets.UTF_8))
          } catch (e: Exception) {
            throw IllegalStateException("QQ API响应解析失败:${e.message}", e)
          }
          val outerCode = responseData.optInt("code", -1)
          val reqData = responseData.optJSONObject(reqName) ?: JSONObject()
          val requestCode = reqData.optInt("code", -1)
          val errorCode = if (outerCode != 0) outerCode else requestCode
          if (errorCode == 2001) {
            Timber.w("QQ 业务 API 返回 2001 method=%s gen=%s", method, activeIdentity?.generation)
            throw QmDeviceRejectedException("QQMusic 设备指纹已失效")
          }
          if (errorCode != 0) {
            throw IllegalStateException("QQ API请求错误,错误码:$errorCode")
          }
          return reqData.optJSONObject("data") ?: JSONObject()
        }
      } catch (e: IOException) {
        lastIoError = e
        if (attempt == 2) throw e
        Thread.sleep(RETRY_BACKOFF_MS[attempt])
      }
    }
    throw lastIoError ?: IllegalStateException("QQ API请求失败")
  }

  private fun buildPayloadLocked(
    reqName: String,
    module: String,
    method: String,
    param: Map<String, Any?>,
  ): ByteArray {
    val uid = comm["uid"]?.toString()?.trim().orEmpty()
    val traceUid = uid.ifEmpty { "UnknownUserId" }
    val traceTimestamp = (System.currentTimeMillis() / 1000L) + 140L
    val commObj = JSONObject().apply {
      comm.forEach { (k, v) ->
        if (v != null) put(k, v)
      }
      put("traceid", "11_${traceUid}_$traceTimestamp")
    }
    val reqObj = JSONObject().apply {
      put("module", module)
      put("method", method)
      put("param", JSONObject(param))
    }
    val root = JSONObject().apply {
      put("comm", commObj)
      put(reqName, reqObj)
    }
    return root.toString().toByteArray(Charsets.UTF_8)
  }

  private fun buildMaskDataLocked(): String {
    val parts = listOf(
      comm["ct"]?.toString(),
      comm["cv"]?.toString(),
      comm["uid"]?.toString(),
      null,
      System.currentTimeMillis().toString(),
      comm["udid"]?.toString(),
      "android",
    )
    return parts.joinToString("&") { item ->
      if (item.isNullOrEmpty()) "null" else item
    }
  }

  private fun buildRequestBody(payload: ByteArray): ByteArray {
    val compressed = zlibCompress(payload)
    val body = ByteArray(5 + compressed.size)
    for (i in 0 until 5) {
      body[i] = Random.nextInt(100).toByte()
    }
    System.arraycopy(compressed, 0, body, 5, compressed.size)
    return body
  }

  private fun zlibCompress(input: ByteArray): ByteArray {
    val deflater = Deflater()
    try {
      deflater.setInput(input)
      deflater.finish()
      val out = ByteArrayOutputStream(input.size)
      val buffer = ByteArray(4096)
      while (!deflater.finished()) {
        val count = deflater.deflate(buffer)
        if (count > 0) out.write(buffer, 0, count)
      }
      return out.toByteArray()
    } finally {
      deflater.end()
    }
  }

  private fun decodeBrotli(input: ByteArray): ByteArray {
    return BrotliInputStream(ByteArrayInputStream(input)).use { it.readBytes() }
  }

  private fun buildSearchId(): String {
    val now = Calendar.getInstance()
    val yearStart = Calendar.getInstance().apply {
      set(Calendar.YEAR, now.get(Calendar.YEAR))
      set(Calendar.MONTH, Calendar.JANUARY)
      set(Calendar.DAY_OF_MONTH, 1)
      set(Calendar.HOUR_OF_DAY, 0)
      set(Calendar.MINUTE, 0)
      set(Calendar.SECOND, 0)
      set(Calendar.MILLISECOND, 0)
    }
    val secondsFromYearStart = (now.timeInMillis - yearStart.timeInMillis) / 1000L
    val uid = sessionUid.toLongOrNull() ?: 0L
    val value = BigInteger.valueOf(2147483647L)
      .multiply(BigInteger.valueOf(secondsFromYearStart))
      .add(BigInteger.valueOf(uid))
      .multiply(BigInteger.TEN)
      .add(BigInteger.valueOf(2L))
    return "$value,"
  }

  private fun plainSearchText(value: String?): String =
    (value ?: "").replace(SEARCH_HIGHLIGHT_REGEX, "")

  /**
   * 搜索歌曲
   */
  fun searchSongList(keyword: String): List<QQSong> {
    initIfNeeded()
    val param = mapOf(
      "query" to keyword,
      "highlight" to 1,
      "searchid" to buildSearchId(),
      "sub_searchid" to 0,
      "search_type" to 0,
      "nqc_flag" to 0,
      "sin" to 0,
      "ein" to SEARCH_PAGE_SIZE,
      "page_num" to 1,
      "num_per_page" to SEARCH_PAGE_SIZE,
      "cat" to 2,
      "grp" to 1,
      "remoteplace" to "search.android.keyboard",
      "from" to "8,",
      "multi_zhida" to 1,
      "sem" to 0,
      "related_data" to "",
      "ambi_data" to "",
    )

    val data = request("DoSearchForQQMusicMobile", "music.search.SearchCgiService", param)
    val itemSong = data.optJSONObject("body")?.optJSONArray("item_song") ?: JSONArray()
    val result = ArrayList<QQSong>()
    for (i in 0 until itemSong.length()) {
      val obj = itemSong.getJSONObject(i)
      val singers = obj.optJSONArray("singer") ?: JSONArray()
      val artists = mutableListOf<String>()
      for (j in 0 until singers.length()) {
        val singer = singers.getJSONObject(j)
        val name = plainSearchText(singer.optString("name", ""))
        if (name.isNotEmpty()) artists.add(name)
      }
      val albumObj = obj.optJSONObject("album")
      val albumName = if (albumObj != null && albumObj.has("name")) {
        plainSearchText(albumObj.optString("name", ""))
      } else {
        plainSearchText(albumObj?.optString("title", ""))
      }
      result.add(
        QQSong(
          id = obj.optLong("id"),
          mid = obj.optString("mid"),
          title = plainSearchText(obj.optString("title")),
          subtitle = plainSearchText(obj.optString("subtitle")),
          artist = artists,
          album = albumName,
          duration = obj.optLong("interval") * 1000,
          language = obj.optInt("language"),
        )
      )
    }
    return result
  }

  /**
   * 获取歌词
   */
  fun getLyrics(song: QQSong): Pair<String?, String?> {
    val albumNameB64 = song.album.toByteArray(Charsets.UTF_8).toByteString().base64()
    val singerNameB64 =
      song.artist.joinToString("、").toByteArray(Charsets.UTF_8).toByteString().base64()
    val songNameB64 = song.title.toByteArray(Charsets.UTF_8).toByteString().base64()

    val param = mapOf(
      "ct" to 11,
      "cv" to 14100508,
      "gt" to 1,
      "cid" to "111",
      "cmd" to 0,
      "num" to 1,
      "songID" to song.id,
      "type" to 1,
      "songName" to songNameB64,
      "singerName" to singerNameB64,
      "albumName" to albumNameB64,
      "qrc" to 1,
      "trans" to 1,
      "roma" to 1,
      "lrc_t" to 0,
      "qrc_t" to 0,
      "trans_t" to 0,
      "roma_t" to 0,
      "crypt" to 0,
      "searchID" to "618875166264707082",
      "modify" to 0,
      "needSingingAnnotations" to false,
      "singingAnnotationsTs" to 0,
    )

    val response = request("GetPlayLyricInfo", "music.musichallSong.PlayLyricInfo", param)

    val lyric = response.optString("lyric", "")
    val qrcT = response.optString("qrc_t", "0")
    val lrcT = response.optString("lrc_t", "0")
    val origToken = if (qrcT == "0") lrcT else qrcT

    val originalLyric = decodeLyricField(lyric, origToken, isTranslation = false)

    val trans = response.optString("trans", "")
    val transT = response.optString("trans_t", "0")
    val translationLyric = decodeLyricField(trans, transT, isTranslation = true)

    return Pair(originalLyric, translationLyric)
  }

  private fun decodeLyricField(raw: String, token: String, isTranslation: Boolean): String? {
    if (raw.isEmpty() || token == "0") return null
    val decrypted = try {
      if (isTranslation || !ALNUM_REGEX.matches(raw)) {
        raw.decodeBase64()?.utf8()
      } else {
        qrcDecrypt(raw)
      }
    } catch (e: Exception) {
      Timber.w(e, "QQ 歌词解码失败")
      null
    }
    if (decrypted.isNullOrBlank()) return null
    return convertQrcToBestLrc(decrypted)
  }

  /**
   * 将QRC格式转换为LRC格式
   */
  private fun convertQrcToBestLrc(qrc: String): String {
    val core = extractLyricContentIfXml(qrc)
    // 括号式逐字时间戳，如 (offset,duration[,extra])
    val hasWordTimestampsParen = Regex("""\(\d+,\d+(?:,\d+)?\)""").containsMatchIn(core)
    // 角括号形式逐字时间戳，如 <start,duration,*>word
    val hasWordTimestampsAngle = Regex("""<(?:\d+),(?:\d+),\d+>""").containsMatchIn(core)
    // 标准 LRC 行时间戳，如 [mm:ss.xx]
    val containsLrcTimestamps = Regex("""\[(\d+):(\d+)\.(\d+)\]""").containsMatchIn(core)

    return when {
      hasWordTimestampsParen -> qrcToEnhancedLrc(core).trim()
      hasWordTimestampsAngle -> qrcToLrc(core).trim()
      containsLrcTimestamps -> core.trim()
      else -> qrcToLrc(core).trim()
    }
  }

  private fun extractLyricContentIfXml(raw: String): String {
    return if (raw.startsWith("<?xml") || raw.contains("<QrcInfos")) {
      val regex = Regex("LyricContent=\"(.*?)\"", setOf(RegexOption.DOT_MATCHES_ALL))
      val m = regex.find(raw)
      val content = m?.groupValues?.getOrNull(1)
      content?.replace("\r\n", "\n")?.replace("\r", "\n")?.trim() ?: raw
    } else raw
  }

  /**
   * 将QRC格式转换为增强LRC格式
   */
  private fun qrcToEnhancedLrc(qrc: String): String {
    val lines = qrc.lines()
    val result = StringBuilder()

    for (raw in lines) {
      val line = raw.trim()
      if (line.isEmpty()) continue

      // 标签行: [ti:], [ar:], [offset:] 等保留
      if (line.matches(Regex("^\\[\\w+:.*\\]$"))) {
        result.append(line).append("\n")
        continue
      }

      var startMs: Int? = null
      var content = line

      // LRC行: [mm:ss.xx]content
      val lrcMatch = Regex("^\\[(\\d+):(\\d+)\\.(\\d+)\\](.*)$").matchEntire(line)
      if (lrcMatch != null) {
        val m = lrcMatch.groupValues
        startMs = m[1].toInt() * 60000 + m[2].toInt() * 1000 + m[3].toInt() * 10
        content = m[4]
      } else {
        // QRC行: [start,duration]content
        val qrcMatch = Regex("^\\[(\\d+),(\\d+)\\](.*)$").matchEntire(line)
        if (qrcMatch != null) {
          startMs = qrcMatch.groupValues[1].toInt()
          content = qrcMatch.groupValues[3]
        }
      }

      if (startMs == null) {
        // 其他情况直接附加，避免丢失
        result.append(line).append("\n")
        continue
      }

      // 行级时间戳（行头照样保留）
      result.append("[").append(LyricParser.formatMs(startMs)).append("]")

      // 词级(后缀): (offset,duration[,extra]) 紧随词后；offset 为绝对毫秒
      val tagPattern = Regex("""\((\d+),(?:\d+)(?:,\d+)?\)""")
      var last = 0
      for (tag in tagPattern.findAll(content)) {
        val wordText = content.substring(last, tag.range.first)
        val wordOffsetAbs = tag.groupValues[1].toInt()
        result.append("<").append(LyricParser.formatMs(wordOffsetAbs)).append(">")
          .append(wordText)
        last = tag.range.last + 1
      }
      // 尾部剩余文本（无时间标签）
      val tail = content.substring(last)
      if (tail.isNotEmpty()) {
        result.append(tail)
      }

      result.append("\n")
    }

    return result.toString().trim()
  }

  private fun qrcToLrc(qrc: String): String {
    val lines = qrc.lines()
    val result = StringBuilder()

    for (line in lines) {
      val trimmed = line.trim()
      if (trimmed.isEmpty() || !trimmed.startsWith("[")) continue

      // 解析标签行
      if (trimmed.matches(Regex("^\\[\\w+:.*\\]$"))) {
        result.append(trimmed).append("\n")
        continue
      }

      // 解析时间行
      val lineMatch = Regex("^\\[(\\d+),(\\d+)\\](.*)$").matchEntire(trimmed)
      if (lineMatch != null) {
        val startMs = lineMatch.groupValues[1].toInt()
        val content = lineMatch.groupValues[3]

        result.append("[").append(LyricParser.formatMs(startMs)).append("]")

        // 解析词内时间标签
        val wordPattern =
          Regex("(?:\\[\\d+,\\d+\\])?<(\\d+),(\\d+),\\d+>(.*?)(?=<\\d+,\\d+,\\d+>|$)")
        val wordMatches = wordPattern.findAll(content)

        var hasWords = false
        for (wordMatch in wordMatches) {
          val wordStartMs = startMs + wordMatch.groupValues[1].toInt()
          val wordText = wordMatch.groupValues[3]
          result.append("<").append(LyricParser.formatMs(wordStartMs)).append(">").append(wordText)
          hasWords = true
        }

        if (!hasWords) {
          result.append(content)
        }

        result.append("\n")
      }
    }

    return result.toString().trim()
  }

  private class QimeiRegisterRuntime(
    val generation: Int,
    val androidId: String,
    val headToken: String,
  ) {
    private var counter = 0
    fun nextCounter(): Int = counter++
  }

  private class QmDeviceRejectedException(message: String) : Exception(message)
}
