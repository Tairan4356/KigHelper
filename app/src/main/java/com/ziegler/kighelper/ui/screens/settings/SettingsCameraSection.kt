package com.ziegler.kighelper.ui.screens.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ziegler.kighelper.R
import com.ziegler.kighelper.data.AppSettings
import com.ziegler.kighelper.data.camera.CameraAppInfo
import com.ziegler.kighelper.data.camera.CameraProvider
import com.ziegler.kighelper.ui.SettingsViewModel
import com.ziegler.kighelper.ui.components.ExpressiveOutlinedTextField

/**
 * 相机来源与拍照选项。
 *
 * 定位权限请求由外层页面处理，本组件只负责在开关变化时回调。
 */
@Composable
internal fun SettingsCameraSection(
    settings: AppSettings,
    cameraApps: List<CameraAppInfo>,
    viewModel: SettingsViewModel,
    onShowCameraPicker: () -> Unit,
    onWriteLocationChange: (Boolean) -> Unit
) {
    SettingSection(
        title = stringResource(R.string.settings_camera_section), icon = Icons.Filled.PhotoCamera
    ) {
        Text(
            stringResource(R.string.settings_camera_source),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(bottom = 8.dp)
        )
        SettingConnectedButtonGroup(
            options = listOf(
                stringResource(R.string.settings_camera_source_builtin),
                stringResource(R.string.settings_camera_source_system),
                stringResource(R.string.settings_camera_source_third_party)
            ), selectedIndex = settings.cameraProvider.ordinal, onSelected = { index ->
                val provider = CameraProvider.entries.getOrElse(index) {
                    CameraProvider.BUILT_IN
                }
                viewModel.updateCameraProvider(provider)
                if (provider == CameraProvider.THIRD_PARTY) {
                    onShowCameraPicker()
                }
            })

        if (settings.cameraProvider == CameraProvider.THIRD_PARTY) {
            Spacer(modifier = Modifier.height(12.dp))
            val selectedCamera = cameraApps.firstOrNull {
                it.packageName == settings.thirdPartyCameraPackage
            }
            val activityInvalid =
                settings.thirdPartyCameraActivity?.isNotBlank() == true && !viewModel.isCameraActivityAvailable(
                    settings.thirdPartyCameraPackage, settings.thirdPartyCameraActivity
                )
            Row(
                modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = selectedCamera?.label
                            ?: stringResource(R.string.settings_camera_none_selected),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (selectedCamera == null) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                    )
                    Text(
                        text = selectedCamera?.packageName
                            ?: stringResource(R.string.settings_camera_fallback_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TextButton(onClick = onShowCameraPicker) {
                    Text(stringResource(R.string.settings_camera_choose))
                }
            }
            if (settings.thirdPartyCameraPackage != null) {
                Spacer(modifier = Modifier.height(10.dp))
                ExpressiveOutlinedTextField(
                    value = settings.thirdPartyCameraActivity.orEmpty(),
                    onValueChange = { value ->
                        viewModel.updateThirdPartyCamera(
                            settings.thirdPartyCameraPackage,
                            value.ifBlank { null })
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.settings_camera_activity_label)) },
                    placeholder = { Text(stringResource(R.string.settings_camera_activity_placeholder)) },
                    lineLimits = TextFieldLineLimits.SingleLine,
                    isError = activityInvalid
                )
                if (activityInvalid) {
                    Text(
                        stringResource(R.string.settings_camera_activity_invalid),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        }

        if (settings.cameraProvider == CameraProvider.BUILT_IN) {
            Spacer(modifier = Modifier.height(16.dp))
            SettingSwitch(
                title = stringResource(R.string.settings_camera_grid_title),
                subtitle = stringResource(R.string.settings_camera_grid_desc),
                checked = settings.cameraGridEnabled,
                onCheckedChange = viewModel::updateCameraGridEnabled
            )
            Spacer(modifier = Modifier.height(8.dp))
            SettingSwitch(
                title = stringResource(R.string.settings_camera_live_photo_title),
                subtitle = stringResource(R.string.settings_camera_live_photo_desc),
                checked = settings.livePhotoEnabled,
                onCheckedChange = viewModel::updateLivePhotoEnabled
            )
            Spacer(modifier = Modifier.height(8.dp))
            SettingSwitch(
                title = stringResource(R.string.settings_camera_location_title),
                subtitle = stringResource(R.string.settings_camera_location_desc),
                checked = settings.writePhotoLocation,
                onCheckedChange = onWriteLocationChange
            )
            Spacer(modifier = Modifier.height(8.dp))
            SettingSwitch(
                title = stringResource(R.string.settings_camera_compat_title),
                subtitle = stringResource(R.string.settings_camera_compat_desc),
                checked = settings.cameraCompatibilityMode,
                onCheckedChange = viewModel::updateCameraCompatibilityMode
            )
        }
    }
}
