package com.smartfitness.app.data.model

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

@Entity(tableName = "nutrition_plans")
data class NutritionPlan(
    @PrimaryKey(autoGenerate = true)
    override val id: Int = 0,
    override val createdAt: String = nowIso(),
    val date: String,
    val targetCalories: Int,
    val targetProteinGrams: Int,
    val targetFatGrams: Int,
    val targetCarbsGrams: Int,
    val aiNutritionAdvice: String = "",
    val generatedByAi: Boolean = false
) : BaseEntity() {

    override fun validateEntity(): Boolean = targetCalories > 0

    companion object {
        const val PROTEIN_KCAL_PER_GRAM = 4
        const val FAT_KCAL_PER_GRAM = 9
        const val CARBS_KCAL_PER_GRAM = 4
    }
}

@Entity(
    tableName = "meal_items",
    foreignKeys = [
        ForeignKey(
            entity = NutritionPlan::class,
            parentColumns = ["id"],
            childColumns = ["planId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("planId")]
)
data class MealItem(
    @PrimaryKey(autoGenerate = true)
    val id: Int = 0,
    val planId: Int,
    val mealType: String, // Завтрак, Обед, Ужин, Перекус
    val title: String,
    val grams: Int,
    val calories: Int,
    val protein: Int,
    val fat: Int,
    val carbs: Int,
    val isConsumed: Boolean = false
)

data class NutritionPlanWithMeals(
    @Embedded val plan: NutritionPlan,
    @Relation(
        parentColumn = "id",
        entityColumn = "planId"
    )
    val meals: List<MealItem>
) {
    val consumedCalories: Int get() = meals.filter { it.isConsumed }.sumOf { it.calories }
    val consumedProtein: Int get() = meals.filter { it.isConsumed }.sumOf { it.protein }
    val consumedFat: Int get() = meals.filter { it.isConsumed }.sumOf { it.fat }
    val consumedCarbs: Int get() = meals.filter { it.isConsumed }.sumOf { it.carbs }
    val isLimitExceeded: Boolean get() = consumedCalories > plan.targetCalories
}