package com.ziegler.kighelper.ui.utils

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent

/**
 * 递归寻找最底层的 Activity。
 * 用于解决 Context 被 ContextWrapper（如 ThemeWrapper、Hilt Context 等）包裹时无法强转的问题。
 */
tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * 清空当前任务并重新启动应用，用于需要重新计算导航起始页等全局状态的场景。
 */
fun Context.relaunchApplication() {
    val activity = findActivity()
    val launchIntent = packageManager.getLaunchIntentForPackage(packageName) ?: activity?.let {
        Intent(
            it,
            it::class.java
        )
    } ?: return
    launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    startActivity(launchIntent)
    activity?.finish()
}