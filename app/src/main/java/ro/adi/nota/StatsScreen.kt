package ro.adi.nota

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalDate

private enum class StatsRange(val label: String, val days: Long?) {
    WEEK("7 zile", 6), MONTH("30 zile", 29), YEAR("Anul", 364), ALL("Total", null)
}

private fun duration(ms: Long): String {
    val minutes = ms / 60_000
    return when {
        minutes >= 60 -> "${minutes / 60} h ${minutes % 60} min"
        minutes >= 1 -> "$minutes min"
        else -> "${ms / 1000} s"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    var range by remember { mutableStateOf(StatsRange.MONTH) }
    var version by remember { mutableIntStateOf(0) }
    var confirmReset by remember { mutableStateOf(false) }
    val today = Stats.today()
    val summary = remember(range, version) { Stats.summary(context, range.days?.let { today - it }) }
    BackHandler(onBack = onClose)

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = { Text("Statistici") },
                navigationIcon = {
                    IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Înapoi") }
                },
                actions = { TextButton(onClick = { confirmReset = true }) { Text("Șterge") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StatsRange.entries.forEach {
                        FilterChip(selected = range == it, onClick = { range = it }, label = { Text(it.label) })
                    }
                }
            }
            if (summary.totalMs == 0L) {
                item {
                    Text(
                        "Încă nu e nimic aici. Statisticile apar pe măsură ce asculți muzică. Totul rămâne pe telefon.",
                        modifier = Modifier.padding(24.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                return@LazyColumn
            }
            item {
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BigNumber("Timp ascultat", duration(summary.totalMs), Modifier.weight(1.3f))
                    BigNumber("Redări", summary.totalPlays.toString(), Modifier.weight(1f))
                    BigNumber("Piese", summary.distinctTracks.toString(), Modifier.weight(1f))
                }
            }
            chartItem(this, range, summary, today)
            section("Top piese", summary.tracks.take(10).map { Triple(it.title, "${it.artist.ifBlank { "Artist necunoscut" }} • ${plays(it.plays)} • ${duration(it.ms)}", it.plays) })
            section("Top artiști", summary.artists.take(10).map { Triple(it.first, "${plays(it.third)} • ${duration(it.second)}", it.third) })
            section("Top albume", summary.albums.take(10).map { Triple(it.first, "${plays(it.third)} • ${duration(it.second)}", it.third) })
        }
    }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Ștergi statisticile?") },
            text = { Text("Se șterge tot istoricul de ascultare de pe acest telefon. Nu se poate anula.") },
            confirmButton = {
                TextButton(onClick = {
                    Stats.reset(context)
                    version++
                    confirmReset = false
                }) { Text("Șterge") }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Anulează") } },
        )
    }
}

private fun plays(n: Int) = if (n == 1) "1 redare" else "$n redări"

@Composable
private fun BigNumber(label: String, value: String, modifier: Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f))) {
        Column(Modifier.padding(12.dp)) {
            Text(value, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f))
        }
    }
}

private fun chartItem(scope: androidx.compose.foundation.lazy.LazyListScope, range: StatsRange, s: StatsSummary, today: Long) {
    if (range == StatsRange.ALL) return
    // Zilele din interval; pentru un an, grupăm pe luni.
    val bars: List<Pair<String, Long>> = if (range == StatsRange.YEAR) {
        val now = LocalDate.ofEpochDay(today)
        (11 downTo 0).map { back ->
            val month = now.minusMonths(back.toLong()).withDayOfMonth(1)
            val ms = s.perDay.filterKeys { LocalDate.ofEpochDay(it).let { d -> d.year == month.year && d.month == month.month } }.values.sum()
            month.month.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault()).take(3) to ms
        }
    } else {
        val n = (range.days ?: 6).toInt() + 1
        (n - 1 downTo 0).map { back ->
            val day = today - back
            LocalDate.ofEpochDay(day).dayOfMonth.toString() to (s.perDay[day] ?: 0L)
        }
    }
    scope.item {
        Card(
            Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f)),
        ) {
            val max = (bars.maxOfOrNull { it.second } ?: 1L).coerceAtLeast(1L)
            Column(Modifier.padding(12.dp)) {
                Text("Timp ascultat pe ${if (range == StatsRange.YEAR) "luni" else "zile"}", style = MaterialTheme.typography.labelLarge)
                Row(
                    Modifier.fillMaxWidth().height(96.dp).padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    bars.forEach { (_, value) ->
                        Box(Modifier.weight(1f).height((8 + 88 * value.toFloat() / max).dp).background(
                            MaterialTheme.colorScheme.primary.copy(alpha = if (value > 0) 1f else 0.2f),
                            RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp),
                        ))
                    }
                }
                if (bars.size <= 14 || range == StatsRange.YEAR) {
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        bars.forEach { (label, _) ->
                            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, maxLines = 1,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.section(title: String, rows: List<Triple<String, String, Int>>) {
    if (rows.isEmpty()) return
    item {
        Text(title, Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), style = MaterialTheme.typography.titleMedium)
    }
    val top = rows.maxOf { it.third }.coerceAtLeast(1)
    items(rows.size) { i ->
        val (name, detail, count) = rows[i]
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${i + 1}", Modifier.width(28.dp), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                LinearProgressIndicator(
                    progress = { count.toFloat() / top },
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp).height(3.dp),
                    drawStopIndicator = {},
                )
            }
        }
    }
}
