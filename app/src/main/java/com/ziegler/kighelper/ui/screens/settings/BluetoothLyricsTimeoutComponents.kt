package com.ziegler.kighelper.ui.screens.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.ziegler.kighelper.R
import com.ziegler.kighelper.ui.components.ExpressiveOutlinedTextField
import kotlin.math.roundToInt

private const val MIN_SLIDER_SECONDS = 1
private const val MAX_SLIDER_SECONDS = 60

/**
 * 蓝牙歌词显示时长设置：1–60 秒滑条 + 可输入任意正整数的文本框。
 *
 * 滑条和输入框共享同一个持久化秒数；超出 60 秒的输入值通过文本框保存，
 * 滑条停留在最右端。
 */
@Composable
internal fun BluetoothLyricsTimeoutSetting(
    timeoutSeconds: Long, onTimeoutChange: (Long) -> Unit, modifier: Modifier = Modifier
) {
    val title = stringResource(R.string.settings_bluetooth_lyrics_timeout_title)
    val unit = stringResource(R.string.settings_bluetooth_lyrics_timeout_unit)
    var timeoutText by rememberSaveable { mutableStateOf(timeoutSeconds.toString()) }
    val sliderValue = timeoutSeconds.coerceIn(
        MIN_SLIDER_SECONDS.toLong(), MAX_SLIDER_SECONDS.toLong()
    ).toFloat()
    val sliderState = rememberSliderState(
        value = sliderValue, trackRange = MIN_SLIDER_SECONDS.toFloat()..MAX_SLIDER_SECONDS.toFloat()
    )

    LaunchedEffect(sliderValue) {
        if (sliderState.value != sliderValue) {
            sliderState.value = sliderValue
        }
    }
    val parsedText = parseTimeoutSeconds(timeoutText)
    LaunchedEffect(timeoutSeconds) {
        if (parsedText != timeoutSeconds) {
            timeoutText = timeoutSeconds.toString()
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Text(title, style = MaterialTheme.typography.bodyMedium)
        Row(
            modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically
        ) {
            Slider(state = sliderState, onValueChange = { value ->
                sliderState.value = value
                val seconds = value.roundToInt().coerceIn(
                    MIN_SLIDER_SECONDS, MAX_SLIDER_SECONDS
                ).toLong()
                timeoutText = seconds.toString()
                onTimeoutChange(seconds)
            }, modifier = Modifier
                .weight(1f)
                .semantics { contentDescription = title })
            Spacer(modifier = Modifier.width(12.dp))
            ExpressiveOutlinedTextField(
                value = timeoutText,
                onValueChange = { raw ->
                    val digits = raw.filter { it in '0'..'9' }
                    timeoutText = digits
                    parseTimeoutSeconds(digits)?.let(onTimeoutChange)
                },
                suffix = { Text(unit) },
                isError = timeoutText.isNotEmpty() && parsedText == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                lineLimits = TextFieldLineLimits.SingleLine,
                modifier = Modifier.width(120.dp)
            )
        }
    }
}

/**
 * 解析正整数秒数；位数不限，超出 Long 上限时饱和到 Long.MAX_VALUE。
 * 空串、非数字或 0 返回 null。
 */
internal fun parseTimeoutSeconds(input: String): Long? {
    val digits = input.trim()
    if (digits.isEmpty() || digits.any { it !in '0'..'9' }) return null
    var value = 0L
    for (char in digits) {
        val digit = char - '0'
        if (value > (Long.MAX_VALUE - digit) / 10L) return Long.MAX_VALUE
        value = value * 10L + digit
    }
    return value.takeIf { it >= 1L }
}
