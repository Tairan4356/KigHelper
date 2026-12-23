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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.ziegler.kighelper.data.RemoteAssets
import com.ziegler.kighelper.i18n.asString
import com.ziegler.kighelper.ui.components.ExpressiveOutlinedTextField
import com.ziegler.kighelper.utils.OfflineVoiceModelFormat
import com.ziegler.kighelper.utils.OfflineVoiceModelStatus
import com.ziegler.kighelper.utils.OnnxEngineInstallPhase
import com.ziegler.kighelper.utils.OnnxEngineState
import com.ziegler.kighelper.utils.RemoteVoiceModelCatalogEntry

/**
 * 离线模型状态卡片
 */
@Composable
fun OfflineModelStatusCard(
    activeModelStatus: OfflineVoiceModelStatus?, installMessage: String?, onClick: () -> Unit
) {
    val context = LocalContext.current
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
                    text = stringResource(R.string.voice_model_card_click),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Text(
                text = when {
                    isReady -> stringResource(
                        R.string.voice_model_current,
                        activeModelStatus.pack.name,
                        stringResource(activeModelStatus.pack.format.labelRes)
                    )

                    isPartial -> stringResource(
                        R.string.voice_model_partial, activeModelStatus.missingFiles.joinToString()
                    )

                    else -> stringResource(R.string.voice_model_not_installed)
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
            if (installMessage != null) {
                Text(
                    text = installMessage, style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

/**
 * 模型选择对话框
 */
@Composable
fun ModelPickerDialog(
    activeModelId: String?,
    remoteModelCatalog: List<RemoteVoiceModelCatalogEntry>,
    modelStatuses: List<OfflineVoiceModelStatus>,
    isInstalling: Boolean,
    installProgress: Float,
    installMessage: String?,
    selectedImportFormat: OfflineVoiceModelFormat?,
    downloadUrl: String,
    onnxEngineState: OnnxEngineState,
    onInstallEngine: () -> Unit,
    onImportFormatSelect: (OfflineVoiceModelFormat?) -> Unit,
    onDownloadUrlChange: (String) -> Unit,
    onImportFilesClick: () -> Unit,
    onImportFolderClick: () -> Unit,
    onDownloadClick: () -> Unit,
    onDismiss: () -> Unit,
    onSelect: (RemoteVoiceModelCatalogEntry) -> Unit,
    onSelectStatus: (OfflineVoiceModelStatus) -> Unit,
    onDeleteModel: (OfflineVoiceModelStatus) -> Unit,
    onInstall: (RemoteVoiceModelCatalogEntry) -> Unit
) {
    val context = LocalContext.current
    val engineReady = onnxEngineState is OnnxEngineState.Installed
    var showAdvancedOptions by remember { mutableStateOf(false) }
    val anyInstalledNeedsEspeak = remember(modelStatuses, engineReady) {
        modelStatuses.any { it.isReady && !it.hasAvailableEspeakData(context) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.voice_model_picker_title)) },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    Text(
                        text = stringResource(R.string.voice_model_dialog_intro),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                items(remoteModelCatalog, key = { it.pack.id }) { entry ->
                    val status = modelStatuses.firstOrNull { it.pack.id == entry.pack.id }
                    val needsEspeak =
                        status != null && status.isReady && !status.hasAvailableEspeakData(context)
                    RemoteModelItem(
                        entry = entry,
                        selected = entry.pack.id == activeModelId,
                        installed = status?.isReady == true,
                        partiallyInstalled = status?.isPartiallyInstalled == true,
                        isInstalling = isInstalling,
                        needsEspeak = needsEspeak,
                        onSelect = { onSelect(entry) },
                        onInstall = { onInstall(entry) })
                }
                val remoteModelIds = remoteModelCatalog.map { it.pack.id }.toSet()
                val customModelStatuses = modelStatuses.filter { it.pack.id !in remoteModelIds }
                if (customModelStatuses.isNotEmpty()) {
                    item {
                        Text(
                            text = stringResource(R.string.voice_model_user_imported),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    items(customModelStatuses, key = { it.pack.id }) { status ->
                        ImportedModelItem(
                            status = status,
                            selected = status.pack.id == activeModelId,
                            isInstalling = isInstalling,
                            needsEspeak = status.isReady && !status.hasAvailableEspeakData(context),
                            onSelect = { onSelectStatus(status) },
                            onDelete = { onDeleteModel(status) })
                    }
                }
                if (anyInstalledNeedsEspeak && !engineReady) {
                    item {
                        EspeakDataInstallCard(
                            state = onnxEngineState, onInstall = onInstallEngine
                        )
                    }
                }
                item {
                    Text(
                        text = stringResource(R.string.voice_model_manual_install),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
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
                        modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(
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
                                    .clickable { showAdvancedOptions = !showAdvancedOptions },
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
                                    selected = selectedImportFormat, onSelect = onImportFormatSelect
                                )
                            }
                        }
                    }
                }
                if (isInstalling) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = if (installProgress > 0) {
                                    stringResource(
                                        R.string.voice_model_installing_progress,
                                        (installProgress * 100).toInt()
                                    )
                                } else {
                                    stringResource(R.string.voice_model_installing_prepare)
                                }, style = MaterialTheme.typography.bodySmall
                            )
                            LinearProgressIndicator(
                                progress = { installProgress },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
                if (installMessage != null) {
                    item {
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
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_close))
            }
        })
}

@Composable
private fun EspeakDataInstallCard(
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

/**
 * 导入模型单项
 */
@Composable
fun ImportedModelItem(
    status: OfflineVoiceModelStatus,
    selected: Boolean,
    isInstalling: Boolean,
    needsEspeak: Boolean,
    onSelect: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                val compatibilityIssue = status.runtimeCompatibilityIssue
                Text(status.pack.name, style = MaterialTheme.typography.titleSmall)
                Text(
                    text = when {
                        needsEspeak -> stringResource(R.string.voice_model_needs_engine)
                        compatibilityIssue != null -> compatibilityIssue.asString()
                        status.isReady -> stringResource(
                            R.string.voice_model_installed_format,
                            stringResource(status.pack.format.labelRes)
                        )

                        status.isPartiallyInstalled -> stringResource(
                            R.string.voice_model_missing, status.missingFiles.joinToString()
                        )

                        else -> stringResource(R.string.voice_model_incomplete)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            OutlinedButton(
                onClick = onSelect,
                enabled = !isInstalling && !needsEspeak && status.isReady && status.runtimeCompatibilityIssue == null
            ) {
                Text(
                    when {
                        needsEspeak -> stringResource(R.string.voice_model_needs_engine_short)
                        selected -> stringResource(R.string.voice_model_selected)
                        else -> stringResource(R.string.voice_model_select)
                    }
                )
            }
            IconButton(
                onClick = onDelete, enabled = !isInstalling
            ) {
                Icon(
                    imageVector = Icons.Filled.Delete,
                    contentDescription = stringResource(R.string.voice_model_delete),
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

/**
 * 远程模型单项
 */
@Composable
fun RemoteModelItem(
    entry: RemoteVoiceModelCatalogEntry,
    selected: Boolean,
    installed: Boolean,
    partiallyInstalled: Boolean,
    isInstalling: Boolean,
    needsEspeak: Boolean,
    onSelect: () -> Unit,
    onInstall: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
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
                    Text(entry.pack.name, style = MaterialTheme.typography.titleSmall)
                    Text(text = entry.pack.descriptionRes?.let { stringResource(it) }
                        ?: entry.pack.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                OutlinedButton(
                    onClick = if (installed) onSelect else onInstall,
                    enabled = !isInstalling && !needsEspeak,
                ) {
                    Text(
                        when {
                            needsEspeak -> stringResource(R.string.voice_model_needs_engine_short)
                            installed && selected -> stringResource(R.string.voice_model_selected)
                            installed -> stringResource(R.string.voice_model_select)
                            partiallyInstalled -> stringResource(R.string.voice_model_fill_files)
                            else -> stringResource(R.string.voice_model_install)
                        }
                    )
                }
            }
            Text(
                when {
                    needsEspeak -> stringResource(R.string.voice_model_needs_engine)
                    partiallyInstalled -> stringResource(
                        R.string.voice_model_partial_after_import,
                        entry.pack.requiredFiles.filterNot { it == "config.json" }.joinToString()
                    )

                    else -> stringResource(
                        R.string.voice_model_meta,
                        stringResource(entry.pack.format.labelRes),
                        entry.pack.speakerCount
                    )
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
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
