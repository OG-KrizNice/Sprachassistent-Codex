package de.kriz.sprachassistent

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

internal fun recordingHour(file: File): Int {
    val clock = file.name.removePrefix("Aufnahme_").substringAfter('_', "").take(6)
    return runCatching {
        require(clock.length == 6)
        LocalTime.of(clock.take(2).toInt(), clock.substring(2, 4).toInt(), clock.takeLast(2).toInt()).hour
    }.getOrElse { Instant.ofEpochMilli(file.lastModified()).atZone(ZoneId.systemDefault()).hour }
}

@Composable
internal fun UsageScreen(recordings: List<RecordingItem>, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val store = remember(context) { UsageStore(context.applicationContext) }
    var days by rememberSaveable { mutableStateOf(7) }
    var showAppTime by rememberSaveable { mutableStateOf(false) }
    var today by remember { mutableStateOf(LocalDate.now()) }
    var foreground by remember { mutableStateOf(store.recent(days, today)) }
    LaunchedEffect(days) {
        while (true) {
            today = LocalDate.now()
            foreground = store.recent(days, today)
            delay(10_000)
        }
    }
    val start = today.minusDays(days - 1L)
    val relevant = remember(recordings, start, today) { recordings.filter { it.day in start..today } }
    val appUsage = foreground.filter { it.date in start..today }
    val byDay = relevant.groupBy { it.day }
    val appByDay = appUsage.groupBy { it.date }
    val hours = List(24) { hour ->
        if (showAppTime) appUsage.filter { it.hour == hour }.sumOf { it.activeMs }
        else relevant.filter { recordingHour(it.file) == hour }.sumOf { it.durationMs }
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { EditorialHeading(tr(R.string.ui_nutzungsstatistik), tr(R.string.ui_startseite), onBack) }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(7, 30).forEach { period ->
                    FilterChip(selected = days == period, onClick = { days = period }, label = { Text(tr(R.string.ui__1_s_tage, period)) })
                }
            }
        }
        item {
            EditorialPanel {
                Text(tr(R.string.ui_im_gewahlten_zeitraum), style = MaterialTheme.typography.titleLarge)
                Text("${relevant.size} Aufnahmen · ${usageDuration(relevant.sumOf { it.durationMs })} Audio")
                Text("${usageDuration(appUsage.sumOf { it.activeMs })} App im Vordergrund")
                Text(tr(R.string.ui_aufnahmen_zahlen_nach_ihrem_startzeitpunkt_die_),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            EditorialPanel {
                Text(tr(R.string.ui_nach_uhrzeit), style = MaterialTheme.typography.titleLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !showAppTime, onClick = { showAppTime = false }, label = { Text(tr(R.string.ui_aufnahmedauer)) })
                    FilterChip(selected = showAppTime, onClick = { showAppTime = true }, label = { Text(tr(R.string.ui_app_zeit)) })
                }
                HourChart(hours)
            }
        }
        item { Text(tr(R.string.ui_nach_datum), style = MaterialTheme.typography.titleLarge) }
        items(days, key = { index -> today.minusDays(index.toLong()).toEpochDay() }) { index ->
            val date = today.minusDays(index.toLong())
            val items = byDay[date].orEmpty()
            val active = appByDay[date].orEmpty().sumOf { it.activeMs }
            EditorialPanel {
                Text(date.format(dayDateFormat), style = MaterialTheme.typography.titleMedium)
                Text("${items.size} Aufnahmen · ${usageDuration(items.sumOf { it.durationMs })} Audio")
                Text(tr(R.string.ui__1_s_app_im_vordergrund, usageDuration(active)), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun HourChart(hours: List<Long>) {
    val peak = hours.indices.maxByOrNull { hours[it] } ?: return
    val max = hours[peak]
    if (max == 0L) {
        Text(tr(R.string.ui_in_diesem_zeitraum_gibt_es_hier_noch_keine_akti), color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val color = MaterialTheme.colorScheme.primary
    val axisColor = MaterialTheme.colorScheme.outlineVariant
    val description = hours.mapIndexedNotNull { hour, ms -> if (ms > 0) "$hour Uhr ${usageDuration(ms)}" else null }.joinToString(", ")
    Text(tr(R.string.ui_am_meisten_um_1_s_uhr_2_s, peak.toString().padStart(2, '0'), usageDuration(max)))
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Canvas(Modifier.fillMaxWidth().height(100.dp).semantics { contentDescription = description }) {
            val width = size.width / hours.size
            drawLine(axisColor, Offset(0f, size.height), Offset(size.width, size.height))
            hours.forEachIndexed { index, value ->
                if (value > 0) {
                    val height = (size.height * value.toDouble() / max).toFloat().coerceAtLeast(1.dp.toPx())
                    drawRect(color, Offset((index + 0.15f) * width, size.height - height), Size(0.7f * width, height))
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf("0 Uhr", "6 Uhr", "12 Uhr", "18 Uhr", "24 Uhr").forEach {
                Text(it, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

private fun usageDuration(milliseconds: Long): String {
    val seconds = milliseconds / 1000
    return when {
        seconds >= 3600 -> "${seconds / 3600} h ${seconds / 60 % 60} min"
        seconds >= 60 -> "${seconds / 60} min ${seconds % 60} s"
        else -> "$seconds s"
    }
}
