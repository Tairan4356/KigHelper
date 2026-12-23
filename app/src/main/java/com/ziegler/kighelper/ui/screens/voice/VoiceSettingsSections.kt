package com.ziegler.kighelper.ui.screens.voice

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ziegler.kighelper.R
import com.ziegler.kighelper.data.voice.NetworkTtsConfig
import com.ziegler.kighelper.data.voice.VoiceEngineType
import com.ziegler.kighelper.data.voice.VoiceProfile
import com.ziegler.kighelper.i18n.AppLocaleStore
import com.ziegler.kighelper.ui.components.ExpressiveOutlinedTextField
import com.ziegler.kighelper.ui.screens.settings.SettingSection
import com.ziegler.kighelper.utils.voice.OfflineVoiceModelStatus
import com.ziegler.kighelper.utils.voice.canonicalLanguageBucket
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun VoiceSpeakerSlider(
    activeModelStatus: OfflineVoiceModelStatus, speakerId: Int, onSpeakerChange: (Int) -> Unit
) {
    val clampedSpeaker = speakerId.coerceIn(0, activeModelStatus.pack.speakerCount - 1)
    val speakerMeta = activeModelStatus.pack.speakerMeta(clampedSpeaker)
    val speakerValueText = if (speakerMeta != null) {
        val tags = speakerMeta.tags.takeIf { it.isNotEmpty() }?.joinToString(" · ")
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
        steps = (activeModelStatus.pack.speakerCount - 2).coerceAtLeast(0),
        onValueChange = { onSpeakerChange(it.roundToInt()) })
}

@Composable
fun VoiceParamsSection(
    profile: VoiceProfile,
    presetMessage: String?,
    onOpenPresetPicker: () -> Unit,
    onNameChange: (String) -> Unit,
    onResetParams: () -> Unit,
    onAgeChange: (Float) -> Unit,
    onSpeedChange: (Float) -> Unit,
    onPitchChange: (Float) -> Unit,
    onWarmthChange: (Float) -> Unit,
    onExpressivenessChange: (Float) -> Unit
) {
    SettingSection(
        title = stringResource(R.string.voice_voice_params), icon = Icons.Filled.Tune
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            VoicePresetSummaryCard(
                activeProfile = profile, importMessage = presetMessage, onClick = onOpenPresetPicker
            )
            ExpressiveOutlinedTextField(
                value = profile.name,
                onValueChange = onNameChange,
                label = { Text(stringResource(R.string.voice_preset_name)) },
                lineLimits = TextFieldLineLimits.SingleLine,
                modifier = Modifier.fillMaxWidth()
            )
            FilledTonalButton(
                onClick = onResetParams, modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.voice_reset_params))
            }
            VoiceSlider(
                title = stringResource(R.string.voice_age), valueText = when {
                    profile.age < 0.35f -> stringResource(R.string.voice_age_younger)
                    profile.age > 0.68f -> stringResource(R.string.voice_age_mature)
                    else -> stringResource(R.string.voice_age_natural)
                }, value = profile.age, valueRange = 0f..1f, onValueChange = onAgeChange
            )
            VoiceSlider(
                title = stringResource(R.string.voice_speed),
                valueText = "${(profile.speechRate * 100).roundToInt()}%",
                value = profile.speechRate,
                valueRange = 0.75f..1.25f,
                onValueChange = onSpeedChange
            )
            VoiceSlider(
                title = stringResource(R.string.voice_pitch),
                valueText = "${(profile.pitch * 100).roundToInt()}%",
                value = profile.pitch,
                valueRange = 0.85f..1.15f,
                onValueChange = onPitchChange
            )
            VoiceSlider(
                title = stringResource(R.string.voice_warmth),
                valueText = "${(profile.warmth * 100).roundToInt()}%",
                value = profile.warmth,
                valueRange = 0f..1f,
                onValueChange = onWarmthChange
            )
            VoiceSlider(
                title = stringResource(R.string.voice_expressiveness),
                valueText = "${(profile.expressiveness * 100).roundToInt()}%",
                value = profile.expressiveness,
                valueRange = 0f..1f,
                onValueChange = onExpressivenessChange
            )
        }
    }
}

@Composable
fun VoicePregenSection(
    isPreGenerating: Boolean,
    preGenMessage: String?,
    autoPregenEnabled: Boolean,
    onGenerateAll: () -> Unit,
    onAutoPregenChange: (Boolean) -> Unit
) {
    SettingSection(
        title = stringResource(R.string.voice_pregen_section), icon = Icons.Filled.RecordVoiceOver
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                stringResource(R.string.voice_pregen_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(
                onClick = onGenerateAll,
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
                    checked = autoPregenEnabled, onCheckedChange = onAutoPregenChange
                )
            }
        }
    }
}

fun VoiceProfile.synthFingerprint(networkConfig: NetworkTtsConfig): String {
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
fun resolvePreviewSentence(
    context: Context,
    resources: Resources,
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
            "zh-HK", ignoreCase = true
        ) -> "zh-TW"

        canonicalLanguageBucket(primaryLang) == "zh" -> "zh-CN"
        canonicalLanguageBucket(primaryLang) == "ja" -> "ja"
        canonicalLanguageBucket(primaryLang) == "en" -> "en"
        else -> return resources.getString(R.string.voice_preview_text)
    }
    return runCatching {
        val config = Configuration(context.resources.configuration)
        config.setLocale(Locale.forLanguageTag(targetTag))
        context.createConfigurationContext(config).getString(R.string.voice_preview_text)
    }.getOrElse { resources.getString(R.string.voice_preview_text) }
}
