// 音色设置页背后的实际操作：模型安装删除、预设导入分享和本地文件读写。
package com.ziegler.kighelper.ui.screens.voice

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.ziegler.kighelper.R
import com.ziegler.kighelper.data.voice.VoiceEngineType
import com.ziegler.kighelper.ui.VoicePresetImportResult
import com.ziegler.kighelper.ui.VoiceViewModel
import com.ziegler.kighelper.utils.voice.ModelInstallResult
import com.ziegler.kighelper.utils.voice.OfflineVoiceModelFormat
import com.ziegler.kighelper.utils.voice.OfflineVoiceModelInstaller
import com.ziegler.kighelper.utils.voice.OfflineVoiceModelManager
import com.ziegler.kighelper.utils.voice.OfflineVoiceModelStatus
import com.ziegler.kighelper.utils.voice.RemoteVoiceModelCatalogEntry
import java.io.File

internal sealed class ModelInstallAction {
    data object ImportFiles : ModelInstallAction()
    data object ImportFolder : ModelInstallAction()
    data object DownloadArchive : ModelInstallAction()
}

internal data class VoiceSettingsActionResult(
    val message: String,
    val shouldRefreshModels: Boolean = false,
    val installedModelId: String? = null
)

/**
 * 导入本地模型压缩包或多选原始模型文件，并在成功或部分成功时切换当前声线到新模型。
 */
internal suspend fun importModelFiles(
    uris: List<Uri>,
    forcedFormat: OfflineVoiceModelFormat?,
    installer: OfflineVoiceModelInstaller,
    modelManager: OfflineVoiceModelManager,
    viewModel: VoiceViewModel,
    currentSpeakerId: Int,
    onProgress: (Float) -> Unit
): VoiceSettingsActionResult {
    val result = installer.importFromUris(
        uris = uris, forcedFormat = forcedFormat, progressCallback = onProgress
    )
    viewModel.refreshOnnxEngineState()
    val message = applyManualInstallResult(
        result = result,
        modelManager = modelManager,
        viewModel = viewModel,
        speakerId = currentSpeakerId
    )
    val installedId = (result as? ModelInstallResult.Success)?.modelId
    return VoiceSettingsActionResult(
        message = message, shouldRefreshModels = true, installedModelId = installedId
    )
}

/**
 * 导入已解压的本地模型文件夹，并在成功或部分成功时切换当前声线到新模型。
 */
internal suspend fun importModelFolder(
    treeUri: Uri,
    forcedFormat: OfflineVoiceModelFormat?,
    installer: OfflineVoiceModelInstaller,
    modelManager: OfflineVoiceModelManager,
    viewModel: VoiceViewModel,
    currentSpeakerId: Int,
    onProgress: (Float) -> Unit
): VoiceSettingsActionResult {
    val result = installer.importFromDirectoryTree(
        treeUri = treeUri, forcedFormat = forcedFormat, progressCallback = onProgress
    )
    viewModel.refreshOnnxEngineState()
    val message = applyManualInstallResult(
        result = result,
        modelManager = modelManager,
        viewModel = viewModel,
        speakerId = currentSpeakerId
    )
    val installedId = (result as? ModelInstallResult.Success)?.modelId
    return VoiceSettingsActionResult(
        message = message, shouldRefreshModels = true, installedModelId = installedId
    )
}

/**
 * 从用户输入的地址下载模型压缩包，并在安装完成后切换到新模型。
 */
internal suspend fun downloadModelArchive(
    url: String,
    forcedFormat: OfflineVoiceModelFormat?,
    installer: OfflineVoiceModelInstaller,
    viewModel: VoiceViewModel,
    onProgress: (Float) -> Unit
): VoiceSettingsActionResult {
    val result = installer.downloadAndInstallArchive(
        url = url, format = forcedFormat, progressCallback = onProgress
    )
    viewModel.refreshOnnxEngineState()
    val message = applyDownloadedArchiveResult(result, viewModel)
    val installedId = (result as? ModelInstallResult.Success)?.modelId
    return VoiceSettingsActionResult(
        message = message, shouldRefreshModels = true, installedModelId = installedId
    )
}

/**
 * 安装远程模型目录中的模型，并在完整安装成功后切换到该模型。
 */
internal suspend fun installRemoteVoiceModel(
    entry: RemoteVoiceModelCatalogEntry,
    installer: OfflineVoiceModelInstaller,
    viewModel: VoiceViewModel,
    currentSpeakerId: Int,
    onProgress: (Float) -> Unit
): VoiceSettingsActionResult {
    val result = installer.installRemoteModel(
        entry, progressCallback = onProgress
    )
    viewModel.refreshOnnxEngineState()
    val message = when (result) {
        is ModelInstallResult.Success -> {
            viewModel.updateActiveProfile(
                engine = VoiceEngineType.OFFLINE_NEURAL,
                modelId = entry.pack.id,
                speakerId = currentSpeakerId.coerceIn(0, entry.pack.speakerCount - 1)
            )
            result.message
        }

        is ModelInstallResult.Partial -> result.message
        is ModelInstallResult.Failure -> result.message
    }
    val installedId = if (result is ModelInstallResult.Success) entry.pack.id else null
    return VoiceSettingsActionResult(
        message = message, shouldRefreshModels = true, installedModelId = installedId
    )
}

/**
 * 删除已安装模型；如果删掉的是当前模型，则回退到剩余可用模型。
 */
internal fun deleteVoiceModel(
    context: Context,
    status: OfflineVoiceModelStatus,
    modelManager: OfflineVoiceModelManager,
    viewModel: VoiceViewModel,
    activeModelId: String?,
    onModelDeleted: (String) -> Unit = {}
): VoiceSettingsActionResult {
    onModelDeleted(status.pack.id)
    val deleted = modelManager.deleteModel(status.pack.id)
    if (!deleted) {
        return VoiceSettingsActionResult(
            message = context.getString(R.string.voice_model_delete_failed, status.pack.name)
        )
    }

    val cleanedOverrides =
        viewModel.activeProfile.languageOverridesOrEmpty.filterValues { it.modelId != status.pack.id }
    val overridesChanged =
        cleanedOverrides.size != viewModel.activeProfile.languageOverridesOrEmpty.size
    if (activeModelId == status.pack.id) {
        val fallback = modelManager.getModelStatuses()
            .firstOrNull { it.pack.id != status.pack.id && it.isReady }
        viewModel.updateActiveProfile(
            engine = VoiceEngineType.OFFLINE_NEURAL,
            modelId = fallback?.pack?.id,
            speakerId = 0,
            languageModelOverrides = cleanedOverrides.takeIf { it.isNotEmpty() })
    } else if (overridesChanged) {
        viewModel.updateActiveProfile(
            languageModelOverrides = cleanedOverrides.takeIf { it.isNotEmpty() })
    }

    return VoiceSettingsActionResult(
        message = context.getString(R.string.voice_model_deleted, status.pack.name),
        shouldRefreshModels = true
    )
}

/**
 * 从配置文件 URI 导入声线预设，并返回给界面显示的结果消息。
 */
internal fun importVoicePresetConfig(
    context: Context, uri: Uri, viewModel: VoiceViewModel, modelManager: OfflineVoiceModelManager
): String {
    return when (val content = context.readTextFromUri(uri)) {
        null -> context.getString(R.string.voice_preset_import_read_failed)
        else -> when (val result = viewModel.importProfile(content, modelManager)) {
            VoicePresetImportResult.Success -> context.getString(R.string.voice_preset_import_success)

            VoicePresetImportResult.InvalidFile -> context.getString(R.string.voice_preset_import_invalid)

            is VoicePresetImportResult.MissingModel -> {
                val modelName = result.modelName ?: result.modelId
                ?: context.getString(R.string.voice_preset_import_unknown_model)
                context.getString(R.string.voice_preset_import_model_missing, modelName)
            }
        }
    }
}

/**
 * 把当前声线预设写入临时 JSON 文件，并启动系统分享面板。
 */
internal fun Context.shareVoicePresetFile(title: String, content: String) {
    val safeName =
        title.replace(Regex("[^A-Za-z0-9_\\-\\u4e00-\\u9fa5]"), "_").ifBlank { "voice_preset" }
    val file = File(cacheDir, "voice_presets/$safeName.kigvoice.json").apply {
        parentFile?.mkdirs()
        writeText(content, Charsets.UTF_8)
    }
    val uri = FileProvider.getUriForFile(
        this, "$packageName.fileprovider", file
    )
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "application/json"
        putExtra(
            Intent.EXTRA_SUBJECT, getString(R.string.voice_preset_share_subject, title)
        )
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    startActivity(
        Intent.createChooser(intent, getString(R.string.voice_preset_share_chooser))
    )
}

/**
 * 读取用户选择的文本配置文件，失败时返回 null 供调用方转换为提示消息。
 */
private fun Context.readTextFromUri(uri: Uri): String? {
    return runCatching {
        contentResolver.openInputStream(uri)?.use { input ->
            input.bufferedReader(Charsets.UTF_8).use { it.readText() }
        }
    }.getOrNull()
}

private fun applyManualInstallResult(
    result: ModelInstallResult,
    modelManager: OfflineVoiceModelManager,
    viewModel: VoiceViewModel,
    speakerId: Int
): String {
    return when (result) {
        is ModelInstallResult.Success -> {
            result.modelId?.let { modelId ->
                val status = modelManager.getModelStatus(modelId)
                viewModel.updateActiveProfile(
                    engine = VoiceEngineType.OFFLINE_NEURAL,
                    modelId = modelId,
                    speakerId = speakerId.coerceIn(0, (status?.pack?.speakerCount ?: 1) - 1)
                )
            }
            result.message
        }

        is ModelInstallResult.Partial -> {
            result.modelId?.let { modelId ->
                viewModel.updateActiveProfile(
                    engine = VoiceEngineType.OFFLINE_NEURAL, modelId = modelId, speakerId = 0
                )
            }
            result.message
        }

        is ModelInstallResult.Failure -> result.message
    }
}

private fun applyDownloadedArchiveResult(
    result: ModelInstallResult, viewModel: VoiceViewModel
): String {
    return when (result) {
        is ModelInstallResult.Success -> {
            result.modelId?.let { modelId ->
                viewModel.updateActiveProfile(
                    engine = VoiceEngineType.OFFLINE_NEURAL, modelId = modelId, speakerId = 0
                )
            }
            result.message
        }

        is ModelInstallResult.Partial -> {
            result.modelId?.let { modelId ->
                viewModel.updateActiveProfile(
                    engine = VoiceEngineType.OFFLINE_NEURAL, modelId = modelId, speakerId = 0
                )
            }
            result.message
        }

        is ModelInstallResult.Failure -> result.message
    }
}
