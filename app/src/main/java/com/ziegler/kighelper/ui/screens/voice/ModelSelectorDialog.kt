package com.ziegler.kighelper.ui.screens.voice

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ziegler.kighelper.R
import com.ziegler.kighelper.data.voice.LanguageVoiceBinding
import com.ziegler.kighelper.i18n.AppLocaleStore
import com.ziegler.kighelper.utils.voice.OfflineVoiceModelStatus
import com.ziegler.kighelper.utils.voice.OnnxEngineState
import com.ziegler.kighelper.utils.voice.SpeechAudioCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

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
