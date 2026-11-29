package dev.opensms.app.ui

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object TimeFormatters {
    private val timeFmt = DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault())
    private val dayMonthFmt = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())
    private val dayMonthYearFmt = DateTimeFormatter.ofPattern("d MMM yy", Locale.getDefault())

    fun formatInboxTimestamp(timestampMillis: Long): String {
        if (timestampMillis <= 0L) return ""
        val zone = ZoneId.systemDefault()
        val dt = Instant.ofEpochMilli(timestampMillis).atZone(zone)
        val today = LocalDate.now(zone)
        val msgDate = dt.toLocalDate()
        return when {
            msgDate == today -> dt.format(timeFmt)
            msgDate == today.minusDays(1) -> "Yesterday"
            msgDate.year == today.year -> dt.format(dayMonthFmt)
            else -> dt.format(dayMonthYearFmt)
        }
    }

    fun formatBubbleTimestamp(timestampMillis: Long): String {
        if (timestampMillis <= 0L) return ""
        val zone = ZoneId.systemDefault()
        val dt = Instant.ofEpochMilli(timestampMillis).atZone(zone)
        val today = LocalDate.now(zone)
        val msgDate = dt.toLocalDate()
        val time = dt.format(timeFmt)
        return when {
            msgDate == today -> time
            msgDate == today.minusDays(1) -> "Yesterday, $time"
            msgDate.year == today.year -> "${dt.format(dayMonthFmt)}, $time"
            else -> "${dt.format(dayMonthYearFmt)}, $time"
        }
    }
}
