package remix.myplayer.request.qq

import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.X509EncodedKeySpec
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.math.min

internal const val QIMEI_APP_ID = "qimei_qq_android"
internal const val QIMEI_SIGN_SECRET = "pzAuCmaFAaFaHrdakPjLIEqKrGnSOOvH"
internal const val QIMEI_SERVICE = "trpc.tme_datasvr.qimeiproxy.QimeiProxy"
internal const val QIMEI_METHOD = "GetQimeiV2"
internal const val DEFAULT_QIMEI_USER_AGENT = "QQMusic 14100508(android 14)"
internal const val DEFAULT_QIMEI36 = "b925092ce71e51774071587c100013f14a01"

private const val MASK32 = 0xFFFFFFFFL

private val PACKED_KEY = "ff802003f67f55be8b535a97b01b459d".hexToBytes()
private val PACKED_IV = "b8221969c27a8019d533b139ade71bcc".hexToBytes()
private val PMS_HEADER = "0300000001".hexToBytes()
private val FIELD57_CONST20 = "plzdontcrackme856c91".toByteArray(Charsets.US_ASCII)
private val FIELD18_KEY = "ebaecfe4fe48c925".toByteArray(Charsets.US_ASCII)
private val FIELD18_IV = "bbf35926e3321062".toByteArray(Charsets.US_ASCII)

private const val RSA_PUBLIC_KEY_BASE64 =
  "MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEApLEpcsiHA/PE4MKl7WS7r11RijhytmEQH8jaY3nKhvq/" +
    "KC29yEpJVAu+/asRp9mpoxCAiaTxJynVZMw5amwe24ff0Eau/MLCcfG9jFq8fp0LJwXmKtJuwha2hVr6zhW1+" +
    "Q1h8f3T9hu+QMZTRxqQnIY1mjqDY1/ARAK2hMzS+uoB+COosppWgFxOcQhzkjcM7Oa0RO+rSaatWsgBrKspVEXF" +
    "MYfHS+awD8qGXZyyOVaiDNvXgLfPecJerKCOFdujwR3isgtEEe8yyRryUm1FZgdIi8e+t23Lp0XDDB6LCox7DWL" +
    "KmRjQ5K/5R7+HmSwNLANkw6yTUuLtYcoMY2nOUwIDAQAB"

private val BASE64_CHARS_REGEX = Regex("^[A-Za-z0-9+/]*={0,2}$")
private val WHITESPACE_REGEX = Regex("\\s")

private val DEFAULT_RSA_PUBLIC_KEY: PublicKey by lazy {
  val der = decodeStrictBase64(RSA_PUBLIC_KEY_BASE64)
  KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(der))
}

private val CHACHA_CONSTANT = "expand 32-byte k".toByteArray(Charsets.US_ASCII)
private const val SN_CONSTANT_LOW32 = 0xEF44A2A3L
private const val SN_CONSTANT_HIGH32 = 0x65A4E57FL
private val SN_FIXED16 = "6db579083ffb211c7c8d917494fc4561".hexToBytes()
private val SN_PREFIX = "4c438510".hexToBytes()
private val SN_ZERO_TAIL = ByteArray(8)

private val SHA256_K = longArrayOf(
  0x428A2F98L, 0x71374491L, 0xB5C0FBCFL, 0xE9B5DBA5L,
  0x3956C25BL, 0x59F111F1L, 0x923F82A4L, 0xAB1C5ED5L,
  0xD807AA98L, 0x12835B01L, 0x243185BEL, 0x550C7DC3L,
  0x72BE5D74L, 0x80DEB1FEL, 0x9BDC06A7L, 0xC19BF174L,
  0xE49B69C1L, 0xEFBE4786L, 0x0FC19DC6L, 0x240CA1CCL,
  0x2DE92C6FL, 0x4A7484AAL, 0x5CB0A9DCL, 0x76F988DAL,
  0x983E5152L, 0xA831C66DL, 0xB00327C8L, 0xBF597FC7L,
  0xC6E00BF3L, 0xD5A79147L, 0x06CA6351L, 0x14292967L,
  0x27B70A85L, 0x2E1B2138L, 0x4D2C6DFCL, 0x53380D13L,
  0x650A7354L, 0x766A0ABBL, 0x81C2C92EL, 0x92722C85L,
  0xA2BFE8A1L, 0xA81A664BL, 0xC24B8B70L, 0xC76C51A3L,
  0xD192E819L, 0xD6990624L, 0xF40E3585L, 0x106AA070L,
  0x19A4C116L, 0x1E376C08L, 0x2748774CL, 0x34B0BCB5L,
  0x391C0CB3L, 0x4ED8AA4AL, 0x5B9CCA4FL, 0x682E6FF3L,
  0x748F82EEL, 0x78A5636FL, 0x84C87814L, 0x8CC70208L,
  0x90BEFFFAL, 0xA4506CEBL, 0xBEF9A3F7L, 0xC67178F2L,
)

private val CUSTOM_IV = longArrayOf(
  0x6A09A669L, 0xBA67AE87L, 0x7B6BF372L, 0xA56CF53AL,
  0x511E527FL, 0x5B25688CL, 0x1F73C9ABL, 0x3BD0BD19L,
)

private val DATA_LOCAL_LONG_SELECTOR = intArrayOf(
  0x00, 0x01, 0x70, 0x73, 0x71, 0x72, 0x74, 0x75, 0x79,
  0x02, 0x03, 0x04, 0x05, 0x06, 0x07, 0x08, 0x09, 0x0A,
  0x0B, 0x0C, 0x0D, 0x0E, 0x0F, 0x10, 0x11, 0x12, 0x13,
  0x6C, 0x6D, 0x6E, 0x6F, 0x14, 0x15, 0x16, 0x17, 0x18,
  0x19, 0x1A, 0x1B, 0x1C, 0x1D, 0x1E, 0x1F, 0x20, 0x22,
  0x24, 0x25, 0x28, 0x2A, 0x2C, 0x2E, 0x32, 0x35, 0x36,
  0x3A, 0x3E, 0x40, 0x41, 0x42, 0x46, 0x48, 0x4A, 0x4C,
  0x4E, 0x52, 0x54, 0x56, 0x5A, 0x5E, 0x61, 0x62, 0x65,
  0x68, 0x78,
)

internal class QimeiProtocolException(message: String) : Exception(message)

internal data class QimeiProtoField(
  val field: Int,
  val wire: Int,
  val value: Any,
)

internal data class QimeiPayloadState(
  val cacheQ16: String = "",
  val cacheQ36: String = "",
  val headDeviceToken: String? = null,
  val registerCounter: Int = 0,
  val dataLocalSnapshot: Map<String, Any?>? = null,
  val dataLocalField5: String? = null,
  val dataLocalTimestampSeconds: Long? = null,
  val preauditEnabled: Boolean = true,
  val preauditTimestampSeconds: Long? = null,
)

internal data class QimeiRequestArtifacts(
  val headers: Map<String, String>,
  val requestBodyJson: String,
  val requestKey: ByteArray,
  val requestIv: ByteArray,
)

internal data class QimeiResult(
  val qimei16: String,
  val qimei36: String,
)

internal fun qimeiAesEncryptCbc(plaintext: ByteArray, key: ByteArray, iv: ByteArray): ByteArray {
  validateAesParameters(key, iv)
  val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
  cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
  return cipher.doFinal(plaintext)
}

internal fun qimeiAesDecryptCbc(ciphertext: ByteArray, key: ByteArray, iv: ByteArray): ByteArray {
  validateAesParameters(key, iv)
  if (ciphertext.isEmpty() || ciphertext.size % 16 != 0) {
    throw QimeiProtocolException("AES-CBC 密文长度未按 16 字节对齐: ${ciphertext.size}")
  }
  return try {
    val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
    cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
    cipher.doFinal(ciphertext)
  } catch (e: Exception) {
    throw QimeiProtocolException("AES-CBC 解密失败: ${e.message}")
  }
}

internal fun qimeiRsaEncryptPkcs1(plaintext: ByteArray): ByteArray {
  val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
  cipher.init(Cipher.ENCRYPT_MODE, DEFAULT_RSA_PUBLIC_KEY)
  return cipher.doFinal(plaintext)
}

private fun rol32(value: Long, shift: Int): Long {
  val n = value and MASK32
  return (((n shl shift) and MASK32) or (n ushr (32 - shift))) and MASK32
}

private fun rotr32(value: Long, bits: Int): Long {
  val n = value and MASK32
  return ((n ushr bits) or ((n shl (32 - bits)) and MASK32)) and MASK32
}

private fun chachaQuarterRound(state: LongArray, a: Int, b: Int, c: Int, d: Int) {
  state[a] = (state[a] + state[b]) and MASK32
  state[d] = rol32(state[d] xor state[a], 16)
  state[c] = (state[c] + state[d]) and MASK32
  state[b] = rol32(state[b] xor state[c], 12)
  state[a] = (state[a] + state[b]) and MASK32
  state[d] = rol32(state[d] xor state[a], 8)
  state[c] = (state[c] + state[d]) and MASK32
  state[b] = rol32(state[b] xor state[c], 7)
}

internal fun qimeiChacha20Xor(
  keyMaterial: ByteArray,
  constantLow32: Long,
  constantHigh32: Long,
  data: ByteArray,
): ByteArray {
  val key = ByteArray(32)
  System.arraycopy(keyMaterial, 0, key, 0, min(32, keyMaterial.size))
  val constWords = readWordsLe(CHACHA_CONSTANT)
  val keyWords = readWordsLe(key)
  val output = ByteArray(data.size)
  val blockCount = (data.size + 63) / 64

  for (blockIndex in 0 until blockCount) {
    val baseState = LongArray(16)
    System.arraycopy(constWords, 0, baseState, 0, 4)
    System.arraycopy(keyWords, 0, baseState, 4, 8)
    baseState[12] = blockIndex.toLong() and MASK32
    baseState[13] = 0L
    baseState[14] = constantLow32 and MASK32
    baseState[15] = constantHigh32 and MASK32

    val work = baseState.copyOf()
    repeat(10) {
      chachaQuarterRound(work, 0, 4, 8, 12)
      chachaQuarterRound(work, 1, 5, 9, 13)
      chachaQuarterRound(work, 2, 6, 10, 14)
      chachaQuarterRound(work, 3, 7, 11, 15)
      chachaQuarterRound(work, 0, 5, 10, 15)
      chachaQuarterRound(work, 1, 6, 11, 12)
      chachaQuarterRound(work, 2, 7, 8, 13)
      chachaQuarterRound(work, 3, 4, 9, 14)
    }

    val stream = ByteArray(64)
    for (idx in 0 until 16) {
      writeUint32Le(stream, idx * 4, (work[idx] + baseState[idx]) and MASK32)
    }
    val start = blockIndex * 64
    val end = min(start + 64, data.size)
    for (idx in start until end) {
      output[idx] = (data[idx].toInt() xor stream[idx - start].toInt()).toByte()
    }
  }
  return output
}

internal fun buildQimeiSn(mainInput: ByteArray, timeWord: Long): String {
  val md5First = md5(mainInput)
  val key = ByteArray(4)
  writeUint32Le(key, 0, timeWord and MASK32)
  val chacha = qimeiChacha20Xor(key, SN_CONSTANT_LOW32, SN_CONSTANT_HIGH32, md5First)
  val template = byteArrayOf(
    0x28.toByte(),
    chacha[5],
    0x47.toByte(),
    0x2B.toByte(),
    md5First[4],
    0x2C.toByte(),
    0x4C.toByte(),
    0x4B.toByte(),
  )
  val md5Second = md5(SN_FIXED16 + template)
  val scratch = ByteArray(16)
  System.arraycopy(md5First, 0, scratch, 0, 4)
  scratch[4] = ((timeWord ushr 24) and 0xFFL).toByte()
  System.arraycopy(chacha, 1, scratch, 8, 4)
  writeUint32Le(scratch, 12, 0x12345678L)

  val tail = ByteArray(16) { idx ->
    (scratch[idx].toInt() xor template[idx and 7].toInt() xor md5Second[idx].toInt()).toByte()
  }

  val structure = ByteArrayOutputStream(34).apply {
    write(SN_PREFIX)
    write(md5First[4].toInt() and 0xFF)
    write(chacha[5].toInt() and 0xFF)
    write(uint32BeBytes(timeWord and MASK32))
    write(tail)
    write(SN_ZERO_TAIL)
  }.toByteArray()

  return structure.toLowerHex().uppercase(Locale.US)
}

internal fun encodeQimeiVarint(value: Long): ByteArray {
  if (value < 0) throw QimeiProtocolException("negative varint: $value")
  val out = ByteArrayOutputStream()
  var cursor = value
  while (cursor >= 0x80L) {
    out.write(((cursor and 0x7FL) or 0x80L).toInt())
    cursor = cursor ushr 7
  }
  out.write(cursor.toInt())
  return out.toByteArray()
}

internal fun readQimeiVarint(data: ByteArray, offset: Int): Pair<Long, Int> {
  var value = 0L
  var shift = 0
  var cursor = offset
  while (cursor < data.size && cursor - offset < 10) {
    val b = data[cursor++].toLong() and 0xFFL
    value = value or ((b and 0x7FL) shl shift)
    if ((b and 0x80L) == 0L) {
      return value to cursor
    }
    shift += 7
  }
  throw QimeiProtocolException("bad protobuf-like varint at offset $offset")
}

internal fun parseQimeiProtoMessage(data: ByteArray): List<QimeiProtoField> {
  val fields = ArrayList<QimeiProtoField>()
  var offset = 0
  while (offset < data.size) {
    val start = offset
    val (key, nextOffset) = readQimeiVarint(data, offset)
    offset = nextOffset
    val field = (key ushr 3).toInt()
    val wire = (key and 7L).toInt()
    if (field <= 0) {
      throw QimeiProtocolException("invalid field number $field at offset $start")
    }
    val value: Any = when (wire) {
      0 -> {
        val (v, end) = readQimeiVarint(data, offset)
        offset = end
        v
      }
      1 -> {
        val end = offset + 8
        if (end > data.size) throw QimeiProtocolException("truncated fixed64 field#$field")
        val slice = data.copyOfRange(offset, end)
        offset = end
        slice
      }
      2 -> {
        val (len, afterLen) = readQimeiVarint(data, offset)
        offset = afterLen
        val end = offset + len.toInt()
        if (len < 0 || end > data.size) throw QimeiProtocolException("truncated bytes field#$field")
        val slice = data.copyOfRange(offset, end)
        offset = end
        slice
      }
      5 -> {
        val end = offset + 4
        if (end > data.size) throw QimeiProtocolException("truncated fixed32 field#$field")
        val slice = data.copyOfRange(offset, end)
        offset = end
        slice
      }
      else -> throw QimeiProtocolException("unsupported wire type $wire at offset $start")
    }
    fields.add(QimeiProtoField(field = field, wire = wire, value = value))
  }
  return fields
}

internal fun serializeQimeiProtoMessage(fields: List<QimeiProtoField>): ByteArray {
  val out = ByteArrayOutputStream()
  for (item in fields) {
    if (item.field <= 0) throw QimeiProtocolException("invalid field number ${item.field}")
    out.write(encodeQimeiVarint(((item.field.toLong()) shl 3) or item.wire.toLong()))
    when (item.wire) {
      0 -> {
        val v = (item.value as? Number)?.toLong()
          ?: throw QimeiProtocolException("field#${item.field} wire=0 needs int/long")
        out.write(encodeQimeiVarint(v))
      }
      1 -> {
        val bytes = item.value as? ByteArray
        if (bytes == null || bytes.size != 8) {
          throw QimeiProtocolException("field#${item.field} wire=1 needs 8 bytes")
        }
        out.write(bytes)
      }
      2 -> {
        val bytes = item.value as? ByteArray
          ?: throw QimeiProtocolException("field#${item.field} wire=2 needs bytes")
        out.write(encodeQimeiVarint(bytes.size.toLong()))
        out.write(bytes)
      }
      5 -> {
        val bytes = item.value as? ByteArray
        if (bytes == null || bytes.size != 4) {
          throw QimeiProtocolException("field#${item.field} wire=5 needs 4 bytes")
        }
        out.write(bytes)
      }
      else -> throw QimeiProtocolException("field#${item.field} unsupported wire ${item.wire}")
    }
  }
  return out.toByteArray()
}

private fun qimeiFieldsByNumber(fields: List<QimeiProtoField>): Map<Int, QimeiProtoField> {
  val map = HashMap<Int, QimeiProtoField>(fields.size)
  for (item in fields) {
    if (map.containsKey(item.field)) {
      throw QimeiProtocolException("duplicate protobuf-like field#${item.field}")
    }
    map[item.field] = item
  }
  return map
}

private fun requireQimeiBytes(item: QimeiProtoField?, label: String): ByteArray {
  if (item == null || item.wire != 2 || item.value !is ByteArray) {
    throw QimeiProtocolException("$label must be a length-delimited bytes field")
  }
  return item.value
}

private fun requireQimeiLong(item: QimeiProtoField?, label: String): Long {
  if (item == null || item.wire != 0 || item.value !is Long) {
    throw QimeiProtocolException("$label must be a varint field")
  }
  return item.value
}

internal fun qimeiCustomIvSha256(data: ByteArray): ByteArray {
  val bitLength = data.size.toLong() * 8L
  val paddedBuilder = ByteArrayOutputStream(data.size + 72)
  paddedBuilder.write(data)
  paddedBuilder.write(0x80)
  var currentLength = data.size + 1
  while (currentLength % 64 != 56) {
    paddedBuilder.write(0)
    currentLength += 1
  }
  val bitLengthBytes = ByteArray(8)
  writeInt64Be(bitLengthBytes, 0, bitLength)
  paddedBuilder.write(bitLengthBytes)
  val padded = paddedBuilder.toByteArray()

  val state = CUSTOM_IV.copyOf()
  var offset = 0
  while (offset < padded.size) {
    val words = LongArray(64)
    for (idx in 0 until 16) {
      words[idx] = readUint32Be(padded, offset + idx * 4)
    }
    for (idx in 16 until 64) {
      val w15 = words[idx - 15]
      val w2 = words[idx - 2]
      val sigma0 = rotr32(w15, 7) xor rotr32(w15, 18) xor (w15 ushr 3)
      val sigma1 = rotr32(w2, 17) xor rotr32(w2, 19) xor (w2 ushr 10)
      words[idx] = (words[idx - 16] + sigma0 + words[idx - 7] + sigma1) and MASK32
    }
    var a = state[0]
    var b = state[1]
    var c = state[2]
    var d = state[3]
    var e = state[4]
    var f = state[5]
    var g = state[6]
    var h = state[7]

    for (idx in 0 until 64) {
      val sum1 = rotr32(e, 6) xor rotr32(e, 11) xor rotr32(e, 25)
      val choose = (e and f) xor ((e.inv() and MASK32) and g)
      val temp1 = (h + sum1 + choose + SHA256_K[idx] + words[idx]) and MASK32
      val sum0 = rotr32(a, 2) xor rotr32(a, 13) xor rotr32(a, 22)
      val majority = (a and b) xor (a and c) xor (b and c)
      val temp2 = (sum0 + majority) and MASK32
      h = g
      g = f
      f = e
      e = (d + temp1) and MASK32
      d = c
      c = b
      b = a
      a = (temp1 + temp2) and MASK32
    }

    state[0] = (state[0] + a) and MASK32
    state[1] = (state[1] + b) and MASK32
    state[2] = (state[2] + c) and MASK32
    state[3] = (state[3] + d) and MASK32
    state[4] = (state[4] + e) and MASK32
    state[5] = (state[5] + f) and MASK32
    state[6] = (state[6] + g) and MASK32
    state[7] = (state[7] + h) and MASK32
    offset += 64
  }

  val output = ByteArray(32)
  for (idx in 0 until 8) {
    writeUint32Be(output, idx * 4, state[idx])
  }
  return output
}

private fun qimeiAsymmetricSplit(material: ByteArray): Pair<ByteArray, ByteArray> {
  val totalLength = material.size + FIELD57_CONST20.size
  val left = ByteArray((totalLength + 1) / 2)
  val right = ByteArray(totalLength / 2)
  for (idx in 0 until totalLength) {
    if ((idx and 1) == 0) {
      left[idx / 2] = if (idx < FIELD57_CONST20.size) {
        FIELD57_CONST20[idx]
      } else {
        material[idx - FIELD57_CONST20.size]
      }
    } else {
      right[idx / 2] = if (idx < material.size) {
        material[idx]
      } else {
        FIELD57_CONST20[idx - material.size]
      }
    }
  }
  return left to right
}

internal fun buildQimeiField7Token(
  field5: String,
  profile: QmDeviceProfile,
  state: QimeiPayloadState,
): String {
  val material = (
    "$field5${state.cacheQ16}${state.cacheQ36}${profile.osVersion}${profile.model}" +
      "${profile.platformDeviceId}${profile.sdkVersion}${profile.appVersion}"
    ).toByteArray(Charsets.UTF_8)
  val (left, right) = qimeiAsymmetricSplit(material)
  val first = qimeiCustomIvSha256(left)
  val second = qimeiCustomIvSha256(right)
  val selected = ByteArray(first.size) { idx ->
    second[first[idx].toInt() and 0x1F]
  }
  return selected.toLowerHex().uppercase(Locale.US)
}

internal fun buildQimeiDataLocalField5(
  profile: QmDeviceProfile,
  snapshot: Map<String, Any?>? = null,
  timestampSeconds: Long? = null,
): String {
  val effective = snapshot ?: generateQmDataLocalSnapshot(
    profile,
    currentTimeMs = timestampSeconds?.times(1000L) ?: System.currentTimeMillis(),
  )
  val rawRecords = effective["records"] as? List<*>
  if (rawRecords == null || rawRecords.size != 122 || rawRecords.any { it !is String }) {
    throw QimeiProtocolException("data_local snapshot records must be 122 strings")
  }
  val records = rawRecords.map { it as String }
  val pairs = ArrayList<String>(DATA_LOCAL_LONG_SELECTOR.size + 1)
  for (idx in DATA_LOCAL_LONG_SELECTOR.indices) {
    val keyIndex = if (idx < 9) idx + 1 else idx + 2
    pairs.add("k$keyIndex:${records[DATA_LOCAL_LONG_SELECTOR[idx]]}")
  }
  pairs.add("k10:1")
  return pairs.joinToString(";")
}

internal fun buildQimeiField18Capsule(
  profile: QmDeviceProfile,
  timestampSeconds: Long? = null,
): String {
  val data = linkedMapOf<String, Any?>(
    "0" to (timestampSeconds ?: (System.currentTimeMillis() / 1000L)),
    "2" to profile.suspiciousModules,
    "10" to profile.virtioBitmask,
    "11" to profile.riskBitmask,
    "16" to profile.sourceDirStatus,
    "17" to profile.signingBlockStatus,
    "21" to 2,
    "22" to profile.abi,
    "23" to profile.artMethodEntries,
    "25" to if (profile.mountinfoZygisk) 1 else 0,
  )
  if (profile.networkBitmask != null) {
    data["19"] = profile.networkBitmask
  }
  val hooks = linkedMapOf<String, String>()
  if (profile.instrumentationClass.isNotEmpty()) {
    hooks["1"] = profile.instrumentationClass
  }
  if (profile.callbackClass.isNotEmpty()) {
    hooks["2"] = profile.callbackClass
  }
  if (hooks.isNotEmpty()) {
    data["24"] = hooks
  }
  val json = encodePythonJson(data, asciiOnly = false, sortKeys = false).replace("/", "\\/")
  return qimeiAesEncryptCbc(json.toByteArray(Charsets.UTF_8), FIELD18_KEY, FIELD18_IV)
    .toByteString()
    .base64()
}

internal fun buildQimeiRegisterPayload(
  profile: QmDeviceProfile = QmDeviceProfile(),
  state: QimeiPayloadState = QimeiPayloadState(),
  random: SecureRandom = SecureRandom(),
): ByteArray {
  val headToken = state.headDeviceToken ?: randomBytes(random, 8).toLowerHex().uppercase(Locale.US)
  if (headToken.toByteArray(Charsets.UTF_8).size != 16) {
    throw QimeiProtocolException("REGISTER head field#2 token must be exactly 16 UTF-8 bytes")
  }
  val head = serializeQimeiProtoMessage(
    listOf(
      QimeiProtoField(1, 0, 1L),
      QimeiProtoField(2, 2, headToken.toByteArray(Charsets.UTF_8)),
      QimeiProtoField(3, 0, 0L),
      QimeiProtoField(4, 2, profile.platformDeviceId.toByteArray(Charsets.UTF_8)),
      QimeiProtoField(5, 2, profile.sdkVersion.toByteArray(Charsets.UTF_8)),
      QimeiProtoField(6, 2, profile.appVersion.toByteArray(Charsets.UTF_8)),
      QimeiProtoField(7, 2, profile.osVersion.toByteArray(Charsets.UTF_8)),
      QimeiProtoField(8, 2, profile.model.toByteArray(Charsets.UTF_8)),
      QimeiProtoField(9, 2, state.cacheQ36.toByteArray(Charsets.UTF_8)),
      QimeiProtoField(10, 2, state.cacheQ16.toByteArray(Charsets.UTF_8)),
      QimeiProtoField(11, 2, profile.processName.toByteArray(Charsets.UTF_8)),
      QimeiProtoField(12, 2, profile.networkType.toByteArray(Charsets.UTF_8)),
      QimeiProtoField(13, 0, state.registerCounter.toLong()),
    )
  )
  val field5 = state.dataLocalField5 ?: buildQimeiDataLocalField5(
    profile,
    snapshot = state.dataLocalSnapshot,
    timestampSeconds = state.dataLocalTimestampSeconds,
  )
  val bodyFields = mutableListOf(
    QimeiProtoField(5, 2, field5.toByteArray(Charsets.UTF_8)),
    QimeiProtoField(7, 2, buildQimeiField7Token(field5, profile, state).toByteArray(Charsets.US_ASCII)),
  )
  if (state.preauditEnabled) {
    bodyFields.add(
      QimeiProtoField(
        18,
        2,
        buildQimeiField18Capsule(profile, timestampSeconds = state.preauditTimestampSeconds)
          .toByteArray(Charsets.US_ASCII),
      )
    )
  }
  return serializeQimeiProtoMessage(
    listOf(
      QimeiProtoField(1, 2, head),
      QimeiProtoField(2, 2, serializeQimeiProtoMessage(bodyFields)),
    )
  )
}

internal fun buildGetQimei36Request(
  packedPayload: ByteArray,
  userAgent: String = DEFAULT_QIMEI_USER_AGENT,
  nowMs: Long = System.currentTimeMillis(),
  random: SecureRandom = SecureRandom(),
): QimeiRequestArtifacts {
  val outer = qimeiFieldsByNumber(parseQimeiProtoMessage(packedPayload))
  val head = qimeiFieldsByNumber(
    parseQimeiProtoMessage(requireQimeiBytes(outer[1], "packed outer field#1"))
  )
  if (requireQimeiLong(head[1], "packed inner field#1") != 1L) {
    throw QimeiProtocolException("REGISTER 载荷中的命令不正确")
  }
  val key = randomBytes(random, 16)
  val iv = randomBytes(random, 16)
  validateAesParameters(key, iv)

  val packedCipher = qimeiAesEncryptCbc(packedPayload, PACKED_KEY, PACKED_IV)
  val pmsPlain = PMS_HEADER + packedCipher
  val pmsCipher = qimeiAesEncryptCbc(pmsPlain, key, iv)
  val pms = pmsCipher.toByteString().base64()
  val tm = nowMs.toString()
  val nonce = randomBytes(random, 8).toLowerHex().uppercase(Locale.US)
  val ky = qimeiRsaEncryptPkcs1(key + iv).toByteString().base64()
  val snInput = "1$ky$pms$tm$nonce".toByteArray(Charsets.US_ASCII)
  val timeWord = nowMs and MASK32
  val sn = buildQimeiSn(snInput, timeWord)

  val reqData = linkedMapOf(
    "cpt" to "1",
    "ky" to ky,
    "pms" to pms,
    "tm" to tm,
    "nn" to nonce,
    "sn" to sn,
    "ext" to "",
  )
  val timestamp = nowMs / 1000L
  val sign = md5("$QIMEI_APP_ID$QIMEI_SIGN_SECRET$timestamp".toByteArray(Charsets.UTF_8)).toLowerHex()

  val headers = linkedMapOf(
    "Content-Type" to "application/json",
    "appid" to QIMEI_APP_ID,
    "timestamp" to timestamp.toString(),
    "sign" to sign,
    "service" to QIMEI_SERVICE,
    "method" to QIMEI_METHOD,
    "user-agent" to userAgent,
  )
  val requestBody = linkedMapOf<String, Any?>(
    "app" to 0,
    "os" to 1,
    "reqData" to encodePythonJson(reqData, asciiOnly = false, sortKeys = false),
  )

  return QimeiRequestArtifacts(
    headers = headers,
    requestBodyJson = encodePythonJson(requestBody, asciiOnly = false, sortKeys = false),
    requestKey = key,
    requestIv = iv,
  )
}

internal fun validateQimeiIdentity(qimei16: String, qimei36: String): QimeiResult {
  if ((qimei16.length != 16 && qimei16.length != 36) || !isAsciiAlphanumeric(qimei16)) {
    throw QimeiProtocolException("QIMEI16 必须是 16 或 36 位 ASCII 字母数字")
  }
  if (qimei36.length != 36 || !isAsciiAlphanumeric(qimei36)) {
    throw QimeiProtocolException("QIMEI36 必须是 36 位 ASCII 字母数字")
  }
  return QimeiResult(qimei16 = qimei16, qimei36 = qimei36)
}

internal fun parseQimeiResponse(
  response: JSONObject,
  requestKey: ByteArray,
  requestIv: ByteArray,
): QimeiResult {
  if (response.optInt("code", -1) != 0) {
    throw QimeiProtocolException("QIMEI TRPC 外层错误: code=${response.opt("code")}")
  }
  val rawInner = response.opt("data")
  val inner: JSONObject = when (rawInner) {
    is String -> try {
      JSONObject(rawInner)
    } catch (_: Exception) {
      throw QimeiProtocolException("QIMEI 内层 data 不是有效 JSON")
    }
    is JSONObject -> rawInner
    else -> throw QimeiProtocolException("QIMEI 响应缺少内层 data")
  }
  if (inner.optInt("code", -1) != 0) {
    throw QimeiProtocolException("QIMEI 业务错误: code=${inner.opt("code")}")
  }
  val encoded = inner.optString("data", "")
  if (encoded.isEmpty()) {
    throw QimeiProtocolException("QIMEI 响应缺少加密 data")
  }
  val plaintext = qimeiAesDecryptCbc(decodeStrictBase64(encoded), requestKey, requestIv)
  val fields = qimeiFieldsByNumber(parseQimeiProtoMessage(plaintext))
  val q16Bytes = requireQimeiBytes(fields[1], "QIMEI response field#1")
  val q36Bytes = requireQimeiBytes(fields[2], "QIMEI response field#2")
  val q16 = String(q16Bytes, Charsets.US_ASCII)
  val q36 = String(q36Bytes, Charsets.US_ASCII)
  return validateQimeiIdentity(q16, q36)
}

internal fun nativeQimeiHeadToken(timestampSeconds: Long): String {
  val bytes = ByteArray(8)
  writeUint32Le(bytes, 0, 0x12417050L)
  writeUint32Le(bytes, 4, timestampSeconds and MASK32)
  return bytes.toLowerHex().uppercase(Locale.US)
}

private fun validateAesParameters(key: ByteArray, iv: ByteArray) {
  if (key.size != 16 || iv.size != 16) {
    throw QimeiProtocolException("AES-128-CBC 的 key 和 IV 必须都是 16 字节")
  }
}

private fun decodeStrictBase64(value: String): ByteArray {
  if (value.isEmpty() || WHITESPACE_REGEX.containsMatchIn(value) || !BASE64_CHARS_REGEX.matches(value)) {
    throw QimeiProtocolException("QIMEI 响应 data 不是有效 Base64")
  }
  val decoded = value.decodeBase64()?.toByteArray()
    ?: throw QimeiProtocolException("QIMEI 响应 data 不是有效 Base64")
  if (decoded.toByteString().base64().replace("=", "") != value.replace("=", "")) {
    throw QimeiProtocolException("QIMEI 响应 data 不是有效 Base64")
  }
  return decoded
}

private fun readWordsLe(bytes: ByteArray): LongArray = LongArray(bytes.size / 4) { idx ->
  readUint32Le(bytes, idx * 4)
}

private fun readUint32Le(bytes: ByteArray, offset: Int): Long =
  ((bytes[offset].toLong() and 0xFFL) or
    ((bytes[offset + 1].toLong() and 0xFFL) shl 8) or
    ((bytes[offset + 2].toLong() and 0xFFL) shl 16) or
    ((bytes[offset + 3].toLong() and 0xFFL) shl 24)) and MASK32

private fun writeUint32Le(bytes: ByteArray, offset: Int, value: Long) {
  val v = value and MASK32
  bytes[offset] = (v and 0xFFL).toByte()
  bytes[offset + 1] = ((v ushr 8) and 0xFFL).toByte()
  bytes[offset + 2] = ((v ushr 16) and 0xFFL).toByte()
  bytes[offset + 3] = ((v ushr 24) and 0xFFL).toByte()
}

private fun uint32BeBytes(value: Long): ByteArray = ByteArray(4).also { writeUint32Be(it, 0, value) }

private fun md5(data: ByteArray): ByteArray = MessageDigest.getInstance("MD5").digest(data)

private fun randomBytes(random: SecureRandom, count: Int): ByteArray =
  ByteArray(count).also { random.nextBytes(it) }

private fun isAsciiAlphanumeric(value: String): Boolean {
  if (value.isEmpty()) return false
  for (ch in value) {
    if (ch !in '0'..'9' && ch !in 'A'..'Z' && ch !in 'a'..'z') return false
  }
  return true
}
