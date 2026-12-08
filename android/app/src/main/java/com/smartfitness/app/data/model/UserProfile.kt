package com.smartfitness.app.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlin.math.pow
import kotlin.math.roundToInt

@Entity(tableName = "user_profiles")
data class UserProfile(
    @PrimaryKey(autoGenerate = true)
    override val id: Int = 1,
    override val createdAt: String = nowIso(),
    val userName: String,
    val gender: Gender = Gender.MALE,
    val age: Int,
    val weightKg: Float,
    val heightCm: Int,
    val goal: FitnessGoal = FitnessGoal.MAINTENANCE,
    val athleteLevel: AthleteLevel = AthleteLevel.BEGINNER,
    val availableEquipment: List<String> = emptyList(),
    val injuryTags: List<String> = emptyList(),
    val syncStatus: ProfileSyncStatus = ProfileSyncStatus.SAVED_LOCALLY,
    val ollamaServerIp: String = "192.168.1.100"
) : BaseEntity() {

    // Валидация анкеты (UC2)
    override fun validateEntity(): Boolean {
        return userName.isNotBlank() &&
                age in 12..100 &&
                weightKg in 25f..300f &&
                heightCm in 100..250
    }

    fun calculateBodyMassIndex(
        weight: Float = this.weightKg,
        height: Int = this.heightCm
    ): Float {
        if (height <= 0) return 0f
        val heightMeters = height / 100f
        return ((weight / heightMeters.pow(2)) * 10).roundToInt() / 10f
    }

    fun updateAnthropometry(newWeight: Float): UserProfile {
        return copy(
            weightKg = newWeight,
            syncStatus = ProfileSyncStatus.SAVED_LOCALLY
        )
    }
}

// Специализация: Новичок (безопасный режим)
class BeginnerAthlete(
    val profile: UserProfile,
    val safetyModeEnabled: Boolean = true,
    val maxAllowedSets: Int = 3
) {
    fun getRecommendedRestSeconds(intensity: Int): Int {
        return when {
            intensity >= 8 -> 120
            intensity >= 5 -> 90
            else -> 60
        }
    }
}

// Специализация: Опытный атлет (расширенная аналитика 1ПМ, UC12)
class ProAthlete(
    val profile: UserProfile,
    val trainingSplitType: String = "Push / Pull / Legs",
    val personalOneRepMax: Float = 0f
) {
    // Формула Эпли: 1ПМ = w * (1 + r / 30)
    fun calculateOneRepMaxEpley(weight: Float, reps: Int): Float {
        if (weight <= 0f || reps <= 0) return 0f
        if (reps == 1) return weight
        return ((weight * (1f + reps / 30f)) * 10).roundToInt() / 10f
    }
}