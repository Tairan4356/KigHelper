package com.ziegler.kighelper.i18n

import android.content.Context
import android.content.res.Resources
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources

/**
 * 非 Composable 层需要延迟展示的文案。
 *
 * ViewModel 和工具类只保存资源 ID 与参数，不提前固定成某一种语言；
 * UI 或通知等真正展示时再按当前应用语言解析。用户内容、外部错误等无法
 * 资源化的文本使用 [Literal] 原样展示。
 */
sealed interface UiText {
    data class Resource(
        @StringRes val resId: Int, val args: List<Any> = emptyList()
    ) : UiText

    data class Quantity(
        @PluralsRes val resId: Int, val quantity: Int, val args: List<Any> = listOf(quantity)
    ) : UiText

    data class Literal(val value: String) : UiText

    companion object {
        fun resource(@StringRes resId: Int, vararg args: Any): UiText {
            return Resource(resId, args.toList())
        }

        fun quantity(@PluralsRes resId: Int, quantity: Int, vararg args: Any): UiText {
            return Quantity(
                resId = resId,
                quantity = quantity,
                args = if (args.isEmpty()) listOf(quantity) else args.toList()
            )
        }
    }
}

/** 按传入资源解析；嵌套的 [UiText] 参数会先递归解析。 */
fun UiText.resolve(resources: Resources): String {
    return when (this) {
        is UiText.Resource -> resources.getString(
            resId, *args.map { it.resolveArgument(resources) }.toTypedArray()
        )

        is UiText.Quantity -> resources.getQuantityString(
            resId, quantity, *args.map { it.resolveArgument(resources) }.toTypedArray()
        )

        is UiText.Literal -> value
    }
}

fun UiText.resolve(context: Context): String = resolve(context.resources)

@Composable
fun UiText.asString(): String = resolve(LocalResources.current)

private fun Any.resolveArgument(resources: Resources): Any {
    return if (this is UiText) resolve(resources) else this
}
