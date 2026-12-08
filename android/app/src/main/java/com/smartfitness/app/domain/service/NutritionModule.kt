package com.smartfitness.app.domain.service

import com.smartfitness.app.data.local.DietType
import com.smartfitness.app.data.local.FitnessDao
import com.smartfitness.app.data.local.NutritionPrefsManager
import com.smartfitness.app.data.model.*
import com.smartfitness.app.data.remote.IAiAdvisorService
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate
import kotlin.math.roundToInt
import com.smartfitness.app.data.local.StepsManager
import com.smartfitness.app.data.remote.AiNutritionContext

data class MacroTargets(
    val calories: Int,
    val proteinGrams: Int,
    val fatGrams: Int,
    val carbsGrams: Int,
    val waterMl: Int
)

interface INutritionService {
    fun observeLatestNutritionPlan(): Flow<NutritionPlanWithMeals?>
    fun calculateMifflinTargets(profile: UserProfile): MacroTargets
    fun observeAllNutritionPlans(): Flow<List<NutritionPlanWithMeals>>
    suspend fun generateDailyPlan(useAi: Boolean): Result<String>
    suspend fun toggleMealConsumed(planWithMeals: NutritionPlanWithMeals, meal: MealItem): String?
    suspend fun addCustomMeal(
        planWithMeals: NutritionPlanWithMeals,
        mealType: String,
        title: String,
        grams: Int,
        calories: Int,
        protein: Int,
        fat: Int,
        carbs: Int
    ): String?
    suspend fun deleteMeal(meal: MealItem)
    fun observePlanForDate(dateIso: String): Flow<NutritionPlanWithMeals?>
    suspend fun rolloverPreviousDays()
}

class NutritionModule(
    private val dao: FitnessDao,
    private val aiAdvisor: IAiAdvisorService,
    private val prefsManager: NutritionPrefsManager,
    private val stepsManager: StepsManager
) : INutritionService {

    override fun observeLatestNutritionPlan(): Flow<NutritionPlanWithMeals?> =
        dao.observeLatestNutritionPlan()

    // Формула Миффлина — Сан-Жеора + расчёт суточной нормы воды (UC9)
    override fun calculateMifflinTargets(profile: UserProfile): MacroTargets {
        val baseBmr = 10f * profile.weightKg + 6.25f * profile.heightCm - 5f * profile.age +
                if (profile.gender == Gender.MALE) 5f else -161f

        val activityMultiplier = when (profile.athleteLevel) {
            AthleteLevel.BEGINNER -> 1.375f
            AthleteLevel.PRO -> 1.55f
        }

        val targetCalories = (baseBmr * activityMultiplier * profile.goal.calorieMultiplier)
            .roundToInt()
            .coerceAtLeast(1200)

        val diet = prefsManager.state.value.dietType
        val (pShare, fShare, cShare) = when (diet) {
            DietType.HIGH_PROTEIN -> Triple(0.35f, 0.25f, 0.40f)
            DietType.VEGETARIAN -> Triple(0.25f, 0.25f, 0.50f)
            else -> Triple(0.30f, 0.25f, 0.45f)
        }

        val proteinGrams = ((targetCalories * pShare) / NutritionPlan.PROTEIN_KCAL_PER_GRAM).roundToInt()
        val fatGrams = ((targetCalories * fShare) / NutritionPlan.FAT_KCAL_PER_GRAM).roundToInt()
        val carbsGrams = ((targetCalories * cShare) / NutritionPlan.CARBS_KCAL_PER_GRAM).roundToInt()
        val autoWaterMl = (((profile.weightKg * 35f) / 50f).roundToInt() * 50).coerceIn(1500, 4500)
        val waterMl = prefsManager.state.value.customWaterGoalMl ?: autoWaterMl

        return MacroTargets(
            calories = targetCalories,
            proteinGrams = proteinGrams,
            fatGrams = fatGrams,
            carbsGrams = carbsGrams,
            waterMl = waterMl
        )
    }

    override suspend fun generateDailyPlan(useAi: Boolean): Result<String> {
        val profile = dao.getProfile()
            ?: return Result.failure(IllegalStateException("Сначала заполните профиль пользователя."))

        val targets = calculateMifflinTargets(profile)
        val initialPlan = NutritionPlan(
            date = LocalDate.now().toString(),
            targetCalories = targets.calories,
            targetProteinGrams = targets.proteinGrams,
            targetFatGrams = targets.fatGrams,
            targetCarbsGrams = targets.carbsGrams
        )
        val planId = dao.insertNutritionPlan(initialPlan).toInt()
        val savedPlan = initialPlan.copy(id = planId)

        var meals: List<MealItem> = emptyList()
        val prefs = prefsManager.state.value
        var advice = "Рацион («${prefs.dietType.titleRu}») масштабирован под ${targets.calories} ккал."
        var generatedByAi = false

        var finalPlan = savedPlan
        if (useAi) {
            val todayIso = LocalDate.now().toString()
            val stepsState = stepsManager.state.value
            val stepsToday = stepsState.getStepsForDate(todayIso)
            val waterToday = prefs.getWaterForDate(todayIso)
            val waterGoal = prefs.customWaterGoalMl ?: targets.waterMl

            val todaySession = dao.getAllSessionsOnce().lastOrNull { it.session.sessionDate == todayIso }
            val workoutSummary = when {
                todaySession == null -> "тренировка сегодня не запланирована"
                todaySession.session.state == SessionState.COMPLETED ->
                    "завершена (тоннаж ${todaySession.session.totalTonnage.toInt()} кг, усталость ${todaySession.session.perceivedFatigue}/10)"
                else ->
                    "запланирована/идёт (${todaySession.items.size} упр., усталость ${todaySession.session.perceivedFatigue}/10)"
            }

            val aiContext = AiNutritionContext(
                profile = profile,
                targetPlan = savedPlan,
                dietType = prefs.dietType,
                allergensText = prefs.allergensText,
                preferencesText = prefs.preferencesText,
                stepsToday = stepsToday,
                stepsBurnedKcal = stepsState.burnedCalories(stepsToday),
                waterMlToday = waterToday,
                waterGoalMl = waterGoal,
                workoutTodaySummary = workoutSummary
            )

            val aiResult = aiAdvisor.generateDailyMealPlan(aiContext)
            if (aiResult.fromAi && aiResult.meals.isNotEmpty()) {
                val allergens = prefs.parsedAllergens()
                val safeAiMeals = aiResult.meals.filter { meal ->
                    allergens.none { alg ->
                        val stem = if (alg.length > 4) alg.dropLast(1) else alg
                        meal.title.contains(stem, ignoreCase = true)
                    }
                }
                if (safeAiMeals.isNotEmpty()) {
                    meals = safeAiMeals.map { it.copy(planId = planId) }
                    advice = aiResult.advice
                    generatedByAi = true
                    aiResult.adjustedCalories?.let { adjKcal ->
                        val scale = adjKcal.toFloat() / savedPlan.targetCalories.coerceAtLeast(1)
                        finalPlan = savedPlan.copy(
                            targetCalories = adjKcal,
                            targetProteinGrams = (savedPlan.targetProteinGrams * scale).roundToInt(),
                            targetFatGrams = (savedPlan.targetFatGrams * scale).roundToInt(),
                            targetCarbsGrams = (savedPlan.targetCarbsGrams * scale).roundToInt()
                        )
                    }
                }
            } else {
                advice = aiResult.advice
            }
        }

        if (meals.isEmpty()) {
            val variant = prefsManager.nextTemplateVariant()
            meals = buildScaledTemplateMeals(
                planId = planId,
                targetCalories = targets.calories,
                dietType = prefs.dietType,
                exclusions = prefs.parsedAllergens(),
                variant = variant
            )
        }

        dao.updateNutritionPlan(
            finalPlan.copy(aiNutritionAdvice = advice, generatedByAi = generatedByAi)
        )

        dao.insertMealItems(meals)
        return Result.success(advice)
    }

    override suspend fun toggleMealConsumed(
        planWithMeals: NutritionPlanWithMeals,
        meal: MealItem
    ): String? {
        val updatedMeal = meal.copy(isConsumed = !meal.isConsumed)
        dao.updateMealItem(updatedMeal)

        val newConsumed = planWithMeals.meals.sumOf {
            val consumed = if (it.id == meal.id) updatedMeal.isConsumed else it.isConsumed
            if (consumed) it.calories else 0
        }
        return checkLimitAndAdvise(planWithMeals.plan, newConsumed)
    }

    override suspend fun addCustomMeal(
        planWithMeals: NutritionPlanWithMeals,
        mealType: String,
        title: String,
        grams: Int,
        calories: Int,
        protein: Int,
        fat: Int,
        carbs: Int
    ): String? {
        val newMeal = MealItem(
            planId = planWithMeals.plan.id,
            mealType = mealType.ifBlank { "Перекус" },
            title = title.ifBlank { "Блюдо пользователя" },
            grams = grams.coerceAtLeast(10),
            calories = calories.coerceAtLeast(0),
            protein = protein.coerceAtLeast(0),
            fat = fat.coerceAtLeast(0),
            carbs = carbs.coerceAtLeast(0),
            isConsumed = true
        )
        dao.insertMealItem(newMeal)

        val newConsumed = planWithMeals.consumedCalories + newMeal.calories
        return checkLimitAndAdvise(planWithMeals.plan, newConsumed)
    }

    override suspend fun deleteMeal(meal: MealItem) {
        dao.deleteMealItem(meal)
    }

    private suspend fun checkLimitAndAdvise(plan: NutritionPlan, consumedCalories: Int): String? {
        if (consumedCalories <= plan.targetCalories) return null
        val profile = dao.getProfile() ?: return null
        val todayIso = LocalDate.now().toString()
        val stepsToday = stepsManager.state.value.getStepsForDate(todayIso)
        val hadWorkout = dao.getAllSessionsOnce().any {
            it.session.sessionDate == todayIso && it.session.state != SessionState.CANCELLED
        }
        val advice = aiAdvisor.requestOverLimitAdvice(
            profile = profile,
            consumedKcal = consumedCalories,
            targetKcal = plan.targetCalories,
            stepsToday = stepsToday,
            hadWorkoutToday = hadWorkout
        )
        dao.updateNutritionPlan(plan.copy(aiNutritionAdvice = advice))
        return advice
    }

    private fun buildScaledTemplateMeals(
        planId: Int,
        targetCalories: Int,
        dietType: DietType,
        exclusions: List<String>,
        variant: Int
    ): List<MealItem> {
        val factor = targetCalories / 2000f
        fun s(base: Int): Int = (base * factor).roundToInt().coerceAtLeast(10)

        fun hasAllergen(vararg roots: String): Boolean = exclusions.any { item ->
            roots.any { root -> item.contains(root, ignoreCase = true) }
        }
        val noDairy = dietType == DietType.LACTOSE_FREE || hasAllergen("молок", "молоч", "творог", "лактоз", "сыр")
        val noFish = hasAllergen("рыб", "лосос", "тунец", "морепрод", "кревет")
        val noEggs = hasAllergen("яйц", "яиц")
        val noNuts = hasAllergen("орех", "арахис", "миндал", "фундук")

        return when (dietType) {
            DietType.VEGETARIAN -> listOf(
                MealItem(
                    planId = planId, mealType = "Завтрак",
                    title = if (noDairy) "Овсянка на овсяном молоке с бананом и чиа" else "Овсяная каша с творогом и ягодами",
                    grams = s(320), calories = s(500), protein = s(22), fat = s(14), carbs = s(72)
                ),
                MealItem(
                    planId = planId, mealType = "Обед",
                    title = "Чечевичный суп-пюре с киноа и печёными овощами",
                    grams = s(420), calories = s(640), protein = s(32), fat = s(15), carbs = s(92)
                ),
                MealItem(
                    planId = planId, mealType = "Перекус",
                    title = if (noNuts) "Хумус с цельнозерновыми хлебцами и яблоком" else "Греческий йогурт / соевый десерт с орехами",
                    grams = s(220), calories = s(360), protein = s(18), fat = s(14), carbs = s(40)
                ),
                MealItem(
                    planId = planId, mealType = "Ужин",
                    title = "Тофу на гриле с брокколи и бурым рисом",
                    grams = s(360), calories = s(500), protein = s(34), fat = s(14), carbs = s(58)
                )
            )

            DietType.HIGH_PROTEIN -> listOf(
                MealItem(
                    planId = planId, mealType = "Завтрак",
                    title = if (noEggs) "Протеиновая овсянка на воде с ягодами" else "Омлет из 3 яиц с куриной ветчиной и тостом",
                    grams = s(300), calories = s(510), protein = s(42), fat = s(16), carbs = s(46)
                ),
                MealItem(
                    planId = planId, mealType = "Обед",
                    title = "Филе индейки с гречкой и свежим салатом",
                    grams = s(410), calories = s(680), protein = s(62), fat = s(14), carbs = s(74)
                ),
                MealItem(
                    planId = planId, mealType = "Перекус",
                    title = if (noDairy) "Изолят протеина на воде с бананом" else "Творог 2% с ягодами и корицей",
                    grams = s(260), calories = s(330), protein = s(36), fat = s(6), carbs = s(32)
                ),
                MealItem(
                    planId = planId, mealType = "Ужин",
                    title = if (noFish) "Куриное филе на пару со стручковой фасолью" else "Запечённый тунец / треска с рисом и огурцом",
                    grams = s(350), calories = s(480), protein = s(48), fat = s(12), carbs = s(44)
                )
            )

            else -> {
                val breakfast = when {
                    noEggs && noDairy -> "Гречневая каша с бананом и тыквенными семечками"
                    variant == 1 -> "Скрэмбл из яиц с авокадо и цельнозерновым тостом"
                    else -> "Овсяная каша с ягодами и отварными яйцами"
                }
                val lunch = when (variant) {
                    1 -> "Говядина тушёная с булгуром и овощным салатом"
                    2 -> "Филе индейки в томатном соусе с пастой из твёрдых сортов"
                    else -> "Куриная грудка на гриле с гречкой и салатом"
                }
                val snack = when {
                    noDairy -> "Хлебцы с арахисовой пастой / хумусом и яблоко"
                    noNuts -> "Творог 5% с бананом и мёдом"
                    else -> "Греческий йогурт с бананом и грецкими орехами"
                }
                val dinner = when {
                    noFish -> "Куриные котлеты на пару с овощами и киноа"
                    variant == 2 -> "Креветки / белая рыба с брокколи и рисом"
                    else -> "Запечённый лосось с рисом и овощами на пару"
                }

                listOf(
                    MealItem(planId = planId, mealType = "Завтрак", title = breakfast, grams = s(310), calories = s(520), protein = s(28), fat = s(16), carbs = s(64)),
                    MealItem(planId = planId, mealType = "Обед", title = lunch, grams = s(400), calories = s(680), protein = s(54), fat = s(16), carbs = s(76)),
                    MealItem(planId = planId, mealType = "Перекус", title = snack, grams = s(240), calories = s(350), protein = s(28), fat = s(12), carbs = s(34)),
                    MealItem(planId = planId, mealType = "Ужин", title = dinner, grams = s(360), calories = s(450), protein = s(38), fat = s(12), carbs = s(48))
                )
            }
        }
    }

    override fun observeAllNutritionPlans(): Flow<List<NutritionPlanWithMeals>> =
        dao.observeAllNutritionPlans()

    override fun observePlanForDate(dateIso: String): Flow<NutritionPlanWithMeals?> =
        dao.observeNutritionPlanForDate(dateIso)

    override suspend fun rolloverPreviousDays() {
        val todayIso = LocalDate.now().toString()
        val pastPlans = dao.getPastNutritionPlans(todayIso)
        pastPlans.forEach { wrapper ->
            if (!wrapper.plan.aiNutritionAdvice.contains("Итог дня:")) {
                val eaten = wrapper.meals.count { it.isConsumed }
                val missed = wrapper.meals.count { !it.isConsumed }
                val summary = if (missed > 0) {
                    "Итог дня: съедено $eaten из ${wrapper.meals.size} приёмов пищи (пропущено: $missed)."
                } else {
                    "Итог дня: выполнены все $eaten приёмов пищи."
                }
                val combined = listOf(wrapper.plan.aiNutritionAdvice, summary)
                    .filter { it.isNotBlank() }
                    .joinToString(" ")
                dao.updateNutritionPlan(wrapper.plan.copy(aiNutritionAdvice = combined))
            }
        }
    }
}