// 当前选中或输入短语文本的大字展示区。
package com.ziegler.kighelper.ui.screens.main

import android.widget.VideoView
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.ziegler.kighelper.R
import java.io.File

/**
 * 展示区布局策略：普通横竖屏分别控制换行倾向，全屏模式允许更充分地使用空间。
 */
internal enum class DisplaySurfaceLayoutMode {
    Portrait, Landscape, Fullscreen
}

/** 内联展示区与全屏展示区共享边界动画的匹配键。 */
internal const val DisplaySurfaceSharedBoundsKey = "main-display-surface"

/**
 * 以响应式字号显示当前 AAC 文本，并支持图片/视频媒体内容，提供清除按钮。
 *
 * 内容展示优先级：视频（仅 [playVideo] 时真正播放）> 图片 > 文本。
 * 媒体存在时隐藏文本，符合"仅显示媒体"的展示策略。
 *
 * @param text 当前展示文本
 * @param imagePath 可选图片文件路径（支持 GIF）
 * @param videoPath 可选视频文件路径
 * @param playVideo 视频是否在本实例内播放；false 时仅显示占位符（避免内联/全屏重复播放）
 * @param isSubtle 当前文本是否提示性（即默认提示语或用户输入但未提交的文本），提示性文本会降低不透明度
 * @param scrollState 展示区滚动状态，由外部持有以在文本更新时保持滚动位置
 * @param onClear 点击清除按钮的回调
 * @param modifier 可选的修饰符
 * @param layoutMode 展示区布局模式，影响字体大小计算和行数限制
 * @param onClick 可选的点击回调，提供时展示区整体可点击
 */
@Composable
internal fun DisplaySurface(
    text: String,
    isSubtle: Boolean,
    scrollState: ScrollState,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    layoutMode: DisplaySurfaceLayoutMode = DisplaySurfaceLayoutMode.Portrait,
    onClick: (() -> Unit)? = null,
    fontSizeMultiplier: Float = 1.0f,
    displayColorInverted: Boolean = false,
    customColor: Long? = null,
    imagePath: String? = null,
    videoPath: String? = null,
    playVideo: Boolean = false
) {
    val surfaceColor = if (displayColorInverted) {
        MaterialTheme.colorScheme.surface
    } else {
        customColor?.let { Color(it.toInt()) } ?: MaterialTheme.colorScheme.primary
    }
    val textColor = if (displayColorInverted) {
        customColor?.let { Color(it.toInt()) } ?: MaterialTheme.colorScheme.primary
    } else {
        customColor?.let { contrastColor(Color(it.toInt())) } ?: MaterialTheme.colorScheme.onPrimary
    }

    val hasContent = text.isNotEmpty() || imagePath != null || videoPath != null
    val clearFocusRequester = remember { FocusRequester() }

    // 清除按钮放在可点击展示区的兄弟层级，避免嵌套 clickable 使其失去独立的无障碍焦点。
    Box(modifier = modifier.fillMaxSize()) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (hasContent && !isSubtle) {
                    Modifier.focusProperties {
                        right = clearFocusRequester
                        down = clearFocusRequester
                    }
                } else {
                    Modifier
                })
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
            shape = RoundedCornerShape(24.dp),
            color = surfaceColor,
            tonalElevation = 8.dp,
            shadowElevation = 4.dp) {
            BoxWithConstraints(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(10.dp)
            ) {
                val contentPadding = layoutMode.contentPadding
                val mediaModifier = Modifier
                    .fillMaxSize()
                    .padding(contentPadding)

                when {
                    videoPath != null && playVideo -> {
                        MediaVideoSurface(path = videoPath, modifier = mediaModifier)
                    }

                    videoPath != null -> {
                        Icon(
                            imageVector = Icons.Default.PlayCircle,
                            contentDescription = null,
                            modifier = Modifier.size(96.dp),
                            tint = textColor.copy(alpha = 0.7f)
                        )
                    }

                    imagePath != null -> {
                        AsyncImage(
                            model = File(imagePath),
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = mediaModifier
                        )
                    }

                    else -> {
                        val displayTextStyle = MaterialTheme.typography.displayLarge

                        AnimatedContent(
                            targetState = text, transitionSpec = {
                                (fadeIn() + scaleIn()).togetherWith(fadeOut() + scaleOut())
                            }, label = "textAnimation"
                        ) { targetText ->
                            val baseFontSize = rememberDisplayFontSize(
                                text = targetText,
                                containerWidth = maxWidth - contentPadding * 2,
                                containerHeight = maxHeight - contentPadding * 2,
                                baseStyle = displayTextStyle,
                                layoutMode = layoutMode
                            )
                            val scaledFontSize = baseFontSize * fontSizeMultiplier
                            val lineHeight = scaledFontSize * DisplayLineHeightMultiplier

                            val currentTextIsHint = targetText == text && isSubtle

                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(contentPadding)
                                    .verticalScroll(scrollState),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = targetText, style = displayTextStyle.copy(
                                        fontSize = scaledFontSize, lineHeight = lineHeight
                                    ), textAlign = TextAlign.Center, color = textColor.copy(
                                        alpha = if (currentTextIsHint) 0.55f else 1f
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }

        if (hasContent && !isSubtle) {
            IconButton(
                onClick = onClear,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(10.dp)
                    .focusRequester(clearFocusRequester)
            ) {
                Icon(
                    imageVector = Icons.Default.Clear,
                    contentDescription = stringResource(R.string.common_clear),
                    tint = textColor
                )
            }
        }
    }
}

/**
 * 使用系统 VideoView 播放视频（含声音），并在组合销毁时停止。
 * 仅为特定实例创建播放器，避免同一视频在内联/全屏间重复播放。
 */
@Composable
private fun MediaVideoSurface(path: String, modifier: Modifier = Modifier) {
    AndroidView(modifier = modifier, factory = { ctx ->
        VideoView(ctx).apply {
            tag = "__kighelper_path_unset__"
        }
    }, update = { view ->
        if (view.tag != path) {
            view.stopPlayback()
            view.setVideoPath(path)
            view.setOnPreparedListener { it.start() }
            view.tag = path
        }
    }, onRelease = { it.stopPlayback() })
}

/**
 * 计算自定义卡片颜色的对比文字色：亮色背景用黑字，暗色背景用白字。
 */
private fun contrastColor(color: Color): Color {
    val luminance = 0.299f * color.red + 0.587f * color.green + 0.114f * color.blue
    return if (luminance > 0.5f) Color.Black else Color.White
}

/**
 * 通过 TextMeasurer 实测文本布局，并用二分搜索找到不溢出且换行合理的最大字号。
 *
 * @param text 待测量文本
 * @param containerWidth 可用宽度
 * @param containerHeight 可用高度
 * @param baseStyle 字体样式基准，字号会在此基础上调整
 * @param layoutMode 展示区布局模式，影响行数限制
 * @return 适合在给定容器和布局模式下展示文本的最大字号
 */
@Composable
private fun rememberDisplayFontSize(
    text: String,
    containerWidth: Dp,
    containerHeight: Dp,
    baseStyle: TextStyle,
    layoutMode: DisplaySurfaceLayoutMode
): TextUnit {
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val minFontSize = layoutMode.minFontSize
    val maxFontSize = layoutMode.maxFontSize

    return remember(
        text,
        containerWidth,
        containerHeight,
        baseStyle,
        layoutMode,
        minFontSize,
        maxFontSize,
        density
    ) {
        if (text.isBlank()) {
            maxFontSize
        } else {
            val maxWidthPx = with(density) { containerWidth.roundToPx().coerceAtLeast(1) }
            val maxHeightPx = with(density) { containerHeight.roundToPx().coerceAtLeast(1) }
            val layoutRules = DisplayTextLayoutRules.from(text, layoutMode)
            var low = minFontSize.value
            var high = maxFontSize.value

            repeat(DisplayFontSearchIterations) {
                val candidate = (low + high) / 2f
                val candidateSize = candidate.sp
                val layoutResult = textMeasurer.measure(
                    text = text, style = baseStyle.copy(
                        fontSize = candidateSize,
                        lineHeight = candidateSize * DisplayLineHeightMultiplier
                    ), constraints = Constraints(maxWidth = maxWidthPx)
                )

                if (layoutResult.size.width <= maxWidthPx && layoutResult.size.height <= maxHeightPx && layoutResult.lineCount <= layoutRules.maxLineCount) {
                    low = candidate
                } else {
                    high = candidate
                }
            }

            low.sp
        }
    }
}

/**
 * 根据文本长度和展示模式给出行数上限，避免展示区为了填满高度而一两个字一行。
 */
private data class DisplayTextLayoutRules(
    val maxLineCount: Int
) {
    companion object {
        fun from(text: String, layoutMode: DisplaySurfaceLayoutMode): DisplayTextLayoutRules {
            val contentLength = text.count { !it.isWhitespace() }
            val naturalMaxLineCount = when (layoutMode) {
                DisplaySurfaceLayoutMode.Portrait -> portraitMaxLineCount(contentLength)
                DisplaySurfaceLayoutMode.Landscape -> landscapeMaxLineCount(contentLength)
                DisplaySurfaceLayoutMode.Fullscreen -> fullscreenMaxLineCount(contentLength)
            }
            val explicitLineCount = text.lineSequence().count().coerceAtLeast(1)

            return DisplayTextLayoutRules(
                maxLineCount = maxOf(naturalMaxLineCount, explicitLineCount)
            )
        }

        private fun portraitMaxLineCount(contentLength: Int): Int = when {
            contentLength <= 8 -> 1
            contentLength <= 18 -> 2
            contentLength <= 32 -> 3
            else -> 4
        }

        private fun landscapeMaxLineCount(contentLength: Int): Int = when {
            contentLength <= 10 -> 1
            contentLength <= 28 -> 2
            contentLength <= 48 -> 3
            else -> 4
        }

        private fun fullscreenMaxLineCount(contentLength: Int): Int = when {
            contentLength <= 6 -> 1
            contentLength <= 16 -> 2
            contentLength <= 32 -> 3
            contentLength <= 56 -> 4
            else -> 6
        }
    }
}

private val DisplaySurfaceLayoutMode.contentPadding: Dp
    get() = when (this) {
        DisplaySurfaceLayoutMode.Portrait -> 12.dp
        DisplaySurfaceLayoutMode.Landscape -> 10.dp
        DisplaySurfaceLayoutMode.Fullscreen -> 12.dp
    }

private val DisplaySurfaceLayoutMode.minFontSize: TextUnit
    get() = when (this) {
        DisplaySurfaceLayoutMode.Landscape -> 20.sp
        else -> 24.sp
    }

private val DisplaySurfaceLayoutMode.maxFontSize: TextUnit
    get() = when (this) {
        DisplaySurfaceLayoutMode.Fullscreen -> 124.sp
        else -> 110.sp
    }

private const val DisplayLineHeightMultiplier = 1.15f
private const val DisplayFontSearchIterations = 8
