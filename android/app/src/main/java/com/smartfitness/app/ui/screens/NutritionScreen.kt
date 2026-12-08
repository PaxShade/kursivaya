package com.smartfitness.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import com.smartfitness.app.data.local.DietType
import com.smartfitness.app.data.local.NutritionPreferences
import com.smartfitness.app.data.model.MealItem
import com.smartfitness.app.data.model.NutritionPlanWithMeals
import com.smartfitness.app.domain.service.MacroTargets
import com.smartfitness.app.ui.viewmodel.NutritionViewModel
import com.smartfitness.app.ui.viewmodel.ProfileViewModel
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

private enum class NutritionSubTab(val title: String) {
    FOOD("Питание"),
    WATER("Водный баланс")
}

private data class QuickSnackPreset(
    val title: String,
    val grams: Int,
    val kcal: Int,
    val p: Int,
    val f: Int,
    val c: Int
)

private val QUICK_SNACKS = listOf(
    QuickSnackPreset("Банан средний", 120, 105, 1, 0, 27),
    QuickSnackPreset("Протеиновый коктейль", 300, 130, 24, 2, 4),
    QuickSnackPreset("Творог 5% (пачка)", 180, 218, 29, 9, 5),
    QuickSnackPreset("Куриная грудка", 150, 245, 46, 5, 0),
    QuickSnackPreset("Кофе латте", 250, 140, 6, 6, 15),
    QuickSnackPreset("Шоколадный батончик", 55, 280, 4, 14, 34)
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NutritionScreen(
    nutritionViewModel: NutritionViewModel,
    profileViewModel: ProfileViewModel
) {
    val profile by profileViewModel.profile.collectAsState()
    val planWithMeals by nutritionViewModel.latestPlan.collectAsState()
    val prefs by nutritionViewModel.preferences.collectAsState()
    val message by nutritionViewModel.message.collectAsState()
    val isLoading by nutritionViewModel.isLoading.collectAsState()

    var subTab by remember { mutableStateOf(NutritionSubTab.FOOD) }
    var showPrefsPanel by remember { mutableStateOf(false) }
    var showAddMealDialog by remember { mutableStateOf(false) }

    BackHandler(enabled = showPrefsPanel) {
        showPrefsPanel = false
    }

    if (showAddMealDialog && planWithMeals != null) {
        AddMealDialog(
            onDismiss = { showAddMealDialog = false },
            onAdd = { type, title, grams, kcal, p, f, c ->
                nutritionViewModel.addCustomMeal(planWithMeals!!, type, title, grams, kcal, p, f, c)
                showAddMealDialog = false
            }
        )
    }

    val currentProfile = profile
    val targets = currentProfile?.let { nutritionViewModel.previewTargets(it) }

    Column(modifier = Modifier.fillMaxSize()) {
        // Фиксированная шапка и переключатель 2 подвкладок
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Питание и вода", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        if (subTab == NutritionSubTab.FOOD) "Стиль: ${prefs.dietType.titleRu}"
                        else "Норма воды: ${targets?.waterMl ?: 2500} мл/день",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (subTab == NutritionSubTab.FOOD) {
                    FilledTonalButton(
                        onClick = { showPrefsPanel = !showPrefsPanel },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            if (showPrefsPanel) Icons.Default.ExpandLess else Icons.Default.Tune,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Настройки")
                    }
                }
            }

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                NutritionSubTab.entries.forEachIndexed { idx, tab ->
                    SegmentedButton(
                        selected = subTab == tab,
                        onClick = {
                            subTab = tab
                            if (tab == NutritionSubTab.WATER) showPrefsPanel = false
                        },
                        shape = SegmentedButtonDefaults.itemShape(idx, NutritionSubTab.entries.size)
                    ) {
                        Text(tab.title)
                    }
                }
            }
        }

        // Выезжающая строго СВЕРХУ ВНИЗ панель настроек питания
        AnimatedVisibility(
            visible = showPrefsPanel && subTab == NutritionSubTab.FOOD,
            enter = expandVertically(animationSpec = tween(260), expandFrom = Alignment.Top) +
                    fadeIn(animationSpec = tween(220)),
            exit = shrinkVertically(animationSpec = tween(220), shrinkTowards = Alignment.Top) +
                    fadeOut(animationSpec = tween(180))
        ) {
            NutritionSettingsDrawer(
                prefs = prefs,
                onDietSelected = { nutritionViewModel.setDietType(it) },
                onAllergensChanged = { nutritionViewModel.setAllergensText(it) },
                onPreferencesChanged = { nutritionViewModel.setPreferencesText(it) },
                onClose = { showPrefsPanel = false }
            )
        }

        if (currentProfile == null || targets == null) {
            Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "Заполните профиль, чтобы рассчитать норму калорий, БЖУ и воды.",
                        modifier = Modifier.padding(18.dp)
                    )
                }
            }
        } else {
            when (subTab) {
                NutritionSubTab.FOOD -> FoodSubTabContent(
                    planWithMeals = planWithMeals,
                    targets = targets,
                    message = message,
                    isLoading = isLoading,
                    onDismissMessage = { nutritionViewModel.clearMessage() },
                    onGenerateAi = { nutritionViewModel.generatePlan(useAi = true) },
                    onGenerateLocal = { nutritionViewModel.generatePlan(useAi = false) },
                    onOpenAddMeal = { showAddMealDialog = true },
                    onToggleMeal = { plan, meal -> nutritionViewModel.toggleMeal(plan, meal) },
                    onDeleteMeal = { nutritionViewModel.deleteMeal(it) }
                )

                NutritionSubTab.WATER -> WaterSubTabContent(
                    prefs = prefs,
                    targetWaterMl = targets.waterMl,
                    autoWaterMl = (((currentProfile.weightKg * 35f) / 50f).toInt() * 50).coerceIn(1500, 4500),
                    onAddWater = { nutritionViewModel.addWater(it) },
                    onSetGoal = { nutritionViewModel.setCustomWaterGoal(it) },
                    onUndoLog = { nutritionViewModel.undoWaterLog(it) }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NutritionSettingsDrawer(
    prefs: NutritionPreferences,
    onDietSelected: (DietType) -> Unit,
    onAllergensChanged: (String) -> Unit,
    onPreferencesChanged: (String) -> Unit,
    onClose: () -> Unit
) {
    var allergensInput by remember(prefs.allergensText) { mutableStateOf(prefs.allergensText) }
    var preferencesInput by remember(prefs.preferencesText) { mutableStateOf(prefs.preferencesText) }

    Surface(
        tonalElevation = 3.dp,
        shadowElevation = 4.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Настройки рациона и ИИ-генерации", style = MaterialTheme.typography.titleSmall)

            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DietType.entries.forEach { diet ->
                    FilterChip(
                        selected = prefs.dietType == diet,
                        onClick = { onDietSelected(diet) },
                        label = { Text(diet.titleRu) }
                    )
                }
            }

            OutlinedTextField(
                value = allergensInput,
                onValueChange = {
                    allergensInput = it
                    onAllergensChanged(it)
                },
                label = { Text("Аллергены и исключения (через запятую)") },
                placeholder = { Text("Например: арахис, молоко, рыба, мёд, цитрусы") },
                minLines = 1,
                maxLines = 2,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = preferencesInput,
                onValueChange = {
                    preferencesInput = it
                    onPreferencesChanged(it)
                },
                label = { Text("Вкусовые предпочтения (для нейросети)") },
                placeholder = { Text("Например: без жареного, люблю индейку, гречку и творог") },
                minLines = 1,
                maxLines = 2,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Button(onClick = onClose, shape = RoundedCornerShape(10.dp)) {
                    Text("Готово")
                }
            }
        }
    }
}

@Composable
private fun FoodSubTabContent(
    planWithMeals: NutritionPlanWithMeals?,
    targets: MacroTargets,
    message: String?,
    isLoading: Boolean,
    onDismissMessage: () -> Unit,
    onGenerateAi: () -> Unit,
    onGenerateLocal: () -> Unit,
    onOpenAddMeal: () -> Unit,
    onToggleMeal: (NutritionPlanWithMeals, MealItem) -> Unit,
    onDeleteMeal: (MealItem) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        message?.let { msg ->
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(msg, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        IconButton(onClick = onDismissMessage, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Закрыть", modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }

        item {
            NutritionDashboardCard(
                planWithMeals = planWithMeals,
                targetCalories = planWithMeals?.plan?.targetCalories ?: targets.calories,
                targetProtein = planWithMeals?.plan?.targetProteinGrams ?: targets.proteinGrams,
                targetFat = planWithMeals?.plan?.targetFatGrams ?: targets.fatGrams,
                targetCarbs = planWithMeals?.plan?.targetCarbsGrams ?: targets.carbsGrams,
                isLoading = isLoading,
                onGenerateAi = onGenerateAi,
                onGenerateLocal = onGenerateLocal
            )
        }

        planWithMeals?.let { current ->
            item {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Рацион на ${current.plan.date}", style = MaterialTheme.typography.titleMedium)
                    FilledTonalButton(
                        onClick = onOpenAddMeal,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Добавить блюдо")
                    }
                }
            }

            items(current.meals, key = { it.id }) { meal ->
                MealItemCard(
                    meal = meal,
                    onToggle = { onToggleMeal(current, meal) },
                    onDelete = { onDeleteMeal(meal) }
                )
            }
        }
    }
}

@Composable
private fun WaterSubTabContent(
    prefs: NutritionPreferences,
    targetWaterMl: Int,
    autoWaterMl: Int,
    onAddWater: (Int) -> Unit,
    onSetGoal: (Int?) -> Unit,
    onUndoLog: (com.smartfitness.app.data.local.WaterLogEntry) -> Unit
) {
    val todayIso = LocalDate.now().toString()
    val consumedMl = prefs.getWaterForDate(todayIso)
    val ratio = (consumedMl.toFloat() / targetWaterMl.coerceAtLeast(1)).coerceIn(0f, 1f)
    val remainingMl = (targetWaterMl - consumedMl).coerceAtLeast(0)
    val todayLogs = prefs.getLogsForDate(todayIso)

    var customAmountInput by remember { mutableStateOf("200") }
    var showGoalDialog by remember { mutableStateOf(false) }

    if (showGoalDialog) {
        WaterGoalDialog(
            currentGoal = targetWaterMl,
            autoGoal = autoWaterMl,
            onDismiss = { showGoalDialog = false },
            onSave = { goal ->
                onSetGoal(goal)
                showGoalDialog = false
            }
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Главная карточка водного баланса
        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.WaterDrop, contentDescription = null, tint = Color(0xFF0EA5E9))
                            Spacer(Modifier.width(8.dp))
                            Text("Выпито сегодня", style = MaterialTheme.typography.titleMedium)
                        }
                        TextButton(onClick = { showGoalDialog = true }) {
                            Text("Цель: $targetWaterMl мл")
                        }
                    }

                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Text(
                            "$consumedMl мл",
                            style = MaterialTheme.typography.headlineMedium,
                            color = Color(0xFF0EA5E9),
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (remainingMl == 0) "Норма выполнена!" else "Осталось $remainingMl мл (${(ratio * 100).toInt()}%)",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (remainingMl == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    LinearProgressIndicator(
                        progress = { ratio },
                        color = Color(0xFF0EA5E9),
                        modifier = Modifier.fillMaxWidth().height(10.dp)
                    )

                    Text("Быстрое добавление", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf(150, 250, 330, 500).forEach { ml ->
                            FilledTonalButton(
                                onClick = { onAddWater(ml) },
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                                modifier = Modifier.weight(1f)
                            ) { Text("+$ml") }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { onAddWater(-150) },
                            modifier = Modifier.weight(1f)
                        ) { Text("-150 мл") }
                        OutlinedButton(
                            onClick = { onAddWater(-250) },
                            modifier = Modifier.weight(1f)
                        ) { Text("-250 мл") }
                    }
                }
            }
        }

        // Точная регулировка (ввести любое количество)
        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Точное количество (мл)", style = MaterialTheme.typography.titleSmall)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = customAmountInput,
                            onValueChange = { customAmountInput = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Объём, мл") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                val v = customAmountInput.toIntOrNull() ?: 0
                                if (v > 0) onAddWater(v)
                            },
                            shape = RoundedCornerShape(12.dp)
                        ) { Text("+") }
                        OutlinedButton(
                            onClick = {
                                val v = customAmountInput.toIntOrNull() ?: 0
                                if (v > 0) onAddWater(-v)
                            },
                            shape = RoundedCornerShape(12.dp)
                        ) { Text("−") }
                    }
                }
            }
        }

        // Статистика водного баланса за 7 дней
        item {
            WaterWeekChartCard(
                waterHistory = prefs.waterHistory,
                targetMl = targetWaterMl
            )
        }

        // Журнал записей за сегодня
        if (todayLogs.isNotEmpty()) {
            item {
                Text("Записи за сегодня", style = MaterialTheme.typography.titleSmall)
            }
            items(todayLogs, key = { it.id }) { entry ->
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.WaterDrop,
                                contentDescription = null,
                                tint = if (entry.deltaMl > 0) Color(0xFF0EA5E9) else MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = (if (entry.deltaMl > 0) "+${entry.deltaMl}" else "${entry.deltaMl}") + " мл",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                entry.timeText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(onClick = { onUndoLog(entry) }) {
                            Text("Отменить")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WaterWeekChartCard(
    waterHistory: Map<String, Int>,
    targetMl: Int
) {
    val today = LocalDate.now()
    val ruLocale = remember { Locale("ru") }
    val days = remember(today) { (6L downTo 0L).map { today.minusDays(it) } }
    val values = days.map { waterHistory[it.toString()] ?: 0 }
    val avgMl = values.filter { it > 0 }.let { if (it.isEmpty()) 0 else it.average().toInt() }
    val maxScale = maxOf(targetMl, values.maxOrNull() ?: 0, 1000)

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Статистика воды (7 дней)", style = MaterialTheme.typography.titleMedium)
                Text("Среднее: $avgMl мл", style = MaterialTheme.typography.bodySmall, color = Color(0xFF0EA5E9))
            }

            Row(
                modifier = Modifier.fillMaxWidth().height(130.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                days.forEachIndexed { idx, day ->
                    val ml = values[idx]
                    val fraction = (ml.toFloat() / maxScale).coerceIn(0.05f, 1f)
                    val reachedGoal = ml >= targetMl
                    val label = day.dayOfWeek.getDisplayName(TextStyle.SHORT, ruLocale).take(2).uppercase()

                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom
                    ) {
                        Text(
                            text = if (ml > 0) "${ml / 100 / 10f}" else "0",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(4.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(82.dp),
                            contentAlignment = Alignment.BottomCenter
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.75f)
                                    .fillMaxHeight(fraction)
                                    .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                                    .background(
                                        when {
                                            ml == 0 -> MaterialTheme.colorScheme.surfaceVariant
                                            reachedGoal -> MaterialTheme.colorScheme.primary
                                            else -> Color(0xFF0EA5E9)
                                        }
                                    )
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(label, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun WaterGoalDialog(
    currentGoal: Int,
    autoGoal: Int,
    onDismiss: () -> Unit,
    onSave: (Int?) -> Unit
) {
    var input by remember { mutableStateOf(currentGoal.toString()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnBackPress = true),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                }
                Text("Дневная цель воды")
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Авторасчёт по весу (35 мл/кг): $autoGoal мл", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Своя цель (1000–6000 мл)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                TextButton(onClick = { onSave(null) }) {
                    Text("Сбросить на авторасчёт ($autoGoal мл)")
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(input.toIntOrNull() ?: autoGoal) }) { Text("Сохранить") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Назад") }
        }
    )
}

@Composable
private fun NutritionDashboardCard(
    planWithMeals: NutritionPlanWithMeals?,
    targetCalories: Int,
    targetProtein: Int,
    targetFat: Int,
    targetCarbs: Int,
    isLoading: Boolean,
    onGenerateAi: () -> Unit,
    onGenerateLocal: () -> Unit
) {
    val consumedKcal = planWithMeals?.consumedCalories ?: 0
    val consumedP = planWithMeals?.consumedProtein ?: 0
    val consumedF = planWithMeals?.consumedFat ?: 0
    val consumedC = planWithMeals?.consumedCarbs ?: 0
    val exceeded = consumedKcal > targetCalories
    val remaining = (targetCalories - consumedKcal).coerceAtLeast(0)
    val kcalRatio = (consumedKcal.toFloat() / targetCalories.coerceAtLeast(1)).coerceIn(0f, 1f)

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                Column {
                    Text("Калории за день", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        "$consumedKcal / $targetCalories ккал",
                        style = MaterialTheme.typography.headlineSmall,
                        color = if (exceeded) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                    )
                }
                Text(
                    text = if (exceeded) "Перебор +${consumedKcal - targetCalories}" else "Осталось $remaining",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (exceeded) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                )
            }

            LinearProgressIndicator(
                progress = { kcalRatio },
                color = if (exceeded) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                modifier = Modifier.fillMaxWidth().height(8.dp)
            )

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                MacroProgressColumn("Белки", consumedP, targetProtein, Color(0xFF00A87E), Modifier.weight(1f))
                MacroProgressColumn("Жиры", consumedF, targetFat, Color(0xFFF59E0B), Modifier.weight(1f))
                MacroProgressColumn("Углеводы", consumedC, targetCarbs, Color(0xFF3B82F6), Modifier.weight(1f))
            }

            if (exceeded && !planWithMeals?.plan?.aiNutritionAdvice.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            planWithMeals!!.plan.aiNutritionAdvice,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = onGenerateAi,
                    enabled = !isLoading,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Меню ИИ")
                }
                OutlinedButton(
                    onClick = onGenerateLocal,
                    enabled = !isLoading,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Обновить")
                }
            }
        }
    }
}

@Composable
private fun MacroProgressColumn(
    label: String,
    current: Int,
    target: Int,
    barColor: Color,
    modifier: Modifier = Modifier
) {
    val ratio = (current.toFloat() / target.coerceAtLeast(1)).coerceIn(0f, 1f)
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("$current / ${target}г", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        LinearProgressIndicator(
            progress = { ratio },
            color = barColor,
            modifier = Modifier.fillMaxWidth().height(6.dp)
        )
    }
}

@Composable
private fun MealItemCard(
    meal: MealItem,
    onToggle: () -> Unit,
    onDelete: () -> Unit
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(checked = meal.isConsumed, onCheckedChange = { onToggle() })
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    meal.mealType.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(meal.title, style = MaterialTheme.typography.titleSmall)
                Text(
                    "${meal.grams} г • ${meal.calories} ккал (Б:${meal.protein} Ж:${meal.fat} У:${meal.carbs})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = "Удалить",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun AddMealDialog(
    onDismiss: () -> Unit,
    onAdd: (String, String, Int, Int, Int, Int, Int) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var grams by remember { mutableStateOf("200") }
    var kcal by remember { mutableStateOf("300") }
    var protein by remember { mutableStateOf("20") }
    var fat by remember { mutableStateOf("10") }
    var carbs by remember { mutableStateOf("35") }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnBackPress = true),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                }
                Text("Добавить приём пищи")
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Быстрый выбор:", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    QUICK_SNACKS.forEach { preset ->
                        SuggestionChip(
                            onClick = {
                                title = preset.title
                                grams = preset.grams.toString()
                                kcal = preset.kcal.toString()
                                protein = preset.p.toString()
                                fat = preset.f.toString()
                                carbs = preset.c.toString()
                            },
                            label = { Text("${preset.title} (${preset.kcal})") }
                        )
                    }
                }

                OutlinedTextField(
                    value = title, onValueChange = { title = it },
                    label = { Text("Название блюда") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = grams, onValueChange = { grams = it }, label = { Text("Грамм") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = kcal, onValueChange = { kcal = it }, label = { Text("Ккал") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = protein, onValueChange = { protein = it }, label = { Text("Б") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = fat, onValueChange = { fat = it }, label = { Text("Ж") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = carbs, onValueChange = { carbs = it }, label = { Text("У") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                onAdd(
                    "Доп. приём",
                    title.ifBlank { "Блюдо пользователя" },
                    grams.toIntOrNull() ?: 200,
                    kcal.toIntOrNull() ?: 0,
                    protein.toIntOrNull() ?: 0,
                    fat.toIntOrNull() ?: 0,
                    carbs.toIntOrNull() ?: 0
                )
            }) { Text("Добавить") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Назад") }
        }
    )
}