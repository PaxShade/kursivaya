package com.smartfitness.app.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.smartfitness.app.data.local.AdminSettings
import com.smartfitness.app.data.model.*
import com.smartfitness.app.ui.viewmodel.ProfileViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.ui.text.style.TextAlign

private enum class ProfileSubView {
    SUMMARY, EDIT, ADMIN
}

@Composable
fun ProfileScreen(
    viewModel: ProfileViewModel,
    userLogin: String,
    isGuest: Boolean,
    onLogout: () -> Unit,
    appVersionText: String = "",
    isCheckingUpdate: Boolean = false,
    updateCheckMessage: String? = null,
    onCheckForUpdate: () -> Unit = {}
) {
    val isCheckingOllama by viewModel.isCheckingOllama.collectAsState()

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val profile by viewModel.profile.collectAsState()
    val adminSettings by viewModel.adminSettings.collectAsState()
    val nutritionPrefs by viewModel.nutritionPrefs.collectAsState()
    val statusMessage by viewModel.statusMessage.collectAsState()
    val isCheckingServer by viewModel.isCheckingServer.collectAsState()

    var subView by remember { mutableStateOf(ProfileSubView.SUMMARY) }
    var showAdminPinDialog by remember { mutableStateOf(false) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val savedPath = withContext(Dispatchers.IO) {
                    runCatching {
                        val target = File(context.filesDir, "avatar_${System.currentTimeMillis()}.jpg")
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            target.outputStream().use { output -> input.copyTo(output) }
                        }
                        target.absolutePath
                    }.getOrNull()
                }
                if (savedPath != null) {
                    viewModel.saveAvatarUri(savedPath)
                }
            }
        }
    }

    var showClearTodayDialog by remember { mutableStateOf(false) }

    if (showClearTodayDialog) {
        AlertDialog(
            onDismissRequest = { showClearTodayDialog = false },
            title = { Text("Очистить данные за сегодня?") },
            text = {
                Text("Будут удалены только сегодняшняя тренировка, рацион, вода и шаги. Профиль и история прошлых дней останутся.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClearTodayDialog = false
                        viewModel.clearTodayData()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Очистить") }
            },
            dismissButton = {
                TextButton(onClick = { showClearTodayDialog = false }) { Text("Отмена") }
            }
        )
    }

    BackHandler(enabled = subView != ProfileSubView.SUMMARY) {
        subView = ProfileSubView.SUMMARY
    }

    if (showAdminPinDialog) {
        AdminPinDialog(
            onDismiss = { showAdminPinDialog = false },
            onVerify = { pin ->
                if (viewModel.verifyAdminPin(pin)) {
                    showAdminPinDialog = false
                    subView = ProfileSubView.ADMIN
                    true
                } else {
                    false
                }
            }
        )
    }

    val current = profile
    when {
        subView == ProfileSubView.ADMIN -> AdminPanelView(
            settings = adminSettings,
            statusMessage = statusMessage,
            isCheckingFlask = isCheckingServer,
            isCheckingOllama = isCheckingOllama,
            onBack = { subView = ProfileSubView.SUMMARY },
            onSaveFlask = { enabled, url -> viewModel.saveFlaskSettings(enabled, url) },
            onTestFlask = { url -> viewModel.testFlaskConnection(url) },
            onSaveOllama = { enabled, host, port, model ->
                viewModel.saveOllamaSettings(enabled, host, port, model)
            },
            onTestOllama = { host, port -> viewModel.testOllamaConnection(host, port) },
            onSeedDemo = { viewModel.seedDemoData() },
            onClearMessage = { viewModel.clearMessage() }
        )

        subView == ProfileSubView.EDIT || current == null -> ProfileEditView(
            initial = current,
            initialAllergens = nutritionPrefs.allergensText,
            statusMessage = statusMessage,
            onCancel = { if (current != null) subView = ProfileSubView.SUMMARY },
            onSave = { name, gender, age, weight, height, goal, level, injuriesList, allergens ->
                viewModel.saveProfile(
                    userName = name,
                    gender = gender,
                    age = age,
                    weightKg = weight,
                    heightCm = height,
                    goal = goal,
                    athleteLevel = level,
                    injuries = injuriesList,
                    allergensText = allergens,
                    onSaved = { subView = ProfileSubView.SUMMARY }
                )
            }
        )

        else -> ProfileSummaryView(
            profile = current,
            avatarPath = adminSettings.getAvatarFor(viewModel.userKey),
            allergensText = nutritionPrefs.allergensText,
            userLogin = userLogin,
            isGuest = isGuest,
            statusMessage = statusMessage,
            isCheckingServer = isCheckingServer,
            onAvatarClick = {
                viewModel.checkServerForPhotoUpload {
                    photoPickerLauncher.launch("image/*")
                }
            },
            onEditClick = { subView = ProfileSubView.EDIT },
            onSyncClick = { viewModel.retrySync() },
            onRestoreClick = { viewModel.restoreBackup() },
            onOpenAdmin = { showAdminPinDialog = true },
            onDismissMessage = { viewModel.clearMessage() },
            onLogout = onLogout,
            appVersionText = appVersionText,
            isCheckingUpdate = isCheckingUpdate,
            updateCheckMessage = updateCheckMessage,
            onCheckForUpdate = onCheckForUpdate,
            onClearTodayClick = { showClearTodayDialog = true }
        )
    }
}

@Composable
private fun ProfileSummaryView(
    profile: UserProfile,
    avatarPath: String?,
    allergensText: String,
    userLogin: String,
    isGuest: Boolean,
    statusMessage: String?,
    isCheckingServer: Boolean,
    onAvatarClick: () -> Unit,
    onEditClick: () -> Unit,
    onSyncClick: () -> Unit,
    onRestoreClick: () -> Unit,
    onOpenAdmin: () -> Unit,
    onDismissMessage: () -> Unit,
    onLogout: () -> Unit,
    appVersionText: String,
    isCheckingUpdate: Boolean,
    updateCheckMessage: String?,
    onCheckForUpdate: () -> Unit,
    onClearTodayClick: () -> Unit
) {
    val bmi = profile.calculateBodyMassIndex()
    val bmiShort = when {
        bmi < 18.5f -> "Дефицит"
        bmi < 25f -> "Норма"
        bmi < 30f -> "Избыток"
        else -> "Высокий"
    }

    val avatarBitmap by produceState<Bitmap?>(initialValue = null, key1 = avatarPath) {
        value = if (avatarPath.isNullOrBlank()) {
            null
        } else {
            withContext(Dispatchers.IO) {
                runCatching { BitmapFactory.decodeFile(avatarPath) }.getOrNull()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Шапка атлета: фото с проверкой сервера + имя + бейдж уровня + ОДНА кнопка редактирования
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clickable(enabled = !isCheckingServer) { onAvatarClick() }
                ) {
                    if (avatarBitmap != null) {
                        Image(
                            bitmap = avatarBitmap!!.asImageBitmap(),
                            contentDescription = "Фото профиля",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(CircleShape)
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = profile.userName.take(1).uppercase(),
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                    // Индикатор камеры для загрузки фото
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.CameraAlt,
                            contentDescription = "Загрузить фото",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = profile.userName,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = profile.athleteLevel.titleRu,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                        Text(
                            text = if (isGuest) "Офлайн-гость" else "@${userLogin.ifBlank { "user" }}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                FilledTonalIconButton(onClick = onEditClick) {
                    Icon(Icons.Default.Edit, contentDescription = "Редактировать профиль")
                }
            }
        }

        statusMessage?.let { msg ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(msg, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    IconButton(onClick = onDismissMessage, modifier = Modifier.size(24.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Закрыть", modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        // 3 строго одинаковые по ширине и высоте плитки (Вес / Рост / ИМТ)
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            EqualMetricTile(
                title = "Вес",
                value = "${profile.weightKg} кг",
                subtitle = "Текущий",
                modifier = Modifier.weight(1f)
            )
            EqualMetricTile(
                title = "Рост",
                value = "${profile.heightCm} см",
                subtitle = "${profile.age} лет",
                modifier = Modifier.weight(1f)
            )
            EqualMetricTile(
                title = "ИМТ",
                value = "$bmi",
                subtitle = bmiShort,
                modifier = Modifier.weight(1f)
            )
        }

        // Краткая информация о пользователе (без инвентаря, но с травмами и аллергенами)
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("О пользователе", style = MaterialTheme.typography.titleMedium)
                ProfileInfoRow("Цель", profile.goal.titleRu)
                ProfileInfoRow("Пол и возраст", "${profile.gender.titleRu}, ${profile.age} лет")
                HorizontalDivider()
                ProfileInfoRow(
                    label = "Ограничения по здоровью",
                    value = if (profile.injuryTags.isEmpty()) "Не указаны" else profile.injuryTags.joinToString(", ")
                )
                ProfileInfoRow(
                    label = "Аллергены",
                    value = allergensText.trim().ifBlank { "Не указаны" }
                )
            }
        }

        // Понятный блок резервной копии (вместо абстрактного «Хранилище и синхронизация»)
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.CloudSync, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text("Резервная копия", style = MaterialTheme.typography.titleMedium)
                    }
                    val badgeText = when (profile.syncStatus) {
                        ProfileSyncStatus.SYNCED -> "Сохранено"
                        ProfileSyncStatus.WAITING_NETWORK -> "Офлайн"
                        else -> "Локально"
                    }
                    SuggestionChip(onClick = {}, label = { Text(badgeText) })
                }

                Text(
                    "Переносит анкету и историю тренировок на сервер, чтобы вы могли восстановить прогресс на другом телефоне.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FilledTonalButton(onClick = onSyncClick, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Сохранить")
                    }
                    OutlinedButton(onClick = onRestoreClick, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Восстановить")
                    }
                }
            }
        }

        // Вход в панель администратора (IP/порты для защиты курсовой)
        OutlinedCard(
            onClick = onOpenAdmin,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.AdminPanelSettings, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text("Панель администратора", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Подключение серверов Ollama / Flask и демо-данные",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Icon(Icons.Default.ChevronRight, contentDescription = null)
            }
        }

        // Кнопка очистки сегодняшних данных (удобно при тестах ИИ и смене плана)
        OutlinedButton(
            onClick = onClearTodayClick,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.DeleteSweep, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Очистить данные за сегодня")
        }

        // Кнопка ручной проверки обновлений
        OutlinedButton(
            onClick = onCheckForUpdate,
            enabled = !isCheckingUpdate,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            if (isCheckingUpdate) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp
                )
                Spacer(Modifier.width(8.dp))
                Text("Проверка обновлений...")
            } else {
                Icon(Icons.Default.SystemUpdate, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Проверить обновления")
            }
        }

        updateCheckMessage?.let { msg ->
            Text(
                text = msg,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }

        TextButton(
            onClick = onLogout,
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("Выйти из аккаунта")
        }

        // Надпись с версией приложения строго под кнопкой выхода
        if (appVersionText.isNotBlank()) {
            Text(
                text = appVersionText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 8.dp)
            )
        }
    }
}

@Composable
private fun EqualMetricTile(
    title: String,
    value: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    ElevatedCard(modifier = modifier.height(94.dp)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ProfileInfoRow(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileEditView(
    initial: UserProfile?,
    initialAllergens: String,
    statusMessage: String?,
    onCancel: () -> Unit,
    onSave: (String, Gender, Int, Float, Int, FitnessGoal, AthleteLevel, List<String>, String) -> Unit
) {
    var name by remember(initial) { mutableStateOf(initial?.userName ?: "") }
    var age by remember(initial) { mutableStateOf((initial?.age ?: 22).toString()) }
    var weight by remember(initial) { mutableStateOf((initial?.weightKg ?: 75f).toString()) }
    var height by remember(initial) { mutableStateOf((initial?.heightCm ?: 178).toString()) }
    var gender by remember(initial) { mutableStateOf(initial?.gender ?: Gender.MALE) }
    var goal by remember(initial) { mutableStateOf(initial?.goal ?: FitnessGoal.MAINTENANCE) }
    var level by remember(initial) { mutableStateOf(initial?.athleteLevel ?: AthleteLevel.BEGINNER) }
    var injuriesText by remember(initial) {
        mutableStateOf(initial?.injuryTags?.joinToString(", ") ?: "")
    }
    var allergensText by remember(initialAllergens) { mutableStateOf(initialAllergens) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            IconButton(onClick = onCancel) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
            }
            Spacer(Modifier.width(4.dp))
            Text("Редактирование профиля", style = MaterialTheme.typography.headlineSmall)
        }

        statusMessage?.let {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Text(it, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
            }
        }

        // Карточка 1: Личные данные
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Личные данные", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Имя") },
                    leadingIcon = { Icon(Icons.Default.Person, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    Gender.entries.forEachIndexed { i, g ->
                        SegmentedButton(
                            selected = gender == g,
                            onClick = { gender = g },
                            shape = SegmentedButtonDefaults.itemShape(i, Gender.entries.size)
                        ) { Text(g.titleRu) }
                    }
                }
            }
        }

        // Карточка 2: Антропометрия
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Антропометрия", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = age, onValueChange = { age = it }, label = { Text("Возраст") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = weight, onValueChange = { weight = it }, label = { Text("Вес, кг") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = height, onValueChange = { height = it }, label = { Text("Рост, см") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Карточка 3: Цель и уровень
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Цель и уровень подготовки", style = MaterialTheme.typography.titleMedium)
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    AthleteLevel.entries.forEachIndexed { i, lvl ->
                        SegmentedButton(
                            selected = level == lvl,
                            onClick = { level = lvl },
                            shape = SegmentedButtonDefaults.itemShape(i, AthleteLevel.entries.size)
                        ) { Text(lvl.titleRu) }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FitnessGoal.entries.forEach { g ->
                        FilterChip(selected = goal == g, onClick = { goal = g }, label = { Text(g.titleRu) })
                    }
                }
            }
        }

        // Карточка 4: Здоровье и аллергены (свободный текстовый ввод для ИИ)
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Здоровье и питание", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = injuriesText,
                    onValueChange = { injuriesText = it },
                    label = { Text("Ограничения по здоровью и травмы") },
                    placeholder = { Text("Например: протрузия поясницы, болят колени, правое плечо") },
                    minLines = 2,
                    maxLines = 3,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = allergensText,
                    onValueChange = { allergensText = it },
                    label = { Text("Аллергены и непереносимость") },
                    placeholder = { Text("Например: арахис, лактоза, рыба, цитрусы") },
                    minLines = 2,
                    maxLines = 3,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "Перечисляйте через запятую — алгоритм и нейросеть автоматически исключат опасные упражнения и продукты.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = onCancel,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f).height(50.dp)
            ) { Text("Назад") }

            Button(
                onClick = {
                    val parsedInjuries = injuriesText
                        .split(",", ";", "\n")
                        .map { it.trim() }
                        .filter { it.isNotBlank() }
                    onSave(
                        name, gender,
                        age.toIntOrNull() ?: 0,
                        weight.replace(',', '.').toFloatOrNull() ?: 0f,
                        height.toIntOrNull() ?: 0,
                        goal, level, parsedInjuries, allergensText
                    )
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f).height(50.dp)
            ) { Text("Сохранить") }
        }
    }
}

@Composable
private fun AdminPinDialog(
    onDismiss: () -> Unit,
    onVerify: (String) -> Boolean
) {
    var pin by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnBackPress = true),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                }
                Text("Вход администратора")
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Настройки локальных серверов для тестирования и демонстрации (PIN по умолчанию: 1234).",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    value = pin,
                    onValueChange = { pin = it; wrong = false },
                    label = { Text("PIN-код") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (wrong) {
                    Text("Неверный PIN-код", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(onClick = { if (!onVerify(pin)) wrong = true }) { Text("Войти") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Назад") }
        }
    )
}

@Composable
private fun AdminPanelView(
    settings: AdminSettings,
    statusMessage: String?,
    isCheckingFlask: Boolean,
    isCheckingOllama: Boolean,
    onBack: () -> Unit,
    onSaveFlask: (Boolean, String) -> Unit,
    onTestFlask: (String) -> Unit,
    onSaveOllama: (Boolean, String, Int, String) -> Unit,
    onTestOllama: (String, Int) -> Unit,
    onSeedDemo: () -> Unit,
    onClearMessage: () -> Unit
) {
    var useFlask by remember(settings) { mutableStateOf(settings.useFlaskServer) }
    var flaskUrl by remember(settings) { mutableStateOf(settings.flaskBaseUrl) }

    var useOllama by remember(settings) { mutableStateOf(settings.useOllamaServer) }
    var ollamaHost by remember(settings) { mutableStateOf(settings.ollamaHost) }
    var ollamaPort by remember(settings) { mutableStateOf(settings.ollamaPort.toString()) }
    var ollamaModel by remember(settings) { mutableStateOf(settings.ollamaModel) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
            }
            Spacer(Modifier.width(4.dp))
            Text("Панель администратора", style = MaterialTheme.typography.headlineSmall)
        }

        statusMessage?.let { msg ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(msg, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    IconButton(onClick = onClearMessage, modifier = Modifier.size(24.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Закрыть", modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        // ПЛИТКА 1: Сервер Flask
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Сервер Flask", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Резервные копии, история и фото профиля",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = useFlask, onCheckedChange = { useFlask = it })
                }

                OutlinedTextField(
                    value = flaskUrl,
                    onValueChange = { flaskUrl = it },
                    label = { Text("URL сервера (http://домен/)") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { onTestFlask(flaskUrl) },
                        enabled = !isCheckingFlask,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (isCheckingFlask) "Проверка..." else "Проверить")
                    }
                    Button(
                        onClick = { onSaveFlask(useFlask, flaskUrl) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Сохранить")
                    }
                }
            }
        }

        // ПЛИТКА 2: Сервер Ollama
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Нейросеть Ollama", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Если выключено — работает локальный алгоритм",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = useOllama, onCheckedChange = { useOllama = it })
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = ollamaHost,
                        onValueChange = { ollamaHost = it },
                        label = { Text("IP / Хост") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1.6f)
                    )
                    OutlinedTextField(
                        value = ollamaPort,
                        onValueChange = { ollamaPort = it.filter { c -> c.isDigit() } },
                        label = { Text("Порт") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    )
                }

                OutlinedTextField(
                    value = ollamaModel,
                    onValueChange = { ollamaModel = it },
                    label = { Text("Модель LLM") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { onTestOllama(ollamaHost, ollamaPort.toIntOrNull() ?: 11434) },
                        enabled = !isCheckingOllama,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (isCheckingOllama) "Проверка..." else "Проверить")
                    }
                    Button(
                        onClick = {
                            onSaveOllama(
                                useOllama,
                                ollamaHost,
                                ollamaPort.toIntOrNull() ?: 11434,
                                ollamaModel
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Сохранить")
                    }
                }
            }
        }

        // ПЛИТКА 3: Демо-данные
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Демонстрация курсовой работы", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Заполняет базу 5 завершёнными тренировками с ростом весов и историей воды за неделю.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FilledTonalButton(onClick = onSeedDemo, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Science, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Загрузить демо-историю")
                }
            }
        }
    }

}