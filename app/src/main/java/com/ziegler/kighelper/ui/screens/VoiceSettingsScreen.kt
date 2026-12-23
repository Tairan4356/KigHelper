// 音色设置界面：展示设置项并把模型、预设相关实际操作委托给后端动作函数。
package com.ziegler.kighelper.ui.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ziegler.kighelper.R
import com.ziegler.kighelper.data.NetworkTtsConfig
import com.ziegler.kighelper.data.VoiceEngineType
import com.ziegler.kighelper.data.VoiceProfile
import com.ziegler.kighelper.i18n.AppLocaleStore
import com.ziegler.kighelper.ui.VoiceViewModel
import com.ziegler.kighelper.ui.components.ExpressiveOutlinedTextField
import com.ziegler.kighelper.ui.screens.settings.SettingSection
import com.ziegler.kighelper.ui.screens.voice.EngineSelector
import com.ziegler.kighelper.ui.screens.voice.ModelComplianceDialog
import com.ziegler.kighelper.ui.screens.voice.ModelInstallAction
import com.ziegler.kighelper.ui.screens.voice.ModelInstallerDialog
import com.ziegler.kighelper.ui.screens.voice.ModelInstallerEntryCard
import com.ziegler.kighelper.ui.screens.voice.ModelSelectorDialog
import com.ziegler.kighelper.ui.screens.voice.ModelSelectorEntryCard
import com.ziegler.kighelper.ui.screens.voice.NetworkApiConfigCard
import com.ziegler.kighelper.ui.screens.voice.VoicePresetPickerDialog
import com.ziegler.kighelper.ui.screens.voice.VoicePresetSummaryCard
import com.ziegler.kighelper.ui.screens.voice.VoiceSlider
import com.ziegler.kighelper.ui.screens.voice.deleteVoiceModel
import com.ziegler.kighelper.ui.screens.voice.downloadModelArchive
import com.ziegler.kighelper.ui.screens.voice.importModelFiles
import com.ziegler.kighelper.ui.screens.voice.importModelFolder
import com.ziegler.kighelper.ui.screens.voice.importVoicePresetConfig
import com.ziegler.kighelper.ui.screens.voice.installRemoteVoiceModel
import com.ziegler.kighelper.ui.screens.voice.shareVoicePresetFile
import com.ziegler.kighelper.utils.OfflineVoiceModelFormat
import com.ziegler.kighelper.utils.OfflineVoiceModelInstaller
import com.ziegler.kighelper.utils.OfflineVoiceModelManager
import com.ziegler.kighelper.utils.OfflineVoiceModelStatus
import com.ziegler.kighelper.utils.SpeechAudioCache
import com.ziegler.kighelper.utils.canonicalLanguageBucket
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds

@OptIn(ExperimentalMaterial3Api::class, FlowPreview::class)
@Composable
fun VoiceSettingsScreen(
    viewModel: VoiceViewModel,
    onBack: () -> Unit,
    onPreview: (String) -> Unit,
    onSynthesizeOnly: suspend (String, VoiceProfile) -> java.io.File? = { _, _ -> null },
    onEnsureModelPreview: suspend (String) -> java.io.File? = { null },
    onPlayPreviewFile: (java.io.File, () -> Unit) -> Boolean = { _, _ -> false },
    onStopPreviewAudio: () -> Unit = {},
    onModelDeleted: (String) -> Unit = {},
    onWarmUpProfile: (VoiceProfile) -> Unit = {}
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val profile = viewModel.activeProfile
    val phrases by viewModel.phrases.collectAsStateWithLifecycle()
    val autoPregenEnabled by viewModel.autoPregenEnabled.collectAsStateWithLifecycle()
    val networkConfig by viewModel.networkConfig.collectAsStateWithLifecycle()
    val onnxEngineState by viewModel.onnxEngineState.collectAsStateWithLifecycle()
    val remoteModelCatalog by viewModel.remoteModelCatalog.collectAsStateWithLifecycle()
    val isRefreshingCatalog by viewModel.isRefreshingCatalog.collectAsStateWithLifecycle()
    val modelManager = remember(context) { OfflineVoiceModelManager(context) }
    val modelInstaller = remember(context) { OfflineVoiceModelInstaller(context) }
    val audioCache = remember(context) { SpeechAudioCache(context) }
    var modelRefreshKey by remember { mutableIntStateOf(0) }
    val modelStatuses = remember(modelRefreshKey, remoteModelCatalog) {
        modelManager.getModelStatuses(forceRefresh = true)
    }
    var downloadUrl by remember { mutableStateOf("") }
    var installMessage by remember { mutableStateOf<String?>(null) }
    var presetMessage by remember { mutableStateOf<String?>(null) }
    var isInstalling by remember { mutableStateOf(false) }
    var installProgress by remember { mutableFloatStateOf(0f) }
    var pendingInstallAction by remember { mutableStateOf<ModelInstallAction?>(null) }
    // 默认 null = 自动识别格式；仅当用户在高级选项中手动覆盖时才非空
    var selectedImportFormat by remember { mutableStateOf<OfflineVoiceModelFormat?>(null) }
    var showModelSelector by remember { mutableStateOf(false) }
    var showModelInstaller by remember { mutableStateOf(false) }
    var installerInitialTab by remember { mutableIntStateOf(1) }
    var showPresetPicker by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showClearCacheDialog by remember { mutableStateOf(false) }
    var cacheRefreshKey by remember { mutableIntStateOf(0) }
    var isPreGenerating by remember { mutableStateOf(false) }
    var preGenMessage by remember { mutableStateOf<String?>(null) }
    var netConfigMessage by remember { mutableStateOf<String?>(null) }
    val activeModelStatus =
        modelStatuses.firstOrNull { it.pack.id == modelManager.normalizeModelId(profile.modelId) }
            ?: modelStatuses.firstOrNull { it.isReady }
    val supportsPregen =
        profile.engineOrDefault == VoiceEngineType.OFFLINE_NEURAL || profile.engineOrDefault == VoiceEngineType.CLOUD_API
    val cacheSize = remember(cacheRefreshKey) {
        audioCache.cacheSizeBytes()
    }
    val coroutineScope = rememberCoroutineScope()
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    val fileImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            installerInitialTab = 0
            showModelInstaller = true
            isInstalling = true
            installProgress = 0f
            coroutineScope.launch {
                installMessage = resources.getString(R.string.voice_import_zip_message)
                val result = importModelFiles(
                    uris = uris,
                    forcedFormat = selectedImportFormat,
                    installer = modelInstaller,
                    modelManager = modelManager,
                    viewModel = viewModel,
                    currentSpeakerId = profile.speakerId,
                    onProgress = { installProgress = it * 0.92f })
                result.installedModelId?.let { installedId ->
                    installProgress = 0.95f
                    installMessage = resources.getString(R.string.voice_model_generating_preview)
                    onEnsureModelPreview(installedId)
                }
                installProgress = 1f
                installMessage = result.message
                if (result.shouldRefreshModels) {
                    modelRefreshKey++
                }
                isInstalling = false
            }
        } else {
            installerInitialTab = 0
            showModelInstaller = true
            installMessage = resources.getString(R.string.voice_import_zip_none)
        }
    }

    val folderImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            installerInitialTab = 0
            showModelInstaller = true
            isInstalling = true
            installProgress = 0f
            coroutineScope.launch {
                installMessage = resources.getString(R.string.voice_import_zip_message)
                val result = importModelFolder(
                    treeUri = treeUri,
                    forcedFormat = selectedImportFormat,
                    installer = modelInstaller,
                    modelManager = modelManager,
                    viewModel = viewModel,
                    currentSpeakerId = profile.speakerId,
                    onProgress = { installProgress = it * 0.92f })
                result.installedModelId?.let { installedId ->
                    installProgress = 0.95f
                    installMessage = resources.getString(R.string.voice_model_generating_preview)
                    onEnsureModelPreview(installedId)
                }
                installProgress = 1f
                installMessage = result.message
                if (result.shouldRefreshModels) {
                    modelRefreshKey++
                }
                isInstalling = false
            }
        } else {
            installerInitialTab = 0
            showModelInstaller = true
            installMessage = resources.getString(R.string.voice_import_folder_none)
        }
    }

    val configImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            presetMessage = importVoicePresetConfig(
                context = context, uri = uri, viewModel = viewModel, modelManager = modelManager
            )
        }
    }

    LaunchedEffect(Unit) {
        snapshotFlow {
            buildString {
                append(autoPregenEnabled)
                append('|')
                phrases.forEach { append(it.id).append(':').append(it.speech).append(';') }
                append('|')
                append(profile.synthFingerprint(networkConfig))
            }
        }.distinctUntilChanged().debounce(600.milliseconds).collect {
            val supports =
                profile.engineOrDefault == VoiceEngineType.OFFLINE_NEURAL || profile.engineOrDefault == VoiceEngineType.CLOUD_API
            if (autoPregenEnabled && supports && !isPreGenerating) {
                val eligible =
                    phrases.filter { it.speech.isNotBlank() && !it.hasAudio && !it.hasVideo }
                if (eligible.isNotEmpty()) {
                    preGenMessage = resources.getString(R.string.voice_pregen_auto_skip)
                    eligible.forEachIndexed { index, phrase ->
                        onSynthesizeOnly(phrase.speech, profile)
                        if (index % 3 == 0 || index == eligible.lastIndex) {
                            preGenMessage = resources.getString(
                                R.string.voice_pregen_progress, index + 1, eligible.size
                            )
                        }
                    }
                    preGenMessage = null
                }
            }
        }
    }

    fun generateAllPresetPhraseVoices() {
        val eligible = phrases.filter { it.speech.isNotBlank() && !it.hasAudio && !it.hasVideo }
        if (eligible.isEmpty()) {
            preGenMessage = resources.getString(R.string.voice_pregen_none)
            return
        }
        isPreGenerating = true
        preGenMessage = null
        coroutineScope.launch {
            var success = 0
            var failures = 0
            eligible.forEachIndexed { index, phrase ->
                val file = onSynthesizeOnly(phrase.speech, profile)
                if (file != null && file.length() > 0L) success++ else failures++
                preGenMessage = resources.getString(
                    R.string.voice_pregen_current, index + 1, eligible.size, phrase.label
                )
            }
            preGenMessage = if (failures > 0) {
                resources.getString(
                    R.string.voice_pregen_done_with_failures, success, failures, eligible.size
                )
            } else {
                resources.getString(R.string.voice_pregen_done, success, eligible.size)
            }
            isPreGenerating = false
        }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection), topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.voice_settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            stringResource(R.string.common_back)
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showMoreMenu = true }) {
                        Icon(
                            Icons.Filled.MoreVert, stringResource(R.string.voice_more_actions)
                        )
                    }
                    DropdownMenu(
                        expanded = showMoreMenu, onDismissRequest = { showMoreMenu = false }) {
                        if (profile.engineOrDefault != VoiceEngineType.DISABLED) {
                            DropdownMenuItem(text = {
                                Text(stringResource(R.string.voice_import_config))
                            }, onClick = {
                                showMoreMenu = false
                                configImportLauncher.launch(
                                    arrayOf("application/json", "text/*", "*/*")
                                )
                            }, leadingIcon = {
                                Icon(
                                    Icons.Filled.FileOpen, contentDescription = null
                                )
                            })
                            DropdownMenuItem(text = {
                                Text(stringResource(R.string.voice_share_preset))
                            }, onClick = {
                                showMoreMenu = false
                                context.shareVoicePresetFile(
                                    title = profile.name,
                                    content = viewModel.exportActiveProfile(modelManager)
                                )
                            }, leadingIcon = {
                                Icon(
                                    Icons.Filled.Share, contentDescription = null
                                )
                            })
                        }
                        DropdownMenuItem(text = {
                            Text(stringResource(R.string.voice_clear_cache))
                        }, onClick = {
                            showMoreMenu = false
                            showClearCacheDialog = true
                        }, leadingIcon = {
                            Icon(Icons.Filled.DeleteSweep, contentDescription = null)
                        })
                    }
                },
                scrollBehavior = scrollBehavior
            )
        }) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(
                    start = 16.dp,
                    top = 16.dp,
                    end = 16.dp,
                    bottom = if (profile.engineOrDefault != VoiceEngineType.DISABLED) {
                        104.dp
                    } else {
                        16.dp
                    }
                ), verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    SettingSection(
                        title = stringResource(R.string.voice_engine_section),
                        icon = Icons.Filled.GraphicEq
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            EngineSelector(
                                selected = profile.engineOrDefault, onSelect = { engine ->
                                    viewModel.updateActiveProfile(
                                        engine = engine,
                                        modelId = if (engine == VoiceEngineType.OFFLINE_NEURAL) {
                                            profile.modelId ?: modelStatuses.firstOrNull()?.pack?.id
                                        } else {
                                            null
                                        }
                                    )
                                })
                            if (profile.engineOrDefault == VoiceEngineType.DISABLED) {
                                Text(
                                    stringResource(R.string.voice_tts_disabled),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (profile.engineOrDefault == VoiceEngineType.OFFLINE_NEURAL) {
                                ModelSelectorEntryCard(
                                    activeModelStatus = activeModelStatus,
                                    onClick = { showModelSelector = true })
                                ModelInstallerEntryCard(
                                    installMessage = installMessage, onClick = {
                                        installerInitialTab = 1
                                        showModelInstaller = true
                                    })
                                if (activeModelStatus?.pack?.supportsSpeakerSelection == true) {
                                    val clampedSpeaker = profile.speakerId.coerceIn(
                                        0, activeModelStatus.pack.speakerCount - 1
                                    )
                                    val speakerMeta =
                                        activeModelStatus.pack.speakerMeta(clampedSpeaker)
                                    val speakerValueText = if (speakerMeta != null) {
                                        val tags = speakerMeta.tags.takeIf { it.isNotEmpty() }
                                            ?.joinToString(" · ")
                                        if (tags != null) {
                                            "${speakerMeta.name} (#$clampedSpeaker · $tags)"
                                        } else {
                                            "${speakerMeta.name} (#$clampedSpeaker)"
                                        }
                                    } else {
                                        "$clampedSpeaker / ${activeModelStatus.pack.speakerCount - 1}"
                                    }
                                    VoiceSlider(
                                        title = stringResource(R.string.voice_speaker),
                                        valueText = speakerValueText,
                                        value = clampedSpeaker.toFloat(),
                                        valueRange = 0f..(activeModelStatus.pack.speakerCount - 1).toFloat(),
                                        steps = (activeModelStatus.pack.speakerCount - 2).coerceAtLeast(
                                            0
                                        ),
                                        onValueChange = {
                                            viewModel.updateActiveProfile(speakerId = it.roundToInt())
                                        })
                                }
                            }
                            if (profile.engineOrDefault == VoiceEngineType.CLOUD_API) {
                                NetworkApiConfigCard(
                                    config = networkConfig,
                                    message = netConfigMessage,
                                    onSave = { config ->
                                        viewModel.saveNetworkConfig(config)
                                        netConfigMessage = if (config.isUsable) {
                                            resources.getString(R.string.voice_network_saved_hint)
                                        } else {
                                            resources.getString(
                                                R.string.voice_network_incomplete_hint
                                            )
                                        }
                                    })
                                if (!networkConfig.isUsable) {
                                    Text(
                                        stringResource(R.string.voice_network_fallback_hint),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
                if (profile.engineOrDefault != VoiceEngineType.DISABLED) {
                    item {
                        SettingSection(
                            title = stringResource(R.string.voice_voice_params),
                            icon = Icons.Filled.Tune
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                VoicePresetSummaryCard(
                                    activeProfile = profile,
                                    importMessage = presetMessage,
                                    onClick = { showPresetPicker = true })
                                ExpressiveOutlinedTextField(
                                    value = profile.name,
                                    onValueChange = { viewModel.updateActiveProfile(name = it) },
                                    label = { Text(stringResource(R.string.voice_preset_name)) },
                                    lineLimits = TextFieldLineLimits.SingleLine,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                FilledTonalButton(
                                    onClick = viewModel::resetActiveProfileParameters,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Filled.Refresh, contentDescription = null)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(stringResource(R.string.voice_reset_params))
                                }
                                VoiceSlider(
                                    title = stringResource(R.string.voice_age),
                                    valueText = when {
                                        profile.age < 0.35f -> stringResource(R.string.voice_age_younger)
                                        profile.age > 0.68f -> stringResource(R.string.voice_age_mature)
                                        else -> stringResource(R.string.voice_age_natural)
                                    },
                                    value = profile.age,
                                    valueRange = 0f..1f,
                                    onValueChange = { viewModel.updateActiveProfile(age = it) })
                                VoiceSlider(
                                    title = stringResource(R.string.voice_speed),
                                    valueText = "${(profile.speechRate * 100).roundToInt()}%",
                                    value = profile.speechRate,
                                    valueRange = 0.75f..1.25f,
                                    onValueChange = {
                                        viewModel.updateActiveProfile(speechRate = it)
                                    })
                                VoiceSlider(
                                    title = stringResource(R.string.voice_pitch),
                                    valueText = "${(profile.pitch * 100).roundToInt()}%",
                                    value = profile.pitch,
                                    valueRange = 0.85f..1.15f,
                                    onValueChange = {
                                        viewModel.updateActiveProfile(pitch = it)
                                    })
                                VoiceSlider(
                                    title = stringResource(R.string.voice_warmth),
                                    valueText = "${(profile.warmth * 100).roundToInt()}%",
                                    value = profile.warmth,
                                    valueRange = 0f..1f,
                                    onValueChange = {
                                        viewModel.updateActiveProfile(warmth = it)
                                    })
                                VoiceSlider(
                                    title = stringResource(R.string.voice_expressiveness),
                                    valueText = "${(profile.expressiveness * 100).roundToInt()}%",
                                    value = profile.expressiveness,
                                    valueRange = 0f..1f,
                                    onValueChange = {
                                        viewModel.updateActiveProfile(expressiveness = it)
                                    })
                            }
                        }
                    }
                    if (supportsPregen) {
                        item {
                            SettingSection(
                                title = stringResource(R.string.voice_pregen_section),
                                icon = Icons.Filled.RecordVoiceOver
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text(
                                        stringResource(R.string.voice_pregen_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Button(
                                        onClick = ::generateAllPresetPhraseVoices,
                                        enabled = !isPreGenerating,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        if (isPreGenerating) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.width(20.dp), strokeWidth = 2.dp
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                        }
                                        Text(
                                            if (isPreGenerating) {
                                                stringResource(R.string.voice_pregen_button_running)
                                            } else {
                                                stringResource(R.string.voice_pregen_button)
                                            }
                                        )
                                    }
                                    preGenMessage?.let {
                                        Text(
                                            text = it,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                stringResource(R.string.voice_pregen_auto_title),
                                                style = MaterialTheme.typography.bodyMedium
                                            )
                                            Text(
                                                stringResource(R.string.voice_pregen_auto_desc),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Switch(
                                            checked = autoPregenEnabled,
                                            onCheckedChange = viewModel::setAutoPregenEnabled
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (profile.engineOrDefault != VoiceEngineType.DISABLED) {
                Button(
                    onClick = {
                        val previewText = resolvePreviewSentence(
                            context = context,
                            resources = resources,
                            profile = profile,
                            activeModelStatus = activeModelStatus
                        )
                        onPreview(previewText)
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.voice_preview_button))
                }
            }
        }
    }

    if (showClearCacheDialog) {
        AlertDialog(
            onDismissRequest = { showClearCacheDialog = false },
            title = { Text(stringResource(R.string.voice_clear_cache)) },
            text = {
                Text(
                    stringResource(
                        R.string.voice_clear_cache_message, cacheSize.formatBytes()
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    audioCache.clear()
                    cacheRefreshKey++
                    showClearCacheDialog = false
                    Toast.makeText(
                        context,
                        resources.getString(R.string.voice_cache_cleared),
                        Toast.LENGTH_SHORT
                    ).show()
                }) { Text(stringResource(R.string.timeline_clear)) }
            },
            dismissButton = {
                TextButton(onClick = { showClearCacheDialog = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            })
    }

    pendingInstallAction?.let { installAction ->
        ModelComplianceDialog(onDismiss = { pendingInstallAction = null }, onConfirm = {
            when (installAction) {
                is ModelInstallAction.ImportFiles -> {
                    fileImportLauncher.launch(arrayOf("*/*"))
                }

                is ModelInstallAction.ImportFolder -> {
                    folderImportLauncher.launch(null)
                }

                is ModelInstallAction.DownloadArchive -> {
                    isInstalling = true
                    installProgress = 0f
                    coroutineScope.launch {
                        installMessage = resources.getString(
                            R.string.voice_download_install_message
                        )
                        val result = downloadModelArchive(
                            url = downloadUrl,
                            forcedFormat = selectedImportFormat,
                            installer = modelInstaller,
                            viewModel = viewModel,
                            onProgress = { installProgress = it * 0.92f })
                        result.installedModelId?.let { installedId ->
                            installProgress = 0.95f
                            installMessage =
                                resources.getString(R.string.voice_model_generating_preview)
                            onEnsureModelPreview(installedId)
                        }
                        installProgress = 1f
                        installMessage = result.message
                        if (result.shouldRefreshModels) {
                            modelRefreshKey++
                        }
                        isInstalling = false
                    }
                }
            }
            pendingInstallAction = null
        })
    }

    if (showPresetPicker) {
        VoicePresetPickerDialog(
            profiles = viewModel.profiles,
            activeProfileId = profile.id,
            canDelete = viewModel.profiles.size > 1,
            onDismiss = { showPresetPicker = false },
            onSelect = { id ->
                viewModel.setActiveProfile(id)
                showPresetPicker = false
            },
            onDuplicate = viewModel::duplicateActiveProfile,
            onDelete = viewModel::deleteProfile
        )
    }

    if (showModelSelector) {
        ModelSelectorDialog(
            activeModelId = profile.modelId,
            modelStatuses = modelStatuses,
            autoLanguageRoutingEnabled = profile.isAutoLanguageRoutingEnabled,
            languageOverrides = profile.languageOverridesOrEmpty,
            onnxEngineState = onnxEngineState,
            audioCache = audioCache,
            cacheRefreshKey = cacheRefreshKey,
            onInstallEngine = viewModel::installOnnxEngine,
            onCommitSelection = { status ->
                val nextSpeakerId = profile.speakerId.coerceIn(0, status.pack.speakerCount - 1)
                viewModel.updateActiveProfile(
                    engine = VoiceEngineType.OFFLINE_NEURAL,
                    modelId = status.pack.id,
                    speakerId = nextSpeakerId
                )
                onWarmUpProfile(viewModel.activeProfile)
            },
            onRenameModel = { modelId, alias ->
                modelManager.setModelAlias(modelId, alias)
                modelRefreshKey++
            },
            onDeleteModel = { status ->
                val result = deleteVoiceModel(
                    context = context,
                    status = status,
                    modelManager = modelManager,
                    viewModel = viewModel,
                    activeModelId = profile.modelId,
                    onModelDeleted = onModelDeleted
                )
                installMessage = result.message
                if (result.shouldRefreshModels) {
                    modelRefreshKey++
                    cacheRefreshKey++
                }
            },
            onAutoLanguageRoutingEnabledChange = viewModel::setAutoLanguageRoutingEnabled,
            onSelectLanguageBinding = viewModel::setLanguageModelOverride,
            onEnsureModelPreview = onEnsureModelPreview,
            onPlayPreviewFile = onPlayPreviewFile,
            onStopPreviewAudio = onStopPreviewAudio,
            onOpenInstaller = {
                showModelSelector = false
                installerInitialTab = 1
                showModelInstaller = true
            },
            onDismiss = { showModelSelector = false })
    }

    if (showModelInstaller) {
        ModelInstallerDialog(
            remoteModelCatalog = remoteModelCatalog,
            modelStatuses = modelStatuses,
            isRefreshingCatalog = isRefreshingCatalog,
            isInstalling = isInstalling,
            installProgress = installProgress,
            installMessage = installMessage,
            selectedImportFormat = selectedImportFormat,
            downloadUrl = downloadUrl,
            onnxEngineState = onnxEngineState,
            initialTab = installerInitialTab,
            onRefreshCatalog = { viewModel.refreshRemoteModelCatalog(force = true) },
            onInstallEngine = viewModel::installOnnxEngine,
            onImportFormatSelect = { selectedImportFormat = it },
            onDownloadUrlChange = { downloadUrl = it },
            onImportFilesClick = { pendingInstallAction = ModelInstallAction.ImportFiles },
            onImportFolderClick = { pendingInstallAction = ModelInstallAction.ImportFolder },
            onDownloadClick = { pendingInstallAction = ModelInstallAction.DownloadArchive },
            onInstallRemote = { entry ->
                isInstalling = true
                installProgress = 0f
                coroutineScope.launch {
                    installMessage = resources.getString(
                        R.string.voice_download_install_message
                    )
                    val result = installRemoteVoiceModel(
                        entry = entry,
                        installer = modelInstaller,
                        viewModel = viewModel,
                        currentSpeakerId = profile.speakerId,
                        onProgress = { installProgress = it * 0.92f })
                    result.installedModelId?.let { installedId ->
                        installProgress = 0.95f
                        installMessage =
                            resources.getString(R.string.voice_model_generating_preview)
                        onEnsureModelPreview(installedId)
                    }
                    installProgress = 1f
                    installMessage = result.message
                    if (result.shouldRefreshModels) {
                        modelRefreshKey++
                    }
                    isInstalling = false
                }
            },
            onDismiss = { showModelInstaller = false })
    }
}

private fun VoiceProfile.synthFingerprint(networkConfig: NetworkTtsConfig): String {
    return buildString {
        append(engineOrDefault.name).append('|')
        append(modelId.orEmpty()).append('|')
        append(speakerId).append('|')
        append(age).append('|')
        append(speechRate).append('|')
        append(pitch).append('|')
        append(warmth).append('|')
        append(expressiveness).append('|')
        append(isAutoLanguageRoutingEnabled).append('|')
        languageOverridesOrEmpty.entries.sortedBy { it.key }.forEach { (lang, binding) ->
            append(lang).append('=').append(binding.modelId).append(':').append(binding.speakerId)
                .append(';')
        }
        if (engineOrDefault == VoiceEngineType.CLOUD_API) {
            append(networkConfig.baseUrl).append('|')
            append(networkConfig.modelId).append('|')
            append(networkConfig.voiceId)
        }
    }
}

/**
 * 试听时按当前端侧模型支持的语言匹配试听句，避免在中文界面下试听英文/日文模型时误触发跨语言回退。
 */
private fun resolvePreviewSentence(
    context: android.content.Context,
    resources: android.content.res.Resources,
    profile: VoiceProfile,
    activeModelStatus: OfflineVoiceModelStatus?
): String {
    if (profile.engineOrDefault != VoiceEngineType.OFFLINE_NEURAL || activeModelStatus == null || !activeModelStatus.isReady || activeModelStatus.isLanguageUnknown) {
        return resources.getString(R.string.voice_preview_text)
    }
    val appTag = AppLocaleStore.readTag(context) ?: AppLocaleStore.systemLanguageTag(context)
    if (activeModelStatus.supportsLanguage(appTag)) {
        return resources.getString(R.string.voice_preview_text)
    }
    val primaryLang = activeModelStatus.supportedLanguages.firstOrNull().orEmpty()
    val targetTag = when {
        primaryLang.equals("zh-TW", ignoreCase = true) || primaryLang.equals(
            "zh-HK",
            ignoreCase = true
        ) -> "zh-TW"

        canonicalLanguageBucket(primaryLang) == "zh" -> "zh-CN"
        canonicalLanguageBucket(primaryLang) == "ja" -> "ja"
        canonicalLanguageBucket(primaryLang) == "en" -> "en"
        else -> return resources.getString(R.string.voice_preview_text)
    }
    return runCatching {
        val config = android.content.res.Configuration(context.resources.configuration)
        config.setLocale(java.util.Locale.forLanguageTag(targetTag))
        context.createConfigurationContext(config).getString(R.string.voice_preview_text)
    }.getOrElse { resources.getString(R.string.voice_preview_text) }
}

private fun Long.formatBytes(): String {
    return when {
        this >= 1024 * 1024 -> "%.1f MB".format(this / (1024f * 1024f))
        this >= 1024 -> "%.1f KB".format(this / 1024f)
        else -> "$this B"
    }
}
