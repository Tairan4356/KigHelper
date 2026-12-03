package com.ziegler.kighelper.ui.screens.history

import android.content.Context
import android.text.format.DateFormat
import com.ziegler.kighelper.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private fun timelineLocale(context: Context) = context.resources.configuration.locales[0]

private fun timelineDateFormat(context: Context): DateTimeFormatter {
    val locale = timelineLocale(context)
    val pattern = DateFormat.getBestDateTimePattern(locale, "yMMMd")
    return DateTimeFormatter.ofPattern(pattern, locale)
}

private fun timelineMonthFormat(context: Context): DateTimeFormatter {
    val locale = timelineLocale(context)
    val pattern = DateFormat.getBestDateTimePattern(locale, "yMMMM")
    return DateTimeFormatter.ofPattern(pattern, locale)
}

private val timelineTimeFormat = DateTimeFormatter.ofPattern("HH:mm")

/** 时光轴分组标题：今天、昨天或完整日期。 */
internal fun formatTimelineDateLabel(context: Context, date: LocalDate?): String {
    if (date == null) return context.getString(R.string.timeline_unknown_date)
    val today = LocalDate.now()
    return when (date) {
        today -> context.getString(R.string.timeline_today)
        today.minusDays(1) -> context.getString(R.string.timeline_yesterday)
        else -> date.format(timelineDateFormat(context))
    }
}

/** 快速浏览手柄旁只显示到月份，避免长日期挤压气泡宽度。 */
internal fun formatTimelineMonthLabel(context: Context, date: LocalDate?): String {
    return date?.format(timelineMonthFormat(context))
        ?: context.getString(R.string.timeline_unknown_date)
}

/** 查看器底部显示拍摄时间，例如“今天 18:06”。 */
internal fun formatTimelineTimestamp(context: Context, timestamp: Long): String {
    if (timestamp <= 0L) return context.getString(R.string.timeline_unknown_time)
    val dateTime = Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault())
    val dateLabel = when (dateTime.toLocalDate()) {
        LocalDate.now() -> context.getString(R.string.timeline_today)
        LocalDate.now().minusDays(1) -> context.getString(R.string.timeline_yesterday)
        else -> dateTime.format(timelineDateFormat(context))
    }
    return "$dateLabel ${dateTime.format(timelineTimeFormat)}"
}
