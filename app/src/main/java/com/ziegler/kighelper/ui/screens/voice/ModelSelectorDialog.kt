package com.ziegler.kighelper.ui.screens.voice

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ziegler.kighelper.R
import com.ziegler.kighelper.data.LanguageVoiceBinding
import com.ziegler.kighelper.i18n.AppLocaleStore
import com.ziegler.kighelper.i18n.asString
import com.ziegler.kighelper.ui.components.ExpressiveOutlinedTextField
import com.ziegler.kighelper.utils.OfflineVoiceModelStatus
import com.ziegler.kighelper.utils.OnnxEngineState
import com.ziegler.kighelper.utils.SpeechAudioCache
import com.ziegler.kighelper.utils.canonicalLanguageBucket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private data class ModelStorageBreakdown(
    val modelBytes: Long, val cacheBytes: Long
) {
    val totalBytes: Long get() = modelBytes + cacheBytes
}

/**
 * 选择模型对话框：
 * - 点击卡片直接选定并同步播放默认预览音频；
 * - 为避免频繁重载模型影响性能，关闭对话框时才真正保存选定模型并触发后台装载；
 * - 内置修改别名、删除（联动清理缓存语音）及多语言自动路由配置。
 */
@Composable
fun ModelSelectorDialog(
    activeModelId: String?,
    modelStatuses: List<OfflineVoiceModelStatus>,
    autoLanguageRoutingEnabled: Boolean,
    languageOverrides: Map<String, LanguageVoiceBinding>,
    onnxEngineState: OnnxEngineState,
    audioCache: SpeechAudioCache,
    cacheRefreshKey: Int,
    onInstallEngine: () -> Unit,
    onCommitSelection: (OfflineVoiceModelStatus) -> Unit,
    onRenameModel: (modelId: String, alias: String?) -> Unit,
    onDeleteModel: (OfflineVoiceModelStatus) -> Unit,
    onAutoLanguageRoutingEnabledChange: (Boolean) -> Unit,
    onSelectLanguageBinding: (languageCode: String, binding: LanguageVoiceBinding?) -> Unit,
    onEnsureModelPreview: suspend (String) -> File?,
    onPlayPreviewFile: (File, () -> Unit) -> Boolean,
    onStopPreviewAudio: () -> Unit,
    onOpenInstaller: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val appLocaleTag = remember(context) {
        AppLocaleStore.readTag(context) ?: AppLocaleStore.systemLanguageTag(context)
    }
    val engineReady = onnxEngineState is OnnxEngineState.Installed
    var pendingSelectedModelId by remember(activeModelId) { mutableStateOf(activeModelId) }
    var editingAliasTarget by remember { mutableStateOf<OfflineVoiceModelStatus?>(null) }
    var deletingTarget by remember { mutableStateOf<OfflineVoiceModelStatus?>(null) }
    var playingModelId by remember { mutableStateOf<String?>(null) }
    var generatingPreviewModelId by remember { mutableStateOf<String?>(null) }
    var previewErrorMessage by remember { mutableStateOf<String?>(null) }
    var storageByModelId by remember { mutableStateOf<Map<String, ModelStorageBreakdown>>(emptyMap()) }

    DisposableEffect(Unit) {
        onDispose { onStopPreviewAudio() }
    }

    val installedModels = remember(modelStatuses) {
        modelStatuses.filter { it.isReady || it.isPartiallyInstalled }
    }

    LaunchedEffect(installedModels, cacheRefreshKey) {
        storageByModelId = withContext(Dispatchers.IO) {
            installedModels.associate { status ->
                status.pack.id to ModelStorageBreakdown(
                    modelBytes = status.modelDirectorySizeBytes(),
                    cacheBytes = audioCache.cacheSizeBytesForModel(status.pack.id)
                )
            }
        }
    }

    val anyInstalledNeedsEspeak = remember(installedModels, engineReady) {
        installedModels.any { it.isReady && !it.hasAvailableEspeakData(context) }
    }

    fun playPreviewFor(status: OfflineVoiceModelStatus, toggleIfPlaying: Boolean) {
        val modelId = status.pack.id
        previewErrorMessage = null
        if (playingModelId == modelId) {
            onStopPreviewAudio()
            playingModelId = null
            if (toggleIfPlaying) return
        } else {
            onStopPreviewAudio()
            playingModelId = null
        }

        val existing = status.previewAudioFile.takeIf { it.isFile && it.length() > 0L }
        if (existing != null) {
            val started = onPlayPreviewFile(existing) {
                if (playingModelId == modelId) playingModelId = null
            }
            if (started) {
                playingModelId = modelId
            } else {
                previewErrorMessage = context.getString(R.string.voice_model_preview_failed)
            }
            return
        }

        if (generatingPreviewModelId != null) return
        generatingPreviewModelId = modelId
        coroutineScope.launch {
            val file = onEnsureModelPreview(modelId)
            generatingPreviewModelId = null
            if (file != null && file.isFile && file.length() > 0L) {
                val started = onPlayPreviewFile(file) {
                    if (playingModelId == modelId) playingModelId = null
                }
                if (started) {
                    playingModelId = modelId
                } else {
                    previewErrorMessage = context.getString(R.string.voice_model_preview_failed)
                }
            } else {
                previewErrorMessage = context.getString(R.string.voice_model_preview_failed)
            }
        }
    }

    fun commitAndDismiss() {
        onStopPreviewAudio()
        playingModelId = null
        val targetId = pendingSelectedModelId
        if (targetId != null && targetId != activeModelId) {
            val targetStatus = installedModels.firstOrNull {
                it.pack.id == targetId && it.isReady && it.isRuntimeCompatible
            }
            if (targetStatus != null) {
                onCommitSelection(targetStatus)
            }
        }
        onDismiss()
    }

    AlertDialog(
        onDismissRequest = ::commitAndDismiss,
        title = { Text(stringResource(R.string.voice_model_select_dialog_title)) },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (installedModels.isEmpty()) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = stringResource(R.string.voice_model_installed_empty),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(
                                onClick = {
                                    onStopPreviewAudio()
                                    onOpenInstaller()
                                }, modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(stringResource(R.string.voice_model_go_install))
                            }
                        }
                    }
                } else {
                    items(installedModels, key = { it.pack.id }) { status ->
                        val needsEspeak = status.isReady && !status.hasAvailableEspeakData(context)
                        InstalledModelCard(
                            status = status,
                            appLocaleTag = appLocaleTag,
                            selected = status.pack.id == pendingSelectedModelId,
                            needsEspeak = needsEspeak,
                            storage = storageByModelId[status.pack.id],
                            isGeneratingPreview = generatingPreviewModelId == status.pack.id,
                            onCardClick = {
                                pendingSelectedModelId = status.pack.id
                                playPreviewFor(status, toggleIfPlaying = false)
                            },
                            onEditAliasClick = { editingAliasTarget = status },
                            onDeleteClick = { deletingTarget = status })
                    }
                }
                if (previewErrorMessage != null) {
                    item {
                        Text(
                            text = previewErrorMessage!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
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
                    LanguageRoutingCard(
                        autoRoutingEnabled = autoLanguageRoutingEnabled,
                        overrides = languageOverrides,
                        installedModels = installedModels,
                        appLocaleTag = appLocaleTag,
                        onAutoRoutingEnabledChange = onAutoLanguageRoutingEnabledChange,
                        onSelectBinding = onSelectLanguageBinding
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = ::commitAndDismiss) {
                Text(stringResource(R.string.common_close))
            }
        })

    editingAliasTarget?.let { target ->
        EditModelAliasDialog(
            originalName = target.originalDisplayName(appLocaleTag),
            currentAlias = target.alias.orEmpty(),
            onDismiss = { editingAliasTarget = null },
            onSave = { newAlias ->
                onRenameModel(target.pack.id, newAlias)
                editingAliasTarget = null
            })
    }

    deletingTarget?.let { target ->
        val displayName = target.primaryDisplayName(appLocaleTag)
        val storageText = storageByModelId[target.pack.id]?.let { formatStorageSize(it.totalBytes) }
            ?: formatStorageSize(target.modelDirectorySizeBytes())
        AlertDialog(
            onDismissRequest = { deletingTarget = null },
            title = { Text(stringResource(R.string.voice_model_delete_confirm_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.voice_model_delete_confirm_body, displayName, storageText
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (playingModelId == target.pack.id) {
                        onStopPreviewAudio()
                        playingModelId = null
                    }
                    if (pendingSelectedModelId == target.pack.id) {
                        pendingSelectedModelId =
                            installedModels.firstOrNull { it.pack.id != target.pack.id && it.isReady }?.pack?.id
                    }
                    onDeleteModel(target)
                    deletingTarget = null
                }) {
                    Text(
                        stringResource(R.string.voice_model_delete),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingTarget = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            })
    }
}

@Composable
private fun InstalledModelCard(
    status: OfflineVoiceModelStatus,
    appLocaleTag: String,
    selected: Boolean,
    needsEspeak: Boolean,
    storage: ModelStorageBreakdown?,
    isGeneratingPreview: Boolean,
    onCardClick: () -> Unit,
    onEditAliasClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    val compatibilityIssue = status.runtimeCompatibilityIssue
    val canSelect = !needsEspeak && status.isReady && compatibilityIssue == null
    val primaryName = status.primaryDisplayName(appLocaleTag)
    val originalName = status.originalDisplayName(appLocaleTag)
    val languageBadges = formatLanguageBadges(status.supportedLanguages)
    val metaParts = buildList {
        if (languageBadges.isNotEmpty()) {
            add(languageBadges)
        }
        if (status.pack.speakerCount > 1) {
            add(stringResource(R.string.voice_model_speakers_count, status.pack.speakerCount))
        }
    }

    Card(
        onClick = onCardClick,
        enabled = canSelect,
        modifier = Modifier.fillMaxWidth(),
        border = if (selected) {
            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
        } else {
            null
        },
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        )
    ) {
        Column(
            modifier = Modifier.padding(start = 12.dp, bottom = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(top = 8.dp, bottom = 8.dp)
                ) {
                    Row(

                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (selected) {
                            if (isGeneratingPreview) CircularProgressIndicator(
                                modifier = Modifier.size(18.dp), strokeWidth = 2.dp
                            )
                            else Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = stringResource(R.string.voice_model_selected),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Text(
                            text = primaryName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (status.hasAlias) {
                        Text(
                            text = originalName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onEditAliasClick) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = stringResource(R.string.voice_model_alias_edit)
                        )
                    }
                    IconButton(onClick = onDeleteClick) {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = stringResource(R.string.voice_model_delete),
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
            if (metaParts.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = metaParts.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (storage != null) {
                        val totalStr = formatStorageSize(storage.totalBytes)
                        Text(
                            text = totalStr,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                }
            }

            val warningText = when {
                needsEspeak -> stringResource(R.string.voice_model_needs_engine)
                compatibilityIssue != null -> compatibilityIssue.asString()
                status.isPartiallyInstalled -> stringResource(
                    R.string.voice_model_missing, status.missingFiles.joinToString()
                )

                !status.isReady -> stringResource(R.string.voice_model_incomplete)
                else -> null
            }
            if (warningText != null) {
                Text(
                    text = warningText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun EditModelAliasDialog(
    originalName: String, currentAlias: String, onDismiss: () -> Unit, onSave: (String?) -> Unit
) {
    var aliasInput by remember(currentAlias) { mutableStateOf(currentAlias) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.voice_model_alias_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ExpressiveOutlinedTextField(
                    value = aliasInput,
                    onValueChange = { aliasInput = it },
                    label = { Text(originalName) },
                    lineLimits = TextFieldLineLimits.SingleLine,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(aliasInput.trim().takeIf { it.isNotEmpty() }) }) {
                Text(stringResource(R.string.common_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        })
}

/**
 * 多语言端侧模型路由卡片：置于选择模型对话框内。
 * - 提供自动路由开关（默认开启）；
 * - 仅列出当前已安装可用模型支持的语言选项；
 * - 遇到不支持的语言时在推理路由阶段自动回退系统 TTS。
 */
@Composable
fun LanguageRoutingCard(
    autoRoutingEnabled: Boolean,
    overrides: Map<String, LanguageVoiceBinding>,
    installedModels: List<OfflineVoiceModelStatus>,
    appLocaleTag: String,
    onAutoRoutingEnabledChange: (Boolean) -> Unit,
    onSelectBinding: (languageCode: String, binding: LanguageVoiceBinding?) -> Unit
) {
    var editingLanguageCode by remember { mutableStateOf<String?>(null) }
    val appLangBucket = remember(appLocaleTag) { canonicalLanguageBucket(appLocaleTag) }
    val readyModels = remember(installedModels) {
        installedModels.filter { it.isReady && it.isRuntimeCompatible }
    }
    val supportedLanguageBuckets = remember(readyModels, appLangBucket) {
        val buckets = linkedSetOf<String>()
        readyModels.forEach { status ->
            status.supportedLanguages.mapNotNull { canonicalLanguageBucket(it) }
                .forEach { buckets.add(it) }
        }
        val preferredOrder = listOfNotNull(appLangBucket, "zh", "en", "ja").distinct()
        buckets.sortedWith(compareBy({ bucket ->
            preferredOrder.indexOf(bucket).let { if (it == -1) Int.MAX_VALUE else it }
        }, { it }))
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
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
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
                Switch(
                    checked = autoRoutingEnabled, onCheckedChange = onAutoRoutingEnabledChange
                )
            }
            AnimatedVisibility(visible = autoRoutingEnabled) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    HorizontalDivider()
                    if (supportedLanguageBuckets.isEmpty()) {
                        Text(
                            text = stringResource(R.string.voice_language_routing_no_languages),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        supportedLanguageBuckets.forEach { langCode ->
                            val langLabel = formatLanguageBucketLabel(langCode, appLocaleTag)
                            val binding = overrides[langCode]
                            val boundModel = binding?.let { b ->
                                readyModels.firstOrNull {
                                    it.pack.id == b.modelId && it.supportsLanguage(langCode)
                                }
                            }
                            val bindingLabel = boundModel?.primaryDisplayName(appLocaleTag)
                                ?: stringResource(R.string.voice_language_routing_auto)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { editingLanguageCode = langCode }
                                    .padding(vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = langLabel, style = MaterialTheme.typography.bodyMedium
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
    }

    editingLanguageCode?.let { langCode ->
        val langLabel = formatLanguageBucketLabel(langCode, appLocaleTag)
        val currentBinding = overrides[langCode]
        val matchingCandidates = remember(readyModels, langCode) {
            readyModels.filter { it.supportsLanguage(langCode) }
        }
        val activeBindingId = currentBinding?.modelId?.takeIf { id ->
            matchingCandidates.any { it.pack.id == id }
        }
        AlertDialog(onDismissRequest = { editingLanguageCode = null }, title = {
            Text(
                stringResource(
                    R.string.voice_language_routing_pick_title, langLabel
                )
            )
        }, text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                item {
                    Row(modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            onSelectBinding(langCode, null)
                            editingLanguageCode = null
                        }
                        .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(
                            selected = activeBindingId == null, onClick = {
                                onSelectBinding(langCode, null)
                                editingLanguageCode = null
                            })
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.voice_language_routing_auto))
                    }
                }
                items(matchingCandidates, key = { it.pack.id }) { status ->
                    val isSelected = activeBindingId == status.pack.id
                    val badges = formatLanguageBadges(status.supportedLanguages, appLocaleTag)
                    Row(modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            onSelectBinding(
                                langCode, LanguageVoiceBinding(status.pack.id, 0)
                            )
                            editingLanguageCode = null
                        }
                        .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(
                            selected = isSelected, onClick = {
                                onSelectBinding(
                                    langCode, LanguageVoiceBinding(status.pack.id, 0)
                                )
                                editingLanguageCode = null
                            })
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                status.primaryDisplayName(appLocaleTag),
                                style = MaterialTheme.typography.bodyMedium
                            )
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
            TextButton(onClick = { editingLanguageCode = null }) {
                Text(stringResource(R.string.common_close))
            }
        })
    }
}
