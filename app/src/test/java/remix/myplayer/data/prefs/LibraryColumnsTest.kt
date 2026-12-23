package remix.myplayer.data.prefs

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = Application::class)
class LibraryColumnsTest {
  private val context: Application = RuntimeEnvironment.getApplication()
  private val prefs = SettingPrefs(context).apply { clear() }

  @Test fun defaultsAndLegacyModesKeepTheirLayout() {
    assertEquals(1, prefs.getLibraryColumns(LibrarySection.SONG))
    LibrarySection.entries.filterNot { it == LibrarySection.SONG }.forEach { section ->
      assertEquals(2, prefs.getLibraryColumns(section))
    }

    prefs.sp.edit()
      .putInt("mode_for_album", 0)
      .putInt("mode_for_artist", 1)
      .putInt("mode_for_genre", 0)
      .putInt("mode_for_playlist", 1)
      .apply()
    assertEquals(1, prefs.getLibraryColumns(LibrarySection.ALBUM))
    assertEquals(2, prefs.getLibraryColumns(LibrarySection.ARTIST))
    assertEquals(1, prefs.getLibraryColumns(LibrarySection.GENRE))
    assertEquals(2, prefs.getLibraryColumns(LibrarySection.PLAYLIST))
  }

  @Test fun eachSectionRemembersEveryColumnCountIndependently() {
    val expected = LibrarySection.entries.associateWith { it.defaultColumns }.toMutableMap()
    for (section in LibrarySection.entries) {
      for (count in 1..4) {
        prefs.setLibraryColumns(section, count)
        expected[section] = count
        val restored = SettingPrefs(context)
        assertEquals(expected, LibrarySection.entries.associateWith(restored::getLibraryColumns))
      }
    }
  }

  @Test fun invalidSettingsStayWithinSupportedRange() {
    prefs.sp.edit().putInt("mode_for_album", Int.MAX_VALUE).apply()
    assertEquals(4, prefs.getLibraryColumns(LibrarySection.ALBUM))
    prefs.setLibraryColumns(LibrarySection.SONG, 0)
    assertEquals(1, prefs.getLibraryColumns(LibrarySection.SONG))
    prefs.setLibraryColumns(LibrarySection.SONG, 5)
    assertEquals(4, prefs.getLibraryColumns(LibrarySection.SONG))
  }
}
