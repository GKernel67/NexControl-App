package com.nexcontrol.core.ui.util

import android.text.format.DateUtils
import java.time.Instant

/** "5 minutes ago", "Yesterday", localised by the platform. */
fun relativeTime(instant: Instant, now: Long = System.currentTimeMillis()): String =
    DateUtils.getRelativeTimeSpanString(instant.toEpochMilli(), now, DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE)
        .toString()

fun formatDuration(millis: Long): String = when {
    millis < 1_000 -> "$millis ms"
    millis < 60_000 -> "%.1f s".format(millis / 1_000.0)
    else -> "%d min %d s".format(millis / 60_000, millis / 1_000 % 60)
}
