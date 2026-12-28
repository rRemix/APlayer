package remix.myplayer.ui.screen.setting.logic.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import remix.myplayer.R
import remix.myplayer.data.prefs.PrefKeys
import remix.myplayer.data.prefs.observe
import remix.myplayer.ui.nav.MessageNotifier
import remix.myplayer.ui.screen.setting.NormalPreference
import remix.myplayer.viewmodel.libraryViewModel
import remix.myplayer.viewmodel.settingViewModel

@Composable
fun RestoreDeleteLogic() {
  val settingVM = settingViewModel
  val prefs = settingVM.settingPrefs
  val canRestore by remember(prefs) {
    prefs.observe(PrefKeys.Setting.BLACKLIST_SONG) { deleteIds.isNotEmpty() }
  }.collectAsStateWithLifecycle(initialValue = prefs.deleteIds.isNotEmpty())
  if (!canRestore) return

  val libraryVM = libraryViewModel

  NormalPreference(
    stringResource(R.string.restore_songs),
    stringResource(R.string.restore_songs_tip)
  ) {
    settingVM.setDeleteIds(emptySet())
    libraryVM.fetchMedia()
    MessageNotifier.show(R.string.alread_restore_songs)
  }
}
