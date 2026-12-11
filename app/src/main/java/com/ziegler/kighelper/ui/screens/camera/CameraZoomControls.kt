package com.ziegler.kighelper.ui.screens.camera

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ziegler.kighelper.R
import com.ziegler.kighelper.data.camera.CameraMode
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds

private const val ZOOM_TRANSIENT_VISIBLE_MS = 1_500L
private const val ZOOM_RATIO_EPSILON = 0.001f
private const val ZOOM_STOP_HAPTIC_DEADBAND = 0.02f
private val ZOOM_CAPSULE_SIZE = 48.dp
private val ZOOM_CAPSULE_GAP = 10.dp
private val ZOOM_SLIDER_HORIZONTAL_PADDING = 14.dp

// 旋转前的内容高度：滑条槽位 + 胶囊行。旋转 90° 后它会变成控件宽度。
private val ZOOM_ROTATED_PANEL_HEIGHT = 108.dp
private val ZOOM_ROTATED_CONTENT_HEIGHT = 156.dp

/**
 * 让滑条内容宽度等于“胶囊间距 × (镜头数 + 1)”。
 *
 * 这样每颗胶囊的中心正好落在滑条等距刻度的 1/(n+1)、2/(n+1)… 位置上。
 */
private fun zoomControlWidth(lensCount: Int): Dp {
    val pitch = ZOOM_CAPSULE_SIZE + ZOOM_CAPSULE_GAP
    return pitch * (lensCount + 1) + ZOOM_SLIDER_HORIZONTAL_PADDING * 2
}

/**
 * 拍照模式的变焦浮层。
 *
 * 竖屏时读数/滑条在上、胶囊在下，整体贴预览底部；横屏时不改变层级，
 * 直接把整组控件旋转 -90°，仍然贴在预览右侧。旋转后读数、滑条和胶囊
 * 都是纵向的，只有胶囊里的文字反向旋转回屏幕方向。
 *
 * 扫码模式不显示任何变焦控件，只保留预览层的双指缩放。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun CameraZoomControls(
    modifier: Modifier = Modifier,
    controller: CameraController,
    mode: CameraMode,
    enabled: Boolean,
    landscape: Boolean = false
) {
    if (mode != CameraMode.PHOTO) return

    val zoom by controller.zoomState.collectAsStateWithLifecycle()
    if (zoom.lenses.isEmpty()) return
    val controlWidth = zoomControlWidth(zoom.lenses.size)

    var transientVisible by remember { mutableStateOf(false) }
    var sliderActive by remember { mutableStateOf(false) }
    var lastRatio by remember { mutableFloatStateOf(zoom.ratio) }
    var hasObservedRatio by remember { mutableStateOf(false) }

    // 任意倍率变化都重新计时；滑条被按住时保持可见，松手后再延迟隐藏。
    LaunchedEffect(zoom.ratio, sliderActive) {
        if (!hasObservedRatio) {
            hasObservedRatio = true
            lastRatio = zoom.ratio
            return@LaunchedEffect
        }

        val ratioChanged = abs(zoom.ratio - lastRatio) > ZOOM_RATIO_EPSILON
        lastRatio = zoom.ratio

        if (!enabled) {
            transientVisible = false
            return@LaunchedEffect
        }
        if (sliderActive) {
            transientVisible = true
            return@LaunchedEffect
        }
        if (ratioChanged || transientVisible) {
            transientVisible = true
            delay(ZOOM_TRANSIENT_VISIBLE_MS.milliseconds)
            transientVisible = false
        }
    }

    // 拍照、处理或倒计时期间要求隐藏滑条和读数。
    LaunchedEffect(enabled) {
        if (!enabled) {
            transientVisible = false
            sliderActive = false
        }
    }

    val transientPanel: @Composable () -> Unit = {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            ZoomRatioReadout(label = zoom.ratioLabel)
            Spacer(modifier = Modifier.height(8.dp))
            ZoomSlider(
                value = zoom.sliderScale.positionFor(zoom.ratio),
                stopPosition = zoom.sliderScale.positionOfStop(1f),
                width = controlWidth,
                enabled = enabled,
                onValueChange = { value ->
                    sliderActive = true
                    controller.setZoomSliderPosition(value)
                },
                onValueChangeFinished = { sliderActive = false })
            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    val content: @Composable (Modifier) -> Unit = { contentModifier ->
        Column(
            modifier = contentModifier
                .width(controlWidth)
                .height(ZOOM_ROTATED_CONTENT_HEIGHT),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // 固定高度槽位：滑条出现/消失时，下方胶囊不会位移。
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(ZOOM_ROTATED_PANEL_HEIGHT),
                contentAlignment = Alignment.BottomCenter
            ) {
                ZoomTransientVisibility(visible = transientVisible && enabled) {
                    transientPanel()
                }
            }

            Box(
                modifier = Modifier.width(controlWidth), contentAlignment = Alignment.Center
            ) {
                LensCapsules(
                    lenses = zoom.lenses,
                    activeLens = zoom.activeLens,
                    currentRatio = zoom.ratio,
                    enabled = enabled,
                    textRotation = if (landscape) 90f else 0f,
                    onLensSelected = controller::setZoomRatio
                )
            }
        }
    }

    if (landscape) {
        // RotatedControl 以 -90° 旋转整组控件，外层自动交换宽高；相机页把它放在预览右侧。
        RotatedControl(
            originalWidth = controlWidth,
            originalHeight = ZOOM_ROTATED_CONTENT_HEIGHT,
            modifier = modifier
        ) {
            content(Modifier)
        }
    } else {
        content(modifier)
    }
}

@Composable
private fun ZoomTransientVisibility(
    visible: Boolean, content: @Composable () -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + expandVertically(expandFrom = Alignment.Bottom),
        exit = fadeOut() + shrinkVertically(shrinkTowards = Alignment.Bottom)
    ) {
        content()
    }
}

@Composable
private fun ZoomRatioReadout(label: String) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.94f),
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shadowElevation = 6.dp
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun ZoomSlider(
    value: Float,
    stopPosition: Float?,
    width: Dp,
    enabled: Boolean,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit
) {
    val sliderState = rememberSliderState(value = value.coerceIn(0f, 1f))
    val hapticFeedback = LocalHapticFeedback.current
    var dragging by remember { mutableStateOf(false) }
    var wasAtStop by remember { mutableStateOf(false) }
    var previousValue by remember { mutableFloatStateOf(value) }

    // 拖动期间以手指位置为准，避免 CameraX 回传的倍率把滑块往回拉。
    LaunchedEffect(value, dragging, stopPosition) {
        if (!dragging) {
            val coerced = value.coerceIn(0f, 1f)
            if (sliderState.value != coerced) sliderState.value = coerced
            previousValue = coerced
            wasAtStop = stopPosition?.let { stop ->
                abs(coerced - stop) <= ZOOM_STOP_HAPTIC_DEADBAND
            } ?: false
        }
    }

    val handleValueChange: (Float) -> Unit = { newValue ->
        dragging = true
        if (stopPosition != null) {
            val atStop = abs(newValue - stopPosition) <= ZOOM_STOP_HAPTIC_DEADBAND
            val crossed = (previousValue - stopPosition) * (newValue - stopPosition) < 0f
            // 进入 1× 或快速穿过时给一次轻触反馈；停在附近不会连续震动。
            if ((atStop && !wasAtStop) || crossed) {
                hapticFeedback.performHapticFeedback(HapticFeedbackType.SegmentTick)
            }
            wasAtStop = atStop
        }
        previousValue = newValue
        sliderState.value = newValue
        onValueChange(newValue)
    }
    val handleValueChangeFinished = {
        dragging = false
        onValueChangeFinished()
    }
    val sliderDescription = stringResource(R.string.camera_zoom_slider)

    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 3.dp,
        shadowElevation = 8.dp
    ) {
        Slider(
            state = sliderState,
            onValueChange = handleValueChange,
            onValueChangeFinished = handleValueChangeFinished,
            enabled = enabled,
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f)
            ),
            modifier = Modifier
                .width(width)
                .padding(horizontal = ZOOM_SLIDER_HORIZONTAL_PADDING, vertical = 2.dp)
                .semantics {
                    contentDescription = sliderDescription
                })
    }
}

@Composable
private fun LensCapsules(
    lenses: List<CameraLens>,
    activeLens: CameraLens?,
    currentRatio: Float,
    enabled: Boolean,
    textRotation: Float,
    onLensSelected: (Float) -> Unit
) {
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(ZOOM_CAPSULE_GAP),
        verticalAlignment = Alignment.CenterVertically
    ) {
        lenses.forEach { lens ->
            LensCapsule(
                lens = lens,
                activeLens = activeLens,
                currentRatio = currentRatio,
                enabled = enabled,
                textRotation = textRotation,
                onSelect = { onLensSelected(lens.ratio) })
        }
    }
}

@Composable
private fun LensCapsule(
    lens: CameraLens,
    activeLens: CameraLens?,
    currentRatio: Float,
    enabled: Boolean,
    textRotation: Float,
    onSelect: () -> Unit
) {
    val selected = activeLens?.ratio == lens.ratio
    // 当前镜头胶囊显示实时倍率，其余胶囊保留固定锚点，方便快速跳转。
    val label = if (selected) formatZoomRatio(currentRatio) else lens.label
    val lensDescription = stringResource(lens.kind.labelRes)
    val hapticFeedback = LocalHapticFeedback.current

    Surface(
        onClick = {
            if (abs(lens.ratio - 1f) <= ZOOM_RATIO_EPSILON) {
                hapticFeedback.performHapticFeedback(HapticFeedbackType.SegmentTick)
            }
            onSelect()
        },
        enabled = enabled,
        shape = CircleShape,
        color = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.82f)
        },
        contentColor = if (selected) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        border = BorderStroke(
            width = 1.dp, color = if (selected) {
                Color.Transparent
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
            }
        ),
        shadowElevation = if (selected) 5.dp else 2.dp,
        modifier = Modifier
            .size(ZOOM_CAPSULE_SIZE)
            .semantics {
                contentDescription = "$lensDescription $label"
                this.selected = selected
            }) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                modifier = Modifier.rotate(textRotation),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFeatureSettings = "tnum"
                ),
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}
