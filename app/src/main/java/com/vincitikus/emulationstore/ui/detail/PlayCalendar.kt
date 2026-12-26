package com.vincitikus.emulationstore.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vincitikus.emulationstore.data.library.PlaySession
import com.vincitikus.emulationstore.ui.theme.Neon
import java.text.DateFormatSymbols
import java.util.Calendar

/** The minutes played on each of the last days, oldest first, in whole weeks that end with the week of [now]. */
fun playDays(sittings: List<PlaySession>, now: Long, weeks: Int, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): List<Pair<Long, Int>> {
    val day = Calendar.getInstance(zone).apply {
        timeInMillis = now
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        // Back to the first day of this week, then to the first week shown.
        add(Calendar.DAY_OF_YEAR, -((get(Calendar.DAY_OF_WEEK) - firstDayOfWeek + 7) % 7))
        add(Calendar.WEEK_OF_YEAR, -(weeks - 1))
    }
    return List(weeks * 7) {
        val start = day.timeInMillis
        day.add(Calendar.DAY_OF_YEAR, 1)
        val end = day.timeInMillis
        // A sitting counts for the day it was started on.
        start to (sittings.filter { it.startedAt in start until end }.sumOf { it.durationMs } / 60_000).toInt()
    }
}

/** A small calendar of the last weeks: one square a day, brighter the longer the game was played. */
@Composable
fun PlayCalendar(sittings: List<PlaySession>, modifier: Modifier = Modifier, now: Long = System.currentTimeMillis(), weeks: Int = 16) {
    val days = remember(sittings, now / 3_600_000) { playDays(sittings, now, weeks) }
    val months = remember { DateFormatSymbols.getInstance().shortMonths }
    val calendar = remember { Calendar.getInstance() }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        days.chunked(7).forEachIndexed { index, week ->
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                // The month's name stands over the week it begins in.
                val first = week.firstOrNull { (start, _) -> calendar.timeInMillis = start; calendar.get(Calendar.DAY_OF_MONTH) == 1 } ?: week.first().takeIf { index == 0 }
                Box(Modifier.size(14.dp)) {
                    if (first != null) {
                        calendar.timeInMillis = first.first
                        Text(
                            months[calendar.get(Calendar.MONTH)], color = Neon.TextDim, style = MaterialTheme.typography.labelSmall,
                            maxLines = 1, softWrap = false, modifier = Modifier.wrapContentWidth(Alignment.Start, unbounded = true),
                        )
                    }
                }
                week.forEach { (start, minutes) ->
                    val color = when {
                        start > now -> Neon.Panel
                        minutes <= 0 -> Neon.PanelHigh
                        minutes < 30 -> Neon.Cyan.copy(alpha = 0.35f)
                        minutes < 120 -> Neon.Cyan.copy(alpha = 0.65f)
                        else -> Neon.Cyan
                    }
                    Box(Modifier.size(14.dp).background(color, RoundedCornerShape(3.dp)))
                }
            }
        }
    }
}
