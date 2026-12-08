package com.smartfitness.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.smartfitness.app.AppContainer
import com.smartfitness.app.data.local.*
import com.smartfitness.app.data.model.*
import com.smartfitness.app.domain.service.MacroTargets
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import com.smartfitness.app.data.local.StepSensitivity
import com.smartfitness.app.data.local.StepTrackingMode

class ProfileViewModel(private val container: AppContainer) : ViewModel() {

    val profile: StateFlow<UserProfile?> = container.profileManager.observeProfile()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val adminSettings: StateFlow<AdminSettings> = container.adminSettingsManager.settings
    val nutritionPrefs: StateFlow<NutritionPreferences> = container.nutritionPrefsManager.state

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _isProfileLoaded = MutableStateFlow(false)
    val isProfileLoaded: StateFlow<Boolean> = _isProfileLoaded.asStateFlow()

    private val _isCheckingServer = MutableStateFlow(false)

    private val _isCheckingOllama = MutableStateFlow(false)
    val isCheckingOllama: StateFlow<Boolean> = _isCheckingOllama.asStateFlow()

    fun clearTodayData() {
        viewModelScope.launch {
            container.clearTodayData()
            _statusMessage.value = "Данные за сегодня очищены (тренировка, питание, вода и шаги)."
        }
    }

    fun saveFlaskSettings(useFlaskServer: Boolean, flaskBaseUrl: String) {
        container.adminSettingsManager.updateFlaskSettings(useFlaskServer, flaskBaseUrl)
        _statusMessage.value = if (useFlaskServer) {
            "Настройки Flask сохранены и включены ($flaskBaseUrl)."
        } else {
            "Сервер Flask выключен (настройки сохранены)."
        }
    }

    fun saveOllamaSettings(
        useOllamaServer: Boolean,
        ollamaHost: String,
        ollamaPort: Int,
        ollamaModel: String
    ) {
        container.adminSettingsManager.updateOllamaSettings(
            useOllamaServer = useOllamaServer,
            ollamaHost = ollamaHost,
            ollamaPort = ollamaPort,
            ollamaModel = ollamaModel
        )
        _statusMessage.value = if (useOllamaServer) {
            "Настройки Ollama сохранены и включены ($ollamaHost:$ollamaPort, $ollamaModel)."
        } else {
            "Нейросеть Ollama выключена — используется локальный алгоритм."
        }
    }

    fun testFlaskConnection(flaskBaseUrl: String) {
        viewModelScope.launch {
            _isCheckingServer.value = true
            val (_, msg) = container.cloudSync.checkUrlReachable(flaskBaseUrl)
            _isCheckingServer.value = false
            _statusMessage.value = msg
        }
    }

    fun testOllamaConnection(ollamaHost: String, ollamaPort: Int) {
        viewModelScope.launch {
            _isCheckingOllama.value = true
            val dynamicAi = container.aiAdvisor as? DynamicAiAdvisorService
            val (_, msg) = dynamicAi?.checkOllamaReachable(ollamaHost, ollamaPort)
                ?: (false to "Клиент Ollama не подключён.")
            _isCheckingOllama.value = false
            _statusMessage.value = msg
        }
    }
    val isCheckingServer: StateFlow<Boolean> = _isCheckingServer.asStateFlow()

    val userKey: String get() = container.userKey

    init {
        viewModelScope.launch {
            container.profileManager.observeProfile().collect {
                _isProfileLoaded.value = true
            }
        }
    }

    fun saveProfile(
        userName: String,
        gender: Gender,
        age: Int,
        weightKg: Float,
        heightCm: Int,
        goal: FitnessGoal,
        athleteLevel: AthleteLevel,
        equipment: List<String>? = null,
        injuries: List<String>,
        allergensText: String? = null,
        ollamaIp: String? = null,
        onSaved: () -> Unit = {}
    ) {
        viewModelScope.launch {
            val current = profile.value
            val keptEquipment = equipment?.ifEmpty { listOf("Без инвентаря") }
                ?: current?.availableEquipment
                ?: listOf("Без инвентаря", "Гантели")

            val entity = UserProfile(
                id = 1,
                userName = userName.trim(),
                gender = gender,
                age = age,
                weightKg = weightKg,
                heightCm = heightCm,
                goal = goal,
                athleteLevel = athleteLevel,
                availableEquipment = keptEquipment,
                injuryTags = injuries.map { it.trim() }.filter { it.isNotBlank() },
                ollamaServerIp = ollamaIp?.trim()?.ifBlank { "192.168.1.100" }
                    ?: container.adminSettingsManager.settings.value.ollamaHost
            )
            if (allergensText != null) {
                container.nutritionPrefsManager.setAllergensText(allergensText)
            }
            val result = container.profileManager.saveAndSyncProfile(entity, syncWithServer = true)
            _statusMessage.value = result.message
            if (result.success) onSaved()
        }
    }

    fun verifyAdminPin(pin: String): Boolean = container.adminSettingsManager.verifyPin(pin)

    fun saveAdminServerSettings(
        useFlaskServer: Boolean,
        useOllamaServer: Boolean,
        ollamaHost: String,
        ollamaPort: Int,
        ollamaModel: String,
        flaskBaseUrl: String
    ) {
        container.adminSettingsManager.updateServerSettings(
            useFlaskServer = useFlaskServer,
            useOllamaServer = useOllamaServer,
            ollamaHost = ollamaHost,
            ollamaPort = ollamaPort,
            ollamaModel = ollamaModel,
            flaskBaseUrl = flaskBaseUrl
        )
        _statusMessage.value = "Настройки сохранены: Flask — ${if (useFlaskServer) "вкл ($flaskBaseUrl)" else "выкл"}, " +
                "Ollama — ${if (useOllamaServer) "вкл ($ollamaHost:$ollamaPort)" else "офлайн-заглушка"}."
    }

    fun checkServerForPhotoUpload(onAllowed: () -> Unit) {
        viewModelScope.launch {
            _isCheckingServer.value = true
            val reachable = container.cloudSync.checkServerReachable()
            _isCheckingServer.value = false
            if (reachable) {
                onAllowed()
            } else {
                _statusMessage.value = "Загрузка фото недоступна: сервер не подключён или не отвечает. " +
                        "Подключите сервер в панели администратора."
            }
        }
    }

    fun saveAvatarUri(uri: String?) {
        container.adminSettingsManager.saveAvatarFor(container.userKey, uri)
        if (uri == null) {
            _statusMessage.value = "Фото профиля удалено."
            return
        }
        viewModelScope.launch {
            val uploadRes = container.profileManager.uploadAvatar(java.io.File(uri))
            _statusMessage.value = uploadRes.fold(
                onSuccess = { "Фото профиля обновлено и загружено на сервер Flask." },
                onFailure = { "Фото сохранено локально (на сервер не отправлено: ${it.message})." }
            )
        }
    }

    fun testServerConnection() {
        viewModelScope.launch {
            _isCheckingServer.value = true
            val reachable = container.cloudSync.checkServerReachable()
            _isCheckingServer.value = false
            _statusMessage.value = if (reachable) {
                "Сервер резервного копирования доступен и отвечает (HTTP 200)."
            } else {
                "Сервер недоступен (либо включены офлайн-заглушки)."
            }
        }
    }

    fun retrySync() {
        viewModelScope.launch {
            val result = container.profileManager.syncPendingData()
            _statusMessage.value = result.message
        }
    }

    fun restoreBackup() {
        viewModelScope.launch {
            val result = container.profileManager.restoreFromServer()
            _statusMessage.value = result.fold(
                onSuccess = { "Данные аккаунта «${it.userName}» восстановлены с сервера Flask." },
                onFailure = { it.message ?: "Не удалось восстановить резервную копию." }
            )
        }
    }

    fun seedDemoData() {
        viewModelScope.launch {
            val added = container.seedDemoHistory()
            _statusMessage.value = if (added > 0) {
                "Загружено демо-тренировок: $added (плюс история воды за 7 дней)."
            } else {
                "Демо-история уже присутствует в базе."
            }
        }
    }

    fun clearMessage() {
        _statusMessage.value = null
    }

    fun seedTestProfileIfEmpty(onReady: () -> Unit) {
        viewModelScope.launch {
            val testProfile = UserProfile(
                id = 1,
                userName = "Алексей (Тест)",
                gender = Gender.MALE,
                age = 23,
                weightKg = 78f,
                heightCm = 180,
                goal = FitnessGoal.MAINTENANCE,
                athleteLevel = AthleteLevel.PRO,
                availableEquipment = listOf("Без инвентаря", "Гантели", "Штанга", "Турник", "Тренажёры"),
                injuryTags = emptyList(),
                ollamaServerIp = "192.168.1.100"
            )
            container.profileManager.saveAndSyncProfile(testProfile, syncWithServer = false)
            onReady()
        }
    }
}

class WorkoutViewModel(private val container: AppContainer) : ViewModel() {

    @OptIn(ExperimentalCoroutinesApi::class)
    val latestSession: StateFlow<WorkoutSessionWithItems?> =
        container.currentDateIso
            .flatMapLatest { today -> container.workoutEngine.observeSessionForDate(today) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val allSessions: StateFlow<List<WorkoutSessionWithItems>> =
        container.workoutEngine.observeAllSessions()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val completedSessions: StateFlow<List<WorkoutSessionWithItems>> =
        container.workoutEngine.observeCompletedSessions()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allExercises: StateFlow<List<Exercise>> =
        container.workoutEngine.observeAllExercises()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val locations: StateFlow<List<TrainingLocation>> = container.gymScheduleManager.locations
    val dailySchedule: StateFlow<DailyWorkoutSchedule> = container.gymScheduleManager.schedule
    val travelPauseState: StateFlow<TravelPauseState> = container.gymScheduleManager.travelPause

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    val stepsState: StateFlow<StepsState> = container.stepsManager.state
    val hasStepSensor: Boolean get() = container.stepsManager.hasHardwareSensor

    val hasAccelerometer: Boolean get() = container.stepsManager.hasAccelerometer

    private val _stepSyncStatus = MutableStateFlow<String?>(null)
    val stepSyncStatus: StateFlow<String?> = _stepSyncStatus.asStateFlow()

    fun isUsingAccelerometerMode(): Boolean = container.stepsManager.isUsingAccelerometerMode()

    fun syncStepsNow() {
        viewModelScope.launch {
            val (_, msg) = container.stepsManager.syncHardwareStepsNow()
            _stepSyncStatus.value = msg
        }
    }

    fun clearStepSyncStatus() {
        _stepSyncStatus.value = null
    }

    fun setStepTrackingMode(mode: StepTrackingMode) {
        container.stepsManager.setTrackingMode(mode)
    }

    fun setStepSyncInterval(minutes: Int) {
        container.stepsManager.setSyncIntervalMinutes(minutes)
    }

    fun setFallbackStepService(enabled: Boolean) {
        container.stepsManager.setFallbackServiceEnabled(enabled)
    }

    fun setStepSensitivity(sensitivity: StepSensitivity) {
        container.stepsManager.setSensitivity(sensitivity)
    }

    fun hasStepPermission(): Boolean = container.stepsManager.hasActivityPermission()

    fun startStepTracking() = container.stepsManager.startListening()

    fun addManualSteps(delta: Int, dateIso: String = LocalDate.now().toString()) {
        container.stepsManager.addManualSteps(delta, dateIso)
    }

    fun setStepGoal(goal: Int) {
        container.stepsManager.setStepGoal(goal)
    }

    fun enableTravelMode(days: Int, reason: String, currentSession: WorkoutSessionWithItems?) {
        container.gymScheduleManager.setTravelMode(days, reason)
        viewModelScope.launch {
            val replaced = if (currentSession != null && currentSession.session.state == SessionState.ACTIVE) {
                container.workoutEngine.adaptSessionForTravel(currentSession).getOrDefault(0)
            } else 0
            _message.value = "Режим отъезда включён на $days дн. " +
                    if (replaced > 0) "Заменено упражнений на без инвентаря: $replaced."
                    else "Новые планы будут собираться без инвентаря."
        }
    }

    fun enablePauseMode(days: Int, reason: String) {
        container.gymScheduleManager.setPauseMode(days, reason)
        _message.value = "Тренировки поставлены на паузу на $days дн."
    }

    fun resumeNormalMode() {
        container.gymScheduleManager.resumeNormalMode()
        _message.value = "Обычный режим тренировок восстановлен."
    }

    fun replaceExercise(item: WorkoutItem, onlyBodyweight: Boolean) {
        viewModelScope.launch {
            val selectedLoc = container.gymScheduleManager.getSelectedLocation()
            val currentSession = latestSession.value
            val existingIds = currentSession?.items?.map { it.exerciseId }?.toSet() ?: emptySet()
            val loadFactor = currentSession?.session?.aiLoadFactor ?: 1.0f

            val res = container.workoutEngine.replaceWorkoutItem(
                item = item,
                onlyBodyweight = onlyBodyweight,
                locationEquipment = selectedLoc.equipment,
                existingExerciseIds = existingIds,
                sessionLoadFactor = loadFactor,
                allowCrossMuscleFallback = false
            )
            _message.value = res.fold(
                onSuccess = { "Упражнение заменено на «${it.exerciseTitle}»." },
                onFailure = { it.message ?: "Не удалось подобрать замену." }
            )
        }
    }

    fun selectLocation(locationId: String) = container.gymScheduleManager.selectLocation(locationId)

    fun updateLocation(location: TrainingLocation) {
        container.gymScheduleManager.saveLocation(location)
        _message.value = "Инвентарь и тайминг для «${location.name}» обновлены."
    }

    fun addCustomLocation(
        name: String,
        type: LocationType,
        equipment: List<String>,
        homePrep: Int,
        commute: Int,
        gymChange: Int
    ) {
        val created = container.gymScheduleManager.createNewGym(
            name, type, equipment, homePrep, commute, gymChange
        )
        _message.value = "Добавлена локация «${created.name}» (${created.equipment.size} поз. инвентаря)."
    }

    fun setWorkoutTime(hour: Int, minute: Int) = container.gymScheduleManager.updateWorkoutTime(hour, minute)
    fun shiftWorkoutTime(deltaMinutes: Int) = container.gymScheduleManager.shiftWorkoutTime(deltaMinutes)
    fun setMuscleFocus(muscle: String) = container.gymScheduleManager.updateMuscleFocus(muscle)

    fun markAlarmScheduled(isSet: Boolean, msg: String) {
        container.gymScheduleManager.markAlarmSet(isSet)
        _message.value = msg
    }

    fun toggleBagItem(item: String) = container.gymScheduleManager.toggleBagItem(item)

    fun generatePlan(fatigue: Int, muscleGroup: String?) {
        viewModelScope.launch {
            val tp = container.gymScheduleManager.travelPause.value
            if (tp.isActiveToday() && tp.mode == TrainingMode.PAUSED) {
                _message.value = "Тренировки на паузе до ${tp.endDateIso}. Вернитесь в обычный режим, чтобы создать план."
                return@launch
            }

            _isLoading.value = true
            val isTravel = tp.isActiveToday() && tp.mode == TrainingMode.TRAVEL_REPLACE
            val selectedLoc = container.gymScheduleManager.getSelectedLocation()
            val effectiveEq = if (isTravel) listOf("Без инвентаря") else selectedLoc.equipment
            val effectiveName = if (isTravel) "В отъезде (без инвентаря)" else selectedLoc.name

            val result = container.workoutEngine.generateAdaptedPlan(
                perceivedFatigue = fatigue,
                targetMuscleFilter = muscleGroup,
                locationEquipment = effectiveEq,
                locationName = effectiveName
            )
            _isLoading.value = false
            _message.value = result.fold(
                onSuccess = { it.notice },
                onFailure = { it.message ?: "Ошибка генерации тренировки." }
            )
        }
    }

    fun submitItemStatus(
        item: WorkoutItem,
        status: CompletionStatus,
        actualSets: Int,
        actualReps: Int,
        actualWeightKg: Float,
        skipReason: String = ""
    ) {
        viewModelScope.launch {
            val result = container.workoutEngine.submitExerciseStatus(
                item, status, actualSets, actualReps, actualWeightKg, skipReason
            )
            result.onFailure { _message.value = it.message }
        }
    }

    fun togglePause(session: WorkoutSession) {
        viewModelScope.launch {
            container.workoutEngine.setSessionPaused(session, session.state == SessionState.ACTIVE)
        }
    }

    fun finishCurrentSession(sessionWithItems: WorkoutSessionWithItems) {
        viewModelScope.launch {
            val finalized = container.workoutEngine.finishSession(sessionWithItems)
            _message.value = if (finalized.state == SessionState.COMPLETED) {
                "Тренировка завершена! Тоннаж: ${finalized.totalTonnage.toInt()} кг, макс. 1ПМ: ${finalized.maxEstimated1RM} кг."
            } else {
                "Тренировка отменена (не выполнено ни одного упражнения)."
            }
        }
    }

    fun seedDemoHistory() {
        viewModelScope.launch {
            val count = container.seedDemoHistory()
            _message.value = if (count > 0) {
                "Добавлено $count тестовых тренировок и история воды за 7 дней."
            } else {
                "История тренировок уже заполнена."
            }
        }
    }

    fun clearMessage() {
        _message.value = null
    }
}

class NutritionViewModel(private val container: AppContainer) : ViewModel() {

    val preferences: StateFlow<NutritionPreferences> = container.nutritionPrefsManager.state

    @OptIn(ExperimentalCoroutinesApi::class)
    val latestPlan: StateFlow<NutritionPlanWithMeals?> =
        container.currentDateIso
            .flatMapLatest { today -> container.nutritionModule.observePlanForDate(today) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val allPlans: StateFlow<List<NutritionPlanWithMeals>> =
        container.nutritionModule.observeAllNutritionPlans()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    fun setDietType(diet: DietType) = container.nutritionPrefsManager.setDietType(diet)
    fun setAllergensText(text: String) = container.nutritionPrefsManager.setAllergensText(text)
    fun setPreferencesText(text: String) = container.nutritionPrefsManager.setPreferencesText(text)
    fun setCustomWaterGoal(goalMl: Int?) = container.nutritionPrefsManager.setCustomWaterGoal(goalMl)

    fun addWater(deltaMl: Int, dateIso: String = LocalDate.now().toString()) {
        container.nutritionPrefsManager.addWater(deltaMl, dateIso)
    }

    fun undoWaterLog(entry: WaterLogEntry) {
        container.nutritionPrefsManager.undoWaterLog(entry)
    }

    fun deleteMeal(meal: MealItem) {
        viewModelScope.launch { container.nutritionModule.deleteMeal(meal) }
    }

    fun previewTargets(profile: UserProfile): MacroTargets =
        container.nutritionModule.calculateMifflinTargets(profile)

    fun generatePlan(useAi: Boolean) {
        viewModelScope.launch {
            _isLoading.value = true
            val result = container.nutritionModule.generateDailyPlan(useAi = useAi)
            _isLoading.value = false
            _message.value = result.fold(
                onSuccess = { it },
                onFailure = { it.message ?: "Ошибка расчёта рациона." }
            )
        }
    }

    fun toggleMeal(planWithMeals: NutritionPlanWithMeals, meal: MealItem) {
        viewModelScope.launch {
            val overLimitAdvice = container.nutritionModule.toggleMealConsumed(planWithMeals, meal)
            if (overLimitAdvice != null) _message.value = overLimitAdvice
        }
    }

    fun addCustomMeal(
        planWithMeals: NutritionPlanWithMeals,
        mealType: String,
        title: String,
        grams: Int,
        calories: Int,
        protein: Int,
        fat: Int,
        carbs: Int
    ) {
        viewModelScope.launch {
            val overLimitAdvice = container.nutritionModule.addCustomMeal(
                planWithMeals, mealType, title, grams, calories, protein, fat, carbs
            )
            _message.value = overLimitAdvice ?: "Блюдо «$title» добавлено в дневник."
        }
    }

    fun clearMessage() {
        _message.value = null
    }
}

class FitnessViewModelFactory(private val container: AppContainer) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
        modelClass.isAssignableFrom(ProfileViewModel::class.java) -> ProfileViewModel(container) as T
        modelClass.isAssignableFrom(WorkoutViewModel::class.java) -> WorkoutViewModel(container) as T
        modelClass.isAssignableFrom(NutritionViewModel::class.java) -> NutritionViewModel(container) as T
        else -> throw IllegalArgumentException("Неизвестный ViewModel: ${modelClass.name}")
    }
}