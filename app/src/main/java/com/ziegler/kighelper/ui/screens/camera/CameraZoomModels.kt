package com.ziegler.kighelper.ui.screens.camera

import androidx.annotation.StringRes
import com.ziegler.kighelper.R
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/** 物理镜头的焦段类型，仅用于无障碍描述，不参与变焦计算。 */
internal enum class CameraLensKind(@field:StringRes val labelRes: Int) {
    ULTRA_WIDE(R.string.camera_lens_ultra_wide), WIDE(R.string.camera_lens_wide), MAIN(R.string.camera_lens_main), TELE(
        R.string.camera_lens_tele
    )
}

/**
 * 一个可点击的镜头锚点。
 *
 * [ratio] 是相对默认主摄的倍率，例如 0.8、1、2；[label] 是界面上的紧凑读数。
 */
internal data class CameraLens(
    val ratio: Float, val label: String, val kind: CameraLensKind
)

/**
 * 相机页使用的变焦状态。
 *
 * 该状态完全由 CameraX 的 [androidx.camera.core.ZoomState] 派生，页面只读不写，
 * 避免滑条、双指和镜头按钮各自维护一套倍率。
 */
internal data class CameraZoomState(
    val minRatio: Float = 1f,
    val maxRatio: Float = 1f,
    val ratio: Float = 1f,
    val lenses: List<CameraLens> = emptyList(),
    val sliderScale: CameraZoomSliderScale = CameraZoomSliderScale(emptyList())
) {
    val isAvailable: Boolean
        get() = maxRatio > minRatio + ZOOM_EPSILON

    val activeLens: CameraLens?
        get() = activeCameraLens(lenses, ratio)

    val ratioLabel: String
        get() = formatZoomRatio(ratio)
}

/**
 * 变焦滑条的刻度尺。
 *
 * 可用镜头（以及最小/最大倍率）在滑条上等宽分段，镜头按钮因此均匀分布；
 * 每段内部使用对数插值，让超广角到长焦的拖动速度尽量一致。
 */
internal data class CameraZoomSliderScale(val stops: List<Float>) {

    val isAvailable: Boolean
        get() = stops.size >= 2 && stops.last() > stops.first() + ZOOM_EPSILON

    /** 当前倍率对应的滑条位置，范围 0..1。 */
    fun positionFor(ratio: Float): Float {
        if (!isAvailable) return 0f
        val safeRatio = if (ratio.isFinite()) {
            ratio.coerceIn(stops.first(), stops.last())
        } else {
            stops.first()
        }
        val index = segmentIndex(safeRatio)
        val start = stops[index]
        val end = stops[index + 1]
        val local = when {
            safeRatio <= start + ZOOM_EPSILON -> 0f
            safeRatio >= end - ZOOM_EPSILON -> 1f
            else -> (ln(safeRatio / start) / ln(end / start)).coerceIn(0f, 1f)
        }
        return (index + local) / (stops.size - 1)
    }

    /** 滑条位置对应的变焦倍率。 */
    fun ratioFor(position: Float): Float {
        if (!isAvailable) return stops.firstOrNull() ?: 1f
        val safePosition = if (position.isFinite()) position.coerceIn(0f, 1f) else 0f
        val scaled = safePosition * (stops.size - 1)
        val index = scaled.toInt().coerceIn(0, stops.lastIndex - 1)
        val local = scaled - index
        if (local <= 0f) return stops[index]
        if (local >= 1f) return stops[index + 1]
        val start = stops[index]
        val end = stops[index + 1]
        return start * (end / start).pow(local)
    }

    /** 某个镜头锚点在滑条上的位置；找不到时返回 null。 */
    fun positionOfStop(ratio: Float): Float? {
        if (!isAvailable) return null
        val index = stops.indexOfFirst { abs(it - ratio) <= ZOOM_EPSILON }
        return if (index >= 0) index.toFloat() / (stops.size - 1) else null
    }

    private fun segmentIndex(ratio: Float): Int {
        for (index in 0 until stops.lastIndex) {
            if (ratio <= stops[index + 1]) return index
        }
        return stops.lastIndex - 1
    }
}

/**
 * 把最小/最大倍率和镜头锚点整理成等距刻度。
 *
 * 距离过近的刻度会合并，避免 0.53× 与 0.57× 这类几乎相同的值各自占用一大段滑条。
 */
internal fun resolveZoomSliderScale(
    lenses: List<CameraLens>, minRatio: Float, maxRatio: Float
): CameraZoomSliderScale {
    if (!minRatio.isFinite() || !maxRatio.isFinite() || minRatio <= 0f || maxRatio <= minRatio) {
        return CameraZoomSliderScale(emptyList())
    }

    val stops = mutableListOf(minRatio)
    lenses.map { it.ratio }.filter { ratio ->
        ratio.isFinite() && ratio > minRatio + ZOOM_EPSILON && ratio < maxRatio - ZOOM_EPSILON
    }.sorted().forEach { ratio ->
        val previous = stops.last()
        val relativeGap = (ratio - previous) / previous
        if (relativeGap > SLIDER_STOP_MERGE_RATIO) stops += ratio
    }

    // 最大倍率始终保留；如果它与最后一颗镜头太近，就用最大倍率替换该镜头。
    val last = stops.last()
    if ((maxRatio - last) / last > SLIDER_STOP_MERGE_RATIO || stops.size == 1) {
        stops += maxRatio
    } else {
        stops[stops.lastIndex] = maxRatio
    }

    return CameraZoomSliderScale(stops)
}

/**
 * 把 CameraX 暴露的物理镜头倍率整理成界面按钮。
 *
 * - 只保留当前逻辑相机可达的倍率；
 * - 自动补上主摄 1×；
 * - 相近倍率去重，避免 0.98× 与 1× 同时出现；
 * - 不生成任何硬编码的 0.5/2/5 档位。
 */
internal fun resolveCameraLenses(
    physicalRatios: Collection<Float>, minRatio: Float, maxRatio: Float
): List<CameraLens> {
    if (!minRatio.isFinite() || !maxRatio.isFinite() || maxRatio < minRatio) return emptyList()

    val candidates = buildList {
        physicalRatios.forEach { ratio ->
            if (ratio.isFinite() && ratio > 0f) add(ratio)
        }
        add(1f)
    }.filter { ratio ->
        ratio in (minRatio - ZOOM_EPSILON)..(maxRatio + ZOOM_EPSILON)
    }

    // 先处理主摄，避免 0.96、1.04 之类的物理镜头把标准 1× 锚点挤掉。
    val ordered = buildList {
        if (candidates.any { abs(it - 1f) <= ZOOM_EPSILON }) add(1f)
        addAll(candidates.filter { abs(it - 1f) > ZOOM_EPSILON }.sorted())
    }

    val deduped = mutableListOf<Float>()
    val labels = mutableSetOf<String>()
    ordered.forEach { ratio ->
        val label = formatZoomRatio(ratio)
        val duplicate = label in labels || deduped.any { existing ->
            abs(existing - ratio) / max(existing, ratio) <= LENS_DEDUPE_RATIO
        }
        if (!duplicate) {
            deduped += ratio
            labels += label
        }
    }

    return deduped.sorted().map { ratio ->
        CameraLens(
            ratio = ratio, label = formatZoomRatio(ratio), kind = cameraLensKind(ratio)
        )
    }
}

/** 界面读数：最多一位小数；整数倍率省略“.0”。 */
internal fun formatZoomRatio(ratio: Float): String {
    val safeRatio = if (ratio.isFinite() && ratio > 0f) ratio else 1f
    val rounded = (safeRatio * 10f).roundToInt() / 10f
    val text = if (abs(rounded - rounded.toInt()) < 0.01f) {
        rounded.toInt().toString()
    } else {
        String.format(Locale.US, "%.1f", rounded)
    }
    return "$text×"
}

/** 按对数距离选择当前最接近的镜头，避免 0.8/1/2 档位在长焦端偏向主摄。 */
internal fun activeCameraLens(lenses: List<CameraLens>, ratio: Float): CameraLens? {
    if (lenses.isEmpty()) return null
    val safeRatio = if (ratio.isFinite() && ratio > 0f) ratio else 1f
    return lenses.minByOrNull { lens ->
        abs(ln(lens.ratio / safeRatio))
    }
}

internal fun cameraLensKind(ratio: Float): CameraLensKind = when {
    ratio < 0.7f -> CameraLensKind.ULTRA_WIDE
    ratio < 0.95f -> CameraLensKind.WIDE
    ratio <= 1.05f -> CameraLensKind.MAIN
    else -> CameraLensKind.TELE
}

private const val LENS_DEDUPE_RATIO = 0.05f
private const val SLIDER_STOP_MERGE_RATIO = 0.05f
private const val ZOOM_EPSILON = 0.001f
