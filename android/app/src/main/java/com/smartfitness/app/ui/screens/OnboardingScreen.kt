package com.smartfitness.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.smartfitness.app.data.model.AthleteLevel
import com.smartfitness.app.data.model.FitnessGoal
import com.smartfitness.app.data.model.Gender
import com.smartfitness.app.ui.viewmodel.ProfileViewModel

@Composable
fun OnboardingScreen(
    initialName: String,
    profileViewModel: ProfileViewModel,
    onSelectInitialLocation: (String) -> Unit,
    onCompleted: () -> Unit
) {
    var step by remember { mutableIntStateOf(0) }
    var name by remember { mutableStateOf(initialName) }
    var gender by remember { mutableStateOf(Gender.MALE) }
    var age by remember { mutableStateOf("22") }
    var weight by remember { mutableStateOf("75") }
    var height by remember { mutableStateOf("178") }
    var goal by remember { mutableStateOf(FitnessGoal.MAINTENANCE) }
    var level by remember { mutableStateOf(AthleteLevel.BEGINNER) }
    var locationId by remember { mutableStateOf("gym_local") }
    var injuriesText by remember { mutableStateOf("") }
    var allergensText by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    BackHandler(enabled = step > 0) {
        step--
        errorMsg = null
    }

    Scaffold(
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Настройка профиля",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "Шаг ${step + 1} из 3",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                LinearProgressIndicator(
                    progress = { (step + 1) / 3f },
                    modifier = Modifier.fillMaxWidth().height(6.dp)
                )
            }
        },
        bottomBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (step > 0) {
                    OutlinedButton(
                        onClick = { step--; errorMsg = null },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.height(52.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                    }
                }
                Button(
                    onClick = {
                        when (step) {
                            0 -> {
                                val a = age.toIntOrNull() ?: 0
                                val w = weight.replace(',', '.').toFloatOrNull() ?: 0f
                                val h = height.toIntOrNull() ?: 0
                                if (name.isBlank() || a !in 12..100 || w !in 25f..300f || h !in 100..250) {
                                    errorMsg = "Проверьте данные: имя, возраст (12–100), вес (25–300 кг), рост (100–250 см)."
                                } else {
                                    errorMsg = null
                                    step = 1
                                }
                            }
                            1 -> {
                                errorMsg = null
                                step = 2
                            }
                            2 -> {
                                onSelectInitialLocation(locationId)
                                val parsedInjuries = injuriesText
                                    .split(",", ";", "\n")
                                    .map { it.trim() }
                                    .filter { it.isNotBlank() }

                                profileViewModel.saveProfile(
                                    userName = name,
                                    gender = gender,
                                    age = age.toIntOrNull() ?: 22,
                                    weightKg = weight.replace(',', '.').toFloatOrNull() ?: 75f,
                                    heightCm = height.toIntOrNull() ?: 178,
                                    goal = goal,
                                    athleteLevel = level,
                                    injuries = parsedInjuries,
                                    allergensText = allergensText,
                                    onSaved = onCompleted
                                )
                            }
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f).height(52.dp)
                ) {
                    Text(if (step < 2) "Далее" else "Начать тренировки")
                    if (step < 2) {
                        Spacer(Modifier.width(6.dp))
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null)
                    }
                }
            }
        }
    ) { innerPadding ->
        AnimatedContent(
            targetState = step,
            transitionSpec = {
                if (targetState > initialState) {
                    (slideInHorizontally { it / 3 } + fadeIn()) togetherWith
                            (slideOutHorizontally { -it / 3 } + fadeOut())
                } else {
                    (slideInHorizontally { -it / 3 } + fadeIn()) togetherWith
                            (slideOutHorizontally { it / 3 } + fadeOut())
                }
            },
            label = "onboarding_step",
            modifier = Modifier.padding(innerPadding).fillMaxSize()
        ) { currentStep ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                when (currentStep) {
                    0 -> {
                        Text("Расскажите о себе", style = MaterialTheme.typography.headlineSmall)
                        Text(
                            "Данные нужны для расчёта ИМТ, нормы воды и калорий по формуле Миффлина — Сан-Жеора.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it; errorMsg = null },
                            label = { Text("Как к вам обращаться?") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            Gender.entries.forEach { g ->
                                SelectableOptionCard(
                                    title = g.titleRu,
                                    subtitle = null,
                                    selected = gender == g,
                                    onClick = { gender = g },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedTextField(
                                value = age, onValueChange = { age = it; errorMsg = null },
                                label = { Text("Возраст") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = weight, onValueChange = { weight = it; errorMsg = null },
                                label = { Text("Вес, кг") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = height, onValueChange = { height = it; errorMsg = null },
                                label = { Text("Рост, см") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f)
                            )
                        }

                        errorMsg?.let {
                            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                    }

                    1 -> {
                        Text("Ваша цель и опыт", style = MaterialTheme.typography.headlineSmall)
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SelectableOptionCard(
                                title = "Похудение",
                                subtitle = "Дефицит калорий (-15%) и поддержание тонуса",
                                selected = goal == FitnessGoal.WEIGHT_LOSS,
                                onClick = { goal = FitnessGoal.WEIGHT_LOSS }
                            )
                            SelectableOptionCard(
                                title = "Поддержание формы",
                                subtitle = "Сбалансированное питание и регулярный спорт",
                                selected = goal == FitnessGoal.MAINTENANCE,
                                onClick = { goal = FitnessGoal.MAINTENANCE }
                            )
                            SelectableOptionCard(
                                title = "Набор мышечной массы",
                                subtitle = "Профицит калорий (+15%) и рост силовых",
                                selected = goal == FitnessGoal.MUSCLE_GAIN,
                                onClick = { goal = FitnessGoal.MUSCLE_GAIN }
                            )
                        }

                        Text("Уровень подготовки", style = MaterialTheme.typography.titleSmall)
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SelectableOptionCard(
                                title = "Новичок",
                                subtitle = "Безопасный режим: до 3 подходов и плавный старт",
                                selected = level == AthleteLevel.BEGINNER,
                                onClick = { level = AthleteLevel.BEGINNER }
                            )
                            SelectableOptionCard(
                                title = "Опытный атлет (PRO)",
                                subtitle = "Расширенная аналитика тоннажа и 1ПМ по Эпли",
                                selected = level == AthleteLevel.PRO,
                                onClick = { level = AthleteLevel.PRO }
                            )
                        }
                    }

                    2 -> {
                        Text("Площадка и здоровье", style = MaterialTheme.typography.headlineSmall)
                        Text("Где планируете тренироваться чаще всего? (Точный инвентарь можно настроить позже.)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SelectableOptionCard(
                                title = "Спортзал у дома / фитнес-клуб",
                                subtitle = "Штанги, гантели, тренажёры и расчёт времени сборов",
                                selected = locationId == "gym_local",
                                onClick = { locationId = "gym_local" }
                            )
                            SelectableOptionCard(
                                title = "Дома",
                                subtitle = "Собственный вес и гантели",
                                selected = locationId == "home_default",
                                onClick = { locationId = "home_default" }
                            )
                            SelectableOptionCard(
                                title = "Улица / Воркаут",
                                subtitle = "Турник, брусья и упражнения со своим весом",
                                selected = locationId == "outdoor_default",
                                onClick = { locationId = "outdoor_default" }
                            )
                        }

                        OutlinedTextField(
                            value = injuriesText,
                            onValueChange = { injuriesText = it },
                            label = { Text("Ограничения по здоровью / травмы (если есть)") },
                            placeholder = { Text("Например: колени, поясница") },
                            minLines = 2,
                            maxLines = 3,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = allergensText,
                            onValueChange = { allergensText = it },
                            label = { Text("Аллергены / исключаемые продукты (если есть)") },
                            placeholder = { Text("Например: молоко, орехи, рыба") },
                            minLines = 2,
                            maxLines = 3,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectableOptionCard(
    title: String,
    subtitle: String?,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val borderColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
    } else {
        MaterialTheme.colorScheme.surface
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        border = BorderStroke(if (selected) 2.dp else 1.dp, borderColor),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                if (subtitle != null) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (selected) {
                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}