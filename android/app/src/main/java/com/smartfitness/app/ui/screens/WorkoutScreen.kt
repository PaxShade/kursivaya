package com.smartfitness.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.smartfitness.app.data.local.GymAlarmHelper
import com.smartfitness.app.data.model.*
import com.smartfitness.app.ui.viewmodel.WorkoutViewModel
import kotlinx.coroutines.delay

private enum class WorkoutSubTab(val title: String) {
    TRAINING("Тренировка"),
    GYMS("Залы"),
    SCHEDULE("План")
}

private val MUSCLE_FILTERS = listOf("Все", "Грудь", "Спина", "Ноги", "Кор", "Кардио")
private val SKIP_REASONS = listOf("Усталость", "Боль или дискомфорт", "Слишком большой вес", "Занят тренажёр")

@Composable
fun WorkoutScreen(viewModel: WorkoutViewModel) {
    val context = LocalContext.current
    val latestSession by viewModel.latestSession.collectAsState()
    val allExercises by viewModel.allExercises.collectAsState()
    val locations by viewModel.locations.collectAsState()
    val schedule by viewModel.dailySchedule.collectAsState()
    val travelPause by viewModel.travelPauseState.collectAsState()
    val message by viewModel.message.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()

    val selectedLocation = remember(locations, schedule.locationId) {
        locations.firstOrNull { it.id == schedule.locationId } ?: locations.first()
    }

    var subTab by remember { mutableStateOf(WorkoutSubTab.TRAINING) }
    var fatigue by remember { mutableFloatStateOf(5f) }
    var showCatalog by remember { mutableStateOf(false) }
    var editingLocation by remember { mutableStateOf<TrainingLocation?>(null) }
    var creatingNewLocation by remember { mutableStateOf(false) }
    var showTravelDialog by remember { mutableStateOf(false) }
    var showBagChecklist by remember { mutableStateOf(false) }
    var timerAutoStartTrigger by remember { mutableIntStateOf(0) }

    var pendingItem by remember { mutableStateOf<WorkoutItem?>(null) }
    var pendingStatus by remember { mutableStateOf(CompletionStatus.SKIPPED) }

    BackHandler(enabled = subTab != WorkoutSubTab.TRAINING) {
        subTab = WorkoutSubTab.TRAINING
    }

    if (showCatalog) {
        ExerciseCatalogDialog(exercises = allExercises, onDismiss = { showCatalog = false })
    }

    editingLocation?.let { loc ->
        LocationEditorDialog(
            initial = loc,
            onDismiss = { editingLocation = null },
            onSave = { updated ->
                viewModel.updateLocation(updated)
                editingLocation = null
            }
        )
    }

    if (creatingNewLocation) {
        LocationEditorDialog(
            initial = null,
            onDismiss = { creatingNewLocation = false },
            onSave = { created ->
                viewModel.addCustomLocation(
                    name = created.name,
                    type = created.type,
                    equipment = created.equipment,
                    homePrep = created.homePrepMinutes,
                    commute = created.commuteMinutes,
                    gymChange = created.gymChangeMinutes
                )
                creatingNewLocation = false
            }
        )
    }

    if (showTravelDialog) {
        TravelPauseDialog(
            onDismiss = { showTravelDialog = false },
            onSelectTravel = { days, reason ->
                viewModel.enableTravelMode(days, reason, latestSession)
                showTravelDialog = false
            },
            onSelectPause = { days, reason ->
                viewModel.enablePauseMode(days, reason)
                showTravelDialog = false
            }
        )
    }

    pendingItem?.let { item ->
        SkipReasonDialog(
            item = item,
            targetStatus = pendingStatus,
            onDismiss = { pendingItem = null },
            onConfirm = { reps, sets, weight, reason ->
                viewModel.submitItemStatus(
                    item = item,
                    status = pendingStatus,
                    actualSets = sets,
                    actualReps = reps,
                    actualWeightKg = weight,
                    skipReason = reason
                )
                pendingItem = null
            }
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Фиксированная шапка и переключатель 3 подвкладок
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Тренировки", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        text = if (travelPause.isActiveToday()) travelPause.mode.titleRu
                        else "${selectedLocation.name} • ${schedule.formatStart()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                FilledTonalButton(
                    onClick = { showCatalog = true },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Default.MenuBook, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Каталог")
                }
            }

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                WorkoutSubTab.entries.forEachIndexed { idx, tab ->
                    SegmentedButton(
                        selected = subTab == tab,
                        onClick = { subTab = tab },
                        shape = SegmentedButtonDefaults.itemShape(idx, WorkoutSubTab.entries.size)
                    ) {
                        Text(tab.title)
                    }
                }
            }
        }

        message?.let { msg ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(msg, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    IconButton(onClick = { viewModel.clearMessage() }, modifier = Modifier.size(24.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Закрыть", modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        when (subTab) {
            WorkoutSubTab.TRAINING -> TrainingSubTab(
                selectedLocation = selectedLocation,
                schedule = schedule,
                travelPause = travelPause,
                latestSession = latestSession,
                fatigue = fatigue,
                isLoading = isLoading,
                timerAutoStartTrigger = timerAutoStartTrigger,
                onFatigueChange = { fatigue = it },
                onMuscleSelect = { viewModel.setMuscleFocus(it) },
                onGenerate = {
                    viewModel.generatePlan(
                        fatigue = fatigue.toInt(),
                        muscleGroup = schedule.muscleFocus.takeIf { it != "Все" }
                    )
                },
                onOpenGyms = { subTab = WorkoutSubTab.GYMS },
                onResumeNormal = { viewModel.resumeNormalMode() },
                onTogglePause = { viewModel.togglePause(it) },
                onFinishSession = { viewModel.finishCurrentSession(it) },
                onCompleteItem = { item, weight, reps ->
                    viewModel.submitItemStatus(
                        item = item,
                        status = CompletionStatus.COMPLETED,
                        actualSets = item.plannedSets,
                        actualReps = reps,
                        actualWeightKg = weight
                    )
                    timerAutoStartTrigger++
                },
                onPartialItem = { item ->
                    pendingItem = item
                    pendingStatus = CompletionStatus.PARTIAL
                },
                onSkipItem = { item ->
                    pendingItem = item
                    pendingStatus = CompletionStatus.SKIPPED
                },
                onReplaceItem = { item ->
                    viewModel.replaceExercise(item, onlyBodyweight = travelPause.mode == TrainingMode.TRAVEL_REPLACE)
                }
            )

            WorkoutSubTab.GYMS -> GymsSubTab(
                locations = locations,
                selectedLocationId = selectedLocation.id,
                onSelectLocation = { viewModel.selectLocation(it) },
                onEditLocation = { editingLocation = it },
                onAddNewLocation = { creatingNewLocation = true }
            )

            WorkoutSubTab.SCHEDULE -> ScheduleSubTab(
                location = selectedLocation,
                schedule = schedule,
                travelPause = travelPause,
                showBagChecklist = showBagChecklist,
                onToggleBagVisible = { showBagChecklist = !showBagChecklist },
                onShiftTime = { viewModel.shiftWorkoutTime(it) },
                onQuickTime = { h, m -> viewModel.setWorkoutTime(h, m) },
                onToggleBagItem = { viewModel.toggleBagItem(it) },
                onOpenTravelDialog = { showTravelDialog = true },
                onResumeNormal = { viewModel.resumeNormalMode() },
                onSetAlarm = {
                    val ok = GymAlarmHelper.setSystemPrepAlarm(context, selectedLocation, schedule)
                    GymAlarmHelper.showReminderNotification(context, selectedLocation, schedule)
                    viewModel.markAlarmScheduled(
                        ok,
                        if (ok) "Будильник установлен на ${schedule.formatPrep(selectedLocation)} (начало сборов)."
                        else "Не удалось открыть стандартные Часы, отправлено уведомление."
                    )
                }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrainingSubTab(
    selectedLocation: TrainingLocation,
    schedule: DailyWorkoutSchedule,
    travelPause: TravelPauseState,
    latestSession: WorkoutSessionWithItems?,
    fatigue: Float,
    isLoading: Boolean,
    timerAutoStartTrigger: Int,
    onFatigueChange: (Float) -> Unit,
    onMuscleSelect: (String) -> Unit,
    onGenerate: () -> Unit,
    onOpenGyms: () -> Unit,
    onResumeNormal: () -> Unit,
    onTogglePause: (WorkoutSession) -> Unit,
    onFinishSession: (WorkoutSessionWithItems) -> Unit,
    onCompleteItem: (WorkoutItem, Float, Int) -> Unit,
    onPartialItem: (WorkoutItem) -> Unit,
    onSkipItem: (WorkoutItem) -> Unit,
    onReplaceItem: (WorkoutItem) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (travelPause.isActiveToday()) {
            item {
                val isPaused = travelPause.mode == TrainingMode.PAUSED
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (isPaused) MaterialTheme.colorScheme.errorContainer
                        else MaterialTheme.colorScheme.tertiaryContainer
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "${travelPause.mode.titleRu} до ${travelPause.endDateIso}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(travelPause.reason, style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(onClick = onResumeNormal) { Text("Снять") }
                    }
                }
            }
        }

        // Компактный генератор адаптивной тренировки
        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Адаптивный план", style = MaterialTheme.typography.titleMedium)
                        TextButton(
                            onClick = onOpenGyms,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                        ) {
                            Text("${selectedLocation.name} (${selectedLocation.equipment.size})")
                        }
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Усталость сегодня", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "${fatigue.toInt()} / 10",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = fatigue,
                        onValueChange = onFatigueChange,
                        valueRange = 1f..10f,
                        steps = 8
                    )

                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MUSCLE_FILTERS.forEach { muscle ->
                            FilterChip(
                                selected = schedule.muscleFocus == muscle,
                                onClick = { onMuscleSelect(muscle) },
                                label = { Text(muscle) }
                            )
                        }
                    }

                    Button(
                        onClick = onGenerate,
                        enabled = !isLoading,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (isLoading) "Подбираем упражнения..." else "Сгенерировать тренировку")
                    }
                }
            }
        }

        // Активная / последняя сессия
        latestSession?.let { sessionWithItems ->
            val session = sessionWithItems.session
            val doneCount = sessionWithItems.items.count { it.status != null }
            val progress = if (sessionWithItems.items.isNotEmpty()) {
                doneCount.toFloat() / sessionWithItems.items.size
            } else 0f

            item {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Сессия • ${session.sessionDate}", style = MaterialTheme.typography.titleMedium)
                            val stateText = when (session.state) {
                                SessionState.PLANNED -> "Запланирована"
                                SessionState.ACTIVE -> "Идёт"
                                SessionState.PAUSED -> "Пауза"
                                SessionState.COMPLETED -> "Завершена"
                                SessionState.CANCELLED -> "Отменена"
                            }
                            SuggestionChip(onClick = {}, label = { Text(stateText) })
                        }

                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                        )

                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Выполнено: $doneCount из ${sessionWithItems.items.size}", style = MaterialTheme.typography.bodySmall)
                            Text(
                                "Тоннаж: ${sessionWithItems.calculateTotalTonnage().toInt()} кг | К_ии: ${session.aiLoadFactor}",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        if (session.aiAdvice.isNotBlank()) {
                            Text(
                                session.aiAdvice,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        if (session.state == SessionState.ACTIVE) {
                            RestTimerBar(autoStartTrigger = timerAutoStartTrigger)
                        }

                        if (session.state == SessionState.ACTIVE || session.state == SessionState.PAUSED) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { onTogglePause(session) },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        if (session.state == SessionState.ACTIVE) Icons.Default.Pause else Icons.Default.PlayArrow,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (session.state == SessionState.ACTIVE) "Пауза" else "Продолжить")
                                }
                                Button(
                                    onClick = { onFinishSession(sessionWithItems) },
                                    modifier = Modifier.weight(1f)
                                ) { Text("Завершить") }
                            }
                        }
                    }
                }
            }

            items(sessionWithItems.items, key = { it.id }) { item ->
                WorkoutItemCard(
                    item = item,
                    editable = session.state == SessionState.ACTIVE,
                    onComplete = { w, r -> onCompleteItem(item, w, r) },
                    onPartial = { onPartialItem(item) },
                    onSkip = { onSkipItem(item) },
                    onReplace = { onReplaceItem(item) }
                )
            }
        }
    }
}

@Composable
private fun GymsSubTab(
    locations: List<TrainingLocation>,
    selectedLocationId: String,
    onSelectLocation: (String) -> Unit,
    onEditLocation: (TrainingLocation) -> Unit,
    onAddNewLocation: () -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Ваши залы и площадки", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Выберите активное место — упражнения подстроятся под его инвентарь.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                FilledTonalButton(onClick = onAddNewLocation) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Зал")
                }
            }
        }

        items(locations, key = { it.id }) { loc ->
            val selected = loc.id == selectedLocationId
            ElevatedCard(
                onClick = { onSelectLocation(loc.id) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
                    shape = MaterialTheme.shapes.medium
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                val icon = when (loc.type) {
                                    LocationType.GYM -> Icons.Default.FitnessCenter
                                    LocationType.HOME -> Icons.Default.Home
                                    LocationType.OUTDOOR -> Icons.Default.Park
                                }
                                Icon(
                                    icon,
                                    contentDescription = null,
                                    tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text(loc.name, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        "${loc.type.titleRu} • сборы и дорога: ${loc.totalLeadMinutes} мин",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            FilledTonalIconButton(onClick = { onEditLocation(loc) }) {
                                Icon(Icons.Default.Tune, contentDescription = "Настроить зал")
                            }
                        }

                        Text(
                            "Инвентарь (${loc.equipment.size}): ${loc.equipment.joinToString(", ")}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (selected) {
                            Text(
                                "Выбрано для генерации тренировок",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScheduleSubTab(
    location: TrainingLocation,
    schedule: DailyWorkoutSchedule,
    travelPause: TravelPauseState,
    showBagChecklist: Boolean,
    onToggleBagVisible: () -> Unit,
    onShiftTime: (Int) -> Unit,
    onQuickTime: (Int, Int) -> Unit,
    onToggleBagItem: (String) -> Unit,
    onOpenTravelDialog: () -> Unit,
    onResumeNormal: () -> Unit,
    onSetAlarm: () -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            DailyPlannerCard(
                location = location,
                schedule = schedule,
                showBagChecklist = showBagChecklist,
                onToggleBagVisible = onToggleBagVisible,
                onShiftTime = onShiftTime,
                onQuickTime = onQuickTime,
                onToggleBagItem = onToggleBagItem,
                onSetAlarm = onSetAlarm
            )
        }

        item {
            TravelPauseBannerCard(
                state = travelPause,
                onOpenDialog = onOpenTravelDialog,
                onResumeNormal = onResumeNormal
            )
        }
    }
}

@Composable
private fun RestTimerBar(autoStartTrigger: Int) {
    var secondsLeft by remember { mutableIntStateOf(0) }
    var running by remember { mutableStateOf(false) }

    LaunchedEffect(autoStartTrigger) {
        if (autoStartTrigger > 0) {
            secondsLeft = 90
            running = true
        }
    }

    LaunchedEffect(running, secondsLeft) {
        if (running && secondsLeft > 0) {
            delay(1000L)
            secondsLeft--
        } else if (secondsLeft == 0) {
            running = false
        }
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Timer, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (secondsLeft > 0) "Отдых: ${secondsLeft} с" else "Таймер отдыха",
                    style = MaterialTheme.typography.titleSmall
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(60, 90, 120).forEach { sec ->
                    TextButton(
                        onClick = { secondsLeft = sec; running = true },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) { Text("${sec}с") }
                }
                if (secondsLeft > 0) {
                    IconButton(
                        onClick = { secondsLeft = 0; running = false },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = "Стоп", modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun DailyPlannerCard(
    location: TrainingLocation,
    schedule: DailyWorkoutSchedule,
    showBagChecklist: Boolean,
    onToggleBagVisible: () -> Unit,
    onShiftTime: (Int) -> Unit,
    onQuickTime: (Int, Int) -> Unit,
    onToggleBagItem: (String) -> Unit,
    onSetAlarm: () -> Unit
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Alarm, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("План на день и сборы", style = MaterialTheme.typography.titleMedium)
                }
                if (schedule.alarmSet) {
                    AssistChip(onClick = {}, label = { Text("Будильник ОК") })
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("Начало тренировки", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(schedule.formatStart(), style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilledTonalButton(onClick = { onShiftTime(-15) }, contentPadding = PaddingValues(horizontal = 12.dp)) {
                        Text("-15 м")
                    }
                    FilledTonalButton(onClick = { onShiftTime(15) }, contentPadding = PaddingValues(horizontal = 12.dp)) {
                        Text("+15 м")
                    }
                }
            }

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(8 to 0, 12 to 30, 17 to 30, 19 to 0, 20 to 30).forEach { (h, m) ->
                    SuggestionChip(onClick = { onQuickTime(h, m) }, label = { Text("%02d:%02d".format(h, m)) })
                }
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Умный расчёт (заранее за ${location.totalLeadMinutes} мин):", style = MaterialTheme.typography.labelLarge)
                    TimelineLine("Начать собираться дома", schedule.formatPrep(location), "${location.homePrepMinutes} мин")
                    if (location.type != LocationType.HOME) {
                        TimelineLine("Выйти из дома (дорога)", schedule.formatLeave(location), "${location.commuteMinutes} мин")
                    }
                    if (location.type == LocationType.GYM) {
                        TimelineLine("В раздевалке зала", schedule.formatArrive(location), "${location.gymChangeMinutes} мин")
                    }
                    TimelineLine("Старт тренировки", schedule.formatStart(), location.name)
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(onClick = onSetAlarm, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Будильник на ${schedule.formatPrep(location)}")
                }
                if (location.type == LocationType.GYM) {
                    val packed = schedule.bagChecklist.values.count { it }
                    val total = schedule.bagChecklist.size
                    OutlinedButton(onClick = onToggleBagVisible, shape = RoundedCornerShape(12.dp)) {
                        Icon(Icons.Default.Backpack, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("$packed/$total")
                    }
                }
            }

            AnimatedVisibility(visible = showBagChecklist && location.type == LocationType.GYM) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    Text("Чек-лист сумки в зал", style = MaterialTheme.typography.titleSmall)
                    schedule.bagChecklist.forEach { (item, checked) ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Checkbox(checked = checked, onCheckedChange = { onToggleBagItem(item) })
                            Text(item, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TimelineLine(title: String, time: String, note: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("$time — $title", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
        Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun TravelPauseBannerCard(
    state: TravelPauseState,
    onOpenDialog: () -> Unit,
    onResumeNormal: () -> Unit
) {
    if (!state.isActiveToday()) {
        ElevatedCard(onClick = onOpenDialog, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.FlightTakeoff, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("Срочный отъезд или перерыв", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Заменить упражнения на без инвентаря или поставить тренировки на паузу",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Icon(Icons.Default.ChevronRight, contentDescription = null)
            }
        }
    } else {
        val isPaused = state.mode == TrainingMode.PAUSED
        Card(
            colors = CardDefaults.cardColors(
                containerColor = if (isPaused) MaterialTheme.colorScheme.errorContainer
                else MaterialTheme.colorScheme.tertiaryContainer
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (isPaused) Icons.Default.PauseCircle else Icons.Default.FlightTakeoff, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (isPaused) "Тренировки на паузе до ${state.endDateIso}"
                        else "Режим отъезда до ${state.endDateIso}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text("Причина: ${state.reason}", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = onResumeNormal) { Text("Обычный режим") }
                    TextButton(onClick = onOpenDialog) { Text("Изменить") }
                }
            }
        }
    }
}

@Composable
private fun WorkoutItemCard(
    item: WorkoutItem,
    editable: Boolean,
    onComplete: (Float, Int) -> Unit,
    onPartial: () -> Unit,
    onSkip: () -> Unit,
    onReplace: () -> Unit
) {
    var weightInput by remember(item.id) { mutableStateOf(item.actualWeightKg.toString()) }
    var repsInput by remember(item.id) { mutableStateOf(item.actualReps.toString()) }

    val border = when (item.status) {
        CompletionStatus.COMPLETED -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
        CompletionStatus.PARTIAL -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.tertiary)
        CompletionStatus.SKIPPED -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.error)
        null -> null
    }

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Surface(border = border, shape = MaterialTheme.shapes.medium) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(item.exerciseTitle, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val statusLabel = when (item.status) {
                            CompletionStatus.COMPLETED -> "Выполнено"
                            CompletionStatus.PARTIAL -> "Частично"
                            CompletionStatus.SKIPPED -> "Пропущено"
                            null -> "План"
                        }
                        Text(
                            statusLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = when (item.status) {
                                CompletionStatus.COMPLETED -> MaterialTheme.colorScheme.primary
                                CompletionStatus.SKIPPED -> MaterialTheme.colorScheme.error
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                        if (editable) {
                            IconButton(onClick = onReplace, modifier = Modifier.size(30.dp)) {
                                Icon(Icons.Default.SwapHoriz, contentDescription = "Заменить упражнение", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }

                Text(
                    "План: ${item.plannedSets}×${item.plannedReps}" +
                            if (item.plannedWeightKg > 0f) " (${item.plannedWeightKg} кг)" else " (свой вес)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (item.estimatedOneRepMax > 0f) {
                    Text("Расчётный 1ПМ (Эпли): ${item.estimatedOneRepMax} кг", style = MaterialTheme.typography.bodySmall)
                }
                if (item.skipReason.isNotBlank()) {
                    Text("Причина: ${item.skipReason}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }

                if (editable) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = weightInput,
                            onValueChange = { weightInput = it },
                            label = { Text("Вес (кг)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = repsInput,
                            onValueChange = { repsInput = it },
                            label = { Text("Повторы") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                onComplete(
                                    weightInput.replace(',', '.').toFloatOrNull() ?: item.plannedWeightKg,
                                    repsInput.toIntOrNull() ?: item.plannedReps
                                )
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("Готово") }

                        OutlinedButton(onClick = onPartial, modifier = Modifier.weight(1f)) { Text("Частично") }
                        OutlinedButton(onClick = onSkip, modifier = Modifier.weight(1f)) { Text("Пропуск") }
                    }
                }
            }
        }
    }
}

@Composable
private fun DialogTitleWithBack(title: String, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack, modifier = Modifier.size(36.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
        }
        Spacer(Modifier.width(6.dp))
        Text(title, style = MaterialTheme.typography.titleLarge)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LocationEditorDialog(
    initial: TrainingLocation?,
    onDismiss: () -> Unit,
    onSave: (TrainingLocation) -> Unit
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var type by remember { mutableStateOf(initial?.type ?: LocationType.GYM) }
    var selectedEq by remember {
        mutableStateOf((initial?.equipment ?: listOf("Без инвентаря", "Гантели", "Штанга", "Тренажёры")).toSet())
    }
    var homePrep by remember { mutableStateOf((initial?.homePrepMinutes ?: 15).toString()) }
    var commute by remember { mutableStateOf((initial?.commuteMinutes ?: 20).toString()) }
    var gymChange by remember { mutableStateOf((initial?.gymChangeMinutes ?: 10).toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnBackPress = true),
        title = { DialogTitleWithBack(if (initial == null) "Новый спортзал" else initial.name, onDismiss) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("Название (например, IronGym)") },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Text("Тип площадки", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    LocationType.entries.forEach { t ->
                        FilterChip(selected = type == t, onClick = { type = t }, label = { Text(t.titleRu) })
                    }
                }
                Text("Какой инвентарь есть в этом месте?", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ALL_GYM_EQUIPMENT.forEach { eq ->
                        FilterChip(
                            selected = eq in selectedEq,
                            onClick = { selectedEq = if (eq in selectedEq) selectedEq - eq else selectedEq + eq },
                            label = { Text(eq) }
                        )
                    }
                }
                Text("Время на сборы и дорогу (в минутах)", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = homePrep, onValueChange = { homePrep = it }, label = { Text("Дома") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true, modifier = Modifier.weight(1f)
                    )
                    if (type != LocationType.HOME) {
                        OutlinedTextField(
                            value = commute, onValueChange = { commute = it }, label = { Text("Дорога") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true, modifier = Modifier.weight(1f)
                        )
                    }
                    if (type == LocationType.GYM) {
                        OutlinedTextField(
                            value = gymChange, onValueChange = { gymChange = it }, label = { Text("Зал") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true, modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(
                    TrainingLocation(
                        id = initial?.id ?: "",
                        name = name.trim().ifBlank { "Мой спортзал" },
                        type = type,
                        equipment = selectedEq.toList().ifEmpty { listOf("Без инвентаря") },
                        homePrepMinutes = (homePrep.toIntOrNull() ?: 10).coerceIn(0, 60),
                        commuteMinutes = if (type == LocationType.HOME) 0 else (commute.toIntOrNull() ?: 15).coerceIn(0, 120),
                        gymChangeMinutes = if (type == LocationType.GYM) (gymChange.toIntOrNull() ?: 10).coerceIn(0, 45) else 0
                    )
                )
            }) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Назад") } }
    )
}

@Composable
private fun TravelPauseDialog(
    onDismiss: () -> Unit,
    onSelectTravel: (days: Int, reason: String) -> Unit,
    onSelectPause: (days: Int, reason: String) -> Unit
) {
    var days by remember { mutableIntStateOf(5) }
    var reason by remember { mutableStateOf("Командировка / поездка") }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnBackPress = true),
        title = { DialogTitleWithBack("Отъезд или перерыв", onDismiss) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Выберите длительность и формат на время отъезда:", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(3, 5, 7, 14).forEach { d ->
                        FilterChip(selected = days == d, onClick = { days = d }, label = { Text("$d дн.") })
                    }
                }
                OutlinedTextField(
                    value = reason, onValueChange = { reason = it },
                    label = { Text("Причина (по желанию)") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Button(onClick = { onSelectTravel(days, reason) }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.SwapHoriz, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Заменить на без инвентаря")
                }
                OutlinedButton(onClick = { onSelectPause(days, reason) }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.PauseCircle, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Поставить на паузу ($days дн.)")
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Назад") } }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SkipReasonDialog(
    item: WorkoutItem,
    targetStatus: CompletionStatus,
    onDismiss: () -> Unit,
    onConfirm: (reps: Int, sets: Int, weight: Float, reason: String) -> Unit
) {
    var selectedReason by remember { mutableStateOf(SKIP_REASONS.first()) }
    var actualReps by remember { mutableStateOf(if (targetStatus == CompletionStatus.PARTIAL) "5" else "0") }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnBackPress = true),
        title = {
            DialogTitleWithBack(
                if (targetStatus == CompletionStatus.PARTIAL) "Недовыполнено" else "Пропуск упражнения",
                onDismiss
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Упражнение: ${item.exerciseTitle}", style = MaterialTheme.typography.titleSmall)
                Text("Укажите причину (учитывается при адаптации нагрузки):")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SKIP_REASONS.forEach { r ->
                        FilterChip(selected = selectedReason == r, onClick = { selectedReason = r }, label = { Text(r) })
                    }
                }
                if (targetStatus == CompletionStatus.PARTIAL) {
                    OutlinedTextField(
                        value = actualReps, onValueChange = { actualReps = it },
                        label = { Text("Фактически выполнено повторений (> 0)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val reps = if (targetStatus == CompletionStatus.PARTIAL) (actualReps.toIntOrNull() ?: 1).coerceAtLeast(1) else 0
                onConfirm(reps, 1, item.plannedWeightKg, selectedReason)
            }) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Назад") } }
    )
}

@Composable
private fun ExerciseCatalogDialog(
    exercises: List<Exercise>,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = exercises.filter {
        query.isBlank() ||
                it.title.contains(query, ignoreCase = true) ||
                it.targetMuscleGroup.contains(query, ignoreCase = true) ||
                it.requiredEquipment.contains(query, ignoreCase = true)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnBackPress = true),
        title = { DialogTitleWithBack("Справочник упражнений", onDismiss) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query, onValueChange = { query = it },
                    label = { Text("Поиск по названию, мышце или снаряду") },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                if (filtered.isEmpty()) {
                    Text("Упражнения не найдены.")
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(filtered, key = { it.id }) { ex ->
                            Column {
                                Text("${ex.title} (${ex.targetMuscleGroup})", style = MaterialTheme.typography.titleSmall)
                                Text("Инвентарь: ${ex.requiredEquipment}", style = MaterialTheme.typography.bodySmall)
                                if (ex.contraindicationTags.isNotEmpty()) {
                                    Text(
                                        "Ограничения: ${ex.contraindicationTags.joinToString()}",
                                        color = MaterialTheme.colorScheme.error,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                Text(ex.techniqueDescription, style = MaterialTheme.typography.bodySmall)
                                HorizontalDivider(Modifier.padding(top = 6.dp))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Назад") } }
    )
}