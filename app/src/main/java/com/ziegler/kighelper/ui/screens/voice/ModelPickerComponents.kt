package com.ziegler.kighelper.ui.screens.voice

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ziegler.kighelper.R
import com.ziegler.kighelper.data.RemoteAssets
import com.ziegler.kighelper.i18n.AppLocaleStore
import com.ziegler.kighelper.i18n.asString
import com.ziegler.kighelper.utils.voice.OfflineVoiceModelStatus
import com.ziegler.kighelper.utils.voice.OnnxEngineInstallPhase
import com.ziegler.kighelper.utils.voice.OnnxEngineState
import com.ziegler.kighelper.utils.voice.TtsLanguageResolver
import com.ziegler.kighelper.utils.voice.canonicalLanguageBucket
import java.util.Locale

/**
 * 音色设置页入口 1：选择模型（查看已安装模型、预览、改别名、删除、多语言自动路由）。
 */
@Composable
fun ModelSelectorEntryCard(
    activeModelStatus: OfflineVoiceModelStatus?, onClick: () -> Unit
) {
    val context = LocalContext.current
    val appLocaleTag = remember(context) {
        AppLocaleStore.readTag(context) ?: AppLocaleStore.systemLanguageTag(context)
    }
    val isReady = activeModelStatus?.isReady == true
    val isPartial = activeModelStatus?.isPartiallyInstalled == true
    val compatibilityIssue = activeModelStatus?.runtimeCompatibilityIssue
    val needsEspeakData =
        activeModelStatus != null && isReady && !activeModelStatus.hasAvailableEspeakData(context)

    Card(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.voice_model_select_entry_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Text(
                text = when {
                    isReady -> stringResource(
                        R.string.voice_model_current,
                        activeModelStatus.primaryDisplayName(appLocaleTag),
                    )

                    else -> stringResource(R.string.voice_model_not_selected)
                }, style = MaterialTheme.typography.bodySmall
            )
            if (compatibilityIssue != null) {
                Text(
                    text = compatibilityIssue.asString(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            if (isPartial) {
                Text(
                    text = stringResource(R.string.voice_model_frontend_hint),
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (needsEspeakData) {
                Text(
                    text = if (RemoteAssets.isConfigured) {
                        stringResource(R.string.voice_model_engine_required)
                    } else {
                        stringResource(R.string.voice_model_engine_not_configured)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (RemoteAssets.isConfigured) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.error
                    }
                )
            }
        }
    }
}

/**
 * 音色设置页入口 2：安装模型（本地导入 / 在线安装）。
 */
@Composable
fun ModelInstallerEntryCard(
    installMessage: String?, onClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.Download,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.voice_model_install_entry_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.secondary,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Text(
                text = stringResource(R.string.voice_model_install_entry_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (installMessage != null) {
                Text(
                    text = installMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
internal fun EspeakDataInstallCard(
    state: OnnxEngineState, onInstall: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                stringResource(R.string.voice_engine_title),
                style = MaterialTheme.typography.titleSmall
            )
            when (state) {
                is OnnxEngineState.Installed -> {
                    Text(
                        stringResource(R.string.voice_engine_installed_hint),
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                is OnnxEngineState.NotInstalled -> {
                    Text(
                        stringResource(R.string.voice_engine_not_installed_hint),
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedButton(
                        onClick = onInstall, modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.voice_engine_download))
                    }
                }

                is OnnxEngineState.Installing -> {
                    val progress = state.progress.coerceIn(0f, 1f)
                    Text(
                        state.message?.asString() ?: state.phase.label(),
                        style = MaterialTheme.typography.bodySmall
                    )
                    LinearProgressIndicator(
                        progress = { progress }, modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "${(progress * 100).toInt()}%", style = MaterialTheme.typography.bodySmall
                    )
                }

                is OnnxEngineState.Failed -> {
                    Text(
                        state.message.asString(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                    OutlinedButton(
                        onClick = onInstall, modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.common_retry))
                    }
                }
            }
        }
    }
}

@Composable
private fun OnnxEngineInstallPhase.label(): String {
    return when (this) {
        OnnxEngineInstallPhase.DOWNLOADING -> stringResource(R.string.voice_engine_downloading)
        OnnxEngineInstallPhase.VERIFYING -> stringResource(R.string.voice_engine_verifying)
        OnnxEngineInstallPhase.INSTALLING -> stringResource(R.string.voice_engine_installing)
    }
}

@Composable
internal fun formatLanguageBucketLabel(bucket: String, appLocaleTag: String): String {
    return when (bucket) {
        "zh" -> stringResource(R.string.voice_model_filter_zh)
        "ja" -> stringResource(R.string.voice_model_filter_ja)
        "en" -> stringResource(R.string.voice_model_filter_en)
        else -> {
            val uiLocale = Locale.forLanguageTag(appLocaleTag)
            TtsLanguageResolver.displayName(Locale.forLanguageTag(bucket), uiLocale)
        }
    }
}

@Composable
internal fun formatLanguageBadges(languages: List<String>, appLocaleTag: String? = null): String {
    if (languages.isEmpty()) return ""
    val buckets = languages.mapNotNull { canonicalLanguageBucket(it) }.distinct()
    val resolvedAppTag = appLocaleTag ?: run {
        val context = LocalContext.current
        remember(context) {
            AppLocaleStore.readTag(context) ?: AppLocaleStore.systemLanguageTag(context)
        }
    }
    return buckets.map { bucket ->
        formatLanguageBucketLabel(bucket, resolvedAppTag)
    }.joinToString(" / ")
}

internal fun formatStorageSize(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    return when {
        safe >= 1024L * 1024L * 1024L -> "%.2f GB".format(safe / (1024f * 1024f * 1024f))
        safe >= 1024L * 1024L -> "%.1f MB".format(safe / (1024f * 1024f))
        safe >= 1024L -> "%.1f KB".format(safe / 1024f)
        else -> "$safe B"
    }
}

/**
 * 模型使用合规声明对话框
 */
@Composable
fun ModelComplianceDialog(
    onDismiss: () -> Unit, onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.voice_model_compliance_title)) },
        text = {
            Text(stringResource(R.string.voice_model_compliance_body))
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.voice_model_compliance_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        })
}
