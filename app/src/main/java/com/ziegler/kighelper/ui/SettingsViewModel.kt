package com.ziegler.kighelper.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ziegler.kighelper.R
import com.ziegler.kighelper.data.AppSettings
import com.ziegler.kighelper.data.FontCatalog
import com.ziegler.kighelper.data.FontCatalogItem
import com.ziegler.kighelper.data.FontRepository
import com.ziegler.kighelper.data.PlaybackDevice
import com.ziegler.kighelper.data.PlaybackDeviceProvider
import com.ziegler.kighelper.data.SettingsRepository
import com.ziegler.kighelper.data.camera.CameraAppInfo
import com.ziegler.kighelper.data.camera.CameraAppResolver
import com.ziegler.kighelper.data.camera.CameraProvider
import com.ziegler.kighelper.data.voice.TtsLanguageOption
import com.ziegler.kighelper.i18n.AppLocaleStore
import com.ziegler.kighelper.utils.FontManager
import com.ziegler.kighelper.utils.InstalledFont
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class FontDownloadState(
    val isDownloading: Boolean = false,
    val currentFont: String = "",
    val currentWeight: String = "",
    val progress: Float = 0f,
    val totalWeights: Int = 0,
    val completedWeights: Int = 0,
    val error: String? = null,
    val snackbarMessage: String? = null,
    val snackbarIsError: Boolean = false
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val fontRepository: FontRepository,
    private val cameraAppResolver: CameraAppResolver,
    private val application: Application,
    playbackDeviceProvider: PlaybackDeviceProvider
) : ViewModel() {

    val settings: StateFlow<AppSettings> = settingsRepository.settings as StateFlow<AppSettings>

    val playbackDevices: StateFlow<List<PlaybackDevice>> = playbackDeviceProvider.devices

    private val _fontCatalog = MutableStateFlow<FontCatalog?>(null)
    val fontCatalog: StateFlow<FontCatalog?> = _fontCatalog.asStateFlow()

    private val _installedFonts = MutableStateFlow<List<InstalledFont>>(emptyList())
    val installedFonts: StateFlow<List<InstalledFont>> = _installedFonts.asStateFlow()

    private val _downloadState = MutableStateFlow(FontDownloadState())
    val downloadState: StateFlow<FontDownloadState> = _downloadState.asStateFlow()

    private val _isLoadingCatalog = MutableStateFlow(false)
    val isLoadingCatalog: StateFlow<Boolean> = _isLoadingCatalog.asStateFlow()

    private val _cameraApps = MutableStateFlow<List<CameraAppInfo>>(emptyList())
    val cameraApps: StateFlow<List<CameraAppInfo>> = _cameraApps.asStateFlow()

    init {
        loadFontCatalog()
    }

    /** ViewModel 不持有 Activity，文案按当前应用语言单独取资源。 */
    private fun localizedString(resId: Int, vararg args: Any): String {
        return AppLocaleStore.currentLocalizedContext(application).getString(resId, *args)
    }

    fun updateTtsLanguage(option: TtsLanguageOption) {
        settingsRepository.updateTtsLanguage(option)
    }

    fun refreshCameraApps() {
        viewModelScope.launch {
            _cameraApps.value = withContext(Dispatchers.IO) {
                cameraAppResolver.availableLaunchableApps()
            }
        }
    }

    fun isCameraActivityAvailable(packageName: String?, activityName: String?): Boolean {
        return cameraAppResolver.isActivityAvailable(packageName, activityName)
    }

    fun loadFontCatalog() {
        viewModelScope.launch {
            _isLoadingCatalog.value = true
            val result = fontRepository.fetchFontCatalog()
            result.onSuccess { catalog ->
                _fontCatalog.value = catalog
            }
            _isLoadingCatalog.value = false
            refreshInstalledFonts()
        }
    }

    fun refreshInstalledFonts() {
        viewModelScope.launch {
            _installedFonts.value = withContext(Dispatchers.IO) {
                val catalog = _fontCatalog.value?.fonts
                FontManager.getInstalledFonts(application, catalog)
            }
        }
    }

    fun downloadFont(font: FontCatalogItem) {
        if (_downloadState.value.isDownloading) return

        viewModelScope.launch {
            _downloadState.value = FontDownloadState(
                isDownloading = true,
                currentFont = font.displayName,
                totalWeights = font.weights.size
            )

            val result = fontRepository.downloadAllWeights(
                font = font,
                onFontProgress = { index, total, weight ->
                    _downloadState.update {
                        it.copy(
                            completedWeights = index,
                            currentWeight = weight.label,
                            progress = index.toFloat() / total
                        )
                    }
                },
                onWeightProgress = { progress ->
                    _downloadState.update {
                        val baseProgress = it.completedWeights.toFloat() / it.totalWeights
                        val weightProgress = progress / it.totalWeights
                        it.copy(progress = baseProgress + weightProgress)
                    }
                })

            result.onSuccess {
                _downloadState.update {
                    it.copy(
                        isDownloading = false,
                        completedWeights = it.totalWeights,
                        progress = 1f,
                        snackbarMessage = localizedString(
                            R.string.settings_font_download_success, font.displayName
                        ),
                        snackbarIsError = false
                    )
                }
                refreshInstalledFonts()
            }

            result.onFailure { error ->
                _downloadState.update {
                    it.copy(
                        isDownloading = false,
                        error = error.message ?: "Download failed",
                        snackbarMessage = localizedString(
                            R.string.settings_font_download_failed,
                            error.message ?: "Download failed"
                        ),
                        snackbarIsError = true
                    )
                }
            }
        }
    }

    fun deleteFont(font: FontCatalogItem) {
        viewModelScope.launch {
            fontRepository.deleteFont(font)
            refreshInstalledFonts()
        }
    }

    fun deleteInstalledFont(font: InstalledFont) {
        viewModelScope.launch {
            val isCurrentlySelected = settings.value.selectedCustomFont == font.baseName
            for (fileName in font.files) {
                FontManager.deleteFontFile(application, fileName)
            }
            if (isCurrentlySelected) {
                selectCustomFont(null)
            }
            refreshInstalledFonts()
        }
    }

    fun importFont(uri: Uri) {
        viewModelScope.launch {
            val fileName = getFileNameFromUri(uri) ?: return@launch
            val result = FontManager.saveFontFileFromUri(application, uri, fileName)
            result.onSuccess {
                refreshInstalledFonts()
            }
        }
    }

    private suspend fun getFileNameFromUri(uri: Uri): String? {
        return withContext(Dispatchers.IO) {
            try {
                val cursor = application.contentResolver.query(uri, null, null, null, null)
                cursor?.use {
                    if (it.moveToFirst()) {
                        val nameIndex =
                            it.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        if (nameIndex >= 0) {
                            return@withContext it.getString(nameIndex)
                        }
                    }
                }
                uri.lastPathSegment
            } catch (_: Exception) {
                uri.lastPathSegment
            }
        }
    }

    fun selectCustomFont(fontName: String?) {
        settingsRepository.updateSelectedCustomFont(fontName)
    }

    fun updatePlaybackDevice(id: Int) {
        settingsRepository.updatePlaybackDeviceId(id)
    }

    fun updateFontSize(size: Float) {
        settingsRepository.updateFontSize(size)
    }

    fun updateFontType(type: Int) {
        settingsRepository.updateFontType(type)
    }

    fun updateFontWeight(weight: Int) {
        settingsRepository.updateFontWeight(weight)
    }

    fun updateDarkMode(mode: Int) {
        settingsRepository.updateDarkMode(mode)
    }

    fun updateColorMode(mode: Int) {
        settingsRepository.updateColorMode(mode)
    }

    fun updatePresetColorIndex(index: Int) {
        settingsRepository.updatePresetColorIndex(index)
    }

    fun updateCustomColor(color: Long) {
        settingsRepository.updateCustomColor(color)
    }

    fun updateHapticFeedback(enabled: Boolean) {
        settingsRepository.updateHapticFeedback(enabled)
    }

    fun updateNotificationEnabled(enabled: Boolean) {
        settingsRepository.updateNotificationEnabled(enabled)
    }

    fun updateBluetoothLyricsEnabled(enabled: Boolean) {
        settingsRepository.updateBluetoothLyricsEnabled(enabled)
    }

    fun updateBluetoothLyricsTimeoutSeconds(seconds: Long) {
        settingsRepository.updateBluetoothLyricsTimeoutSeconds(seconds)
    }

    fun updateLockScreenEnabled(enabled: Boolean) {
        settingsRepository.updateLockScreenEnabled(enabled)
    }

    fun updateDisplayColorInverted(inverted: Boolean) {
        settingsRepository.updateDisplayColorInverted(inverted)
    }

    fun updateDisplayHintText(text: String) {
        settingsRepository.updateDisplayHintText(text)
    }

    fun updatePredictiveBackEnabled(enabled: Boolean) {
        settingsRepository.updatePredictiveBackEnabled(enabled)
    }

    fun updateAppLanguage(tag: String?) {
        settingsRepository.updateAppLanguage(tag)
    }

    fun refreshAppLanguage() {
        settingsRepository.refreshAppLanguage()
    }

    fun updateNavigationOrder(order: List<String>) {
        settingsRepository.updateNavigationOrder(order)
    }

    fun updateNavigationPageEnabled(route: String, enabled: Boolean) {
        settingsRepository.updateNavigationPageEnabled(route, enabled)
    }

    fun updateSocialCardVisible(visible: Boolean) {
        settingsRepository.updateSocialCardVisible(visible)
    }

    fun updateCameraProvider(provider: CameraProvider) {
        settingsRepository.updateCameraProvider(provider)
    }

    fun updateThirdPartyCamera(packageName: String?, activityName: String?) {
        settingsRepository.updateThirdPartyCamera(packageName, activityName)
    }

    fun updateCameraGridEnabled(enabled: Boolean) {
        settingsRepository.updateCameraGridEnabled(enabled)
    }

    fun updateWritePhotoLocation(enabled: Boolean) {
        settingsRepository.updateWritePhotoLocation(enabled)
    }

    fun updateLivePhotoEnabled(enabled: Boolean) {
        settingsRepository.updateLivePhotoEnabled(enabled)
    }

    fun updateCameraCompatibilityMode(enabled: Boolean) {
        settingsRepository.updateCameraCompatibilityMode(enabled)
    }
}
