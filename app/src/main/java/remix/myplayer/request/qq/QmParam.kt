package remix.myplayer.request.qq

import okio.ByteString.Companion.toByteString
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
private val HK = byteArrayOf(57, 70, 70, 49, 54, 57, 68, 54, 52, 54, 65, 51)
private const val TEA_DELTA = 0x9E3779B9L
private const val MASK32 = 0xFFFFFFFFL

internal data class QmParamSignResult(
  val p1: String,
  val p2: String,
)

internal fun calcQmParamSign(
  body: ByteArray,
  headers: String,
  random: SecureRandom = SecureRandom(),
): QmParamSignResult {
  val nB = ByteArray(12) { ALPHABET[random.nextInt(ALPHABET.length)].code.toByte() }

  val base64BodyBytes = body.toByteString().base64().toByteArray(Charsets.US_ASCII)
  val reversedBase64Body = ByteArray(base64BodyBytes.size) { idx ->
    base64BodyBytes[base64BodyBytes.size - 1 - idx]
  }
  val mac = Mac.getInstance("HmacSHA1").apply {
    init(SecretKeySpec(HK, "HmacSHA1"))
  }
  val digest = mac.doFinal(reversedBase64Body)
  val p1 = (nB + digest).toByteString().base64()

  val keyInput = p1.substring(0, 8) + p1.substring(p1.length - 8)
  val keyBytes = keyInput.toByteArray(Charsets.US_ASCII)
  val k0 = readUint32Be(keyBytes, 0)
  val k1 = readUint32Be(keyBytes, 4)
  val k2 = readUint32Be(keyBytes, 8)
  val k3 = readUint32Be(keyBytes, 12)

  val v = headers.toByteArray(Charsets.UTF_8)
  val vl = v.size
  val fn = (((8 - (vl + 2)) % 8) + 8) % 8 + 2
  val tl = 1 + fn + vl + 7

  val buf = ByteArray(tl)
  buf[0] = ((random.nextInt(256) and 0xF8) or (fn - 2)).toByte()
  for (i in 1..fn) {
    buf[i] = random.nextInt(256).toByte()
  }
  System.arraycopy(v, 0, buf, fn, vl)

  val res = ByteArray(tl)
  var trY = 0L
  var trZ = 0L
  var toY = 0L
  var toZ = 0L

  var i = 0
  while (i < tl) {
    val py = readUint32Be(buf, i)
    val pz = readUint32Be(buf, i + 4)
    val oy = (py xor trY) and MASK32
    val oz = (pz xor trZ) and MASK32
    var y = oy
    var z = oz
    var s = 0L

    repeat(16) {
      s = (s + TEA_DELTA) and MASK32
      y = (y + (((z shl 4) + k0) xor (z + s) xor ((z ushr 5) + k1))) and MASK32
      z = (z + (((y shl 4) + k2) xor (y + s) xor ((y ushr 5) + k3))) and MASK32
    }

    trY = (y xor toY) and MASK32
    trZ = (z xor toZ) and MASK32
    writeUint32Be(res, i, trY)
    writeUint32Be(res, i + 4, trZ)
    toY = oy
    toZ = oz
    i += 8
  }

  return QmParamSignResult(p1 = p1, p2 = res.toByteString().base64())
}

internal class QmTea(
  key: ByteArray,
  private val random: SecureRandom = SecureRandom(),
) {
  private val keyCopy = key.copyOf()

  init {
    require(keyCopy.size == 16) { "QMTea key 必须为 16 字节，实际: ${keyCopy.size}" }
  }

  fun encrypt(plainText: ByteArray): ByteArray {
    val inputLen = plainText.size
    var padLen = (inputLen + 10) % 8
    if (padLen != 0) {
      padLen = 8 - padLen
    }

    val prePlain = ByteArray(8)
    val plain = ByteArray(8)
    val preCrypt = ByteArray(8)
    val output = ByteArrayOutputStream()

    var pos = 0
    var header = true

    plain[0] = ((random.nextInt(256) and 0xF8) or padLen).toByte()
    pos += 1

    repeat(padLen) {
      plain[pos] = random.nextInt(256).toByte()
      pos += 1
    }

    repeat(2) {
      plain[pos] = random.nextInt(256).toByte()
      pos += 1
      if (pos == 8) {
        encryptBlock(plain, prePlain, preCrypt, header, output)
        header = false
        pos = 0
      }
    }

    for (idx in 0 until inputLen) {
      plain[pos] = plainText[idx]
      pos += 1
      if (pos == 8) {
        encryptBlock(plain, prePlain, preCrypt, header, output)
        header = false
        pos = 0
      }
    }

    repeat(7) {
      plain[pos] = 0
      pos += 1
      if (pos == 8) {
        encryptBlock(plain, prePlain, preCrypt, header, output)
        header = false
        pos = 0
      }
    }

    return output.toByteArray()
  }

  private fun encryptBlock(
    plain: ByteArray,
    prePlain: ByteArray,
    preCrypt: ByteArray,
    header: Boolean,
    output: ByteArrayOutputStream,
  ) {
    for (i in 0 until 8) {
      plain[i] = (plain[i].toInt() xor (if (header) prePlain[i] else preCrypt[i]).toInt()).toByte()
    }
    val encryptedBlock = encipher(plain)
    for (i in 0 until 8) {
      val outByte = (encryptedBlock[i].toInt() xor prePlain[i].toInt()).toByte()
      output.write(outByte.toInt() and 0xFF)
      preCrypt[i] = outByte
      prePlain[i] = plain[i]
    }
  }

  private fun encipher(v: ByteArray): ByteArray {
    var y = readUint32Be(v, 0)
    var z = readUint32Be(v, 4)
    var sum = 0L
    val k0 = readUint32Be(keyCopy, 0)
    val k1 = readUint32Be(keyCopy, 4)
    val k2 = readUint32Be(keyCopy, 8)
    val k3 = readUint32Be(keyCopy, 12)

    repeat(16) {
      sum = (sum + TEA_DELTA) and MASK32
      val yMix = (((z shl 4) and MASK32) + k0) xor (z + sum) xor (((z ushr 5) and MASK32) + k1)
      y = (y + yMix) and MASK32
      val zMix = (((y shl 4) and MASK32) + k2) xor (y + sum) xor (((y ushr 5) and MASK32) + k3)
      z = (z + zMix) and MASK32
    }

    val out = ByteArray(8)
    writeUint32Be(out, 0, y)
    writeUint32Be(out, 4, z)
    return out
  }
}

internal class QmParamGenerator(
  profile: QmDeviceProfile,
  identity: QmDeviceIdentity,
  random: SecureRandom = SecureRandom(),
) {
  private val androidId = identity.androidId
  private val imei = profile.imei
  private val simSerial = profile.simSerial
  private val mcc = profile.mcc
  private val mnc = profile.mnc

  val did: String = if (imei.isEmpty()) "" else imei.toByteArray(Charsets.UTF_8).toByteString().base64()
  val openUdid: String = generateOpenUdid()
  val openUdid2: String = identity.openUdid2
  val aid: String = androidId
  val mValue: String = generateMValue(random)

  private fun generateOpenUdid(): String {
    val hAndroidId = qmJavaHashCode(androidId).toLong()
    val hImei = qmJavaHashCode(imei).toLong()
    val hSim = qmJavaHashCode(simSerial).toLong()

    val mostSigBits = hAndroidId
    val leastSigBits = (hImei shl 32) or (hSim and MASK32)
    val uuidBytes = ByteArray(16)
    writeInt64Be(uuidBytes, 0, mostSigBits)
    writeInt64Be(uuidBytes, 8, leastSigBits)
    return uuidBytes.toLowerHex()
  }

  private fun generateMValue(random: SecureRandom): String {
    val jsonText = encodePythonJson(
      linkedMapOf("did" to did, "mcc" to mcc, "mnc" to mnc),
      asciiOnly = false,
      sortKeys = false,
    )
    val jsonBytes = jsonText.toByteArray(Charsets.UTF_8)
    val rawKey = androidId.toByteArray(Charsets.UTF_8)
    val key = ByteArray(16) { idx -> if (idx < rawKey.size) rawKey[idx] else 0 }
    val encrypted = QmTea(key, random).encrypt(jsonBytes)
    return encrypted.toByteString().base64()
  }
}

internal fun readUint32Be(data: ByteArray, offset: Int): Long =
  (((data[offset].toLong() and 0xFFL) shl 24) or
    ((data[offset + 1].toLong() and 0xFFL) shl 16) or
    ((data[offset + 2].toLong() and 0xFFL) shl 8) or
    (data[offset + 3].toLong() and 0xFFL)) and MASK32

internal fun writeUint32Be(data: ByteArray, offset: Int, value: Long) {
  val v = value and MASK32
  data[offset] = ((v ushr 24) and 0xFFL).toByte()
  data[offset + 1] = ((v ushr 16) and 0xFFL).toByte()
  data[offset + 2] = ((v ushr 8) and 0xFFL).toByte()
  data[offset + 3] = (v and 0xFFL).toByte()
}
