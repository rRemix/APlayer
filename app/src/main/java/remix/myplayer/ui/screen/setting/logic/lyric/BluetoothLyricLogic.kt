package remix.myplayer.ui.screen.setting.logic.lyric

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import remix.myplayer.R
import remix.myplayer.ui.screen.setting.SwitchPreference
import remix.myplayer.viewmodel.settingViewModel

@Composable
fun BluetoothLyricLogic() {
  val settingVM = settingViewModel
  val settingState by settingVM.settingsState.collectAsStateWithLifecycle()

  SwitchPreference(
    stringResource(R.string.bluetooth_lyric_title),
    stringResource(R.string.bluetooth_lyric_tip),
    settingState.lyric.bluetoothLyricEnabled
  ) {
    settingVM.setBluetoothLyricEnabled(it)
  }
}
