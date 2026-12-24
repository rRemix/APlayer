package remix.myplayer.baselineprofile

import android.Manifest
import android.os.Build
import android.os.SystemClock
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.junit.After
import org.junit.Before
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters

/**
 * Generate normal and Google release profiles on a Gradle-managed Pixel 6:
 * ```
 * ./gradlew :app:generateNormalReleaseBaselineProfile :app:generateGoogleReleaseBaselineProfile
 * ```
 * Append `-Pandroidx.baselineprofile.forceonlyconnecteddevices` to use connected devices
 * with their existing local songs. Use [StartupBenchmarks] on a physical device for timings.
 */
@RunWith(AndroidJUnit4::class)
@LargeTest
@FixMethodOrder(MethodSorters.NAME_ASCENDING) // Capture startup before playback persists a queue.
class BaselineProfileGenerator {

  @get:Rule
  val rule = BaselineProfileRule()

  private val media = ProfileMedia()
  private val targetAppId = checkNotNull(InstrumentationRegistry.getArguments().getString("targetAppId")) {
    "Missing targetAppId instrumentation argument"
  }

  @Before
  fun prepareMedia() {
    if (InstrumentationRegistry.getArguments().getString("seedProfileMedia").toBoolean() &&
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && Build.HARDWARE == "ranchu"
    ) {
      media.insertTracks()
    }
  }

  @After
  fun cleanUpMedia() = media.clear()

  @Test
  fun appStartup() {
    rule.collect(packageName = targetAppId, includeInStartupProfile = true) {
      launchToHome()
    }
  }

  @Test
  fun libraryAndPlayback() {
    rule.collect(packageName = targetAppId, includeInStartupProfile = false) {
      val firstTrack = launchToHome()
      if (firstTrack != null) {
        // Give network lookups time while browsing, without depending on their results.
        firstTrack.click()
        device.waitForIdle()
      }
      scrollSongScreen()
      openAlbumScreen()
      scrollAlbumScreen()
      openPlayingPanel(startPlayback = !media.seeded)
      playNextThenDelay()
      if (device.displayHeight > device.displayWidth) {
        swipeToPlayingLyric()
        if (media.seeded) {
          check(device.wait(Until.hasObject(By.text(LYRIC_MARKER)), DEFAULT_WAIT)) {
            "The embedded lyrics did not appear after switching tracks"
          }
        }
      }
      device.waitForIdle()
    }
  }

  private fun MacrobenchmarkScope.launchToHome(): UiObject2? {
    grantPermissions(targetAppId)
    pressHome()
    startActivityAndWait()
    waitForObject("BottomBar")
    waitForObject("PlayPause")
    device.waitForIdle()
    if (!media.seeded) return null

    // Wait for actual library content, not just the player controls.
    val first = By.text(profileTracks.first().title).hasAncestor(By.scrollable(true))
    return checkNotNull(device.wait(Until.findObject(first), DEFAULT_WAIT)) {
      "Missing first profile track in the song list"
    }
  }
}

private const val DEFAULT_WAIT = 5_000L
private const val SWIPE_STEPS = 20
private const val NEXT_TO_LYRIC_DELAY_MS = 1_000L

private fun MacrobenchmarkScope.scrollSongScreen() {
  val width = device.displayWidth / 2
  val startY = (device.displayHeight * 0.85f).toInt()
  val endY = (device.displayHeight * 0.15f).toInt()
  device.swipe(width, startY, width, endY, SWIPE_STEPS)
  device.waitForIdle()
}

private fun MacrobenchmarkScope.openPlayingPanel(startPlayback: Boolean) {
  if (startPlayback) {
    waitForObject("PlayPause").click()
    device.waitForIdle()
  }

  waitForObject("BottomBar").click()
  check(device.wait(Until.hasObject(By.desc("PlayingBack")), DEFAULT_WAIT)) {
    "Failed to open playing panel from BottomBar. Ensure the test device has at least one playable local song."
  }
  device.waitForIdle()
}

private fun MacrobenchmarkScope.playNextThenDelay() {
  waitForObject("PlayingNext").click()
  device.waitForIdle()
  SystemClock.sleep(NEXT_TO_LYRIC_DELAY_MS)
}

private fun MacrobenchmarkScope.openAlbumScreen() {
  val startX = (device.displayWidth * 0.8f).toInt()
  val endX = (device.displayWidth * 0.2f).toInt()
  val y = device.displayHeight / 2
  device.swipe(startX, y, endX, y, SWIPE_STEPS)
  device.waitForIdle()
}

private fun MacrobenchmarkScope.scrollAlbumScreen() {
  val width = device.displayWidth / 2
  val startY = (device.displayHeight * 0.85f).toInt()
  val endY = (device.displayHeight * 0.15f).toInt()
  device.swipe(width, startY, width, endY, SWIPE_STEPS)
  device.waitForIdle()
}

private fun MacrobenchmarkScope.swipeToPlayingLyric() {
  val startX = (device.displayWidth * 0.8f).toInt()
  val endX = (device.displayWidth * 0.2f).toInt()
  val y = device.displayHeight / 2
  device.swipe(startX, y, endX, y, SWIPE_STEPS)
  device.waitForIdle()
}

private fun MacrobenchmarkScope.grantPermissions(packageName: String) {
  val permissions = when {
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
      listOf(
        Manifest.permission.READ_MEDIA_AUDIO to true,
        Manifest.permission.POST_NOTIFICATIONS to true,
      )
    }

    Build.VERSION.SDK_INT <= Build.VERSION_CODES.Q -> {
      listOf(
        Manifest.permission.READ_EXTERNAL_STORAGE to true,
        Manifest.permission.WRITE_EXTERNAL_STORAGE to false,
      )
    }

    else -> {
      listOf(Manifest.permission.READ_EXTERNAL_STORAGE to true)
    }
  }

  permissions.forEach { (permission, required) ->
    val output = device.executeShellCommand("pm grant $packageName $permission").trim()
    check(!required || output.isEmpty()) {
      "Failed to grant required permission $permission for $packageName. shell output: $output"
    }
  }
}

private fun MacrobenchmarkScope.waitForObject(
  contentDescription: String,
  timeoutMs: Long = DEFAULT_WAIT
): UiObject2 {
  return device.wait(Until.findObject(By.desc(contentDescription)), timeoutMs)
    ?: throw AssertionError("Timed out waiting for object with contentDescription=$contentDescription")
}
