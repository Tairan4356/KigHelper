package com.ziegler.kighelper.ui.screens.history

import android.content.Context
import android.text.format.DateFormat
import com.ziegler.kighelper.R
import com.ziegler.kighelper.i18n.AppLocaleStore
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private fun timelineLocalizedContext(context: Context): Context {
    return AppLocaleStore.currentLocalizedContext(context)
}

private fun timelineLocale(context: Context) =
    timelineLocalizedContext(context).resources.configuration.locales[0]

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

private fun timelineTimeFormat(context: Context): DateTimeFormatter {
    val locale = timelineLocale(context)
    val pattern = DateFormat.getBestDateTimePattern(locale, "Hm")
    return DateTimeFormatter.ofPattern(pattern, locale)
}

/** 时光轴分组标题：今天、昨天或完整日期。 */
internal fun formatTimelineDateLabel(context: Context, date: LocalDate?): String {
    val resources = timelineLocalizedContext(context).resources
    if (date == null) return resources.getString(R.string.timeline_unknown_date)
    val today = LocalDate.now()
    return when (date) {
        today -> resources.getString(R.string.timeline_today)
        today.minusDays(1) -> resources.getString(R.string.timeline_yesterday)
        else -> date.format(timelineDateFormat(context))
    }
}

/** 快速浏览手柄旁只显示到月份，避免长日期挤压气泡宽度。 */
internal fun formatTimelineMonthLabel(context: Context, date: LocalDate?): String {
    return date?.format(timelineMonthFormat(context))
        ?: timelineLocalizedContext(context).resources.getString(R.string.timeline_unknown_date)
}

/** 列表和分组标题使用同一套应用语言与日期格式。 */
internal fun formatTimelineTime(context: Context, timestamp: Long): String {
    if (timestamp <= 0L) {
        return timelineLocalizedContext(context).resources.getString(R.string.timeline_unknown_time)
    }
    return Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault())
        .format(timelineTimeFormat(context))
}

/** 查看器底部显示拍摄时间，例如“今天 18:06”。 */
internal fun formatTimelineTimestamp(context: Context, timestamp: Long): String {
    val resources = timelineLocalizedContext(context).resources
    if (timestamp <= 0L) return resources.getString(R.string.timeline_unknown_time)
    val dateTime = Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault())
    val dateLabel = when (dateTime.toLocalDate()) {
        LocalDate.now() -> resources.getString(R.string.timeline_today)
        LocalDate.now().minusDays(1) -> resources.getString(R.string.timeline_yesterday)
        else -> dateTime.format(timelineDateFormat(context))
    }
    return "$dateLabel ${dateTime.format(timelineTimeFormat(context))}"
}
