package com.smartfitness.app.ui.screens

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.github.mikephil.charting.charts.LineChart
import com.github.mikephil.charting.components.XAxis
import com.github.mikephil.charting.data.Entry
import com.github.mikephil.charting.data.LineData
import com.github.mikephil.charting.data.LineDataSet
import com.github.mikephil.charting.formatter.IndexAxisValueFormatter
import com.smartfitness.app.data.model.AthleteLevel
import com.smartfitness.app.data.model.CompletionStatus
import com.smartfitness.app.data.model.SessionState
import com.smartfitness.app.data.model.WorkoutSessionWithItems
import com.smartfitness.app.ui.viewmodel.NutritionViewModel
import com.smartfitness.app.ui.viewmodel.ProfileViewModel
import com.smartfitness.app.ui.viewmodel.WorkoutViewModel
import java.time.LocalDate

private enum class ChartMetric(val title: String, val unit: String, val hexColor: String) {
    TONNAGE("Тоннаж", "кг", "#00A87E"),
    ONE_RM("Сила 1ПМ", "кг", "#F59E0B"),
    STEPS("Шаги", "шаг.", "#8B5CF6"),
    WATER("Вода", "мл", "#0EA5E9")
}

@Composable
fun StatsScreen(
    workoutViewModel: WorkoutViewModel,
    profileViewModel: ProfileViewModel,
    nutritionViewModel: NutritionViewModel
) {
    val completedSessions by workoutViewModel.completedSessions.collectAsState()
    val allSessions by workoutViewModel.allSessions.collectAsState()
    val profile by profileViewModel.profile.collectAsState()
    val nutritionPrefs by nutritionViewModel.preferences.collectAsState()
    val stepsState by workoutViewModel.stepsState.collectAsState()

    var periodDays by remember { mutableIntStateOf(30) }
    var selectedMetric by remember { mutableStateOf(ChartMetric.TONNAGE) }

    val filteredCompleted = remember(completedSessions, periodDays) {
        val cutoff = LocalDate.now().minusDays(periodDays.toLong())
        completedSessions.filter {
            runCatching { !LocalDate.parse(it.session.sessionDate).isBefore(cutoff) }.getOrDefault(true)
        }
    }

    val historySessions = remember(allSessions, periodDays) {
        val cutoff = LocalDate.now().minusDays(periodDays.toLong())
        allSessions
            .filter { it.session.state == SessionState.COMPLETED || it.session.state == SessionState.CANCELLED }
            .filter { runCatching { !LocalDate.parse(it.session.sessionDate).isBefore(cutoff) }.getOrDefault(true) }
            .distinctBy { it.session.id }
    }

    val totalTonnage = remember(filteredCompleted) {
        filteredCompleted.sumOf { it.session.totalTonnage.toDouble() }.toInt()
    }
    val best1RM = remember(filteredCompleted) {
        filteredCompleted.maxOfOrNull { it.session.maxEstimated1RM } ?: 0f
    }
    val avgCompletion = remember(filteredCompleted) {
        if (filteredCompleted.isEmpty()) 0
        else filteredCompleted.map { it.getCompletionPercentage() }.average().toInt()
    }

    val allItems = remember(historySessions) { historySessions.flatMap { it.items } }
    val completedItems = allItems.count { it.status == CompletionStatus.COMPLETED }
    val partialItems = allItems.count { it.status == CompletionStatus.PARTIAL }
    val skippedItems = allItems.count { it.status == CompletionStatus.SKIPPED }

    val waterSeries = remember(nutritionPrefs.waterHistory, periodDays) {
        val today = LocalDate.now()
        val daysCount = periodDays.coerceAtMost(14)
        (daysCount - 1 downTo 0).map { offset ->
            val d = today.minusDays(offset.toLong())
            d.toString().takeLast(5) to (nutritionPrefs.waterHistory[d.toString()] ?: 0).toFloat()
        }
    }

    val stepsSeries = remember(stepsState.stepsHistory, periodDays) {
        val today = LocalDate.now()
        val daysCount = periodDays.coerceAtMost(14)
        (daysCount - 1 downTo 0).map { offset ->
            val d = today.minusDays(offset.toLong())
            d.toString().takeLast(5) to (stepsState.stepsHistory[d.toString()] ?: 0).toFloat()
        }
    }

    val totalStepsInPeriod = remember(stepsState.stepsHistory, periodDays) {
        val cutoff = LocalDate.now().minusDays(periodDays.toLong())
        stepsState.stepsHistory.entries
            .filter { (iso, _) -> runCatching { !LocalDate.parse(iso).isBefore(cutoff) }.getOrDefault(false) }
            .sumOf { it.value }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Шапка + отдельная полноразмерная строка выбора периода (не ломается на узких экранах)
        item(key = "header") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Column {
                    Text("Прогресс и аналитика", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "Показатели за последние $periodDays дн.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                val periods = listOf(7, 30, 90)
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    periods.forEachIndexed { idx, days ->
                        SegmentedButton(
                            selected = periodDays == days,
                            onClick = { periodDays = days },
                            shape = SegmentedButtonDefaults.itemShape(idx, periods.size)
                        ) {
                            Text(
                                text = "$days дн.",
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // KPI-сетка 2×2
        item(key = "kpi_grid") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    KpiStatCard(
                        title = "Тренировок",
                        value = "${filteredCompleted.size}",
                        icon = Icons.Default.FitnessCenter,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    KpiStatCard(
                        title = "Общий тоннаж",
                        value = "$totalTonnage кг",
                        icon = Icons.Default.LocalFireDepartment,
                        tint = Color(0xFFF59E0B),
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    KpiStatCard(
                        title = "Лучший 1ПМ",
                        value = "$best1RM кг",
                        icon = Icons.Default.EmojiEvents,
                        tint = Color(0xFF00A87E),
                        modifier = Modifier.weight(1f)
                    )
                    KpiStatCard(
                        title = "Шаги ($periodDays дн.)",
                        value = "$totalStepsInPeriod",
                        icon = Icons.AutoMirrored.Filled.DirectionsWalk,
                        tint = Color(0xFF8B5CF6),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Карточка графика MPAndroidChart (4 метрики с горизонтальной прокруткой)
        item(key = "chart_card") {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ChartMetric.entries.forEach { metric ->
                            FilterChip(
                                selected = selectedMetric == metric,
                                onClick = { selectedMetric = metric },
                                label = {
                                    Text(
                                        text = metric.title,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            )
                        }
                    }

                    val points: List<Pair<String, Float>> = when (selectedMetric) {
                        ChartMetric.TONNAGE -> filteredCompleted.map {
                            it.session.sessionDate.takeLast(5) to it.session.totalTonnage
                        }
                        ChartMetric.ONE_RM -> filteredCompleted.map {
                            it.session.sessionDate.takeLast(5) to it.session.maxEstimated1RM
                        }
                        ChartMetric.STEPS -> stepsSeries
                        ChartMetric.WATER -> waterSeries
                    }

                    if (points.isEmpty() || points.all { it.second <= 0f }) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                "Пока недостаточно данных для графика «${selectedMetric.title}».",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            FilledTonalButton(onClick = { workoutViewModel.seedDemoHistory() }) {
                                Icon(Icons.Default.Science, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Загрузить демо-данные")
                            }
                        }
                    } else {
                        MetricLineChart(
                            points = points,
                            label = "${selectedMetric.title} (${selectedMetric.unit})",
                            colorHex = selectedMetric.hexColor
                        )
                    }
                }
            }
        }

        // Разбор выполнения упражнений
        if (allItems.isNotEmpty()) {
            item(key = "statuses_card") {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "Дисциплина: $avgCompletion% (упражнений: ${allItems.size})",
                            style = MaterialTheme.typography.titleMedium
                        )
                        StatusBarRow("Выполнено полностью", completedItems, allItems.size, MaterialTheme.colorScheme.primary)
                        StatusBarRow("Выполнено частично", partialItems, allItems.size, Color(0xFFF59E0B))
                        StatusBarRow("Пропущено", skippedItems, allItems.size, MaterialTheme.colorScheme.error)
                    }
                }
            }
        }

        // Расширенная карточка PRO-атлета (UC12)
        if (profile?.athleteLevel == AthleteLevel.PRO && filteredCompleted.isNotEmpty()) {
            val avgTonnage = totalTonnage / filteredCompleted.size
            item(key = "pro_card") {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("PRO-аналитика (формула Эпли)", style = MaterialTheme.typography.titleMedium)
                        Text("Средний тоннаж за сессию: $avgTonnage кг", style = MaterialTheme.typography.bodyMedium)
                        Text("Пиковый расчётный 1ПМ: $best1RM кг", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        // Единый журнал тренировок с уникальными ключами
        if (historySessions.isNotEmpty()) {
            item(key = "journal_title") {
                Text("Журнал тренировок", style = MaterialTheme.typography.titleMedium)
            }
            items(
                items = historySessions,
                key = { sessionItem -> "history_${sessionItem.session.id}" }
            ) { sessionItem ->
                SessionHistoryCard(sessionItem)
            }
        }
    }
}

@Composable
private fun KpiStatCard(
    title: String,
    value: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    modifier: Modifier = Modifier
) {
    ElevatedCard(modifier = modifier.height(92.dp)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun StatusBarRow(label: String, count: Int, total: Int, color: Color) {
    val ratio = (count.toFloat() / total.coerceAtLeast(1)).coerceIn(0f, 1f)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall)
            Text("$count (${(ratio * 100).toInt()}%)", style = MaterialTheme.typography.labelMedium)
        }
        LinearProgressIndicator(
            progress = { ratio },
            color = color,
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
        )
    }
}

@Composable
private fun SessionHistoryCard(item: WorkoutSessionWithItems) {
    val isMissed = item.session.state == SessionState.CANCELLED
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = "Тренировка • ${item.session.sessionDate}",
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (isMissed) {
                        "Не завершена вовремя • упражнений: ${item.items.size}"
                    } else {
                        "Тоннаж: ${item.session.totalTonnage.toInt()} кг • 1ПМ: ${item.session.maxEstimated1RM} кг"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (isMissed) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer
            ) {
                Text(
                    text = if (isMissed) "Пропущена" else "${item.getCompletionPercentage().toInt()}%",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isMissed) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun MetricLineChart(
    points: List<Pair<String, Float>>,
    label: String,
    colorHex: String
) {
    AndroidView(
        modifier = Modifier
            .fillMaxWidth()
            .height(220.dp),
        factory = { ctx ->
            LineChart(ctx).apply {
                description.isEnabled = false
                axisRight.isEnabled = false
                xAxis.position = XAxis.XAxisPosition.BOTTOM
                xAxis.granularity = 1f
                xAxis.setDrawGridLines(false)
                axisLeft.axisMinimum = 0f
                setTouchEnabled(true)
            }
        },
        update = { chart ->
            val parsedColor = AndroidColor.parseColor(colorHex)
            val entries = points.mapIndexed { idx, pair -> Entry(idx.toFloat(), pair.second) }
            val labels = points.map { it.first }
            val dataSet = LineDataSet(entries, label).apply {
                color = parsedColor
                setCircleColor(parsedColor)
                circleRadius = 4f
                lineWidth = 2.6f
                valueTextSize = 10f
                mode = LineDataSet.Mode.CUBIC_BEZIER
                setDrawFilled(true)
                fillColor = parsedColor
                fillAlpha = 45
            }
            chart.xAxis.valueFormatter = IndexAxisValueFormatter(labels)
            chart.data = LineData(dataSet)
            chart.animateX(250)
            chart.invalidate()
        }
    )
}