package com.smartfitness.app.domain.service

import com.smartfitness.app.data.local.FitnessDao
import com.smartfitness.app.data.model.*
import com.smartfitness.app.data.remote.IAiAdvisorService
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate
import kotlin.math.roundToInt
import com.smartfitness.app.data.local.NutritionPrefsManager
import com.smartfitness.app.data.local.StepsManager
import com.smartfitness.app.data.remote.*
data class WorkoutGenerationResult(
    val sessionId: Long,
    val notice: String
)

interface IWorkoutService {
    fun observeLatestSession(): Flow<WorkoutSessionWithItems?>
    fun observeCompletedSessions(): Flow<List<WorkoutSessionWithItems>>
    fun observeAllExercises(): Flow<List<Exercise>>
    suspend fun generateAdaptedPlan(
        perceivedFatigue: Int,
        targetMuscleFilter: String? = null,
        locationEquipment: List<String>? = null,
        locationName: String? = null
    ): Result<WorkoutGenerationResult>
    suspend fun submitExerciseStatus(
        item: WorkoutItem,
        status: CompletionStatus,
        actualSets: Int,
        actualReps: Int,
        actualWeightKg: Float,
        skipReason: String = ""
    ): Result<WorkoutItem>
    suspend fun setSessionPaused(session: WorkoutSession, paused: Boolean)
    suspend fun finishSession(sessionWithItems: WorkoutSessionWithItems): WorkoutSession
    suspend fun replaceWorkoutItem(
        item: WorkoutItem,
        onlyBodyweight: Boolean,
        locationEquipment: List<String>? = null,
        existingExerciseIds: Set<Int> = emptySet(),
        sessionLoadFactor: Float = 1.0f,
        allowCrossMuscleFallback: Boolean = false
    ): Result<WorkoutItem>
    suspend fun adaptSessionForTravel(sessionWithItems: WorkoutSessionWithItems): Result<Int>
    fun observeAllSessions(): Flow<List<WorkoutSessionWithItems>>
    fun observeSessionForDate(dateIso: String): Flow<WorkoutSessionWithItems?>
    suspend fun rolloverPreviousDays(): Int
}

class WorkoutEngine(
    private val dao: FitnessDao,
    private val aiAdvisor: IAiAdvisorService,
    private val stepsManager: StepsManager,
    private val nutritionPrefsManager: NutritionPrefsManager
) : IWorkoutService {

    companion object {
        const val MIN_LOAD_FACTOR = 0.75f
        const val MAX_LOAD_FACTOR = 1.15f
    }

    override fun observeLatestSession(): Flow<WorkoutSessionWithItems?> = dao.observeLatestSession()

    override fun observeCompletedSessions(): Flow<List<WorkoutSessionWithItems>> =
        dao.observeCompletedSessions()

    override fun observeAllExercises(): Flow<List<Exercise>> = dao.observeAllExercises()

    override fun observeAllSessions(): Flow<List<WorkoutSessionWithItems>> = dao.observeAllSessions()

    private suspend fun ensureExtendedExercises() {
        val existingTitles = dao.getAllExercises().map { it.title }.toSet()
        val missing = com.smartfitness.app.data.local.fullExerciseCatalog()
            .filterNot { it.title in existingTitles }
        if (missing.isNotEmpty()) {
            dao.insertExercises(missing)
        }
    }

    override fun observeSessionForDate(dateIso: String): Flow<WorkoutSessionWithItems?> =
        dao.observeSessionForDate(dateIso)

    override suspend fun rolloverPreviousDays(): Int {
        val todayIso = LocalDate.now().toString()
        val pastSessions = dao.getUnfinishedPastSessions(todayIso)
        if (pastSessions.isEmpty()) return 0

        pastSessions.forEach { sessionWithItems ->
            val updatedItems = sessionWithItems.items.map { item ->
                if (item.status == null) {
                    val skipped = item.copy(
                        status = CompletionStatus.SKIPPED,
                        actualSets = 0,
                        actualReps = 0,
                        skipReason = "Пропущено (наступил новый день)",
                        estimatedOneRepMax = 0f
                    )
                    dao.updateWorkoutItem(skipped)
                    skipped
                } else {
                    item
                }
            }

            val hasDoneAny = updatedItems.any {
                it.status == CompletionStatus.COMPLETED || it.status == CompletionStatus.PARTIAL
            }
            val updatedWrapper = sessionWithItems.copy(items = updatedItems)
            val newState = if (hasDoneAny) SessionState.COMPLETED else SessionState.CANCELLED
            val newAdvice = if (hasDoneAny) {
                "${sessionWithItems.session.aiAdvice} (Автозавершено на новый день: невыполненные упражнения отмечены пропущенными.)".trim()
            } else {
                "Тренировка не завершена вовремя — сохранена в историю как пропущенная."
            }

            dao.updateSession(
                sessionWithItems.session.copy(
                    state = newState,
                    totalTonnage = if (hasDoneAny) updatedWrapper.calculateTotalTonnage() else 0f,
                    maxEstimated1RM = if (hasDoneAny) (updatedItems.maxOfOrNull { it.estimatedOneRepMax } ?: 0f) else 0f,
                    aiAdvice = newAdvice
                )
            )
        }
        return pastSessions.size
    }

    override suspend fun generateAdaptedPlan(
        perceivedFatigue: Int,
        targetMuscleFilter: String?,
        locationEquipment: List<String>?,
        locationName: String?
    ): Result<WorkoutGenerationResult> {
        val profile = dao.getProfile()
            ?: return Result.failure(IllegalStateException("Сначала заполните профиль пользователя."))

        ensureExtendedExercises()

        // Используем точный инвентарь выбранного зала/локации (с сохранением всех травм профиля)
        val effectiveProfile = if (locationEquipment != null) {
            profile.copy(availableEquipment = locationEquipment)
        } else {
            profile
        }

        val allExercises = dao.getAllExercises()
        val recentSessions = dao.getRecentSessions()

        var filtered = allExercises.filter { exercise ->
            exercise.isCompatibleWithUser(effectiveProfile) &&
                    (targetMuscleFilter.isNullOrBlank() ||
                            exercise.targetMuscleGroup.equals(targetMuscleFilter, ignoreCase = true))
        }

        var fallbackBodyweightUsed = false
        if (filtered.isEmpty()) {
            filtered = allExercises.filter { exercise ->
                exercise.requiredEquipment == "Без инвентаря" &&
                        exercise.contraindicationTags.none { tag ->
                            effectiveProfile.injuryTags.any { it.equals(tag, ignoreCase = true) }
                        }
            }
            fallbackBodyweightUsed = true
        }

        if (filtered.isEmpty()) {
            return Result.failure(
                IllegalStateException("Нет безопасных упражнений с учётом указанных травм.")
            )
        }

        val todayIso = LocalDate.now().toString()
        val stepsState = stepsManager.state.value
        val stepsToday = stepsState.getStepsForDate(todayIso)
        val nutPrefs = nutritionPrefsManager.state.value
        val waterToday = nutPrefs.getWaterForDate(todayIso)
        val waterGoal = nutPrefs.customWaterGoalMl
            ?: (((profile.weightKg * 35f) / 50f).roundToInt() * 50).coerceIn(1500, 4500)

        val todayPlan = dao.getAllNutritionPlansOnce().lastOrNull { it.plan.date == todayIso }
        val caloriesToday = todayPlan?.consumedCalories ?: 0
        val targetCaloriesToday = todayPlan?.plan?.targetCalories ?: 2000

        // Последние рабочие веса по упражнениям из истории
        val lastItemByExerciseId = recentSessions
            .flatMap { it.items }
            .groupBy { it.exerciseId }
            .mapValues { (_, list) -> list.firstOrNull { it.actualWeightKg > 0f } ?: list.first() }

        // Проверка силового плато (3 последние завершённые сессии без роста 1ПМ)
        val lastThreeCompleted = recentSessions.filter { it.session.state == SessionState.COMPLETED }.take(3)
        val hasPlateau = lastThreeCompleted.size == 3 &&
                lastThreeCompleted[0].session.maxEstimated1RM <= lastThreeCompleted[2].session.maxEstimated1RM

        val sessionSummaries = recentSessions.take(5).map { sw ->
            AiSessionSummary(
                date = sw.session.sessionDate,
                state = sw.session.state.name,
                fatigue = sw.session.perceivedFatigue,
                totalTonnage = sw.session.totalTonnage,
                max1Rm = sw.session.maxEstimated1RM,
                completedCount = sw.items.count { it.status == CompletionStatus.COMPLETED },
                partialCount = sw.items.count { it.status == CompletionStatus.PARTIAL },
                skippedCount = sw.items.count { it.status == CompletionStatus.SKIPPED },
                skipReasons = sw.items.mapNotNull { it.skipReason.takeIf(String::isNotBlank) }.distinct()
            )
        }

        val candidates = filtered.map { ex ->
            val prev = lastItemByExerciseId[ex.id]
            AiExerciseCandidate(
                id = ex.id,
                title = ex.title,
                muscleGroup = ex.targetMuscleGroup,
                equipment = ex.requiredEquipment,
                defaultSets = ex.defaultSets,
                defaultReps = ex.defaultReps,
                defaultWeightKg = ex.defaultWeightKg,
                lastActualWeightKg = prev?.actualWeightKg?.takeIf { it > 0f },
                lastStatus = prev?.status
            )
        }

        val aiContext = AiWorkoutContext(
            profile = profile,
            perceivedFatigue = perceivedFatigue.coerceIn(1, 10),
            locationName = locationName?.takeIf { it.isNotBlank() } ?: "По умолчанию",
            availableEquipment = locationEquipment ?: profile.availableEquipment,
            targetMuscleFilter = targetMuscleFilter,
            stepsToday = stepsToday,
            stepGoal = stepsState.stepGoal,
            waterMlToday = waterToday,
            waterGoalMl = waterGoal,
            caloriesToday = caloriesToday,
            targetCaloriesToday = targetCaloriesToday,
            hasStrengthPlateau = hasPlateau,
            recentSessions = sessionSummaries,
            safeCandidates = candidates
        )

        val aiRec = aiAdvisor.requestLoadFactor(aiContext)
        val factor = aiRec.loadFactor.coerceIn(MIN_LOAD_FACTOR, MAX_LOAD_FACTOR)

        val maxSetsLimit = if (profile.athleteLevel == AthleteLevel.BEGINNER) {
            BeginnerAthlete(profile).maxAllowedSets
        } else {
            5
        }

        val session = WorkoutSession(
            sessionDate = todayIso,
            perceivedFatigue = perceivedFatigue.coerceIn(1, 10),
            aiLoadFactor = factor,
            aiAdvice = aiRec.advice,
            state = SessionState.ACTIVE
        )
        val sessionId = dao.insertSession(session)

        val filteredById = filtered.associateBy { it.id }
        val items = if (aiRec.fromAi && aiRec.selectedExercises.isNotEmpty()) {
            aiRec.selectedExercises.mapNotNull { planned ->
                val ex = filteredById[planned.exerciseId] ?: return@mapNotNull null
                val safeWeight = if (ex.defaultWeightKg == 0f) {
                    0f
                } else {
                    ((planned.weightKg / 2.5f).roundToInt() * 2.5f).coerceAtLeast(2.5f)
                }
                val safeSets = planned.sets.coerceIn(1, maxSetsLimit)
                val safeReps = planned.reps.coerceIn(4, 60)
                WorkoutItem(
                    sessionId = sessionId.toInt(),
                    exerciseId = ex.id,
                    exerciseTitle = ex.title,
                    plannedSets = safeSets,
                    plannedReps = safeReps,
                    plannedWeightKg = safeWeight,
                    actualSets = safeSets,
                    actualReps = safeReps,
                    actualWeightKg = safeWeight
                )
            }
        } else {
            filtered.take(5).map { ex ->
                val baseWeight = lastItemByExerciseId[ex.id]?.actualWeightKg?.takeIf { it > 0f } ?: ex.defaultWeightKg
                val adjustedWeight = if (baseWeight > 0f) {
                    ((baseWeight * factor) / 2.5f).roundToInt() * 2.5f
                } else 0f
                val adjustedSets = ex.defaultSets.coerceAtMost(maxSetsLimit)
                val adjustedReps = if (baseWeight == 0f) {
                    (ex.defaultReps * factor).roundToInt().coerceAtLeast(5)
                } else ex.defaultReps
                WorkoutItem(
                    sessionId = sessionId.toInt(),
                    exerciseId = ex.id,
                    exerciseTitle = ex.title,
                    plannedSets = adjustedSets,
                    plannedReps = adjustedReps,
                    plannedWeightKg = adjustedWeight,
                    actualSets = adjustedSets,
                    actualReps = adjustedReps,
                    actualWeightKg = adjustedWeight
                )
            }
        }
        dao.insertWorkoutItems(items)

        val notice = buildString {
            if (locationName != null) append("План собран для «$locationName». ")
            if (fallbackBodyweightUsed) {
                append("По инвентарю зала совпадений мало — добавлены базовые упражнения со своим весом. ")
            }
            append(aiRec.advice)
        }
        return Result.success(WorkoutGenerationResult(sessionId = sessionId, notice = notice))
    }

    override suspend fun submitExerciseStatus(
        item: WorkoutItem,
        status: CompletionStatus,
        actualSets: Int,
        actualReps: Int,
        actualWeightKg: Float,
        skipReason: String
    ): Result<WorkoutItem> {
        // Диаграмма состояний WorkoutItem + UC6: для PARTIAL / SKIPPED причина обязательна
        if ((status == CompletionStatus.PARTIAL || status == CompletionStatus.SKIPPED) &&
            skipReason.isBlank()
        ) {
            return Result.failure(
                IllegalArgumentException("Укажите причину пропуска или недовыполнения.")
            )
        }

        // Взаимно исключающие сторожевые условия из диаграммы состояний
        val normalizedReps = when (status) {
            CompletionStatus.SKIPPED -> 0
            CompletionStatus.PARTIAL -> actualReps.coerceAtLeast(1)
            CompletionStatus.COMPLETED -> actualReps.coerceAtLeast(1)
        }
        val normalizedSets = if (status == CompletionStatus.SKIPPED) 0 else actualSets.coerceAtLeast(1)
        val normalizedWeight = actualWeightKg.coerceAtLeast(0f)

        val updated = item.copy(
            status = status,
            actualSets = normalizedSets,
            actualReps = normalizedReps,
            actualWeightKg = normalizedWeight,
            skipReason = if (status == CompletionStatus.COMPLETED) "" else skipReason.trim()
        )
        val with1RM = updated.copy(
            estimatedOneRepMax = if (status == CompletionStatus.SKIPPED) 0f else updated.calculateEpleyOneRepMax()
        )

        dao.updateWorkoutItem(with1RM)
        return Result.success(with1RM)
    }

    override suspend fun setSessionPaused(session: WorkoutSession, paused: Boolean) {
        val nextState = if (paused) SessionState.PAUSED else SessionState.ACTIVE
        dao.updateSession(session.copy(state = nextState))
    }

    override suspend fun replaceWorkoutItem(
        item: WorkoutItem,
        onlyBodyweight: Boolean,
        locationEquipment: List<String>?,
        existingExerciseIds: Set<Int>,
        sessionLoadFactor: Float,
        allowCrossMuscleFallback: Boolean
    ): Result<WorkoutItem> {
        val profile = dao.getProfile()
            ?: return Result.failure(IllegalStateException("Профиль не найден."))
        ensureExtendedExercises()

        val effectiveEquipment = if (onlyBodyweight) {
            listOf("Без инвентаря")
        } else {
            locationEquipment ?: profile.availableEquipment
        }
        val effectiveProfile = profile.copy(availableEquipment = effectiveEquipment)

        val allExercises = dao.getAllExercises()
        val currentEx = allExercises.firstOrNull { it.id == item.exerciseId }

        // Строгая фильтрация по инвентарю текущего зала и травмам
        val compatible = allExercises.filter { ex ->
            ex.id != item.exerciseId && ex.isCompatibleWithUser(effectiveProfile)
        }

        // Фильтрация по той же группе мышц
        val sameMuscle = if (currentEx != null) {
            compatible.filter {
                it.targetMuscleGroup.equals(currentEx.targetMuscleGroup, ignoreCase = true)
            }
        } else {
            compatible
        }

        // Сначала ищем упражнения этой же группы, которых ещё нет в тренировке (циклично по id)
        val unusedSameMuscle = sameMuscle.filter { it.id !in existingExerciseIds }
        val replacement = unusedSameMuscle.firstOrNull { it.id > item.exerciseId }
            ?: unusedSameMuscle.firstOrNull()
            ?: if (allowCrossMuscleFallback) {
                compatible.firstOrNull { it.id !in existingExerciseIds } ?: compatible.firstOrNull()
            } else {
                null
            }
            ?: return Result.failure(
                IllegalStateException(
                    "Нет других подходящих упражнений на группу «${currentEx?.targetMuscleGroup ?: "текущую"}» для выбранного инвентаря и ограничений."
                )
            )

        val maxSetsLimit = if (profile.athleteLevel == AthleteLevel.BEGINNER) {
            BeginnerAthlete(profile).maxAllowedSets
        } else {
            5
        }
        val factor = sessionLoadFactor.coerceIn(MIN_LOAD_FACTOR, MAX_LOAD_FACTOR)
        val adjustedWeight = if (replacement.defaultWeightKg > 0f && !onlyBodyweight) {
            ((replacement.defaultWeightKg * factor) / 2.5f).roundToInt() * 2.5f
        } else {
            0f
        }
        val adjustedSets = replacement.defaultSets.coerceAtMost(maxSetsLimit)
        val adjustedReps = if (adjustedWeight == 0f) {
            (replacement.defaultReps * factor).roundToInt().coerceAtLeast(5)
        } else {
            replacement.defaultReps
        }

        val updated = item.copy(
            exerciseId = replacement.id,
            exerciseTitle = replacement.title,
            plannedSets = adjustedSets,
            plannedReps = adjustedReps,
            plannedWeightKg = adjustedWeight,
            actualSets = adjustedSets,
            actualReps = adjustedReps,
            actualWeightKg = adjustedWeight,
            status = null,
            skipReason = "",
            estimatedOneRepMax = 0f
        )
        dao.updateWorkoutItem(updated)
        return Result.success(updated)
    }

    override suspend fun adaptSessionForTravel(sessionWithItems: WorkoutSessionWithItems): Result<Int> {
        ensureExtendedExercises()
        val bodyweightIds = dao.getAllExercises()
            .filter { it.requiredEquipment == "Без инвентаря" }
            .map { it.id }
            .toSet()

        val usedIds = sessionWithItems.items.map { it.exerciseId }.toMutableSet()
        var replacedCount = 0

        sessionWithItems.items
            .filter { it.status == null && it.exerciseId !in bodyweightIds }
            .forEach { item ->
                val res = replaceWorkoutItem(
                    item = item,
                    onlyBodyweight = true,
                    locationEquipment = listOf("Без инвентаря"),
                    existingExerciseIds = usedIds,
                    sessionLoadFactor = sessionWithItems.session.aiLoadFactor,
                    allowCrossMuscleFallback = true
                )
                res.getOrNull()?.let { newItem ->
                    usedIds.remove(item.exerciseId)
                    usedIds.add(newItem.exerciseId)
                    replacedCount++
                }
            }
        return Result.success(replacedCount)
    }

    override suspend fun finishSession(sessionWithItems: WorkoutSessionWithItems): WorkoutSession {
        // Сторожевое условие из диаграммы состояний WorkoutSession: [выполнено >= 1 упражнения]
        val hasCompletedAny = sessionWithItems.items.any {
            it.status == CompletionStatus.COMPLETED || it.status == CompletionStatus.PARTIAL
        }

        val finalState = if (hasCompletedAny) SessionState.COMPLETED else SessionState.CANCELLED
        val tonnage = if (hasCompletedAny) sessionWithItems.calculateTotalTonnage() else 0f
        val max1RM = if (hasCompletedAny) {
            sessionWithItems.items.maxOfOrNull { it.estimatedOneRepMax } ?: 0f
        } else {
            0f
        }

        val finalized = sessionWithItems.session.copy(
            state = finalState,
            totalTonnage = tonnage,
            maxEstimated1RM = max1RM
        )
        dao.updateSession(finalized)
        return finalized
    }
}