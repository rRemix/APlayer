package remix.myplayer.request.netease

import android.app.Application
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.ByteString.Companion.decodeHex
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import remix.myplayer.lyric.decrypt.NetEaseEapiCrypt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = Application::class)
class NetEaseClientTest {
  private val context: Application = RuntimeEnvironment.getApplication()

  private fun decryptParams(request: Request): JSONObject {
    val buffer = Buffer()
    requireNotNull(request.body).writeTo(buffer)
    val hex = buffer.readUtf8().removePrefix("params=")
    val plain = NetEaseEapiCrypt.eapiResponseDecrypt(hex.decodeHex().toByteArray())
    val json = plain.split("-36cd479b6b5-")[1]
    return JSONObject(json)
  }

  private fun jsonResponse(
    request: Request,
    body: String,
    cookies: List<String> = emptyList()
  ): Response = Response.Builder()
    .request(request)
    .protocol(Protocol.HTTP_1_1)
    .code(200)
    .message("OK")
    .apply { cookies.forEach { addHeader("Set-Cookie", it) } }
    .body(body.toResponseBody("application/json".toMediaType()))
    .build()

  @Test
  fun firstRequestInitializesSessionAndPopulatesSearchHeader() {
    val paths = mutableListOf<String>()
    var loginDeviceId = ""
    var searchCookieHeader = ""
    var searchParamsHeader = JSONObject()

    val http = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
      val req = chain.request()
      val path = req.url.encodedPath
      paths += path
      when (path) {
        "/eapi/register/anonimous" -> {
          loginDeviceId = JSONObject(decryptParams(req).getString("header")).optString("deviceId")
          jsonResponse(
            req,
            """{"code":200,"userId":123}""",
            listOf("MUSIC_A=test_token; Path=/", "__csrf=csrf1; Path=/")
          )
        }

        "/eapi/search/song/list/page" -> {
          searchCookieHeader = req.header("Cookie").orEmpty()
          searchParamsHeader = JSONObject(decryptParams(req).getString("header"))
          jsonResponse(req, """{"code":200,"data":{"resources":[]}}""")
        }

        else -> error("Unexpected path: $path")
      }
    }).build()

    val result = NetEaseClient(context, http).searchSongList("臧天朔 - 朋友")
    assertTrue(result.isEmpty())
    assertEquals(listOf("/eapi/register/anonimous", "/eapi/search/song/list/page"), paths)
    assertFalse(loginDeviceId.isEmpty())
    assertTrue(searchCookieHeader.contains("MUSIC_A=test_token"))
    assertEquals(loginDeviceId, searchParamsHeader.optString("deviceId"))
    assertEquals("pc", searchParamsHeader.optString("os"))
  }

  @Test
  fun failedAnonymousLoginIsNotCachedAndRetriesWithFreshDeviceId() {
    val loginDeviceIds = mutableListOf<String>()
    val http = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
      val req = chain.request()
      when (req.url.encodedPath) {
        "/eapi/register/anonimous" -> {
          loginDeviceIds += JSONObject(decryptParams(req).getString("header")).optString("deviceId")
          if (loginDeviceIds.size == 1) {
            jsonResponse(req, """{"code":400}""")
          } else {
            jsonResponse(
              req,
              """{"code":200,"userId":456}""",
              listOf("MUSIC_A=recovered_token; Path=/")
            )
          }
        }

        "/eapi/search/song/list/page" -> jsonResponse(req, """{"code":200,"data":{"resources":[]}}""")
        else -> error("Unexpected path: ${req.url.encodedPath}")
      }
    }).build()

    val client = NetEaseClient(context, http)
    val failure = runCatching { client.searchSongList("朋友") }.exceptionOrNull()
    assertTrue(failure is IllegalStateException)
    assertEquals(1, loginDeviceIds.size)

    val recovered = client.searchSongList("朋友")
    assertTrue(recovered.isEmpty())
    assertEquals(2, loginDeviceIds.size)
    assertNotEquals(loginDeviceIds[0], loginDeviceIds[1])
  }

  @Test
  fun apiCode400RefreshesSessionAndRetriesOnce() {
    val loginDeviceIds = mutableListOf<String>()
    var searchAttempt = 0
    var secondSearchCookie = ""
    var secondSearchDeviceId = ""

    val http = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
      val req = chain.request()
      when (req.url.encodedPath) {
        "/eapi/register/anonimous" -> {
          loginDeviceIds += JSONObject(decryptParams(req).getString("header")).optString("deviceId")
          jsonResponse(
            req,
            """{"code":200,"userId":1}""",
            listOf("MUSIC_A=token_${loginDeviceIds.size}; Path=/")
          )
        }

        "/eapi/search/song/list/page" -> {
          searchAttempt++
          if (searchAttempt == 1) {
            jsonResponse(req, """{"code":400,"message":"搜索结果空，请稍后重试"}""")
          } else {
            secondSearchCookie = req.header("Cookie").orEmpty()
            secondSearchDeviceId = JSONObject(decryptParams(req).getString("header")).optString("deviceId")
            jsonResponse(req, """{"code":200,"data":{"resources":[]}}""")
          }
        }

        else -> error("Unexpected path: ${req.url.encodedPath}")
      }
    }).build()

    val result = NetEaseClient(context, http).searchSongList("臧天朔 - 朋友")
    assertTrue(result.isEmpty())
    assertEquals(2, loginDeviceIds.size)
    assertEquals(2, searchAttempt)
    assertNotEquals(loginDeviceIds[0], loginDeviceIds[1])
    assertTrue(secondSearchCookie.contains("MUSIC_A=token_2"))
    assertEquals(loginDeviceIds[1], secondSearchDeviceId)
  }

  @Test
  fun apiCode405TriggersCooldownAndFailsFastWithoutHttp() {
    var searchAttempt = 0
    val http = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
      val req = chain.request()
      when (req.url.encodedPath) {
        "/eapi/register/anonimous" -> jsonResponse(
          req,
          """{"code":200,"userId":1}""",
          listOf("MUSIC_A=token_1; Path=/")
        )

        "/eapi/search/song/list/page" -> {
          searchAttempt++
          if (searchAttempt == 1) {
            jsonResponse(req, """{"code":405,"message":"操作频繁，请稍候再试"}""")
          } else {
            jsonResponse(req, """{"code":200,"data":{"resources":[]}}""")
          }
        }

        else -> error("Unexpected path: ${req.url.encodedPath}")
      }
    }).build()

    val client = NetEaseClient(context, http).apply { rateLimitCooldownMs = 50L }
    val first = runCatching { client.searchSongList("朋友") }.exceptionOrNull()
    assertTrue(first is NetEaseRateLimitException)
    assertEquals(1, searchAttempt)

    val duringCooldown = runCatching { client.searchSongList("朋友") }.exceptionOrNull()
    assertTrue(duringCooldown is NetEaseRateLimitException)
    assertEquals(1, searchAttempt)

    Thread.sleep(60L)
    val recovered = client.searchSongList("朋友")
    assertTrue(recovered.isEmpty())
    assertEquals(2, searchAttempt)
  }
}
