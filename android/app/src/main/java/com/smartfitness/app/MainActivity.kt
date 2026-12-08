package com.smartfitness.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.viewmodel.compose.viewModel
import com.smartfitness.app.data.local.AdminSettingsManager
import com.smartfitness.app.data.local.AuthManager
import com.smartfitness.app.ui.screens.*
import com.smartfitness.app.ui.theme.SmartFitnessTheme
import com.smartfitness.app.ui.viewmodel.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.unit.dp
import com.smartfitness.app.data.remote.AppUpdateManager
import com.smartfitness.app.data.remote.DownloadProgress
import com.smartfitness.app.data.remote.RemoteVersionInfo
import kotlinx.coroutines.launch
import java.io.File

private enum class RootStage {
    SPLASH, AUTH, LOADING_USER, ONBOARDING, MAIN
}

private enum class AppTab(val title: String, val icon: ImageVector) {
    HOME("Главная", Icons.Default.Home),
    WORKOUT("Спорт", Icons.Default.FitnessCenter),
    NUTRITION("Питание", Icons.Default.Restaurant),
    STATS("Прогресс", Icons.Default.ShowChart),
    PROFILE("Профиль", Icons.Default.Person)
}

class MainActivity : ComponentActivity() {

    private lateinit var authManager: AuthManager
    private lateinit var adminSettingsManager: AdminSettingsManager
    private val resumeTrigger = MutableStateFlow(0)

    private var activeStepsManager: com.smartfitness.app.data.local.StepsManager? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        authManager = AuthManager(applicationContext)
        adminSettingsManager = AdminSettingsManager(applicationContext)

        setContent {
            SmartFitnessTheme {
                SmartFitnessRoot(
                    appContext = applicationContext,
                    authManager = authManager,
                    adminSettingsManager = adminSettingsManager,
                    resumeTrigger = resumeTrigger,
                    onStepsManagerReady = { manager ->
                        activeStepsManager?.stopListening()
                        activeStepsManager = manager
                        manager.startListening()
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumeTrigger.value++
        activeStepsManager?.startListening()
    }

    override fun onPause() {
        super.onPause()
        activeStepsManager?.stopListening()
    }
}

@Composable
private fun SmartFitnessRoot(
    appContext: android.content.Context,
    authManager: AuthManager,
    adminSettingsManager: AdminSettingsManager,
    resumeTrigger: StateFlow<Int>,
    onStepsManagerReady: (com.smartfitness.app.data.local.StepsManager) -> Unit
) {
    var activeUserKey by remember { mutableStateOf(authManager.getCurrentUserKey()) }
    var stage by remember { mutableStateOf(RootStage.SPLASH) }
    var splashAnimationDone by remember { mutableStateOf(false) }

    val container = remember(activeUserKey) {
        AppContainer(
            context = appContext,
            userKey = activeUserKey,
            authManager = authManager,
            adminSettingsManager = adminSettingsManager
        )
    }
    DisposableEffect(container) {
        container.stepsManager.ensureBackgroundSchedule()
        onStepsManagerReady(container.stepsManager)
        onDispose { container.stepsManager.release() }
    }

    val factory = remember(container) { FitnessViewModelFactory(container) }
    val profileVm: ProfileViewModel = viewModel(key = "profile_$activeUserKey", factory = factory)
    val workoutVm: WorkoutViewModel = viewModel(key = "workout_$activeUserKey", factory = factory)
    val nutritionVm: NutritionViewModel = viewModel(key = "nutrition_$activeUserKey", factory = factory)

    val profile by profileVm.profile.collectAsState()
    val isProfileLoaded by profileVm.isProfileLoaded.collectAsState()
    val resumeTick by resumeTrigger.collectAsState()

    val updateManager = remember { AppUpdateManager(appContext) }
    val updateScope = rememberCoroutineScope()
    var availableUpdate by remember { mutableStateOf<RemoteVersionInfo?>(null) }
    var downloadState by remember { mutableStateOf<DownloadProgress?>(null) }
    var downloadedApk by remember { mutableStateOf<File?>(null) }
    var updateError by remember { mutableStateOf<String?>(null) }
    var canInstall by remember(resumeTick) { mutableStateOf(updateManager.canInstallPackages()) }

    var isCheckingUpdate by remember { mutableStateOf(false) }
    var updateCheckMessage by remember { mutableStateOf<String?>(null) }
    val appVersionText = remember(updateManager) { updateManager.getFormattedVersion() }

    // Фоновая проверка версии во время показа SplashScreen
    LaunchedEffect(Unit) {
        availableUpdate = updateManager.checkForUpdate()
    }

    if (stage != RootStage.SPLASH && availableUpdate != null) {
        val info = availableUpdate!!
        UpdateAvailableDialog(
            info = info,
            downloadState = downloadState,
            downloadedApk = downloadedApk,
            error = updateError,
            canInstall = canInstall,
            onDismiss = {
                if (downloadState == null) {
                    availableUpdate = null
                    downloadedApk = null
                    updateError = null
                }
            },
            onDownload = {
                updateError = null
                downloadState = DownloadProgress(0f, 0f, 0f)
                updateScope.launch {
                    val result = updateManager.downloadApk(info.apkUrl) { progress ->
                        downloadState = progress
                    }
                    downloadState = null
                    result.onSuccess { file ->
                        downloadedApk = file
                    }.onFailure { err ->
                        updateError = err.message ?: "Не удалось скачать обновление"
                    }
                }
            },
            onInstall = {
                val file = downloadedApk ?: return@UpdateAvailableDialog
                if (!updateManager.canInstallPackages()) {
                    updateManager.openInstallPermissionSettings()
                } else {
                    updateManager.launchInstaller(file)
                }
            }
        )
    }

    // Автоматический перенос незавершённых тренировок и питания при смене дня
    LaunchedEffect(container, resumeTick) {
        container.checkAndRolloverNewDay()
    }

    // Стартовый маршрут после Splash
    LaunchedEffect(stage, splashAnimationDone, isProfileLoaded) {
        if (stage == RootStage.SPLASH && splashAnimationDone) {
            stage = if (!authManager.isLoggedIn()) RootStage.AUTH else RootStage.LOADING_USER
        }
    }

    // Маршрутизация после загрузки БД конкретного пользователя
    LaunchedEffect(stage, isProfileLoaded, activeUserKey) {
        if (stage == RootStage.LOADING_USER && isProfileLoaded) {
            when {
                authManager.isTestAccount() && profile == null -> {
                    profileVm.seedTestProfileIfEmpty { stage = RootStage.MAIN }
                }
                profile == null -> {
                    stage = RootStage.ONBOARDING
                }
                else -> {
                    stage = RootStage.MAIN
                }
            }
        }
    }

    Crossfade(
        targetState = stage,
        animationSpec = tween(durationMillis = 250),
        label = "root_navigation"
    ) { currentStage ->
        when (currentStage) {
            RootStage.SPLASH -> SplashScreen(
                onFinished = { splashAnimationDone = true }
            )

            RootStage.AUTH -> AuthScreen(
                authManager = authManager,
                onAuthSuccess = {
                    activeUserKey = authManager.getCurrentUserKey()
                    stage = RootStage.LOADING_USER
                }
            )

            RootStage.LOADING_USER -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }

            RootStage.ONBOARDING -> OnboardingScreen(
                initialName = authManager.getSavedName(),
                profileViewModel = profileVm,
                onSelectInitialLocation = { locId -> workoutVm.selectLocation(locId) },
                onCompleted = { stage = RootStage.MAIN }
            )

            RootStage.MAIN -> MainTabsScaffold(
                authManager = authManager,
                profileVm = profileVm,
                workoutVm = workoutVm,
                nutritionVm = nutritionVm,
                appVersionText = appVersionText,
                isCheckingUpdate = isCheckingUpdate,
                updateCheckMessage = updateCheckMessage,
                onCheckForUpdate = {
                    if (isCheckingUpdate) return@MainTabsScaffold
                    isCheckingUpdate = true
                    updateCheckMessage = null
                    updateScope.launch {
                        val res = updateManager.checkForUpdateDetailed()
                        isCheckingUpdate = false
                        res.onSuccess { remote ->
                            if (remote != null) {
                                downloadedApk = null
                                updateError = null
                                availableUpdate = remote
                            } else {
                                updateCheckMessage = "Установлена актуальная версия."
                            }
                        }.onFailure {
                            updateCheckMessage = "Не удалось проверить обновления. Проверьте интернет."
                        }
                    }
                },
                onLogout = {
                    authManager.logout()
                    stage = RootStage.AUTH
                }
            )
        }
    }
}

@Composable
private fun MainTabsScaffold(
    authManager: AuthManager,
    profileVm: ProfileViewModel,
    workoutVm: WorkoutViewModel,
    nutritionVm: NutritionViewModel,
    appVersionText: String,
    isCheckingUpdate: Boolean,
    updateCheckMessage: String?,
    onCheckForUpdate: () -> Unit,
    onLogout: () -> Unit
) {
    var selectedTab by remember { mutableStateOf(AppTab.HOME) }

    BackHandler(enabled = selectedTab != AppTab.HOME) {
        selectedTab = AppTab.HOME
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                AppTab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab },
                        icon = { Icon(tab.icon, contentDescription = tab.title) },
                        label = {
                            Text(
                                text = tab.title,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (selectedTab) {
                AppTab.HOME -> HomeScreen(
                    profileViewModel = profileVm,
                    workoutViewModel = workoutVm,
                    nutritionViewModel = nutritionVm,
                    onOpenWorkout = { selectedTab = AppTab.WORKOUT },
                    onOpenNutrition = { selectedTab = AppTab.NUTRITION },
                    onOpenStats = { selectedTab = AppTab.STATS }
                )

                AppTab.WORKOUT -> WorkoutScreen(workoutVm)

                AppTab.NUTRITION -> NutritionScreen(nutritionVm, profileVm)

                AppTab.STATS -> StatsScreen(workoutVm, profileVm, nutritionVm)

                AppTab.PROFILE -> ProfileScreen(
                    viewModel = profileVm,
                    userLogin = authManager.getSavedLogin().ifBlank { authManager.getSavedEmail() },
                    isGuest = authManager.isGuest(),
                    onLogout = onLogout,
                    appVersionText = appVersionText,
                    isCheckingUpdate = isCheckingUpdate,
                    updateCheckMessage = updateCheckMessage,
                    onCheckForUpdate = onCheckForUpdate
                )
            }
        }
    }
}

@Composable
private fun UpdateAvailableDialog(
    info: RemoteVersionInfo,
    downloadState: DownloadProgress?,
    downloadedApk: File?,
    error: String?,
    canInstall: Boolean,
    onDismiss: () -> Unit,
    onDownload: () -> Unit,
    onInstall: () -> Unit
) {
    val isDownloading = downloadState != null
    val isReady = downloadedApk != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Вышла новая версия ${info.versionName}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (info.changelog.isNotBlank()) {
                    Text(info.changelog, style = MaterialTheme.typography.bodyMedium)
                }

                if (isDownloading) {
                    val state = downloadState!!
                    if (state.progress >= 0f) {
                        LinearProgressIndicator(
                            progress = { state.progress },
                            modifier = Modifier.fillMaxWidth()
                        )
                        val percent = (state.progress * 100).toInt()
                        val sizeText = if (state.totalMb > 0f) {
                            " (%.1f / %.1f МБ)".format(state.downloadedMb, state.totalMb)
                        } else ""
                        Text(
                            text = "Скачивание: $percent%$sizeText",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(
                            text = "Скачивание: %.1f МБ...".format(state.downloadedMb),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                if (isReady) {
                    Text(
                        text = if (canInstall) {
                            "Файл обновления загружен. Нажмите «Установить обновление», затем подтвердите «Обновить» в окне Android."
                        } else {
                            "Файл загружен. Сначала разрешите установку обновлений для SmartFit в настройках телефона."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                error?.let {
                    Text(
                        text = "Ошибка: $it",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            when {
                isReady -> Button(onClick = onInstall) {
                    Text(if (canInstall) "Установить обновление" else "Разрешить установку")
                }
                isDownloading -> Button(onClick = {}, enabled = false) {
                    Text("Загрузка...")
                }
                else -> Button(onClick = onDownload) {
                    Text("Скачать")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isDownloading) {
                Text("Отмена")
            }
        }
    )
}