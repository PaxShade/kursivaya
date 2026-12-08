package com.smartfitness.app.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.smartfitness.app.data.local.StepSensitivity
import com.smartfitness.app.data.local.StepTrackingMode
import com.smartfitness.app.data.local.StepsState
import com.smartfitness.app.data.model.CompletionStatus
import com.smartfitness.app.data.model.SessionState
import com.smartfitness.app.data.model.TrainingMode
import com.smartfitness.app.ui.viewmodel.NutritionViewModel
import com.smartfitness.app.ui.viewmodel.ProfileViewModel
import com.smartfitness.app.ui.viewmodel.WorkoutViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    profileViewModel: ProfileViewModel,
    workoutViewModel: WorkoutViewModel,
    nutritionViewModel: NutritionViewModel,
    onOpenWorkout: () -> Unit,
    onOpenNutrition: () -> Unit,
    onOpenStats: () -> Unit
) {
    val profile by profileViewModel.profile.collectAsState()
    val allSessions by workoutViewModel.allSessions.collectAsState()
    val allPlans by nutritionViewModel.allPlans.collectAsState()
    val nutritionPrefs by nutritionViewModel.preferences.collectAsState()
    val stepsState by workoutViewModel.stepsState.collectAsState()
    val stepSyncStatus by workoutViewModel.stepSyncStatus.collectAsState()
    val locations by workoutViewModel.locations.collectAsState()
    val schedule by workoutViewModel.dailySchedule.collectAsState()
    val travelPause by workoutViewModel.travelPauseState.collectAsState()

    var selectedDate by remember { mutableStateOf(LocalDate.now()) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showStepSettings by remember { mutableStateOf(false) }
    var hasStepPerm by remember { mutableStateOf(workoutViewModel.hasStepPermission()) }

    val stepPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasStepPerm = granted
        if (granted) workoutViewModel.startStepTracking()
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { }

    val selectedIso = selectedDate.toString()
    val isToday = selectedDate == LocalDate.now()
    val ruLocale = remember { Locale("ru") }
    val headerDateFmt = remember { DateTimeFormatter.ofPattern("d MMMM, EEEE", ruLocale) }

    val sessionForDate = remember(allSessions, selectedIso) {
        allSessions.firstOrNull { it.session.sessionDate == selectedIso }
    }
    val planForDate = remember(allPlans, selectedIso) {
        allPlans.firstOrNull { it.plan.date == selectedIso }
    }
    val waterForDate = nutritionPrefs.getWaterForDate(selectedIso)
    val stepsForDate = stepsState.getStepsForDate(selectedIso)
    val selectedLocation = remember(locations, schedule.locationId) {
        locations.firstOrNull { it.id == schedule.locationId } ?: locations.first()
    }

    val workoutDates = remember(allSessions) { allSessions.map { it.session.sessionDate }.toSet() }
    val nutritionDates = remember(allPlans) { allPlans.map { it.plan.date }.toSet() }

    if (showDatePicker) {
        val initialMillis = selectedDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { millis ->
                        selectedDate = Instant.ofEpochMilli(millis)
                            .atZone(ZoneOffset.UTC)
                            .toLocalDate()
                    }
                    showDatePicker = false
                }) { Text("Выбрать") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("Назад") }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }

    if (showStepSettings) {
        StepSettingsDialog(
            state = stepsState,
            hasHardwareSensor = workoutViewModel.hasStepSensor,
            hasAccelerometer = workoutViewModel.hasAccelerometer,
            isAccelActive = workoutViewModel.isUsingAccelerometerMode(),
            onDismiss = { showStepSettings = false },
            onGoalChange = { workoutViewModel.setStepGoal(it) },
            onModeChange = { workoutViewModel.setStepTrackingMode(it) },
            onIntervalChange = { workoutViewModel.setStepSyncInterval(it) },
            onFallbackToggle = { enabled ->
                if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                workoutViewModel.setFallbackStepService(enabled)
            },
            onSensitivityChange = { workoutViewModel.setStepSensitivity(it) }
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Шапка
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Привет, ${profile?.userName?.substringBefore(" ") ?: "Атлет"}",
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Text(
                        text = selectedDate.format(headerDateFmt).replaceFirstChar { it.uppercase() },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                FilledTonalIconButton(onClick = { showDatePicker = true }) {
                    Icon(Icons.Default.CalendarMonth, contentDescription = "Выбрать дату")
                }
            }
        }

        // Календарная лента 7 дней
        item {
            CalendarWeekStrip(
                selectedDate = selectedDate,
                workoutDates = workoutDates,
                nutritionDates = nutritionDates,
                waterMap = nutritionPrefs.waterHistory,
                onSelectDate = { selectedDate = it },
                onBackToToday = { selectedDate = LocalDate.now() }
            )
        }

        if (travelPause.isActiveToday() && isToday) {
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (travelPause.mode == TrainingMode.PAUSED)
                            MaterialTheme.colorScheme.errorContainer
                        else MaterialTheme.colorScheme.tertiaryContainer
                    ),
                    onClick = onOpenWorkout,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            if (travelPause.mode == TrainingMode.PAUSED) Icons.Default.PauseCircle else Icons.Default.FlightTakeoff,
                            contentDescription = null
                        )
                        Text(
                            text = "${travelPause.mode.titleRu} до ${travelPause.endDateIso}",
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                }
            }
        }

        // СВОДКА 1: Шаги за выбранный день
        item {
            val stepGoal = stepsState.stepGoal.coerceAtLeast(1)
            val stepRatio = (stepsForDate.toFloat() / stepGoal).coerceIn(0f, 1f)
            val distKm = stepsState.distanceKm(stepsForDate)
            val burnedKcal = stepsState.burnedCalories(stepsForDate)
            val isAccelMode = workoutViewModel.isUsingAccelerometerMode()

            ElevatedCard(
                onClick = onOpenStats,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(
                                Icons.AutoMirrored.Filled.DirectionsWalk,
                                contentDescription = null,
                                tint = Color(0xFF8B5CF6)
                            )
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text("Шаги за день", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = buildString {
                                        append(if (isAccelMode) "Резерв: акселерометр" else "Датчик телефона")
                                        if (stepsState.lastSyncTimeText.isNotBlank()) {
                                            append(" • в ${stepsState.lastSyncTimeText}")
                                        }
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "$stepsForDate / $stepGoal",
                                style = MaterialTheme.typography.titleSmall,
                                color = Color(0xFF8B5CF6),
                                fontWeight = FontWeight.Bold
                            )
                            IconButton(
                                onClick = { showStepSettings = true },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    Icons.Default.Settings,
                                    contentDescription = "Настройки шагомера",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    LinearProgressIndicator(
                        progress = { stepRatio },
                        color = Color(0xFF8B5CF6),
                        modifier = Modifier.fillMaxWidth().height(6.dp)
                    )

                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "$distKm км • ~$burnedKcal ккал",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (isToday && !isAccelMode && workoutViewModel.hasStepSensor && hasStepPerm) {
                                FilledTonalButton(
                                    onClick = { workoutViewModel.syncStepsNow() },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Считать")
                                }
                            }
                            OutlinedButton(
                                onClick = { workoutViewModel.addManualSteps(-500, selectedIso) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                            ) { Text("-500") }
                            FilledTonalButton(
                                onClick = { workoutViewModel.addManualSteps(500, selectedIso) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                            ) { Text("+500") }
                        }
                    }

                    stepSyncStatus?.let { status ->
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                status,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { workoutViewModel.clearStepSyncStatus() },
                                modifier = Modifier.size(22.dp)
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Закрыть", modifier = Modifier.size(14.dp))
                            }
                        }
                    }

                    if (isToday && !isAccelMode && workoutViewModel.hasStepSensor && !hasStepPerm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        TextButton(
                            onClick = { stepPermissionLauncher.launch(Manifest.permission.ACTIVITY_RECOGNITION) },
                            contentPadding = PaddingValues(0.dp)
                        ) {
                            Text("Разрешить автоподсчёт шагов датчиком")
                        }
                    } else if (isToday && isAccelMode && !stepsState.fallbackServiceEnabled) {
                        TextButton(
                            onClick = { showStepSettings = true },
                            contentPadding = PaddingValues(0.dp)
                        ) {
                            Text("Включить резервный фоновый шагомер (акселерометр)")
                        }
                    }
                }
            }
        }

        // СВОДКА 2: Тренировка
        item {
            ElevatedCard(onClick = onOpenWorkout, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.FitnessCenter, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text("Тренировка", style = MaterialTheme.typography.titleMedium)
                        }
                        Icon(Icons.Default.ChevronRight, contentDescription = null)
                    }

                    if (sessionForDate != null) {
                        val s = sessionForDate.session
                        val statusRu = when (s.state) {
                            SessionState.COMPLETED -> "Завершена"
                            SessionState.ACTIVE -> "Идёт сейчас"
                            SessionState.PAUSED -> "На паузе"
                            SessionState.CANCELLED -> "Пропущена"
                            SessionState.PLANNED -> "Запланирована"
                        }
                        val skippedCount = sessionForDate.items.count { it.status == CompletionStatus.SKIPPED }
                        Text(
                            text = "Статус: $statusRu • Упражнений: ${sessionForDate.items.size}" +
                                    if (skippedCount > 0) " (пропущено: $skippedCount)" else "",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = if (s.state == SessionState.CANCELLED) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            "Тоннаж: ${sessionForDate.calculateTotalTonnage().toInt()} кг • " +
                                    "Выполнено: ${sessionForDate.getCompletionPercentage().toInt()}% • К_ии: ${s.aiLoadFactor}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else if (isToday) {
                        Text(
                            "Запланировано на ${schedule.formatStart()} • ${selectedLocation.name}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            "Начать сборы в ${schedule.formatPrep(selectedLocation)} (заранее за ${selectedLocation.totalLeadMinutes} мин)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            "За $selectedIso тренировок не зафиксировано.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // СВОДКА 3: Питание
        item {
            val targets = profile?.let { nutritionViewModel.previewTargets(it) }
            val targetKcal = planForDate?.plan?.targetCalories ?: targets?.calories ?: 2000
            val consumedKcal = planForDate?.consumedCalories ?: 0
            val ratio = (consumedKcal.toFloat() / targetKcal.coerceAtLeast(1)).coerceIn(0f, 1f)

            ElevatedCard(onClick = onOpenNutrition, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Restaurant, contentDescription = null, tint = Color(0xFFF59E0B))
                            Spacer(Modifier.width(8.dp))
                            Text("Питание и КБЖУ", style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            "$consumedKcal / $targetKcal ккал",
                            style = MaterialTheme.typography.titleSmall,
                            color = if (consumedKcal > targetKcal) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                        )
                    }
                    LinearProgressIndicator(
                        progress = { ratio },
                        color = if (consumedKcal > targetKcal) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.fillMaxWidth().height(6.dp)
                    )
                    if (planForDate != null) {
                        val missedMeals = planForDate.meals.count { !it.isConsumed }
                        Text(
                            "Б: ${planForDate.consumedProtein}/${planForDate.plan.targetProteinGrams} г • " +
                                    "Ж: ${planForDate.consumedFat}/${planForDate.plan.targetFatGrams} г • " +
                                    "У: ${planForDate.consumedCarbs}/${planForDate.plan.targetCarbsGrams} г" +
                                    if (!isToday && missedMeals > 0) " • Пропущено блюд: $missedMeals" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            if (isToday) "Рацион на сегодня ещё не сформирован — нажмите, чтобы составить."
                            else "Данных о приёмах пищи за $selectedIso нет.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // СВОДКА 4: Водный баланс (+250 и -250 прямо с Главной)
        item {
            val targetWater = profile?.let { nutritionViewModel.previewTargets(it).waterMl } ?: 2500
            val waterRatio = (waterForDate.toFloat() / targetWater.coerceAtLeast(1)).coerceIn(0f, 1f)

            ElevatedCard(onClick = onOpenNutrition, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.WaterDrop, contentDescription = null, tint = Color(0xFF0EA5E9))
                            Spacer(Modifier.width(8.dp))
                            Text("Водный баланс", style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            "$waterForDate / $targetWater мл",
                            style = MaterialTheme.typography.titleSmall,
                            color = Color(0xFF0EA5E9),
                            fontWeight = FontWeight.Bold
                        )
                    }
                    LinearProgressIndicator(
                        progress = { waterRatio },
                        color = Color(0xFF0EA5E9),
                        modifier = Modifier.fillMaxWidth().height(6.dp)
                    )
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Выполнено ${(waterRatio * 100).toInt()}%",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(
                                onClick = { nutritionViewModel.addWater(-250, selectedIso) },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) { Text("-250") }
                            FilledTonalButton(
                                onClick = { nutritionViewModel.addWater(250, selectedIso) },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) { Text("+250 мл") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarWeekStrip(
    selectedDate: LocalDate,
    workoutDates: Set<String>,
    nutritionDates: Set<String>,
    waterMap: Map<String, Int>,
    onSelectDate: (LocalDate) -> Unit,
    onBackToToday: () -> Unit
) {
    val today = LocalDate.now()
    val ruLocale = remember { Locale("ru") }
    val endDate = if (selectedDate.isAfter(today.minusDays(2))) today else selectedDate.plusDays(3)
    val days = remember(endDate) { (6L downTo 0L).map { endDate.minusDays(it) } }

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Календарь активности", style = MaterialTheme.typography.titleSmall)
                if (selectedDate != today) {
                    TextButton(
                        onClick = onBackToToday,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                    ) { Text("Сегодня") }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                days.forEach { day ->
                    val iso = day.toString()
                    val isSelected = day == selectedDate
                    val hasWorkout = iso in workoutDates
                    val hasFood = iso in nutritionDates
                    val hasWater = (waterMap[iso] ?: 0) > 0
                    val dayShort = day.dayOfWeek.getDisplayName(TextStyle.SHORT, ruLocale).take(2)

                    Surface(
                        onClick = { onSelectDate(day) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        border = if (day == today && !isSelected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null,
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(
                            modifier = Modifier.padding(vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = dayShort.uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = day.dayOfMonth.toString(),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.height(5.dp)) {
                                if (hasWorkout) {
                                    Box(Modifier.size(4.dp).clip(CircleShape).background(if (isSelected) Color.White else MaterialTheme.colorScheme.primary))
                                }
                                if (hasFood) {
                                    Box(Modifier.size(4.dp).clip(CircleShape).background(Color(0xFFF59E0B)))
                                }
                                if (hasWater) {
                                    Box(Modifier.size(4.dp).clip(CircleShape).background(Color(0xFF0EA5E9)))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StepSettingsDialog(
    state: StepsState,
    hasHardwareSensor: Boolean,
    hasAccelerometer: Boolean,
    isAccelActive: Boolean,
    onDismiss: () -> Unit,
    onGoalChange: (Int) -> Unit,
    onModeChange: (StepTrackingMode) -> Unit,
    onIntervalChange: (Int) -> Unit,
    onFallbackToggle: (Boolean) -> Unit,
    onSensitivityChange: (StepSensitivity) -> Unit
) {
    var goalInput by remember(state.stepGoal) { mutableStateOf(state.stepGoal.toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnBackPress = true),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                }
                Text("Настройки шагомера")
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = if (hasHardwareSensor) {
                        "Аппаратный датчик шагов: доступен (рекомендуется)"
                    } else {
                        "Аппаратный датчик не найден — активен резервный режим акселерометра"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )

                OutlinedTextField(
                    value = goalInput,
                    onValueChange = {
                        goalInput = it.filter(Char::isDigit)
                        goalInput.toIntOrNull()?.let { g -> if (g >= 1000) onGoalChange(g) }
                    },
                    label = { Text("Дневная цель шагов") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                HorizontalDivider()

                Text("Источник подсчёта", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StepTrackingMode.entries.forEach { mode ->
                        val enabled = when (mode) {
                            StepTrackingMode.HARDWARE -> hasHardwareSensor
                            StepTrackingMode.ACCELEROMETER -> hasAccelerometer
                            StepTrackingMode.AUTO -> true
                        }
                        FilterChip(
                            selected = state.trackingMode == mode,
                            enabled = enabled,
                            onClick = { onModeChange(mode) },
                            label = { Text(mode.titleRu) }
                        )
                    }
                }

                if (!isAccelActive) {
                    Text("Периодичность фонового считывания", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0 to "Выкл", 15 to "15 мин", 30 to "30 мин", 60 to "1 час", 120 to "2 часа")
                            .forEach { (mins, label) ->
                                FilterChip(
                                    selected = state.syncIntervalMinutes == mins,
                                    onClick = { onIntervalChange(mins) },
                                    label = { Text(label) }
                                )
                            }
                    }
                    Text(
                        "Android разрешает фоновую проверку не чаще раза в 15 минут. Также вы всегда можете нажать «Считать» на главной.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Фоновый шагомер", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Показывает уведомление в шторке и считает шаги по акселерометру",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = state.fallbackServiceEnabled,
                            onCheckedChange = onFallbackToggle
                        )
                    }

                    Text("Чувствительность акселерометра", style = MaterialTheme.typography.labelLarge)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        StepSensitivity.entries.forEach { sens ->
                            FilterChip(
                                selected = state.sensitivity == sens,
                                onClick = { onSensitivityChange(sens) },
                                label = { Text(sens.titleRu) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text("Готово") }
        }
    )
}