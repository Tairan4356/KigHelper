package com.ziegler.kighelper.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ziegler.kighelper.R
import com.ziegler.kighelper.data.DefaultContent
import com.ziegler.kighelper.data.Phrase
import com.ziegler.kighelper.data.PhraseRepository
import com.ziegler.kighelper.data.voice.DEFAULT_PROFILE_ID
import com.ziegler.kighelper.data.voice.LanguageVoiceBinding
import com.ziegler.kighelper.data.voice.NetworkTtsConfig
import com.ziegler.kighelper.data.voice.NetworkTtsRepository
import com.ziegler.kighelper.data.voice.VoiceEngineType
import com.ziegler.kighelper.data.voice.VoiceModelCatalogRepository
import com.ziegler.kighelper.data.voice.VoicePresetShare
import com.ziegler.kighelper.data.voice.VoiceProfile
import com.ziegler.kighelper.data.voice.VoiceProfileRepository
import com.ziegler.kighelper.i18n.AppLocaleStore
import com.ziegler.kighelper.utils.voice.OfflineVoiceModelManager
import com.ziegler.kighelper.utils.voice.OnnxEngineInstaller
import com.ziegler.kighelper.utils.voice.OnnxEngineState
import com.ziegler.kighelper.utils.voice.RemoteVoiceModelCatalogEntry
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 语音设置 ViewModel
 * 使用 @HiltViewModel 注解，支持依赖注入
 */
@HiltViewModel
class VoiceViewModel @Inject constructor(
    private val repository: VoiceProfileRepository,
    private val phraseRepository: PhraseRepository,
    private val networkTtsRepository: NetworkTtsRepository,
    private val onnxEngineInstaller: OnnxEngineInstaller,
    @ApplicationContext private val appContext: Context
) : ViewModel() {
    val profiles: List<VoiceProfile>
        field = mutableStateListOf<VoiceProfile>()

    private val _phrases = MutableStateFlow<List<Phrase>>(emptyList())
    val phrases: StateFlow<List<Phrase>> = _phrases.asStateFlow()

    private val _autoPregenEnabled = MutableStateFlow(false)
    val autoPregenEnabled: StateFlow<Boolean> = _autoPregenEnabled.asStateFlow()

    private val _networkConfig = MutableStateFlow(networkTtsRepository.getConfig())
    val networkConfig: StateFlow<NetworkTtsConfig> = _networkConfig.asStateFlow()

    val onnxEngineState: StateFlow<OnnxEngineState> = onnxEngineInstaller.state

    private val _remoteModelCatalog = MutableStateFlow(
        VoiceModelCatalogRepository.getCachedCatalog(appContext)
    )
    val remoteModelCatalog: StateFlow<List<RemoteVoiceModelCatalogEntry>> =
        _remoteModelCatalog.asStateFlow()

    private val _isRefreshingCatalog = MutableStateFlow(false)
    val isRefreshingCatalog: StateFlow<Boolean> = _isRefreshingCatalog.asStateFlow()

    fun refreshRemoteModelCatalog(force: Boolean = false) {
        if (_isRefreshingCatalog.value) return
        viewModelScope.launch {
            _isRefreshingCatalog.value = true
            try {
                VoiceModelCatalogRepository.refreshCatalog(appContext, force).onSuccess { catalog ->
                    _remoteModelCatalog.value = catalog
                }
            } finally {
                _isRefreshingCatalog.value = false
            }
        }
    }

    fun refreshOnnxEngineState() {
        onnxEngineInstaller.refreshState()
    }

    fun installOnnxEngine() {
        if (onnxEngineState.value is OnnxEngineState.Installing) return
        viewModelScope.launch {
            onnxEngineInstaller.install()
        }
    }

    var activeProfileId by mutableStateOf(DEFAULT_PROFILE_ID)
        private set

    val activeProfile: VoiceProfile
        get() = profiles.firstOrNull { it.id == activeProfileId } ?: profiles.firstOrNull()
        ?: DefaultContent.voiceProfiles(AppLocaleStore.currentLocalizedContext(appContext)).first()

    init {
        loadProfiles()
        viewModelScope.launch {
            phraseRepository.observePhrases().collect { _phrases.value = it }
        }
        viewModelScope.launch {
            _autoPregenEnabled.value = repository.getAutoPregenEnabled()
        }
        refreshRemoteModelCatalog(force = false)
    }

    fun setActiveProfile(id: String) {
        if (profiles.none { it.id == id }) return
        activeProfileId = id
        viewModelScope.launch {
            repository.setActiveProfileId(id)
        }
    }

    fun updateActiveProfile(
        name: String = activeProfile.name,
        engine: VoiceEngineType = activeProfile.engineOrDefault,
        modelId: String? = activeProfile.modelId,
        speakerId: Int = activeProfile.speakerId,
        age: Float = activeProfile.age,
        speechRate: Float = activeProfile.speechRate,
        pitch: Float = activeProfile.pitch,
        warmth: Float = activeProfile.warmth,
        expressiveness: Float = activeProfile.expressiveness,
        kigvpkNoiseScale: Float? = activeProfile.kigvpkNoiseScale,
        kigvpkNoiseW: Float? = activeProfile.kigvpkNoiseW,
        kigvpkLengthScale: Float? = activeProfile.kigvpkLengthScale,
        kigvpkSentenceSilenceSec: Float? = activeProfile.kigvpkSentenceSilenceSec,
        languageModelOverrides: Map<String, LanguageVoiceBinding>? = activeProfile.languageModelOverrides,
        autoLanguageRoutingEnabled: Boolean = activeProfile.isAutoLanguageRoutingEnabled
    ) {
        val current = activeProfile
        val updated = current.copy(
            name = name.trim().ifEmpty { current.name },
            engine = engine,
            modelId = modelId,
            speakerId = speakerId.coerceAtLeast(0),
            age = age.coerceIn(0f, 1f),
            speechRate = speechRate.coerceIn(0.75f, 1.25f),
            pitch = pitch.coerceIn(0.85f, 1.15f),
            warmth = warmth.coerceIn(0f, 1f),
            expressiveness = expressiveness.coerceIn(0f, 1f),
            kigvpkNoiseScale = kigvpkNoiseScale,
            kigvpkNoiseW = kigvpkNoiseW,
            kigvpkLengthScale = kigvpkLengthScale,
            kigvpkSentenceSilenceSec = kigvpkSentenceSilenceSec,
            languageModelOverrides = languageModelOverrides?.takeIf { it.isNotEmpty() },
            autoLanguageRoutingEnabled = autoLanguageRoutingEnabled
        )
        val index = profiles.indexOfFirst { it.id == current.id }
        if (index == -1) return

        profiles[index] = updated
        persistProfiles()
    }

    fun setAutoLanguageRoutingEnabled(enabled: Boolean) {
        updateActiveProfile(autoLanguageRoutingEnabled = enabled)
    }

    fun setLanguageModelOverride(languageCode: String, binding: LanguageVoiceBinding?) {
        val updated = activeProfile.languageOverridesOrEmpty.toMutableMap()
        if (binding == null) {
            updated.remove(languageCode)
        } else {
            updated[languageCode] = binding
        }
        updateActiveProfile(languageModelOverrides = updated.takeIf { it.isNotEmpty() })
    }

    fun duplicateActiveProfile() {
        val source = activeProfile
        val copy = source.copy(
            id = java.util.UUID.randomUUID().toString(),
            name = AppLocaleStore.currentLocalizedContext(appContext)
                .getString(R.string.voice_profile_copy_name, source.name)
        )
        profiles.add(copy)
        setActiveProfile(copy.id)
        persistProfiles()
    }

    fun deleteProfile(id: String) {
        if (profiles.size <= 1) return
        val index = profiles.indexOfFirst { it.id == id }
        if (index == -1) return

        profiles.removeAt(index)
        if (activeProfileId == id) {
            activeProfileId = profiles.firstOrNull()?.id ?: DEFAULT_PROFILE_ID
            viewModelScope.launch {
                repository.setActiveProfileId(activeProfileId)
            }
        }
        persistProfiles()
    }

    fun resetActiveProfileParameters() {
        updateActiveProfile(
            speakerId = 0,
            age = 0.45f,
            speechRate = 1.0f,
            pitch = 1.0f,
            warmth = 0.55f,
            expressiveness = 0.45f,
            kigvpkNoiseScale = null,
            kigvpkNoiseW = null,
            kigvpkLengthScale = null,
            kigvpkSentenceSilenceSec = null
        )
    }

    fun importProfile(
        content: String, modelManager: OfflineVoiceModelManager
    ): VoicePresetImportResult {
        val importedPreset =
            VoicePresetShare.importPreset(content) ?: return VoicePresetImportResult.InvalidFile
        var imported = importedPreset.profile
        if (imported.engineOrDefault == VoiceEngineType.OFFLINE_NEURAL) {
            // 导入端侧预设时必须先匹配到本机模型，否则保存后会出现不可试听的配置。
            val matchedModel = modelManager.resolveSharedModelRef(importedPreset.model)
                ?: modelManager.getModelStatus(imported.modelId)
                    ?.takeIf { it.isReady && it.isRuntimeCompatible }
            if (matchedModel == null) {
                return VoicePresetImportResult.MissingModel(
                    modelName = importedPreset.model?.name, modelId = imported.modelId
                )
            }
            imported = imported.copy(
                modelId = matchedModel.pack.id,
                speakerId = imported.speakerId.coerceIn(0, matchedModel.pack.speakerCount - 1)
            )
        }
        profiles.add(imported)
        setActiveProfile(imported.id)
        persistProfiles()
        return VoicePresetImportResult.Success
    }

    fun exportActiveProfile(modelManager: OfflineVoiceModelManager): String {
        return VoicePresetShare.export(
            profile = activeProfile,
            modelRef = activeProfile.modelId?.let { modelManager.buildSharedModelRef(it) })
    }

    fun setAutoPregenEnabled(enabled: Boolean) {
        _autoPregenEnabled.value = enabled
        viewModelScope.launch {
            repository.setAutoPregenEnabled(enabled)
        }
    }

    fun saveNetworkConfig(config: NetworkTtsConfig) {
        networkTtsRepository.saveConfig(config)
        _networkConfig.value = config
    }

    fun ensureLocalizedDefaults() {
        viewModelScope.launch {
            repository.ensureDefaults()
            loadProfiles()
        }
    }

    private fun loadProfiles() {
        viewModelScope.launch {
            val loadedProfiles = repository.getProfiles()
            val loadedActiveProfileId = repository.getActiveProfileId()
            profiles.clear()
            profiles.addAll(loadedProfiles)
            activeProfileId = if (loadedProfiles.any { it.id == loadedActiveProfileId }) {
                loadedActiveProfileId
            } else {
                loadedProfiles.firstOrNull()?.id ?: DEFAULT_PROFILE_ID
            }
        }
    }

    private fun persistProfiles() {
        val snapshot = profiles.toList()
        viewModelScope.launch {
            repository.saveProfiles(snapshot)
        }
    }
}

sealed class VoicePresetImportResult {
    data object Success : VoicePresetImportResult()
    data object InvalidFile : VoicePresetImportResult()
    data class MissingModel(val modelName: String?, val modelId: String?) :
        VoicePresetImportResult()
}
