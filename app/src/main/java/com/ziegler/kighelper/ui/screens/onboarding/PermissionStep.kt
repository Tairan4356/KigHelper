package com.ziegler.kighelper.ui.screens.onboarding

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ziegler.kighelper.R
import com.ziegler.kighelper.utils.WindowConfig

@Composable
fun PermissionStep(
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val lifecycleOwner = LocalLifecycleOwner.current
    val appName = stringResource(R.string.app_name)
    val notificationDeniedText = stringResource(
        R.string.onboarding_permission_notification_denied
    )
    val overlayToastText = stringResource(
        R.string.onboarding_permission_overlay_toast, appName
    )
    val openSettingsFailedText = stringResource(
        R.string.onboarding_permission_open_settings_failed
    )

    var notificationGranted by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(
                    context, Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
            } else true
        )
    }
    var overlayGranted by remember {
        mutableStateOf(WindowConfig.canDrawOverlays(context))
    }
    var lockScreenTested by remember { mutableStateOf(false) }
    var lockScreenWorking by remember { mutableStateOf(false) }
    var showLockScreenDialog by remember { mutableStateOf(false) }
    var showDynamicIslandDialog by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                overlayGranted = WindowConfig.canDrawOverlays(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        notificationGranted = isGranted
        if (isGranted && isDynamicIslandSupported()) {
            showDynamicIslandDialog = true
        } else if (!isGranted) {
            Toast.makeText(
                context, notificationDeniedText, Toast.LENGTH_SHORT
            ).show()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Top
    ) {
        Icon(
            imageVector = Icons.Filled.Security,
            contentDescription = null,
            modifier = Modifier.size(64.dp),
            tint = MaterialTheme.colorScheme.primary
        )

        Spacer(modifier = Modifier.height(24.dp))

        Text(
            text = stringResource(R.string.onboarding_permission_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = stringResource(R.string.onboarding_permission_subtitle),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(32.dp))

        Card(
            modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant
            )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.onboarding_permission_notification_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = stringResource(R.string.onboarding_permission_notification_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (notificationGranted) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = stringResource(R.string.onboarding_permission_granted),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                } else {
                    Button(
                        onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }) {
                        Text(stringResource(R.string.onboarding_permission_grant))
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (notificationGranted && isDynamicIslandSupported()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = getDynamicIslandFeatureName(),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.onboarding_permission_dynamic_island_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    TextButton(
                        onClick = { showDynamicIslandDialog = true }) {
                        Text(stringResource(R.string.onboarding_permission_dynamic_island_action))
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Card(
            modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant
            )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.onboarding_permission_overlay_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = stringResource(R.string.onboarding_permission_overlay_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (overlayGranted) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = stringResource(R.string.onboarding_permission_granted),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                } else {
                    OutlinedButton(
                        onClick = {
                            try {
                                context.startActivity(
                                    WindowConfig.getOverlayPermissionIntent(
                                        context
                                    )
                                )
                                Toast.makeText(
                                    context, overlayToastText, Toast.LENGTH_LONG
                                ).show()
                            } catch (_: Exception) {
                                Toast.makeText(
                                    context, openSettingsFailedText, Toast.LENGTH_SHORT
                                ).show()
                            }
                        }) {
                        Text(stringResource(R.string.onboarding_permission_open_settings))
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (overlayGranted) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(),
                colors = CardDefaults.cardColors(
                    containerColor = if (lockScreenTested && !lockScreenWorking) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    }
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.onboarding_permission_lock_screen_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (lockScreenTested && !lockScreenWorking) {
                                    stringResource(R.string.onboarding_permission_lock_screen_error)
                                } else if (lockScreenTested) {
                                    stringResource(R.string.onboarding_permission_lock_screen_enabled)
                                } else {
                                    stringResource(R.string.onboarding_permission_lock_screen_desc)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (lockScreenTested && lockScreenWorking) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = stringResource(R.string.onboarding_permission_status_ok),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(24.dp)
                            )
                        } else if (lockScreenTested) {
                            Icon(
                                imageVector = Icons.Filled.Warning,
                                contentDescription = stringResource(R.string.onboarding_permission_status_error),
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    if (lockScreenTested && !lockScreenWorking) {
                        Text(
                            text = getLockScreenPermissionHint(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                    }

                    if (!lockScreenTested) {
                        Button(
                            onClick = {
                                activity?.setShowWhenLocked(true)
                                activity?.setTurnScreenOn(true)
                                showLockScreenDialog = true
                            }, modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Lock,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.size(8.dp))
                            Text(stringResource(R.string.onboarding_permission_enable_lock_screen))
                        }
                    } else if (lockScreenWorking) {
                        Text(
                            text = stringResource(R.string.onboarding_permission_lock_screen_working),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    lockScreenTested = false
                                    lockScreenWorking = false
                                }, modifier = Modifier.weight(1f)
                            ) {
                                Text(stringResource(R.string.common_retry))
                            }
                            Button(
                                onClick = {
                                    try {
                                        val intent = Intent(
                                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                            "package:${context.packageName}".toUri()
                                        )
                                        context.startActivity(intent)
                                    } catch (_: Exception) {
                                        Toast.makeText(
                                            context, openSettingsFailedText, Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }, modifier = Modifier.weight(1f)
                            ) {
                                Text(stringResource(R.string.onboarding_permission_open_settings))
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = stringResource(R.string.onboarding_permission_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }

    if (showLockScreenDialog) {
        AlertDialog(
            onDismissRequest = { showLockScreenDialog = false },
            title = { Text(stringResource(R.string.onboarding_permission_test_title)) },
            text = {
                Text(stringResource(R.string.onboarding_permission_test_body))
            },
            confirmButton = {
                TextButton(onClick = {
                    lockScreenTested = true
                    lockScreenWorking = true
                    showLockScreenDialog = false
                }) {
                    Text(stringResource(R.string.onboarding_permission_test_ok))
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    lockScreenTested = true
                    lockScreenWorking = false
                    showLockScreenDialog = false
                }) {
                    Text(stringResource(R.string.onboarding_permission_test_fail))
                }
            })
    }

    if (showDynamicIslandDialog) {
        AlertDialog(
            onDismissRequest = { showDynamicIslandDialog = false },
            title = { Text(stringResource(R.string.onboarding_permission_dynamic_island_title)) },
            text = {
                Text(getDynamicIslandHint())
            },
            confirmButton = {
                TextButton(onClick = { showDynamicIslandDialog = false }) {
                    Text(stringResource(R.string.common_close))
                }
            })
    }
}

private fun isDynamicIslandSupported(): Boolean {
    val manufacturer = Build.MANUFACTURER.lowercase()
    return when {
        manufacturer.contains("xiaomi") || manufacturer.contains("redmi") || manufacturer.contains("poco") -> true
        manufacturer.contains("oppo") || manufacturer.contains("realme") || manufacturer.contains("oneplus") -> true
        manufacturer.contains("vivo") || manufacturer.contains("iqoo") -> true
        manufacturer.contains("huawei") || manufacturer.contains("honor") -> true
        manufacturer.contains("samsung") || manufacturer.contains("galaxy") -> true
        else -> false
    }
}

@Composable
private fun getDynamicIslandFeatureName(): String {
    val manufacturer = Build.MANUFACTURER.lowercase()
    return when {
        manufacturer.contains("xiaomi") || manufacturer.contains("redmi") || manufacturer.contains("poco") -> stringResource(
            R.string.onboarding_dynamic_island_feature_xiaomi
        )

        manufacturer.contains("oppo") || manufacturer.contains("realme") || manufacturer.contains("oneplus") -> stringResource(
            R.string.onboarding_dynamic_island_feature_oppo
        )

        manufacturer.contains("vivo") || manufacturer.contains("iqoo") -> stringResource(
            R.string.onboarding_dynamic_island_feature_vivo
        )

        manufacturer.contains("huawei") || manufacturer.contains("honor") -> stringResource(
            R.string.onboarding_dynamic_island_feature_huawei
        )

        manufacturer.contains("samsung") || manufacturer.contains("galaxy") -> stringResource(
            R.string.onboarding_dynamic_island_feature_samsung
        )

        else -> stringResource(R.string.onboarding_dynamic_island_feature_generic)
    }
}

@Composable
private fun getDynamicIslandHint(): String {
    val manufacturer = Build.MANUFACTURER.lowercase()
    val appName = stringResource(R.string.app_name)
    return when {
        manufacturer.contains("xiaomi") || manufacturer.contains("redmi") || manufacturer.contains("poco") -> stringResource(
            R.string.onboarding_dynamic_island_hint_xiaomi, appName
        )

        manufacturer.contains("oppo") || manufacturer.contains("realme") || manufacturer.contains("oneplus") -> stringResource(
            R.string.onboarding_dynamic_island_hint_oppo, appName
        )

        manufacturer.contains("vivo") || manufacturer.contains("iqoo") -> stringResource(
            R.string.onboarding_dynamic_island_hint_vivo, appName
        )

        manufacturer.contains("huawei") || manufacturer.contains("honor") -> stringResource(
            R.string.onboarding_dynamic_island_hint_huawei, appName
        )

        manufacturer.contains("samsung") || manufacturer.contains("galaxy") -> stringResource(
            R.string.onboarding_dynamic_island_hint_samsung, appName
        )

        else -> stringResource(R.string.onboarding_dynamic_island_hint_generic, appName)
    }
}

@Composable
private fun getLockScreenPermissionHint(): String {
    val manufacturer = Build.MANUFACTURER.lowercase()
    val appName = stringResource(R.string.app_name)
    return when {
        manufacturer.contains("xiaomi") || manufacturer.contains("redmi") || manufacturer.contains("poco") -> stringResource(
            R.string.onboarding_lock_screen_hint_xiaomi, appName
        )

        manufacturer.contains("huawei") || manufacturer.contains("honor") -> stringResource(
            R.string.onboarding_lock_screen_hint_huawei, appName
        )

        manufacturer.contains("oppo") || manufacturer.contains("realme") || manufacturer.contains("oneplus") -> stringResource(
            R.string.onboarding_lock_screen_hint_oppo, appName
        )

        manufacturer.contains("vivo") || manufacturer.contains("iqoo") -> stringResource(
            R.string.onboarding_lock_screen_hint_vivo, appName
        )

        manufacturer.contains("samsung") || manufacturer.contains("galaxy") -> stringResource(
            R.string.onboarding_lock_screen_hint_samsung, appName
        )

        manufacturer.contains("meizu") -> stringResource(
            R.string.onboarding_lock_screen_hint_meizu, appName
        )

        manufacturer.contains("sony") -> stringResource(
            R.string.onboarding_lock_screen_hint_sony, appName
        )

        manufacturer.contains("nokia") || manufacturer.contains("hmd") -> stringResource(
            R.string.onboarding_lock_screen_hint_nokia, appName
        )

        manufacturer.contains("motorola") || manufacturer.contains("lenovo") -> stringResource(
            R.string.onboarding_lock_screen_hint_motorola, appName
        )

        else -> stringResource(R.string.onboarding_lock_screen_hint_generic, appName)
    }
}
