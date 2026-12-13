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
import com.ziegler.kighelper.data.VoiceEngineType
import com.ziegler.kighelper.ui.screens.settings.SettingConnectedButtonGroup
import com.ziegler.kighelper.utils.OfflineVoiceModelFormat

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
 * 导入格式选择器组件
 */
@Composable
fun ImportFormatSelector(
    selected: OfflineVoiceModelFormat, onSelect: (OfflineVoiceModelFormat) -> Unit
) {
    val row1 = listOf(OfflineVoiceModelFormat.VITS, OfflineVoiceModelFormat.PIPER)
    val row2 = listOf(OfflineVoiceModelFormat.KOKORO, OfflineVoiceModelFormat.KIGVPK)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingConnectedButtonGroup(
            options = row1.map { stringResource(it.labelRes) },
            selectedIndex = row1.indexOf(selected),
            onSelected = { onSelect(row1[it]) })
        SettingConnectedButtonGroup(
            options = row2.map { stringResource(it.labelRes) },
            selectedIndex = row2.indexOf(selected),
            onSelected = { onSelect(row2[it]) })
        if (selected == OfflineVoiceModelFormat.KIGVPK) {
            Text(
                text = stringResource(R.string.voice_format_kigtts),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
