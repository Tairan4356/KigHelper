package com.ziegler.kighelper.ui

import android.app.Application
import androidx.compose.runtime.mutableStateListOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ziegler.kighelper.data.OnboardingState
import com.ziegler.kighelper.utils.UpdateConfig
import com.ziegler.kighelper.utils.UpdateManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

enum class OnboardingStep {
    WELCOME, IMPORT_PHRASE, SOCIAL_CARD, THEME, PERMISSION, UPDATE_CHECK, COMPLETION
}

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val application: Application
) : ViewModel() {

    private val _updateInfo = MutableStateFlow<UpdateConfig?>(null)
    val updateInfo: StateFlow<UpdateConfig?> = _updateInfo.asStateFlow()

    private val _isCheckingUpdate = MutableStateFlow(false)
    val isCheckingUpdate: StateFlow<Boolean> = _isCheckingUpdate.asStateFlow()

    private var updateCheckLanguageTag: String? = null
    private var updateCheckJob: Job? = null

    val steps = mutableStateListOf(
        OnboardingStep.WELCOME,
        OnboardingStep.IMPORT_PHRASE,
        OnboardingStep.SOCIAL_CARD,
        OnboardingStep.THEME,
        OnboardingStep.PERMISSION,
        OnboardingStep.COMPLETION
    )

    /**
     * 欢迎页提交语言后需要重建 Activity。
     * ViewModel 会跨配置变更保留，因此用它保存“重建后前进到下一页”的标记。
     */
    var pendingAdvanceAfterLocaleChange: Boolean = false

    init {
        refreshUpdateIfLanguageChanged()
    }

    /**
     * 引导页提交语言后会重建 Activity，但 ViewModel 会保留。
     * 应用语言变化时重新请求对应语言的更新文件，避免继续显示旧语言正文。
     */
    fun refreshUpdateIfLanguageChanged() {
        val languageTag = UpdateManager.resolveLanguageTag(application)
        if (updateCheckLanguageTag == languageTag && updateCheckJob != null) return

        val languageChanged =
            updateCheckLanguageTag != null && updateCheckLanguageTag != languageTag
        updateCheckLanguageTag = languageTag
        updateCheckJob?.cancel()
        if (languageChanged) {
            _updateInfo.value = null
        }
        updateCheckJob = viewModelScope.launch {
            _isCheckingUpdate.value = true
            val result = withContext(Dispatchers.IO) {
                UpdateManager.checkUpdate(application, languageTag)
            }
            _updateInfo.value = result
            _isCheckingUpdate.value = false

            if (result != null) {
                val completionIndex = steps.indexOf(OnboardingStep.COMPLETION)
                if (completionIndex >= 0 && OnboardingStep.UPDATE_CHECK !in steps) {
                    steps.add(completionIndex, OnboardingStep.UPDATE_CHECK)
                }
            }
        }
    }

    fun completeOnboarding() {
        OnboardingState.markCompleted(application)
    }
}
