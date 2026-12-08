package com.smartfitness.app.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "exercises")
data class Exercise(
    @PrimaryKey(autoGenerate = true)
    override val id: Int = 0,
    override val createdAt: String = nowIso(),
    val title: String,
    val targetMuscleGroup: String,
    val requiredEquipment: String,              // Например: "Гантели", "Штанга", "Без инвентаря"
    val contraindicationTags: List<String>,     // Например: ["Поясница", "Колени"]
    val techniqueDescription: String,
    val defaultSets: Int = 3,
    val defaultReps: Int = 10,
    val defaultWeightKg: Float = 0f
) : BaseEntity() {

    override fun validateEntity(): Boolean = title.isNotBlank() && targetMuscleGroup.isNotBlank()

    // Алгоритм фильтрации упражнений по инвентарю и травмам (UC4)
    fun isCompatibleWithUser(profile: UserProfile): Boolean {
        val equipmentOk = requiredEquipment == "Без инвентаря" ||
                profile.availableEquipment.any { it.equals(requiredEquipment, ignoreCase = true) }

        val noInjuryConflict = contraindicationTags.none { tag ->
            val stem = if (tag.length > 4) tag.dropLast(1) else tag
            profile.injuryTags.any { injury ->
                injury.contains(stem, ignoreCase = true) || tag.contains(injury, ignoreCase = true)
            }
        }
        return equipmentOk && noInjuryConflict
    }
}