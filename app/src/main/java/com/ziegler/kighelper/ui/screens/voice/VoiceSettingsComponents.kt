package com.ziegler.kighelper.ui.screens.voice

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.ziegler.kighelper.R
import com.ziegler.kighelper.data.voice.VoiceEngineType
import com.ziegler.kighelper.ui.screens.settings.SettingConnectedButtonGroup
import com.ziegler.kighelper.utils.voice.OfflineVoiceModelFormat

/**
 * 引擎选择器组件
 */
@Composable
fun EngineSelector(
    selected: VoiceEngineType, onSelect: (VoiceEngineType) -> Unit
) {
    val options = VoiceEngineType.entries
    val labels = options.map { stringResource(it.labelRes) }
    SettingConnectedButtonGroup(
        options = labels,
        selectedIndex = options.indexOf(selected).coerceAtLeast(0),
        onSelected = { onSelect(options[it]) })
}

/**
 * 语音滑块组件
 */
@Composable
fun VoiceSlider(
    title: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    onValueChange: (Float) -> Unit
) {
    val sliderState = rememberSliderState(
        value = value, steps = steps, trackRange = valueRange
    )
    LaunchedEffect(value) {
        if (sliderState.value != value) sliderState.value = value
    }
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(
                valueText,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.secondary
            )
        }
        Slider(
            state = sliderState,
            onValueChange = {
                sliderState.value = it
                onValueChange(it)
            },
            modifier = Modifier.semantics {
                contentDescription = title
                stateDescription = valueText
            },
            enabled = true,
            onValueChangeFinished = null,
            colors = SliderDefaults.colors(),
            interactionSource = remember { MutableInteractionSource() })
    }
}

/**
 * 高级选项中的导入格式覆盖选择器（null 代表自动识别）。
 */
@Composable
fun ImportFormatSelector(
    selected: OfflineVoiceModelFormat?, onSelect: (OfflineVoiceModelFormat?) -> Unit
) {
    val row1: List<OfflineVoiceModelFormat?> = listOf(
        null, OfflineVoiceModelFormat.VITS, OfflineVoiceModelFormat.PIPER
    )
    val row2: List<OfflineVoiceModelFormat?> = listOf(
        OfflineVoiceModelFormat.KOKORO,
        OfflineVoiceModelFormat.MATCHA,
        OfflineVoiceModelFormat.KITTEN
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingConnectedButtonGroup(options = row1.map { format ->
            format?.let { stringResource(it.labelRes) }
                ?: stringResource(R.string.voice_format_auto)
        }, selectedIndex = row1.indexOf(selected), onSelected = { onSelect(row1[it]) })
        SettingConnectedButtonGroup(options = row2.map { format ->
            stringResource(format!!.labelRes)
        }, selectedIndex = row2.indexOf(selected), onSelected = { onSelect(row2[it]) })
    }
}
