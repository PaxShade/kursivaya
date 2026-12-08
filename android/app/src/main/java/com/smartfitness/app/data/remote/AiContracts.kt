package com.smartfitness.app.data.remote

import com.smartfitness.app.data.local.DietType
import com.smartfitness.app.data.model.CompletionStatus
import com.smartfitness.app.data.model.MealItem
import com.smartfitness.app.data.model.NutritionPlan
import com.smartfitness.app.data.model.UserProfile

data class AiExerciseCandidate(
    val id: Int,
    val title: String,
    val muscleGroup: String,
    val equipment: String,
    val defaultSets: Int,
    val defaultReps: Int,
    val defaultWeightKg: Float,
    val lastActualWeightKg: Float? = null,
    val lastStatus: CompletionStatus? = null
)

data class AiSessionSummary(
    val date: String,
    val state: String,
    val fatigue: Int,
    val totalTonnage: Float,
    val max1Rm: Float,
    val completedCount: Int,
    val partialCount: Int,
    val skippedCount: Int,
    val skipReasons: List<String>
)

data class AiWorkoutContext(
    val profile: UserProfile,
    val perceivedFatigue: Int,
    val locationName: String,
    val availableEquipment: List<String>,
    val targetMuscleFilter: String?,
    val stepsToday: Int,
    val stepGoal: Int,
    val waterMlToday: Int,
    val waterGoalMl: Int,
    val caloriesToday: Int,
    val targetCaloriesToday: Int,
    val hasStrengthPlateau: Boolean,
    val recentSessions: List<AiSessionSummary>,
    val safeCandidates: List<AiExerciseCandidate>
)

data class AiPlannedExercise(
    val exerciseId: Int,
    val sets: Int,
    val reps: Int,
    val weightKg: Float
)

data class AiLoadRecommendation(
    val loadFactor: Float,
    val advice: String,
    val fromAi: Boolean,
    val selectedExercises: List<AiPlannedExercise> = emptyList()
)

data class AiNutritionContext(
    val profile: UserProfile,
    val targetPlan: NutritionPlan,
    val dietType: DietType,
    val allergensText: String,
    val preferencesText: String,
    val stepsToday: Int,
    val stepsBurnedKcal: Int,
    val waterMlToday: Int,
    val waterGoalMl: Int,
    val workoutTodaySummary: String
)

data class AiMealPlanResult(
    val meals: List<MealItem>,
    val advice: String,
    val fromAi: Boolean,
    val adjustedCalories: Int? = null
)

interface IAiAdvisorService {
    suspend fun requestLoadFactor(context: AiWorkoutContext): AiLoadRecommendation
    suspend fun generateDailyMealPlan(context: AiNutritionContext): AiMealPlanResult
    suspend fun requestOverLimitAdvice(
        profile: UserProfile,
        consumedKcal: Int,
        targetKcal: Int,
        stepsToday: Int = 0,
        hadWorkoutToday: Boolean = false
    ): String
}