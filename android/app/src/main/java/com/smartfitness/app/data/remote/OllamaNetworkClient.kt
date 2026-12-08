package com.smartfitness.app.data.remote

import com.google.gson.Gson
import com.google.gson.JsonParser
import com.smartfitness.app.data.model.AthleteLevel
import com.smartfitness.app.data.model.MealItem
import com.smartfitness.app.data.model.UserProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit

class OllamaNetworkClient(
    var modelName: String = "qwen3.5:4b",
    var port: Int = DEFAULT_PORT,
    var overrideHost: String? = null
) : IAiAdvisorService {

    companion object {
        const val DEFAULT_PORT = 11434
        const val CONNECT_TIMEOUT_SECONDS = 5L
        const val READ_TIMEOUT_SECONDS = 45L
    }

    private val gson = Gson()

    private fun buildApi(ipAddress: String): OllamaApi {
        val target = overrideHost?.takeIf { it.isNotBlank() } ?: ipAddress
        val cleanHost = target.trim()
            .removePrefix("http://")
            .removePrefix("https://")
            .substringBefore(":")
            .ifBlank { "10.0.2.2" }

        val client = OkHttpClient.Builder()
            .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(15L, TimeUnit.SECONDS)
            .build()

        return Retrofit.Builder()
            .baseUrl("http://$cleanHost:$port/")
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(OllamaApi::class.java)
    }

    suspend fun checkHealth(host: String, targetPort: Int): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val cleanHost = host.trim()
            .removePrefix("http://")
            .removePrefix("https://")
            .substringBefore(":")
            .ifBlank { "10.0.2.2" }
        val safePort = targetPort.coerceIn(1, 65535)

        val client = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()

        val request = Request.Builder()
            .url("http://$cleanHost:$safePort/api/tags")
            .get()
            .build()

        try {
            client.newCall(request).execute().use { resp ->
                if (resp.isSuccessful) {
                    true to "Сервер Ollama доступен (\$cleanHost:$safePort, HTTP${resp.code})."
                } else {
                    false to "Ollama ответила ошибкой HTTP \${resp.code}."
                }
            }
        } catch (e: Exception) {
            false to "Ollama недоступна (\$cleanHost:$safePort):${e.localizedMessage ?: e.javaClass.simpleName}"
        }
    }

    override suspend fun requestLoadFactor(context: AiWorkoutContext): AiLoadRecommendation {
        val p = context.profile
        val maxSetsRule = if (p.athleteLevel == AthleteLevel.BEGINNER) 3 else 5

        val historyText = if (context.recentSessions.isEmpty()) {
            "нет завершённых тренировок"
        } else {
            context.recentSessions.joinToString("\n") { s ->
                val reasons = if (s.skipReasons.isEmpty()) "без жалоб" else s.skipReasons.joinToString(", ")
                "- ${s.date}: статус=${s.state}, усталость=${s.fatigue}/10, тоннаж=${s.totalTonnage.toInt()} кг, " +
                        "1ПМ=\${s.max1Rm} кг, выполнено=${s.completedCount}, частично=${s.partialCount}, пропущено=${s.skippedCount} ($reasons)"
            }
        }

        val candidatesText = context.safeCandidates.take(18).joinToString("\n") { c ->
            val baseWeight = c.lastActualWeightKg ?: c.defaultWeightKg
            val weightDesc = if (baseWeight > 0f) "${baseWeight} кг" else "собственный вес (0 кг)"
            "- id=${c.id} | ${c.title} | мышцы=${c.muscleGroup} | инвентарь=${c.equipment} | база: ${c.defaultSets}x${c.defaultReps}, $weightDesc"
        }

        val systemPrompt = """
            Ты опытный персональный фитнес-тренер и спортивный физиолог.
            Отвечай СТРОГО валидным JSON без пояснений вне JSON.
            Выбирай упражнения ТОЛЬКО по их id из предоставленного списка безопасных кандидатов.
            Не превышай \$maxSetsRule подходов на упражнение. Вес округляй кратно 2.5 кг (для упражнений со своим весом ставь 0).
        """.trimIndent()

        val prompt = """
            Проанализируй ВСЕ показатели пользователя и составь оптимальную тренировку на сегодня.

            ПРОФИЛЬ:
            - Пол: \${p.gender.titleRu}, возраст: ${p.age} лет, вес: ${p.weightKg} кг, рост: ${p.heightCm} см, ИМТ: ${p.calculateBodyMassIndex()}
            - Цель: ${p.goal.titleRu}, уровень: ${p.athleteLevel.titleRu}
            - Ограничения/травмы: \${p.injuryTags.joinToString(", ").ifBlank { "нет" }}

            СЕГОДНЯШНИЕ ПОКАЗАТЕЛИ:
            - Субъективная усталость: \${context.perceivedFatigue} из 10
            - Локация: ${context.locationName}, инвентарь: ${context.availableEquipment.joinToString(", ")}
            - Желаемый фокус мышц: \${context.targetMuscleFilter ?: "Всё тело / баланс"}
            - Шаги сегодня: ${context.stepsToday} из ${context.stepGoal}
            - Вода сегодня: ${context.waterMlToday} из ${context.waterGoalMl} мл
            - Питание сегодня: ${context.caloriesToday} из ${context.targetCaloriesToday} ккал
            - Признак силового плато (3 тренировки без роста 1ПМ): \${if (context.hasStrengthPlateau) "ДА" else "нет"}

            ИСТОРИЯ ПОСЛЕДНИХ ТРЕНИРОВОК:
            \$historyText

            БЕЗОПАСНЫЕ КАНДИДАТЫ (уже отфильтрованы по травмам и инвентарю):
            \$candidatesText

            ЗАДАЧА:
            1. Подбери коэффициент loadFactor от 0.75 до 1.15 с учётом усталости, шагов, недоедания/обезвоживания, пропусков и плато.
            2. Выбери от 3 до 5 упражнений из списка кандидатов (ТОЛЬКО существующие id) с оптимальными sets, reps и weightKg.
            3. Дай краткую, конкретную рекомендацию на русском (2-3 предложения) с упоминанием ключевых учтённых показателей.

            ВЕРНИ СТРОГО JSON:
            {
              "loadFactor": 1.0,
              "advice": "текст рекомендации",
              "exercises": [
                {"exerciseId": 1, "sets": 3, "reps": 10, "weightKg": 40.0}
              ]
            }
        """.trimIndent()

        return try {
            val api = buildApi(p.ollamaServerIp)
            val response = api.generate(
                OllamaGenerateRequest(
                    model = modelName,
                    system = systemPrompt,
                    prompt = prompt
                )
            )
            val cleanJson = extractJsonObject(response.response.orEmpty())
            val parsed = gson.fromJson(cleanJson, AiWorkoutResponseDto::class.java)

            val factor = (parsed.loadFactor ?: 1.0f).coerceIn(0.75f, 1.15f)
            val validIds = context.safeCandidates.map { it.id }.toSet()
            val selected = parsed.exercises.orEmpty()
                .filter { it.exerciseId in validIds }
                .distinctBy { it.exerciseId }
                .take(5)
                .map { dto ->
                    AiPlannedExercise(
                        exerciseId = dto.exerciseId,
                        sets = dto.sets.coerceIn(1, maxSetsRule),
                        reps = dto.reps.coerceIn(4, 60),
                        weightKg = dto.weightKg.coerceIn(0f, 300f)
                    )
                }

            val advice = parsed.advice?.takeIf { it.isNotBlank() }
                ?: "Тренировка и нагрузка (×\$factor) адаптированы нейросетью Ollama."

            AiLoadRecommendation(
                loadFactor = factor,
                advice = advice,
                fromAi = true,
                selectedExercises = selected
            )
        } catch (_: Exception) {
            buildFallbackWorkoutRec(context)
        }
    }

    override suspend fun generateDailyMealPlan(context: AiNutritionContext): AiMealPlanResult {
        val p = context.profile
        val target = context.targetPlan

        val systemPrompt = """
            Ты сертифицированный спортивный нутрициолог.
            Отвечай СТРОГО валидным JSON без markdown и пояснений.
            КАТЕГОРИЧЕСКИ запрещено включать продукты из списка аллергенов пользователя.
            Суммарная калорийность и БЖУ всех блюд должны максимально точно соответствовать цели.
        """.trimIndent()

        val prompt = """
            Составь персональный рацион на день (4 приёма пищи: Завтрак, Обед, Перекус, Ужин) с учётом ВСЕХ данных пользователя.

            ПРОФИЛЬ И ЦЕЛЬ:
            - Пол: \${p.gender.titleRu}, возраст: ${p.age} лет, вес: ${p.weightKg} кг, рост: ${p.heightCm} см, ИМТ: ${p.calculateBodyMassIndex()}
            - Цель: ${p.goal.titleRu}, уровень: ${p.athleteLevel.titleRu}
            - Базовая норма (Миффлин — Сан-Жеор): ${target.targetCalories} ккал (Б: ${target.targetProteinGrams} г, Ж: ${target.targetFatGrams} г, У: ${target.targetCarbsGrams} г)

            АКТИВНОСТЬ СЕГОДНЯ:
            - Тренировка: \${context.workoutTodaySummary}
            - Шаги: ${context.stepsToday} (дополнительно сожжено ~${context.stepsBurnedKcal} ккал)
            - Выпито воды: ${context.waterMlToday} из ${context.waterGoalMl} мл

            ДИЕТА И ОГРАНИЧЕНИЯ:
            - Тип питания: \${context.dietType.titleRu}
            - Аллергены (СТРОГО ИСКЛЮЧИТЬ): \${context.allergensText.ifBlank { "нет" }}
            - Предпочтения: \${context.preferencesText.ifBlank { "обычные доступные продукты" }}

            ЗАДАЧА:
            1. При необходимости скорректируй итоговую калорийность (adjustedCalories в пределах ±15% от базовой нормы с учётом тренировки и шагов).
            2. Подбери 4 реалистичных, вкусных блюда на русском языке с точными граммовками и КБЖУ.
            3. Дай краткий совет по питанию и воде на русском (1-2 предложения).

            ВЕРНИ СТРОГО JSON:
            {
              "adjustedCalories": \${target.targetCalories},
              "advice": "совет на русском",
              "meals": [
                {"mealType": "Завтрак", "title": "название блюда", "grams": 300, "calories": 500, "protein": 30, "fat": 14, "carbs": 60}
              ]
            }
        """.trimIndent()

        return try {
            val api = buildApi(p.ollamaServerIp)
            val response = api.generate(
                OllamaGenerateRequest(
                    model = modelName,
                    system = systemPrompt,
                    prompt = prompt
                )
            )
            val cleanJson = extractJsonObject(response.response.orEmpty())
            val parsed = gson.fromJson(cleanJson, AiMealsDto::class.java)

            val items = parsed.meals.orEmpty().map { dto ->
                MealItem(
                    planId = target.id,
                    mealType = dto.mealType.ifBlank { "Приём пищи" },
                    title = dto.title.ifBlank { "Сбалансированное блюдо" },
                    grams = dto.grams.coerceIn(50, 1200),
                    calories = dto.calories.coerceIn(50, 2000),
                    protein = dto.protein.coerceIn(0, 200),
                    fat = dto.fat.coerceIn(0, 150),
                    carbs = dto.carbs.coerceIn(0, 300)
                )
            }
            if (items.isEmpty()) error("Пустой список блюд от ИИ")

            val minKcal = (target.targetCalories * 0.85f).toInt().coerceAtLeast(1200)
            val maxKcal = (target.targetCalories * 1.15f).toInt()
            val adjusted = parsed.adjustedCalories?.coerceIn(minKcal, maxKcal)

            AiMealPlanResult(
                meals = items,
                advice = parsed.advice?.takeIf { it.isNotBlank() } ?: "Рацион сформирован нейросетью Ollama.",
                fromAi = true,
                adjustedCalories = adjusted
            )
        } catch (_: Exception) {
            AiMealPlanResult(
                meals = emptyList(),
                advice = "Сервер Ollama недоступен или не успел ответить — подобран базовый локальный рацион.",
                fromAi = false
            )
        }
    }

    override suspend fun requestOverLimitAdvice(
        profile: UserProfile,
        consumedKcal: Int,
        targetKcal: Int,
        stepsToday: Int,
        hadWorkoutToday: Boolean
    ): String {
        val excess = (consumedKcal - targetKcal).coerceAtLeast(1)
        val prompt = """
            Пользователь превысил дневную норму калорий на \$excess ккал (съедено $consumedKcal из $targetKcal ккал).
            Цель: ${profile.goal.titleRu}, вес: ${profile.weightKg} кг, шаги сегодня: $stepsToday, тренировка сегодня: ${if (hadWorkoutToday) "была" else "не было"}.
            Верни ТОЛЬКО JSON: {"advice": "короткий практичный совет на русском (1-2 предложения)"}
        """.trimIndent()

        return try {
            val api = buildApi(profile.ollamaServerIp)
            val response = api.generate(
                OllamaGenerateRequest(
                    model = modelName,
                    system = "Ты фитнес-нутрициолог. Отвечай строго валидным JSON.",
                    prompt = prompt
                )
            )
            val cleanJson = extractJsonObject(response.response.orEmpty())
            val jsonObj = JsonParser.parseString(cleanJson).asJsonObject
            jsonObj.get("advice")?.asString?.takeIf { it.isNotBlank() }
                ?: "Рекомендуется добавить 20–30 минут ходьбы и облегчить следующий приём пищи."
        } catch (_: Exception) {
            val walkMin = (excess / 6).coerceIn(15, 60)
            "Лимит превышен на $excess ккал. Рекомендуется лёгкий белковый ужин и ~$walkMin мин ходьбы."
        }
    }

    private fun extractJsonObject(raw: String): String {
        val trimmed = raw.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        return if (start >= 0 && end > start) trimmed.substring(start, end + 1) else trimmed
    }

    private fun buildFallbackWorkoutRec(context: AiWorkoutContext): AiLoadRecommendation {
        val last = context.recentSessions.firstOrNull()
        val failedCount = (last?.partialCount ?: 0) + (last?.skippedCount ?: 0)
        val highSteps = context.stepsToday >= context.stepGoal * 1.3f

        val factor = when {
            context.perceivedFatigue >= 8 -> 0.80f
            failedCount >= 2 -> 0.85f
            failedCount == 1 || highSteps -> 0.90f
            context.hasStrengthPlateau -> 0.95f
            context.perceivedFatigue <= 3 && failedCount == 0 -> 1.05f
            else -> 1.0f
        }
        return AiLoadRecommendation(
            loadFactor = factor,
            advice = "Сервер Ollama недоступен — применён локальный алгоритм коррекции нагрузки (×$factor).",
            fromAi = false
        )
    }

    private data class AiWorkoutResponseDto(
        val loadFactor: Float?,
        val advice: String?,
        val exercises: List<AiExerciseItemDto>?
    )

    private data class AiExerciseItemDto(
        val exerciseId: Int = -1,
        val sets: Int = 3,
        val reps: Int = 10,
        val weightKg: Float = 0f
    )

    private data class AiMealsDto(
        val adjustedCalories: Int?,
        val advice: String?,
        val meals: List<AiMealItemDto>?
    )

    private data class AiMealItemDto(
        val mealType: String = "",
        val title: String = "",
        val grams: Int = 200,
        val calories: Int = 300,
        val protein: Int = 20,
        val fat: Int = 10,
        val carbs: Int = 30
    )
}