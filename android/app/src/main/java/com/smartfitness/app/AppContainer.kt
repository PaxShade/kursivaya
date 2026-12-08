package com.smartfitness.app

import android.content.Context
import com.smartfitness.app.data.local.*
import com.smartfitness.app.data.model.*
import com.smartfitness.app.data.remote.*
import com.smartfitness.app.domain.service.NutritionModule
import com.smartfitness.app.domain.service.ProfileManager
import com.smartfitness.app.domain.service.WorkoutEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate

class AppContainer(
    context: Context,
    val userKey: String,
    val authManager: AuthManager = AuthManager(context),
    val adminSettingsManager: AdminSettingsManager = AdminSettingsManager(context)
) {

    private val database = FitnessDatabase.getInstance(context, userKey)
    private val dao = database.fitnessDao()

    val gymScheduleManager = GymScheduleManager(context, userKey)
    val nutritionPrefsManager = NutritionPrefsManager(context, userKey)
    val stepsManager = StepsManager(context, userKey)

    private val stubAi = StubAiAdvisorService()
    private val realOllama = OllamaNetworkClient()
    private val stubCloud = StubCloudBackupService()
    private val realCloud = CloudSyncService(context = context)

    val aiAdvisor: IAiAdvisorService = DynamicAiAdvisorService(adminSettingsManager, stubAi, realOllama)
    val cloudSync = DynamicCloudBackupService(adminSettingsManager, stubCloud, realCloud)

    val profileManager = ProfileManager(
        userKey = userKey,
        dao = dao,
        cloudBackup = cloudSync,
        nutritionPrefsManager = nutritionPrefsManager,
        stepsManager = stepsManager,
        gymScheduleManager = gymScheduleManager,
        adminSettingsManager = adminSettingsManager,
        filesDir = context.filesDir
    )
    val workoutEngine = WorkoutEngine(
        dao = dao,
        aiAdvisor = aiAdvisor,
        stepsManager = stepsManager,
        nutritionPrefsManager = nutritionPrefsManager
    )
    val nutritionModule = NutritionModule(
        dao = dao,
        aiAdvisor = aiAdvisor,
        prefsManager = nutritionPrefsManager,
        stepsManager = stepsManager
    )

    suspend fun clearTodayData() {
        val today = LocalDate.now().toString()
        dao.deleteWorkoutItemsByDate(today)
        dao.deleteSessionsByDate(today)
        dao.deleteMealItemsByDate(today)
        dao.deleteNutritionPlansByDate(today)
        nutritionPrefsManager.clearDataForDate(today)
        stepsManager.clearStepsForDate(today)
    }

    private val _currentDateIso = MutableStateFlow(LocalDate.now().toString())
    val currentDateIso: StateFlow<String> = _currentDateIso.asStateFlow()

    /**
     * Вызывается при открытии приложения и возврате из фона:
     * переводит незавершённые прошлые тренировки/блюда в историю и сбрасывает новый день.
     */
    suspend fun checkAndRolloverNewDay() {
        val today = LocalDate.now().toString()
        if (_currentDateIso.value != today) {
            _currentDateIso.value = today
        }
        workoutEngine.rolloverPreviousDays()
        nutritionModule.rolloverPreviousDays()
        gymScheduleManager.rolloverNewDayIfNeeded()
        stepsManager.checkNewDay()
        profileManager.syncPendingIfNeeded()
    }

    suspend fun seedDemoHistory(): Int {
        val existing = dao.getRecentSessions()
        if (existing.count { it.session.state == SessionState.COMPLETED } >= 4) {
            return 0
        }

        val exercises = dao.getAllExercises().ifEmpty {
            dao.insertExercises(fullExerciseCatalog())
            dao.getAllExercises()
        }
        val bench = exercises.firstOrNull { it.title.contains("Жим", ignoreCase = true) } ?: exercises.firstOrNull()
        val squat = exercises.firstOrNull { it.title.contains("Присед", ignoreCase = true) } ?: exercises.getOrNull(1) ?: bench
        val row = exercises.firstOrNull { it.title.contains("Тяга", ignoreCase = true) } ?: exercises.getOrNull(2) ?: bench
        if (bench == null) return 0

        val today = LocalDate.now()
        val demoDays = listOf(10L to 55f, 8L to 57.5f, 6L to 60f, 3L to 62.5f, 1L to 65f)

        demoDays.forEachIndexed { idx, (daysAgo, weight) ->
            val dateStr = today.minusDays(daysAgo).toString()
            val estimated1RM = ((weight * (1f + 8f / 30f)) * 10).toInt() / 10f
            val totalTonnage = (weight * 8 * 4) + ((weight + 10f) * 8 * 3) + (35f * 10 * 3)

            val sessionId = dao.insertSession(
                WorkoutSession(
                    sessionDate = dateStr,
                    perceivedFatigue = 4 + (idx % 3),
                    aiLoadFactor = if (idx == 2) 1.05f else 1.0f,
                    aiAdvice = "Демо-сессия #${idx + 1}: плановая прогрессия весов.",
                    state = SessionState.COMPLETED,
                    totalTonnage = totalTonnage,
                    maxEstimated1RM = estimated1RM
                )
            ).toInt()

            val items = buildList {
                add(
                    WorkoutItem(
                        sessionId = sessionId, exerciseId = bench.id, exerciseTitle = bench.title,
                        plannedSets = 4, plannedReps = 8, plannedWeightKg = weight,
                        actualSets = 4, actualReps = 8, actualWeightKg = weight,
                        status = CompletionStatus.COMPLETED, estimatedOneRepMax = estimated1RM
                    )
                )
                if (squat != null && squat.id != bench.id) {
                    add(
                        WorkoutItem(
                            sessionId = sessionId, exerciseId = squat.id, exerciseTitle = squat.title,
                            plannedSets = 3, plannedReps = 8, plannedWeightKg = weight + 10f,
                            actualSets = 3, actualReps = 8, actualWeightKg = weight + 10f,
                            status = if (idx == 1) CompletionStatus.PARTIAL else CompletionStatus.COMPLETED,
                            skipReason = if (idx == 1) "Усталость" else "",
                            estimatedOneRepMax = (((weight + 10f) * (1f + 8f / 30f)) * 10).toInt() / 10f
                        )
                    )
                }
                if (row != null && row.id != bench.id) {
                    add(
                        WorkoutItem(
                            sessionId = sessionId, exerciseId = row.id, exerciseTitle = row.title,
                            plannedSets = 3, plannedReps = 10, plannedWeightKg = 35f,
                            actualSets = 3, actualReps = 10, actualWeightKg = 35f,
                            status = CompletionStatus.COMPLETED, estimatedOneRepMax = 46.7f
                        )
                    )
                }
            }
            dao.insertWorkoutItems(items)
        }

        val waterDemo = mapOf(
            today.minusDays(6).toString() to 2100,
            today.minusDays(5).toString() to 2450,
            today.minusDays(4).toString() to 1800,
            today.minusDays(3).toString() to 2750,
            today.minusDays(2).toString() to 2300,
            today.minusDays(1).toString() to 2600,
            today.toString() to 1250
        )
        nutritionPrefsManager.seedDemoWaterHistory(waterDemo)
        val stepsDemo = mapOf(
            today.minusDays(6).toString() to 6420,
            today.minusDays(5).toString() to 8950,
            today.minusDays(4).toString() to 5310,
            today.minusDays(3).toString() to 10240,
            today.minusDays(2).toString() to 7680,
            today.minusDays(1).toString() to 9120,
            today.toString() to 4350
        )
        stepsManager.seedDemoSteps(stepsDemo)
        return demoDays.size
    }
}