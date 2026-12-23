package com.ziegler.kighelper.ui.screens.voice

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ziegler.kighelper.R
import com.ziegler.kighelper.i18n.AppLocaleStore
import com.ziegler.kighelper.ui.components.ExpressiveOutlinedTextField
import com.ziegler.kighelper.utils.OfflineVoiceModelFormat
import com.ziegler.kighelper.utils.OfflineVoiceModelStatus
import com.ziegler.kighelper.utils.OnnxEngineState
import com.ziegler.kighelper.utils.RemoteVoiceModelCatalogEntry
import com.ziegler.kighelper.utils.canonicalLanguageBucket

/**
 * 安装模型对话框：使用 FilterChip 切换「本地导入」与「在线安装」。
 * 进度条与状态提示固定于对话框底部，不随列表滚动。
 */
@Composable
fun ModelInstallerDialog(
    remoteModelCatalog: List<RemoteVoiceModelCatalogEntry>,
    modelStatuses: List<OfflineVoiceModelStatus>,
    isRefreshingCatalog: Boolean,
    isInstalling: Boolean,
    installProgress: Float,
    installMessage: String?,
    selectedImportFormat: OfflineVoiceModelFormat?,
    downloadUrl: String,
    onnxEngineState: OnnxEngineState,
    initialTab: Int = 1,
    onRefreshCatalog: () -> Unit,
    onInstallEngine: () -> Unit,
    onImportFormatSelect: (OfflineVoiceModelFormat?) -> Unit,
    onDownloadUrlChange: (String) -> Unit,
    onImportFilesClick: () -> Unit,
    onImportFolderClick: () -> Unit,
    onDownloadClick: () -> Unit,
    onInstallRemote: (RemoteVoiceModelCatalogEntry) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val appLocaleTag = remember(context) {
        AppLocaleStore.readTag(context) ?: AppLocaleStore.systemLanguageTag(context)
    }
    val appLangBucket = remember(appLocaleTag) { canonicalLanguageBucket(appLocaleTag) }
    val engineReady = onnxEngineState is OnnxEngineState.Installed
    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 1)) }
    var showAdvancedOptions by remember { mutableStateOf(false) }

    val anyInstalledNeedsEspeak = remember(modelStatuses, engineReady) {
        modelStatuses.any { it.isReady && !it.hasAvailableEspeakData(context) }
    }
    val sortedRemoteCatalog = remember(remoteModelCatalog, appLangBucket) {
        remoteModelCatalog.sortedWith(compareByDescending<RemoteVoiceModelCatalogEntry> { entry ->
            if (appLangBucket != null && entry.pack.supportedLanguages.any {
                    canonicalLanguageBucket(it) == appLangBucket
                }) 1 else 0
        }.thenByDescending { if (it.recommended) 1 else 0 })
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.voice_model_install_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // 顶部固定：FilterChip 切换本地导入 / 在线安装
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = selectedTab == 0,
                            onClick = { selectedTab = 0 },
                            label = { Text(stringResource(R.string.voice_model_tab_local)) })
                        FilterChip(
                            selected = selectedTab == 1,
                            onClick = { selectedTab = 1 },
                            label = { Text(stringResource(R.string.voice_model_tab_online)) })
                    }
                    if (selectedTab == 1) {
                        IconButton(
                            onClick = onRefreshCatalog,
                            enabled = !isRefreshingCatalog && !isInstalling
                        ) {
                            if (isRefreshingCatalog) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp), strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.Refresh,
                                    contentDescription = stringResource(R.string.voice_model_catalog_refresh)
                                )
                            }
                        }
                    }
                }

                // 中间滚动内容区
                LazyColumn(
                    modifier = Modifier.weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (selectedTab == 0) {
                        item {
                            Text(
                                text = stringResource(R.string.voice_model_import_auto_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = onImportFilesClick,
                                    enabled = !isInstalling,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(stringResource(R.string.voice_model_import_files))
                                }
                                OutlinedButton(
                                    onClick = onImportFolderClick,
                                    enabled = !isInstalling,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(stringResource(R.string.voice_model_import_folder))
                                }
                            }
                        }
                        item {
                            ExpressiveOutlinedTextField(
                                value = downloadUrl,
                                onValueChange = onDownloadUrlChange,
                                label = { Text(stringResource(R.string.voice_model_download_url)) },
                                enabled = !isInstalling,
                                lineLimits = TextFieldLineLimits.SingleLine,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        item {
                            OutlinedButton(
                                onClick = onDownloadClick,
                                enabled = !isInstalling && downloadUrl.isNotBlank(),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(stringResource(R.string.voice_model_download_archive))
                            }
                        }
                        item {
                            val currentFormatLabel = selectedImportFormat?.let {
                                stringResource(it.labelRes)
                            } ?: stringResource(R.string.voice_format_auto)
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                )
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                showAdvancedOptions = !showAdvancedOptions
                                            },
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = stringResource(R.string.voice_model_advanced_options),
                                                style = MaterialTheme.typography.labelLarge
                                            )
                                            Text(
                                                text = stringResource(
                                                    R.string.voice_model_advanced_current_format,
                                                    currentFormatLabel
                                                ),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Icon(
                                            imageVector = if (showAdvancedOptions) {
                                                Icons.Filled.ExpandLess
                                            } else {
                                                Icons.Filled.ExpandMore
                                            }, contentDescription = null
                                        )
                                    }
                                    AnimatedVisibility(visible = showAdvancedOptions) {
                                        ImportFormatSelector(
                                            selected = selectedImportFormat,
                                            onSelect = onImportFormatSelect
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        if (isRefreshingCatalog && sortedRemoteCatalog.isEmpty()) {
                            item {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp), strokeWidth = 2.dp
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.voice_model_catalog_loading),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        } else if (sortedRemoteCatalog.isEmpty()) {
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = stringResource(R.string.voice_model_catalog_empty),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    OutlinedButton(
                                        onClick = onRefreshCatalog,
                                        enabled = !isRefreshingCatalog && !isInstalling,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(stringResource(R.string.common_retry))
                                    }
                                }
                            }
                        } else {
                            items(sortedRemoteCatalog, key = { it.pack.id }) { entry ->
                                val status =
                                    modelStatuses.firstOrNull { it.pack.id == entry.pack.id }
                                val needsEspeak =
                                    status != null && status.isReady && !status.hasAvailableEspeakData(
                                        context
                                    )
                                OnlineCatalogModelItem(
                                    entry = entry,
                                    appLocaleTag = appLocaleTag,
                                    installed = status?.isReady == true,
                                    partiallyInstalled = status?.isPartiallyInstalled == true,
                                    isInstalling = isInstalling,
                                    needsEspeak = needsEspeak,
                                    onInstall = { onInstallRemote(entry) })
                            }
                        }
                    }

                    if (anyInstalledNeedsEspeak && !engineReady) {
                        item {
                            EspeakDataInstallCard(
                                state = onnxEngineState, onInstall = onInstallEngine
                            )
                        }
                    }
                }

                // 底部固定区：安装进度条与 installMessage 不随列表滚动
                if (isInstalling) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = if (installProgress > 0f) {
                                stringResource(
                                    R.string.voice_model_installing_progress,
                                    (installProgress * 100).toInt()
                                )
                            } else {
                                stringResource(R.string.voice_model_installing_prepare)
                            }, style = MaterialTheme.typography.bodySmall
                        )
                        LinearProgressIndicator(
                            progress = { installProgress }, modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                if (installMessage != null) {
                    Card(
                        modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer
                        )
                    ) {
                        Text(
                            text = installMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_close))
            }
        })
}

/**
 * 在线安装列表单项：显示模型名称、语言、说话者数量与体积（含开源协议）。
 */
@Composable
private fun OnlineCatalogModelItem(
    entry: RemoteVoiceModelCatalogEntry,
    appLocaleTag: String,
    installed: Boolean,
    partiallyInstalled: Boolean,
    isInstalling: Boolean,
    needsEspeak: Boolean,
    onInstall: () -> Unit
) {
    val languageBadges = formatLanguageBadges(entry.pack.supportedLanguages)
    val displayName = entry.pack.displayNameFor(appLocaleTag)
    val displayDescription =
        entry.pack.descriptionFor(appLocaleTag) ?: entry.pack.descriptionRes?.let {
            stringResource(it)
        } ?: entry.pack.description

    val metaParts = buildList {
        if (languageBadges.isNotEmpty()) {
            add(languageBadges)
        }
        add(stringResource(R.string.voice_model_speakers_count, entry.pack.speakerCount))
        entry.sizeBytes?.takeIf { it > 0L }?.let { add(formatStorageSize(it)) }
        if (entry.licenseName.isNotBlank()) {
            add(entry.licenseName)
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium
                    )
                    if (displayDescription.isNotBlank()) {
                        Text(
                            text = displayDescription,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                OutlinedButton(
                    onClick = onInstall, enabled = !isInstalling && !installed && !needsEspeak
                ) {
                    Text(
                        when {
                            needsEspeak -> stringResource(R.string.voice_model_needs_engine_short)
                            installed -> stringResource(R.string.voice_model_installed_badge)
                            partiallyInstalled -> stringResource(R.string.voice_model_fill_files)
                            else -> stringResource(R.string.voice_model_install)
                        }
                    )
                }
            }
            Text(
                text = when {
                    needsEspeak -> stringResource(R.string.voice_model_needs_engine)
                    partiallyInstalled -> stringResource(
                        R.string.voice_model_partial_after_import,
                        entry.pack.requiredFiles.filterNot { it == "config.json" }.joinToString()
                    )

                    else -> metaParts.joinToString(" · ")
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
