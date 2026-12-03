package com.ziegler.kighelper.ui.screens.settings

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ziegler.kighelper.R
import com.ziegler.kighelper.data.AppSettings
import com.ziegler.kighelper.ui.SettingsViewModel
import com.ziegler.kighelper.utils.WindowConfig

/** 通知、锁屏和悬浮窗权限设置。 */
@Composable
internal fun SettingsPermissionSection(
    settings: AppSettings, viewModel: SettingsViewModel
) {
    val context = LocalContext.current
    val appName = stringResource(R.string.app_name)
    val overlayToastText = stringResource(R.string.settings_permission_overlay_toast, appName)
    val openSettingsFailedText = stringResource(
        R.string.settings_permission_open_settings_failed
    )
    SettingSection(
        title = stringResource(R.string.settings_permission_section), icon = Icons.Filled.Security
    ) {
        SettingSwitch(
            title = stringResource(R.string.settings_notification_title),
            subtitle = stringResource(R.string.settings_notification_desc),
            checked = settings.notificationEnabled,
            onCheckedChange = viewModel::updateNotificationEnabled
        )
        Spacer(modifier = Modifier.height(8.dp))
        SettingSwitch(
            title = stringResource(R.string.settings_lock_screen_title),
            subtitle = stringResource(R.string.settings_lock_screen_desc),
            checked = settings.lockScreenEnabled,
            onCheckedChange = viewModel::updateLockScreenEnabled
        )
        Spacer(modifier = Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.settings_lock_screen_permission),
                    style = MaterialTheme.typography.bodyLarge
                )
                Text(
                    if (WindowConfig.canDrawOverlays(context)) {
                        stringResource(R.string.common_granted)
                    } else {
                        stringResource(R.string.common_not_granted)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (WindowConfig.canDrawOverlays(context)) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.error
                    }
                )
            }
            TextButton(onClick = {
                try {
                    context.startActivity(WindowConfig.getOverlayPermissionIntent(context))
                    Toast.makeText(
                        context, overlayToastText, Toast.LENGTH_LONG
                    ).show()
                } catch (_: Exception) {
                    Toast.makeText(
                        context, openSettingsFailedText, Toast.LENGTH_SHORT
                    ).show()
                }
            }) {
                Text(
                    if (WindowConfig.canDrawOverlays(context)) {
                        stringResource(R.string.common_granted)
                    } else {
                        stringResource(R.string.onboarding_permission_open_settings)
                    }
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            stringResource(R.string.settings_permission_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
