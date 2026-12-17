package com.ziegler.kighelper.ui.screens.settings

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ziegler.kighelper.R
import com.ziegler.kighelper.data.AppSettings
import com.ziegler.kighelper.data.PlaybackDevice
import com.ziegler.kighelper.ui.SettingsViewModel

/** 播放设备、触感和返回动画设置。 */
@Composable
internal fun SettingsSystemSection(
    settings: AppSettings,
    playbackDevices: List<PlaybackDevice>,
    viewModel: SettingsViewModel,
    onTestDevice: (Int) -> Unit
) {
    SettingSection(
        title = stringResource(R.string.settings_system_section), icon = Icons.Filled.Tune
    ) {
        Text(
            stringResource(R.string.settings_playback_device),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(bottom = 8.dp)
        )
        PlaybackDeviceSelector(
            selectedDeviceId = settings.playbackDeviceId,
            devices = playbackDevices,
            onDeviceSelected = viewModel::updatePlaybackDevice,
            onTestDevice = onTestDevice
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            stringResource(R.string.settings_playback_device_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            stringResource(R.string.settings_features),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(bottom = 8.dp)
        )
        SettingSwitch(
            title = stringResource(R.string.settings_haptic_title),
            subtitle = stringResource(R.string.settings_haptic_desc),
            checked = settings.hapticFeedback,
            onCheckedChange = viewModel::updateHapticFeedback
        )
        Spacer(modifier = Modifier.height(8.dp))
        SettingSwitch(
            title = stringResource(R.string.settings_predictive_back_title),
            subtitle = stringResource(R.string.settings_predictive_back_desc),
            checked = settings.predictiveBackEnabled,
            onCheckedChange = viewModel::updatePredictiveBackEnabled
        )
        Spacer(modifier = Modifier.height(8.dp))
        SettingSwitch(
            title = stringResource(R.string.settings_bluetooth_lyrics_title),
            subtitle = stringResource(R.string.settings_bluetooth_lyrics_desc),
            checked = settings.bluetoothLyricsEnabled,
            onCheckedChange = viewModel::updateBluetoothLyricsEnabled
        )
        if (settings.bluetoothLyricsEnabled) {
            Spacer(modifier = Modifier.height(12.dp))
            BluetoothLyricsTimeoutSetting(
                timeoutSeconds = settings.bluetoothLyricsTimeoutSeconds,
                onTimeoutChange = viewModel::updateBluetoothLyricsTimeoutSeconds
            )
        }
    }
}
