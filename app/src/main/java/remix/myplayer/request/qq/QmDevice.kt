package remix.myplayer.request.qq

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Calendar
import java.util.Locale

internal const val QM_DATA_LOCAL_SNAPSHOT_VERSION = 2

private val DATA_LOCAL_STAT_PATHS = listOf(
  "/storage/emulated",
  "/storage/emulated/0",
  "/data/data",
  "/data/user",
  "/mnt",
  "/storage/emulated/0/Android/data",
  "/storage/emulated/0/Android",
  "/storage/emulated/0/tencent",
  "/data/system/job",
  "/data/dalvik-cache",
  "/data/system/locksettings.db",
  "/data/system/inputmethod",
  "/cache",
  "/data/app-lib",
  "/data/system/recoverablekeystore.db",
  "/data/system/graphicsstats",
  "/data/system/sensor_service",
  "/data/system/last-header.txt",
  "/data/system/sync",
  "/data/system/netstats",
  "/data/media",
  "/data/system/procstats",
  "/data/system/notification_log.db",
  "/data/resource-cache",
  "/data/lost+found",
  "/data/ss",
  "/data/system/uiderrors.txt",
)

private val DATA_LOCAL_LSTAT_PATHS = listOf("/mnt/sdcard")
private val DATA_LOCAL_STATVFS_PATHS = listOf(
  "/storage/emulated",
  "/system/etc",
  "/cache",
)

internal data class QmDeviceProfile(
  val androidVersion: String = "14",
  val model: String = "22041211AC",
  val rom: String = "XiaoMi/MIUI/V816",
  val abi: String = "arm64-v8a",
  val imei: String = "",
  val simSerial: String = "null",
  val mcc: String = "",
  val mnc: String = "",
  val appCode: String = "14100508",
  val appVersion: String = "14.10.5.8",
  val qimeiAppKey: String = "0AND0HD6FE4HY80F",
  val qimeiSdkVersion: String = "5.1.2.22",
  val qimeiOsVersion: String = "Android 14,level 34",
  val qimeiChannel: String = "73387",
  val qimeiNetworkType: String = "wifi",
  val qimeiProcessName: String = "com.tencent.qqmusic",
  val qimeiPackageName: String = "com.tencent.qqmusic",
  val qimeiPreauditEnabled: Boolean = true,
  val dataLocalSize: Int = 1048576,
  val sourceDirStatus: Int = 4,
  val signingBlockStatus: Int = 776813932,
  val riskBitmask: Int = 1,
  val virtioBitmask: Int = 0,
  val networkBitmask: Int? = null,
  val instrumentationClass: String = "",
  val callbackClass: String = "",
  val mountinfoZygisk: Boolean = false,
  val suspiciousModules: List<Map<String, Any?>> = emptyList(),
  val artMethodEntries: List<Map<String, Any?>> = emptyList(),
) {
  val userAgent: String get() = "QQMusic $appCode(android $androidVersion)"
  val platformDeviceId: String get() = qimeiAppKey
  val sdkVersion: String get() = qimeiSdkVersion
  val osVersion: String get() = qimeiOsVersion
  val channel: String get() = qimeiChannel
  val networkType: String get() = qimeiNetworkType
  val processName: String get() = qimeiProcessName

  fun toJsonMap(): Map<String, Any?> = linkedMapOf(
    "android_version" to androidVersion,
    "model" to model,
    "rom" to rom,
    "abi" to abi,
    "imei" to imei,
    "sim_serial" to simSerial,
    "mcc" to mcc,
    "mnc" to mnc,
    "app_code" to appCode,
    "app_version" to appVersion,
    "qimei_app_key" to qimeiAppKey,
    "qimei_sdk_version" to qimeiSdkVersion,
    "qimei_os_version" to qimeiOsVersion,
    "qimei_channel" to qimeiChannel,
    "qimei_network_type" to qimeiNetworkType,
    "qimei_process_name" to qimeiProcessName,
    "qimei_package_name" to qimeiPackageName,
    "qimei_preaudit_enabled" to qimeiPreauditEnabled,
    "data_local_size" to dataLocalSize,
    "source_dir_status" to sourceDirStatus,
    "signing_block_status" to signingBlockStatus,
    "risk_bitmask" to riskBitmask,
    "virtio_bitmask" to virtioBitmask,
    "network_bitmask" to networkBitmask,
    "instrumentation_class" to instrumentationClass,
    "callback_class" to callbackClass,
    "mountinfo_zygisk" to mountinfoZygisk,
    "suspicious_modules" to suspiciousModules,
    "art_method_entries" to artMethodEntries,
  )

  val qimeiFingerprint: String by lazy {
    sha256Hex(encodePythonJson(toJsonMap(), asciiOnly = true, sortKeys = true).toByteArray(Charsets.UTF_8))
  }
}

internal data class QmDeviceIdentity(
  val generation: Int,
  val androidId: String,
  val openUdid2: String,
  val dataLocalSnapshot: Map<String, Any?>,
  val qimei16: String = "",
  val qimei36: String = "",
  val qimeiProfileFingerprint: String = "",
) {
  fun qimeiFingerprint(profile: QmDeviceProfile): String {
    val payload = linkedMapOf<String, Any?>(
      "profile" to profile.qimeiFingerprint,
      "data_local_snapshot" to dataLocalSnapshot,
    )
    return sha256Hex(encodePythonJson(payload, asciiOnly = true, sortKeys = true).toByteArray(Charsets.UTF_8))
  }

  fun withQimei(profile: QmDeviceProfile, qimei16: String, qimei36: String): QmDeviceIdentity =
    copy(
      qimei16 = qimei16,
      qimei36 = qimei36,
      qimeiProfileFingerprint = qimeiFingerprint(profile),
    )

  fun clearQimei(): QmDeviceIdentity =
    copy(qimei16 = "", qimei36 = "", qimeiProfileFingerprint = "")

  fun toJsonString(): String {
    val records = (dataLocalSnapshot["records"] as? List<*>)?.map { it.toString() }.orEmpty()
    val snapshotObj = JSONObject().apply {
      put("version", QM_DATA_LOCAL_SNAPSHOT_VERSION)
      put("records", JSONArray(records))
    }
    return JSONObject().apply {
      put("generation", generation)
      put("android_id", androidId)
      put("open_udid2", openUdid2)
      put("data_local_snapshot", snapshotObj)
      put("qimei16", qimei16)
      put("qimei36", qimei36)
      put("qimei_profile_fingerprint", qimeiProfileFingerprint)
    }.toString()
  }

  companion object {
    fun tryDecode(jsonText: String?): QmDeviceIdentity? {
      if (jsonText.isNullOrBlank()) return null
      return try {
        val obj = JSONObject(jsonText)
        val generation = obj.optInt("generation", -1)
        val androidId = obj.optString("android_id", "")
        val openUdid2 = obj.optString("open_udid2", "")
        val snapshotObj = obj.optJSONObject("data_local_snapshot") ?: return null
        val qimei16 = obj.optString("qimei16", "")
        val qimei36 = obj.optString("qimei36", "")
        val fingerprint = obj.optString("qimei_profile_fingerprint", "")

        if (generation < 0) return null
        if (!isLowerHex(androidId, 16)) return null
        if (!isLowerHex(openUdid2, 32)) return null
        if (snapshotObj.optInt("version", -1) != QM_DATA_LOCAL_SNAPSHOT_VERSION) return null

        val recordsArr = snapshotObj.optJSONArray("records") ?: return null
        if (recordsArr.length() != 122) return null
        val records = List(122) { idx ->
          if (recordsArr.isNull(idx)) return null
          recordsArr.getString(idx)
        }

        QmDeviceIdentity(
          generation = generation,
          androidId = androidId,
          openUdid2 = openUdid2,
          dataLocalSnapshot = linkedMapOf(
            "version" to QM_DATA_LOCAL_SNAPSHOT_VERSION,
            "records" to records,
          ),
          qimei16 = qimei16,
          qimei36 = qimei36,
          qimeiProfileFingerprint = fingerprint,
        )
      } catch (_: Exception) {
        null
      }
    }
  }
}

internal fun hasValidCachedQimei(identity: QmDeviceIdentity, profile: QmDeviceProfile): Boolean {
  if (identity.qimeiProfileFingerprint != identity.qimeiFingerprint(profile)) {
    return false
  }
  return try {
    validateQimeiIdentity(identity.qimei16, identity.qimei36)
    true
  } catch (_: QimeiProtocolException) {
    false
  }
}

internal fun generateQmDeviceIdentity(
  profile: QmDeviceProfile,
  generation: Int,
  random: SecureRandom = SecureRandom(),
  currentTimeMs: Long = System.currentTimeMillis(),
): QmDeviceIdentity {
  val chars = "0123456789abcdef"
  val sb = StringBuilder(16)
  repeat(16) {
    sb.append(chars[random.nextInt(chars.length)])
  }
  val androidId = sb.toString()
  return QmDeviceIdentity(
    generation = generation,
    androidId = androidId,
    openUdid2 = generateQmOpenUdid2(androidId, profile.imei, currentTimeMs),
    dataLocalSnapshot = generateQmDataLocalSnapshot(profile, currentTimeMs),
  )
}

internal fun generateQmDataLocalSnapshot(
  profile: QmDeviceProfile,
  currentTimeMs: Long = System.currentTimeMillis(),
): Map<String, Any?> {
  val normalTime = qmDataLocalTimestampText(currentTimeMs / 1000L)
  val records = ArrayList<String>(122)
  val statCount = DATA_LOCAL_STAT_PATHS.size + DATA_LOCAL_LSTAT_PATHS.size
  for (index in 0 until statCount) {
    val time = if (index == 2) "1969-12-31190000.000000000" else normalTime
    records.add(time)
    records.add(time)
    records.add("0")
    records.add("0")
  }
  for (index in DATA_LOCAL_STATVFS_PATHS.indices) {
    records.add("0000000000000000")
    records.add(profile.dataLocalSize.toString())
    records.add(profile.dataLocalSize.toString())
  }
  records.add("")
  return linkedMapOf(
    "version" to QM_DATA_LOCAL_SNAPSHOT_VERSION,
    "records" to records.toList(),
  )
}

internal fun qmDataLocalTimestampText(timestampSeconds: Long): String {
  val cal = Calendar.getInstance().apply {
    timeInMillis = timestampSeconds * 1000L
  }
  return String.format(
    Locale.US,
    "%04d-%02d-%02d%02d%02d%02d.000000000",
    cal.get(Calendar.YEAR),
    cal.get(Calendar.MONTH) + 1,
    cal.get(Calendar.DAY_OF_MONTH),
    cal.get(Calendar.HOUR_OF_DAY),
    cal.get(Calendar.MINUTE),
    cal.get(Calendar.SECOND),
  )
}

internal fun qmJavaHashCode(value: String): Int {
  var result = 0
  for (ch in value) {
    result = 31 * result + ch.code
  }
  return result
}

internal fun generateQmOpenUdid2(androidId: String, imei: String, currentTimeMs: Long): String {
  val mostSignificant = qmJavaHashCode(androidId).toLong()
  val leastSignificant =
    qmJavaHashCode(if (imei.isEmpty()) "null" else imei).toLong() or currentTimeMs
  val bytes = ByteArray(16)
  writeInt64Be(bytes, 0, mostSignificant)
  writeInt64Be(bytes, 8, leastSignificant)
  return bytes.toLowerHex()
}

internal fun encodePythonJson(value: Any?, asciiOnly: Boolean, sortKeys: Boolean): String {
  return when (value) {
    null -> "null"
    is Boolean -> if (value) "true" else "false"
    is Number -> value.toString()
    is String -> encodeJsonString(value, asciiOnly)
    is Iterable<*> -> value.joinToString(prefix = "[", postfix = "]", separator = ",") {
      encodePythonJson(it, asciiOnly, sortKeys)
    }
    is Map<*, *> -> {
      val entries = value.entries.map { (k, v) ->
        require(k is String) { "JSON 对象 key 必须是字符串" }
        k to v
      }
      val ordered = if (sortKeys) entries.sortedBy { it.first } else entries
      ordered.joinToString(prefix = "{", postfix = "}", separator = ",") { (k, v) ->
        "${encodeJsonString(k, asciiOnly)}:${encodePythonJson(v, asciiOnly, sortKeys)}"
      }
    }
    else -> throw IllegalArgumentException("不支持的 JSON 值类型: ${value::class.java.name}")
  }
}

private fun encodeJsonString(value: String, asciiOnly: Boolean): String {
  val sb = StringBuilder(value.length + 2)
  sb.append('"')
  for (ch in value) {
    val code = ch.code
    when {
      ch == '"' -> sb.append("\\\"")
      ch == '\\' -> sb.append("\\\\")
      ch == '\b' -> sb.append("\\b")
      ch == '\u000C' -> sb.append("\\f")
      ch == '\n' -> sb.append("\\n")
      ch == '\r' -> sb.append("\\r")
      ch == '\t' -> sb.append("\\t")
      code < 0x20 || (asciiOnly && code > 0x7F) -> {
        sb.append("\\u")
        sb.append(code.toString(16).padStart(4, '0'))
      }
      else -> sb.append(ch)
    }
  }
  sb.append('"')
  return sb.toString()
}

internal interface QmDeviceIdentityStore {
  fun loadOrCreate(profile: QmDeviceProfile): QmDeviceIdentity
  fun replaceIfGeneration(profile: QmDeviceProfile, expectedGeneration: Int): Pair<QmDeviceIdentity, Boolean>
  fun saveQimeiIfMatching(
    profile: QmDeviceProfile,
    expectedGeneration: Int,
    expectedAndroidId: String,
    qimei16: String,
    qimei36: String,
  ): QmDeviceIdentity
}

internal class SharedPreferencesQmDeviceIdentityStore(
  context: Context,
) : QmDeviceIdentityStore {
  private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  private val lock = Any()

  override fun loadOrCreate(profile: QmDeviceProfile): QmDeviceIdentity = synchronized(lock) {
    var identity = QmDeviceIdentity.tryDecode(prefs.getString(KEY_IDENTITY, null))
      ?: generateQmDeviceIdentity(profile, generation = 0)
    if (identity.qimei36.isNotEmpty() &&
      identity.qimeiProfileFingerprint != identity.qimeiFingerprint(profile)
    ) {
      identity = identity.clearQimei()
    }
    prefs.edit().putString(KEY_IDENTITY, identity.toJsonString()).apply()
    identity
  }

  override fun replaceIfGeneration(
    profile: QmDeviceProfile,
    expectedGeneration: Int,
  ): Pair<QmDeviceIdentity, Boolean> = synchronized(lock) {
    val current = QmDeviceIdentity.tryDecode(prefs.getString(KEY_IDENTITY, null))
      ?: generateQmDeviceIdentity(profile, generation = 0)
    if (current.generation != expectedGeneration) {
      prefs.edit().putString(KEY_IDENTITY, current.toJsonString()).apply()
      return@synchronized current to false
    }
    val next = generateQmDeviceIdentity(profile, generation = current.generation + 1)
    prefs.edit().putString(KEY_IDENTITY, next.toJsonString()).apply()
    next to true
  }

  override fun saveQimeiIfMatching(
    profile: QmDeviceProfile,
    expectedGeneration: Int,
    expectedAndroidId: String,
    qimei16: String,
    qimei36: String,
  ): QmDeviceIdentity = synchronized(lock) {
    val latest = QmDeviceIdentity.tryDecode(prefs.getString(KEY_IDENTITY, null))
      ?: generateQmDeviceIdentity(profile, generation = expectedGeneration)
    if (hasValidCachedQimei(latest, profile)) {
      return@synchronized latest
    }
    if (latest.generation != expectedGeneration || latest.androidId != expectedAndroidId) {
      return@synchronized latest
    }
    val updated = latest.withQimei(profile, qimei16, qimei36)
    prefs.edit().putString(KEY_IDENTITY, updated.toJsonString()).apply()
    updated
  }

  companion object {
    private const val PREFS_NAME = "qm_device_identity_v1"
    private const val KEY_IDENTITY = "identity"
  }
}

internal class InMemoryQmDeviceIdentityStore : QmDeviceIdentityStore {
  private val lock = Any()
  private var cached: QmDeviceIdentity? = null

  override fun loadOrCreate(profile: QmDeviceProfile): QmDeviceIdentity = synchronized(lock) {
    var identity = cached ?: generateQmDeviceIdentity(profile, generation = 0)
    if (identity.qimei36.isNotEmpty() &&
      identity.qimeiProfileFingerprint != identity.qimeiFingerprint(profile)
    ) {
      identity = identity.clearQimei()
    }
    cached = identity
    identity
  }

  override fun replaceIfGeneration(
    profile: QmDeviceProfile,
    expectedGeneration: Int,
  ): Pair<QmDeviceIdentity, Boolean> = synchronized(lock) {
    val current = cached ?: generateQmDeviceIdentity(profile, generation = 0)
    if (current.generation != expectedGeneration) {
      cached = current
      return@synchronized current to false
    }
    val next = generateQmDeviceIdentity(profile, generation = current.generation + 1)
    cached = next
    next to true
  }

  override fun saveQimeiIfMatching(
    profile: QmDeviceProfile,
    expectedGeneration: Int,
    expectedAndroidId: String,
    qimei16: String,
    qimei36: String,
  ): QmDeviceIdentity = synchronized(lock) {
    val latest = cached ?: generateQmDeviceIdentity(profile, generation = expectedGeneration)
    if (hasValidCachedQimei(latest, profile)) {
      return@synchronized latest
    }
    if (latest.generation != expectedGeneration || latest.androidId != expectedAndroidId) {
      return@synchronized latest
    }
    val updated = latest.withQimei(profile, qimei16, qimei36)
    cached = updated
    updated
  }
}

private fun isLowerHex(value: String, length: Int): Boolean {
  if (value.length != length) return false
  for (ch in value) {
    val isDigit = ch in '0'..'9'
    val isHex = ch in 'a'..'f'
    if (!isDigit && !isHex) return false
  }
  return true
}

internal fun writeInt64Be(target: ByteArray, offset: Int, value: Long) {
  var cursor = value
  for (i in 7 downTo 0) {
    target[offset + i] = (cursor and 0xFFL).toByte()
    cursor = cursor ushr 8
  }
}

internal fun ByteArray.toLowerHex(): String {
  val sb = StringBuilder(size * 2)
  for (b in this) {
    val v = b.toInt() and 0xFF
    sb.append(HEX_CHARS[v ushr 4])
    sb.append(HEX_CHARS[v and 0x0F])
  }
  return sb.toString()
}

internal fun String.hexToBytes(): ByteArray {
  val result = ByteArray(length / 2)
  for (i in result.indices) {
    result[i] = substring(i * 2, i * 2 + 2).toInt(16).toByte()
  }
  return result
}

private fun sha256Hex(data: ByteArray): String =
  MessageDigest.getInstance("SHA-256").digest(data).toLowerHex()

private const val HEX_CHARS = "0123456789abcdef"
