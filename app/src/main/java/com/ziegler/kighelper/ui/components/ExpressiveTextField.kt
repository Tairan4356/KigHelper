package com.ziegler.kighelper.ui.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.TextFieldLabelPosition
import androidx.compose.material3.TextFieldLabelScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import kotlinx.coroutines.flow.drop

/**
 * MD3 Expressive 风格的轮廓文本框。
 *
 * 统一使用 state-based 文本输入 API，并默认启用 Expressive 的视觉参数：
 * 圆角容器、tonal 配色、标签置于容器内部。
 *
 * 页面大多以简单 String 状态保存表单值，因此这里用 [rememberSyncedTextFieldState]
 * 在 [TextFieldState] 与外部 value/onValueChange 之间做受控同步；组件内部不再调用
 * 已废弃的 value/onValueChange 重载。
 */
@Composable
fun ExpressiveOutlinedTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    textStyle: TextStyle = LocalTextStyle.current,
    label: @Composable (TextFieldLabelScope.() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    prefix: @Composable (() -> Unit)? = null,
    suffix: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    inputTransformation: InputTransformation? = null,
    outputTransformation: OutputTransformation? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    onKeyboardAction: KeyboardActionHandler? = null,
    lineLimits: TextFieldLineLimits = TextFieldLineLimits.Default,
    shape: Shape = OutlinedTextFieldDefaults.roundedShape,
    colors: TextFieldColors = OutlinedTextFieldDefaults.tonalColors(),
    interactionSource: MutableInteractionSource? = null,
) {
    val state = rememberSyncedTextFieldState(value = value, onValueChange = onValueChange)
    OutlinedTextField(
        state = state,
        modifier = modifier,
        enabled = enabled,
        readOnly = readOnly,
        textStyle = textStyle,
        labelPosition = TextFieldLabelPosition.Inside(),
        label = label,
        placeholder = placeholder,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        prefix = prefix,
        suffix = suffix,
        supportingText = supportingText,
        isError = isError,
        inputTransformation = inputTransformation,
        outputTransformation = outputTransformation,
        keyboardOptions = keyboardOptions,
        onKeyboardAction = onKeyboardAction,
        lineLimits = lineLimits,
        shape = shape,
        colors = colors,
        interactionSource = interactionSource,
    )
}

/**
 * MD3 Expressive 风格的轮廓密码框。
 *
 * 使用 [OutlinedSecureTextField] 代替已废弃的 PasswordVisualTransformation，
 * 通过 [obscured] 控制明文/密文显示。
 */
@Composable
fun ExpressiveOutlinedSecureTextField(
    value: String,
    onValueChange: (String) -> Unit,
    obscured: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    textStyle: TextStyle = LocalTextStyle.current,
    label: @Composable (TextFieldLabelScope.() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    prefix: @Composable (() -> Unit)? = null,
    suffix: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    inputTransformation: InputTransformation? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions(
        autoCorrectEnabled = false,
        keyboardType = if (obscured) KeyboardType.Password else KeyboardType.PasswordVisible,
    ),
    onKeyboardAction: KeyboardActionHandler? = null,
    shape: Shape = OutlinedTextFieldDefaults.roundedShape,
    colors: TextFieldColors = OutlinedTextFieldDefaults.tonalColors(),
    interactionSource: MutableInteractionSource? = null,
) {
    val state = rememberSyncedTextFieldState(value = value, onValueChange = onValueChange)
    OutlinedSecureTextField(
        state = state,
        modifier = modifier,
        enabled = enabled,
        textStyle = textStyle,
        labelPosition = TextFieldLabelPosition.Inside(),
        label = label,
        placeholder = placeholder,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        prefix = prefix,
        suffix = suffix,
        supportingText = supportingText,
        isError = isError,
        inputTransformation = inputTransformation,
        textObfuscationMode = if (obscured) {
            TextObfuscationMode.Hidden
        } else {
            TextObfuscationMode.Visible
        },
        keyboardOptions = keyboardOptions,
        onKeyboardAction = onKeyboardAction,
        shape = shape,
        colors = colors,
        interactionSource = interactionSource,
    )
}

/**
 * 创建并记住一个与外部表单值同步的 [TextFieldState]。
 *
 * [rememberTextFieldState] 的 initialText 只在首次组合时生效，所以外部值变化时需要
 * 显式写回；同时通过 [snapshotFlow] 把用户编辑回调给外部状态。
 */
@Composable
private fun rememberSyncedTextFieldState(
    value: String,
    onValueChange: (String) -> Unit,
): TextFieldState {
    val state = rememberTextFieldState(initialText = value)
    val currentOnValueChange by rememberUpdatedState(onValueChange)

    LaunchedEffect(value) {
        if (state.text.toString() != value) {
            state.setTextAndPlaceCursorAtEnd(value)
        }
    }
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.drop(1) // 初始值来自外部，无需再回调一次。
            .collect { currentOnValueChange(it) }
    }
    return state
}
