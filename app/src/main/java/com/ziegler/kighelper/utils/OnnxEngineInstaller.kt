package com.ziegler.kighelper.utils

import android.content.Context
import androidx.core.content.edit
import com.lhtstudio.kigtts.app.data.EspeakData
import com.lhtstudio.kigtts.app.data.EspeakInstallProgress
import com.ziegler.kighelper.R
import com.ziegler.kighelper.i18n.UiText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

enum class OnnxEngineInstallPhase {
    DOWNLOADING, VERIFYING, INSTALLING
}

sealed interface OnnxEngineState {
    data class Installed(val version: String? = null) : OnnxEngineState

    data object NotInstalled : OnnxEngineState

    data class Installing(
        val phase: OnnxEngineInstallPhase, val progress: Float, val message: UiText? = null
    ) : OnnxEngineState

    data class Failed(val message: UiText) : OnnxEngineState
}

interface OnnxEngineInstaller {
    val state: StateFlow<OnnxEngineState>

    fun isInstalled(): Boolean

    suspend fun install()
}

class BundledOnnxEngineInstaller(context: Context) : OnnxEngineInstaller {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _state = MutableStateFlow<OnnxEngineState>(
        if (isInstalled()) {
            OnnxEngineState.Installed(version = "bundled")
        } else {
            OnnxEngineState.NotInstalled
        }
    )
    override val state: StateFlow<OnnxEngineState> = _state.asStateFlow()

    override fun isInstalled(): Boolean {
        return prefs.getBoolean(KEY_INSTALLED, false) && EspeakData.isReady(appContext)
    }

    override suspend fun install() {
        if (isInstalled()) {
            _state.value = OnnxEngineState.Installed(version = "bundled")
            return
        }

        if (EspeakData.isReady(appContext)) {
            prefs.edit { putBoolean(KEY_INSTALLED, true) }
            _state.value = OnnxEngineState.Installed(version = "bundled")
            return
        }

        _state.value = OnnxEngineState.Installing(
            phase = OnnxEngineInstallPhase.DOWNLOADING, progress = 0f
        )
        val result = withContext(Dispatchers.IO) {
            EspeakData.install(appContext) { progress ->
                _state.value = OnnxEngineState.Installing(
                    phase = when (progress.phase) {
                        EspeakInstallProgress.Phase.DOWNLOADING -> OnnxEngineInstallPhase.DOWNLOADING

                        EspeakInstallProgress.Phase.VERIFYING -> OnnxEngineInstallPhase.VERIFYING

                        EspeakInstallProgress.Phase.EXTRACTING -> OnnxEngineInstallPhase.INSTALLING
                    }, progress = progress.progress.coerceIn(0f, 1f)
                )
            }
        }
        if (result != null) {
            prefs.edit { putBoolean(KEY_INSTALLED, true) }
            _state.value = OnnxEngineState.Installed(version = "bundled")
        } else {
            _state.value = OnnxEngineState.Failed(
                UiText.resource(R.string.voice_engine_install_failed_detail)
            )
        }
    }

    private companion object {
        private const val PREFS_NAME = "onnx_engine"
        private const val KEY_INSTALLED = "installed"
    }
}
