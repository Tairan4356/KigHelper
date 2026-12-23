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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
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
import com.ziegler.kighelper.data.LanguageVoiceBinding
import com.ziegler.kighelper.data.RemoteAssets
import com.ziegler.kighelper.i18n.AppLocaleStore
import com.ziegler.kighelper.i18n.asString
import com.ziegler.kighelper.ui.components.ExpressiveOutlinedTextField
import com.ziegler.kighelper.utils.OfflineVoiceModelFormat
import com.ziegler.kighelper.utils.OfflineVoiceModelStatus
import com.ziegler.kighelper.utils.OnnxEngineInstallPhase
import com.ziegler.kighelper.utils.OnnxEngineState
import com.ziegler.kighelper.utils.RemoteVoiceModelCatalogEntry
import com.ziegler.kighelper.utils.canonicalLanguageBucket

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
    val appLocaleTag = remember(context) {
        AppLocaleStore.readTag(context) ?: AppLocaleStore.systemLanguageTag(context)
    }
    val appLangBucket = remember(appLocaleTag) { canonicalLanguageBucket(appLocaleTag) }
    val engineReady = onnxEngineState is OnnxEngineState.Installed
    var showAdvancedOptions by remember { mutableStateOf(false) }
    var selectedLanguageFilter by remember { mutableStateOf<String?>(null) }
    val anyInstalledNeedsEspeak = remember(modelStatuses, engineReady) {
        modelStatuses.any { it.isReady && !it.hasAvailableEspeakData(context) }
    }
    val languageFilterOptions = remember {
        listOf(
            null to R.string.voice_model_filter_all,
            "zh" to R.string.voice_model_filter_zh,
            "ja" to R.string.voice_model_filter_ja,
            "en" to R.string.voice_model_filter_en
        )
    }
    val sortedFilteredRemoteCatalog = remember(
        remoteModelCatalog, selectedLanguageFilter, appLangBucket
    ) {
        remoteModelCatalog.filter { entry ->
            selectedLanguageFilter == null || entry.pack.supportedLanguages.any {
                canonicalLanguageBucket(it) == selectedLanguageFilter
            }
        }.sortedByDescending { entry ->
            if (appLangBucket != null && entry.pack.supportedLanguages.any {
                    canonicalLanguageBucket(it) == appLangBucket
                }) 1 else 0
        }
    }
    val remoteModelIds = remember(remoteModelCatalog) {
        remoteModelCatalog.map { it.pack.id }.toSet()
    }
    val sortedFilteredCustomStatuses = remember(
        modelStatuses, remoteModelIds, selectedLanguageFilter, appLangBucket
    ) {
        modelStatuses.filter { it.pack.id !in remoteModelIds }.filter { status ->
            selectedLanguageFilter == null || status.supportsLanguage(selectedLanguageFilter!!)
        }.sortedByDescending { status ->
            if (appLangBucket != null && status.supportsLanguage(appLangBucket)) 1 else 0
        }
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
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(
                            languageFilterOptions,
                            key = { it.first ?: "all" }) { (langKey, labelRes) ->
                            FilterChip(
                                selected = selectedLanguageFilter == langKey,
                                onClick = { selectedLanguageFilter = langKey },
                                label = { Text(stringResource(labelRes)) })
                        }
                    }
                }
                if (sortedFilteredRemoteCatalog.isEmpty() && sortedFilteredCustomStatuses.isEmpty()) {
                    item {
                        Text(
                            text = stringResource(R.string.voice_model_filter_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                items(sortedFilteredRemoteCatalog, key = { it.pack.id }) { entry ->
                    val status = modelStatuses.firstOrNull { it.pack.id == entry.pack.id }
                    val needsEspeak =
                        status != null && status.isReady && !status.hasAvailableEspeakData(context)
                    RemoteModelItem(
                        entry = entry,
                        appLocaleTag = appLocaleTag,
                        selected = entry.pack.id == activeModelId,
                        installed = status?.isReady == true,
                        partiallyInstalled = status?.isPartiallyInstalled == true,
                        isInstalling = isInstalling,
                        needsEspeak = needsEspeak,
                        onSelect = { onSelect(entry) },
                        onInstall = { onInstall(entry) })
                }
                if (sortedFilteredCustomStatuses.isNotEmpty()) {
                    item {
                        Text(
                            text = stringResource(R.string.voice_model_user_imported),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    items(sortedFilteredCustomStatuses, key = { it.pack.id }) { status ->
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
                val languageBadges = formatLanguageBadges(status.supportedLanguages)
                Text(status.pack.name, style = MaterialTheme.typography.titleSmall)
                Text(
                    text = when {
                        needsEspeak -> stringResource(R.string.voice_model_needs_engine)
                        compatibilityIssue != null -> compatibilityIssue.asString()
                        status.isReady -> {
                            val base = stringResource(
                                R.string.voice_model_installed_format,
                                stringResource(status.pack.format.labelRes)
                            )
                            if (languageBadges.isNotEmpty()) "$base · $languageBadges" else base
                        }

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
    appLocaleTag: String,
    selected: Boolean,
    installed: Boolean,
    partiallyInstalled: Boolean,
    isInstalling: Boolean,
    needsEspeak: Boolean,
    onSelect: () -> Unit,
    onInstall: () -> Unit
) {
    val languageBadges = formatLanguageBadges(entry.pack.supportedLanguages)
    val displayName = entry.pack.displayNameFor(appLocaleTag)
    val displayDescription =
        entry.pack.descriptionFor(appLocaleTag) ?: entry.pack.descriptionRes?.let {
            stringResource(it)
        } ?: entry.pack.description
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
                    Text(displayName, style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = displayDescription,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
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

                    else -> {
                        val base = stringResource(
                            R.string.voice_model_meta,
                            stringResource(entry.pack.format.labelRes),
                            entry.pack.speakerCount
                        )
                        if (languageBadges.isNotEmpty()) "$base · $languageBadges" else base
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * 多语言端侧模型路由卡片：展示按语言覆盖的端侧模型绑定，未绑定时自动按文本语言匹配或回退系统 TTS。
 */
@Composable
fun LanguageRoutingCard(
    overrides: Map<String, LanguageVoiceBinding>,
    installedModels: List<OfflineVoiceModelStatus>,
    onSelectBinding: (languageCode: String, binding: LanguageVoiceBinding?) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    var editingLanguage by remember { mutableStateOf<Pair<String, Int>?>(null) }
    val routingLanguages = remember {
        listOf(
            "zh" to R.string.voice_model_filter_zh,
            "ja" to R.string.voice_model_filter_ja,
            "en" to R.string.voice_model_filter_en
        )
    }
    val readyModels = remember(installedModels) {
        installedModels.filter { it.isReady && it.isRuntimeCompatible }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Translate,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.voice_language_routing_title),
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = stringResource(R.string.voice_language_routing_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = null
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    routingLanguages.forEach { (langCode, labelRes) ->
                        val binding = overrides[langCode]
                        val boundModel = binding?.let { b ->
                            installedModels.firstOrNull { it.pack.id == b.modelId }
                        }
                        val bindingLabel = boundModel?.pack?.name
                            ?: stringResource(R.string.voice_language_routing_auto)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { editingLanguage = langCode to labelRes }
                                .padding(vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = stringResource(labelRes),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                text = bindingLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (boundModel != null) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    editingLanguage?.let { (langCode, labelRes) ->
        val currentBinding = overrides[langCode]
        val sortedCandidates = remember(readyModels, langCode) {
            readyModels.sortedByDescending { if (it.supportsLanguage(langCode)) 1 else 0 }
        }
        AlertDialog(onDismissRequest = { editingLanguage = null }, title = {
            Text(
                stringResource(
                    R.string.voice_language_routing_pick_title, stringResource(labelRes)
                )
            )
        }, text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                item {
                    Row(modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            onSelectBinding(langCode, null)
                            editingLanguage = null
                        }
                        .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(
                            selected = currentBinding == null, onClick = {
                                onSelectBinding(langCode, null)
                                editingLanguage = null
                            })
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.voice_language_routing_auto))
                    }
                }
                items(sortedCandidates, key = { it.pack.id }) { status ->
                    val isSelected = currentBinding?.modelId == status.pack.id
                    val badges = formatLanguageBadges(status.supportedLanguages)
                    Row(modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            onSelectBinding(
                                langCode, LanguageVoiceBinding(status.pack.id, 0)
                            )
                            editingLanguage = null
                        }
                        .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(
                            selected = isSelected, onClick = {
                                onSelectBinding(
                                    langCode, LanguageVoiceBinding(status.pack.id, 0)
                                )
                                editingLanguage = null
                            })
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(status.pack.name, style = MaterialTheme.typography.bodyMedium)
                            if (badges.isNotEmpty()) {
                                Text(
                                    text = badges,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }, confirmButton = {
            TextButton(onClick = { editingLanguage = null }) {
                Text(stringResource(R.string.common_close))
            }
        })
    }
}

@Composable
private fun formatLanguageBadges(languages: List<String>): String {
    if (languages.isEmpty()) return ""
    val buckets = languages.mapNotNull { canonicalLanguageBucket(it) }.distinct()
    return buckets.map { bucket ->
        when (bucket) {
            "zh" -> stringResource(R.string.voice_model_filter_zh)
            "ja" -> stringResource(R.string.voice_model_filter_ja)
            "en" -> stringResource(R.string.voice_model_filter_en)
            else -> bucket.uppercase()
        }
    }.joinToString(" / ")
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
