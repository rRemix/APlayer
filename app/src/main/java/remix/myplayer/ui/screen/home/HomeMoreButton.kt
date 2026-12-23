package remix.myplayer.ui.screen.home

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import remix.myplayer.R
import remix.myplayer.data.model.misc.Library
import remix.myplayer.data.prefs.LibrarySection
import remix.myplayer.data.prefs.SettingPrefs
import remix.myplayer.helper.SleepTimer
import remix.myplayer.ui.nav.LocalNavController
import remix.myplayer.ui.nav.RouteSearch
import remix.myplayer.ui.theme.LocalTheme
import remix.myplayer.viewmodel.settingViewModel
import remix.myplayer.viewmodel.timerViewModel

private fun Library.section(): LibrarySection? = when (tag) {
  Library.TAG_SONG -> LibrarySection.SONG
  Library.TAG_ALBUM -> LibrarySection.ALBUM
  Library.TAG_ARTIST -> LibrarySection.ARTIST
  Library.TAG_GENRE -> LibrarySection.GENRE
  Library.TAG_PLAYLIST -> LibrarySection.PLAYLIST
  else -> null
}

@Composable
private fun columnsLabel(count: Int): String =
  if (count == 1) stringResource(R.string.library_one_column)
  else stringResource(R.string.library_grid_columns, count)

/**
 * 主页右上角"更多"菜单：列数（二级菜单，原地切换）、定时、搜索
 */
@Composable
internal fun HomeMoreButton(library: Library?) {
  val theme = LocalTheme.current
  val settingVM = settingViewModel
  val settings by settingVM.settingsState.collectAsStateWithLifecycle()
  val timerVM = timerViewModel
  val nav = LocalNavController.current
  val timerRunning by SleepTimer.runningState.collectAsStateWithLifecycle()

  var expanded by remember { mutableStateOf(false) }
  var showColumns by remember { mutableStateOf(false) }
  val section = library?.section()

  fun dismiss() {
    expanded = false
    showColumns = false
  }

  IconButton(onClick = { expanded = true }) {
    Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.more))
  }

  DropdownMenu(
    expanded = expanded,
    containerColor = theme.dialogBackground,
    onDismissRequest = ::dismiss
  ) {
    if (showColumns && section != null) {
      val current = settings.library.columns.getValue(section)
//      DropdownMenuItem(
//        leadingIcon = {
//          Icon(
//            painter = painterResource(R.drawable.ic_arrow_back_white_24dp),
//            contentDescription = "Back",
//            tint = theme.textSecondary
//          )
//        },
//        text = { Text(stringResource(R.string.library_layout), color = theme.textSecondary) },
//        onClick = { showColumns = false }
//      )
//      HorizontalDivider()
      SettingPrefs.LIBRARY_COLUMNS.forEach { count ->
        val select = {
          settingVM.setLibraryColumns(section, count)
          dismiss()
        }
        DropdownMenuItem(
          text = { Text(columnsLabel(count), color = theme.textPrimary) },
          trailingIcon = {
            RadioButton(
              colors = RadioButtonDefaults.colors(selectedColor = theme.primary),
              selected = current == count,
              onClick = select
            )
          },
          onClick = select
        )
      }
    } else {
      if (section != null) {
        DropdownMenuItem(
//          leadingIcon = {
//            Icon(
//              painter = painterResource(R.drawable.ic_apps_white_24dp),
//              contentDescription = null,
//              tint = theme.textPrimary
//            )
//          },
          text = { Text(stringResource(R.string.library_layout), color = theme.textPrimary) },
          trailingIcon = {
            Icon(
              Icons.AutoMirrored.Filled.KeyboardArrowRight,
              contentDescription = null,
              tint = theme.textSecondary
            )
          },
          onClick = { showColumns = true }
        )
      }
      DropdownMenuItem(
//        leadingIcon = {
//          Icon(
//            painter = painterResource(
//              if (timerRunning) R.drawable.ic_timer_on_24dp else R.drawable.ic_timer_white_24dp
//            ),
//            contentDescription = null,
//            tint = if (timerRunning) theme.secondary else theme.textPrimary
//          )
//        },
        text = { Text(stringResource(R.string.timer_close), color = theme.textPrimary) },
        onClick = {
          dismiss()
          timerVM.showTimerDialog()
        }
      )
      DropdownMenuItem(
//        leadingIcon = {
//          Icon(
//            painter = painterResource(R.drawable.ic_search_white_24dp),
//            contentDescription = null,
//            tint = theme.textPrimary
//          )
//        },
        text = { Text(stringResource(R.string.search), color = theme.textPrimary) },
        onClick = {
          dismiss()
          nav.navigate(RouteSearch)
        }
      )
    }
  }
}
