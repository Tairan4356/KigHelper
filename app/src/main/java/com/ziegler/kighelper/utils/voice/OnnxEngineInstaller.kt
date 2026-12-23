package com.ziegler.kighelper.utils.voice

import android.content.Context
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

/**
 * 管理全局共享的 espeak-ng-data 音素前端数据（供 Piper / Kokoro / Kitten / 部分 Matcha 模型复用）。
 */
interface OnnxEngineInstaller {
    val state: StateFlow<OnnxEngineState>

    fun isInstalled(): Boolean

    fun refreshState()

    suspend fun install()
}

class BundledOnnxEngineInstaller(context: Context) : OnnxEngineInstaller {
    private val appContext = context.applicationContext
    private val _state = MutableStateFlow(
        if (EspeakData.isReady(appContext)) {
            OnnxEngineState.Installed(version = "shared-espeak")
        } else {
            OnnxEngineState.NotInstalled
        }
    )
    override val state: StateFlow<OnnxEngineState> = _state.asStateFlow()

    override fun isInstalled(): Boolean {
        return EspeakData.isReady(appContext)
    }

    override fun refreshState() {
        if (_state.value is OnnxEngineState.Installing) return
        _state.value = if (EspeakData.isReady(appContext)) {
            OnnxEngineState.Installed(version = "shared-espeak")
        } else {
            OnnxEngineState.NotInstalled
        }
    }

    override suspend fun install() {
        if (EspeakData.isReady(appContext)) {
            _state.value = OnnxEngineState.Installed(version = "shared-espeak")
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
        _state.value = if (result != null) {
            OnnxEngineState.Installed(version = "shared-espeak")
        } else {
            OnnxEngineState.Failed(
                UiText.resource(R.string.voice_engine_install_failed_detail)
            )
        }
    }
}
