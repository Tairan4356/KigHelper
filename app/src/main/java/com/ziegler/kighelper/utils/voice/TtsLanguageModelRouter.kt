package com.ziegler.kighelper.utils.voice

import com.ziegler.kighelper.data.voice.TtsLanguageOption
import com.ziegler.kighelper.data.voice.VoiceProfile

/**
 * 多语言端侧 TTS 模型路由器。
 *
 * 决策顺序：
 * 1. 按文本脚本与用户 TTS 语言偏好解析目标语言；
 * 2. 若未开启多语言自动路由（`VoiceProfile.isAutoLanguageRoutingEnabled == false`）：
 *    仅使用当前主模型；若主模型可用且覆盖目标语言（或未标注语言的旧自定义模型）则发声，
 *    否则返回 [RouteDecision.FallbackToSystemTts] 回退系统 TTS；
 * 3. 若开启多语言自动路由（默认）：
 *    a. 优先使用该语言的显式覆盖模型（需已安装可用且覆盖目标语言）；
 *    b. 其次使用当前主模型（若覆盖目标语言或未标注语言）；
 *    c. 再在其他已安装可用端侧模型中自动匹配支持目标语言的模型（中英混排时优先选支持 code-switching 的双语模型）；
 *    d. 若无任何已安装端侧模型支持该语言，返回 [RouteDecision.FallbackToSystemTts] 回退系统 TTS。
 */
object TtsLanguageModelRouter {

    enum class FallbackReason {
        NO_INSTALLED_MODEL, NO_MODEL_FOR_LANGUAGE, MODEL_UNUSABLE
    }

    sealed interface RouteDecision {
        data class UseOfflineModel(
            val model: OfflineVoiceModelStatus,
            val speakerId: Int,
            val targetLanguage: String,
            val synthesizedText: String,
            val isAutoSwitched: Boolean
        ) : RouteDecision

        data class FallbackToSystemTts(
            val targetLanguage: String,
            val reason: FallbackReason,
            val primaryModel: OfflineVoiceModelStatus? = null
        ) : RouteDecision
    }

    fun resolve(
        text: String,
        profile: VoiceProfile,
        ttsLanguageOption: TtsLanguageOption,
        appLanguageTag: String,
        installedModels: List<OfflineVoiceModelStatus>,
        normalizeModelId: (String?) -> String,
        isModelUsable: (OfflineVoiceModelStatus) -> Boolean = { it.isReady && it.isRuntimeCompatible }
    ): RouteDecision {
        val analysis = TtsTextPreprocessor.analyze(text, appLanguageTag)
        val targetLanguage = TtsTextPreprocessor.resolveTargetLanguage(
            analysis = analysis, option = ttsLanguageOption, appLanguageTag = appLanguageTag
        )
        val targetBucket = canonicalLanguageBucket(targetLanguage) ?: "en"
        val normalizedPrimaryId = normalizeModelId(profile.modelId)
        val primaryStatus = installedModels.firstOrNull { it.pack.id == normalizedPrimaryId }

        val usableModels = installedModels.filter { it.isReady && isModelUsable(it) }
        if (usableModels.isEmpty()) {
            val reason = if (primaryStatus?.isReady == true) {
                FallbackReason.MODEL_UNUSABLE
            } else {
                FallbackReason.NO_INSTALLED_MODEL
            }
            return RouteDecision.FallbackToSystemTts(
                targetLanguage = targetLanguage, reason = reason, primaryModel = primaryStatus
            )
        }

        val usablePrimary = usableModels.firstOrNull { it.pack.id == normalizedPrimaryId }

        // 自动路由关闭时：仅使用当前主模型，不支持该语言则直接回退系统 TTS，不自动切换到其他端侧模型
        if (!profile.isAutoLanguageRoutingEnabled) {
            if (usablePrimary != null && (usablePrimary.supportsLanguage(targetLanguage) || usablePrimary.isLanguageUnknown)) {
                return buildOfflineDecision(
                    model = usablePrimary,
                    speakerId = profile.speakerId,
                    targetLanguage = targetLanguage,
                    analysis = analysis,
                    isAutoSwitched = false
                )
            }
            val reason = when {
                usablePrimary != null -> FallbackReason.NO_MODEL_FOR_LANGUAGE
                primaryStatus?.isReady == true -> FallbackReason.MODEL_UNUSABLE
                else -> FallbackReason.NO_INSTALLED_MODEL
            }
            return RouteDecision.FallbackToSystemTts(
                targetLanguage = targetLanguage, reason = reason, primaryModel = primaryStatus
            )
        }

        // 1. 按语言绑定的显式覆盖模型（需已安装可用且支持该语言）
        val overrideBinding = profile.languageOverridesOrEmpty[targetBucket]
            ?: profile.languageOverridesOrEmpty[targetLanguage]
        if (overrideBinding != null) {
            val overrideId = normalizeModelId(overrideBinding.modelId)
            val overrideModel = usableModels.firstOrNull { it.pack.id == overrideId }
            if (overrideModel != null && (overrideModel.supportsLanguage(targetLanguage) || overrideModel.isLanguageUnknown)) {
                return buildOfflineDecision(
                    model = overrideModel,
                    speakerId = overrideBinding.speakerId,
                    targetLanguage = targetLanguage,
                    analysis = analysis,
                    isAutoSwitched = overrideModel.pack.id != normalizedPrimaryId
                )
            }
        }

        // 2. 当前主模型：覆盖目标语言，或属于未标注语言的旧自定义模型
        if (usablePrimary != null && (usablePrimary.supportsLanguage(targetLanguage) || usablePrimary.isLanguageUnknown)) {
            return buildOfflineDecision(
                model = usablePrimary,
                speakerId = profile.speakerId,
                targetLanguage = targetLanguage,
                analysis = analysis,
                isAutoSwitched = false
            )
        }

        // 3. 在其他已安装可用端侧模型中寻找匹配目标语言的模型
        val matchingModels = usableModels.filter { it.supportsLanguage(targetLanguage) }
        if (matchingModels.isNotEmpty()) {
            val best = selectBestCandidate(
                candidates = matchingModels,
                targetLanguage = targetLanguage,
                isMixedZhEn = analysis.isMixedZhEn
            )
            return buildOfflineDecision(
                model = best,
                speakerId = best.pack.defaultSpeakerId,
                targetLanguage = targetLanguage,
                analysis = analysis,
                isAutoSwitched = true
            )
        }

        // 4. 跨语言自动回退系统 TTS（避免把不支持的语言硬喂给端侧模型导致乱读或静音）
        return RouteDecision.FallbackToSystemTts(
            targetLanguage = targetLanguage,
            reason = if (usablePrimary != null || primaryStatus?.isReady == true) {
                FallbackReason.NO_MODEL_FOR_LANGUAGE
            } else {
                FallbackReason.NO_INSTALLED_MODEL
            },
            primaryModel = primaryStatus
        )
    }

    private fun selectBestCandidate(
        candidates: List<OfflineVoiceModelStatus>, targetLanguage: String, isMixedZhEn: Boolean
    ): OfflineVoiceModelStatus {
        return candidates.maxBy { status ->
            var score = 0
            if (isMixedZhEn && status.supportsCodeSwitching) score += 100
            if (status.supportedLanguages.any { it.equals(targetLanguage, ignoreCase = true) }) {
                score += 20
            }
            if (targetLanguage.equals(
                    "zh-TW", ignoreCase = true
                ) && status.supportsTraditionalChineseNatively()
            ) {
                score += 10
            }
            score
        }
    }

    private fun buildOfflineDecision(
        model: OfflineVoiceModelStatus,
        speakerId: Int,
        targetLanguage: String,
        analysis: TtsTextPreprocessor.TextAnalysis,
        isAutoSwitched: Boolean
    ): RouteDecision.UseOfflineModel {
        val isChineseTarget = canonicalLanguageBucket(targetLanguage) == "zh"
        val needsSimplification = isChineseTarget && (targetLanguage.equals(
            "zh-TW", ignoreCase = true
        ) || analysis.hasTraditionalChinese) && !model.supportsTraditionalChineseNatively()
        val finalText = if (needsSimplification) {
            TtsTextPreprocessor.toSimplifiedChinese(analysis.cleanedText)
        } else {
            analysis.cleanedText
        }
        return RouteDecision.UseOfflineModel(
            model = model,
            speakerId = speakerId,
            targetLanguage = targetLanguage,
            synthesizedText = finalText,
            isAutoSwitched = isAutoSwitched
        )
    }
}
