package com.ziegler.kighelper.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import com.ziegler.kighelper.R
import com.ziegler.kighelper.utils.WindowConfig

@Composable
fun PermissionHandler() {
    val context = LocalContext.current

    val notificationHint = stringResource(R.string.permission_notification_hint)
    val overlayHint = stringResource(R.string.permission_overlay_hint)

    LaunchedEffect(Unit) {
        // Android 13+ needs explicit notification permission
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val hasNotificationPermission = ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED

            if (!hasNotificationPermission) {
                // 仅 toast 提示，不再弹 dialog
                Toast.makeText(
                    context,
                    notificationHint,
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        // Overlay permission: 仅 toast 提示，不再弹 dialog
        if (!WindowConfig.canDrawOverlays(context)) {
            Toast.makeText(
                context,
                overlayHint,
                Toast.LENGTH_SHORT
            ).show()
        }
    }
}
