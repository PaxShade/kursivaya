package com.smartfitness.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.smartfitness.app.data.model.*
import kotlinx.coroutines.flow.Flow

@Dao
interface FitnessDao {

    // --- Профиль (ProfileManager) ---
    @Query("SELECT * FROM user_profiles LIMIT 1")
    fun observeProfile(): Flow<UserProfile?>

    @Query("SELECT * FROM user_profiles LIMIT 1")
    suspend fun getProfile(): UserProfile?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfile(profile: UserProfile)

    // --- Справочник упражнений (UC8) ---
    @Query("SELECT * FROM exercises ORDER BY targetMuscleGroup, title")
    fun observeAllExercises(): Flow<List<Exercise>>

    @Query("SELECT * FROM exercises")
    suspend fun getAllExercises(): List<Exercise>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertExercises(exercises: List<Exercise>)

    // --- Тренировочные сессии и подходы (UC4–UC6, UC11–UC12) ---
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: WorkoutSession): Long

    @Update
    suspend fun updateSession(session: WorkoutSession)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWorkoutItems(items: List<WorkoutItem>)

    @Update
    suspend fun updateWorkoutItem(item: WorkoutItem)

    @Transaction
    @Query("SELECT * FROM workout_sessions ORDER BY id DESC LIMIT 1")
    fun observeLatestSession(): Flow<WorkoutSessionWithItems?>

    @Transaction
    @Query("SELECT * FROM workout_sessions WHERE state = 'COMPLETED' ORDER BY id ASC")
    fun observeCompletedSessions(): Flow<List<WorkoutSessionWithItems>>

    @Transaction
    @Query("SELECT * FROM workout_sessions ORDER BY id DESC LIMIT 5")
    suspend fun getRecentSessions(): List<WorkoutSessionWithItems>

    // --- Питание и КБЖУ (UC9–UC10) ---
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNutritionPlan(plan: NutritionPlan): Long

    @Update
    suspend fun updateNutritionPlan(plan: NutritionPlan)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMealItems(items: List<MealItem>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMealItem(item: MealItem)

    @Update
    suspend fun updateMealItem(item: MealItem)

    @androidx.room.Delete
    suspend fun deleteMealItem(item: MealItem)

    @Transaction
    @Query("SELECT * FROM nutrition_plans ORDER BY id DESC LIMIT 1")
    fun observeLatestNutritionPlan(): Flow<NutritionPlanWithMeals?>

    @Transaction
    @Query("SELECT * FROM workout_sessions ORDER BY sessionDate DESC, id DESC")
    fun observeAllSessions(): Flow<List<WorkoutSessionWithItems>>

    @Transaction
    @Query("SELECT * FROM nutrition_plans ORDER BY date DESC, id DESC")
    fun observeAllNutritionPlans(): Flow<List<NutritionPlanWithMeals>>

    @Transaction
    @Query("SELECT * FROM workout_sessions WHERE sessionDate < :todayIso AND state IN ('PLANNED', 'ACTIVE', 'PAUSED')")
    suspend fun getUnfinishedPastSessions(todayIso: String): List<WorkoutSessionWithItems>

    @Transaction
    @Query("SELECT * FROM workout_sessions WHERE sessionDate = :todayIso ORDER BY id DESC LIMIT 1")
    fun observeSessionForDate(todayIso: String): Flow<WorkoutSessionWithItems?>

    @Transaction
    @Query("SELECT * FROM nutrition_plans WHERE date = :todayIso ORDER BY id DESC LIMIT 1")
    fun observeNutritionPlanForDate(todayIso: String): Flow<NutritionPlanWithMeals?>

    @Transaction
    @Query("SELECT * FROM nutrition_plans WHERE date < :todayIso")
    suspend fun getPastNutritionPlans(todayIso: String): List<NutritionPlanWithMeals>

    @Transaction
    @Query("SELECT * FROM workout_sessions ORDER BY id ASC")
    suspend fun getAllSessionsOnce(): List<WorkoutSessionWithItems>

    @Transaction
    @Query("SELECT * FROM nutrition_plans ORDER BY id ASC")
    suspend fun getAllNutritionPlansOnce(): List<NutritionPlanWithMeals>

    @Query("DELETE FROM workout_items")
    suspend fun clearWorkoutItems()

    @Query("DELETE FROM workout_sessions")
    suspend fun clearWorkoutSessions()

    @Query("DELETE FROM meal_items")
    suspend fun clearMealItems()

    @Query("DELETE FROM nutrition_plans")
    suspend fun clearNutritionPlans()

    @Query("DELETE FROM workout_items WHERE sessionId IN (SELECT id FROM workout_sessions WHERE sessionDate = :dateIso)")
    suspend fun deleteWorkoutItemsByDate(dateIso: String)

    @Query("DELETE FROM workout_sessions WHERE sessionDate = :dateIso")
    suspend fun deleteSessionsByDate(dateIso: String)

    @Query("DELETE FROM meal_items WHERE planId IN (SELECT id FROM nutrition_plans WHERE date = :dateIso)")
    suspend fun deleteMealItemsByDate(dateIso: String)

    @Query("DELETE FROM nutrition_plans WHERE date = :dateIso")
    suspend fun deleteNutritionPlansByDate(dateIso: String)
}