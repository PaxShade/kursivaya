package com.smartfitness.app.data.remote

import com.smartfitness.app.data.model.CompletionStatus
import com.smartfitness.app.data.model.NutritionPlan
import com.smartfitness.app.data.model.UserProfile
import com.smartfitness.app.data.model.WorkoutSessionWithItems
import java.io.File

/**
 * Автономная заглушка для IAiAdvisorService (альтернативные ветки UC7 и UC10).
 * Работает мгновенно без ожидания сетевого таймаута Ollama.
 */
class StubAiAdvisorService : IAiAdvisorService {

    override suspend fun requestLoadFactor(context: AiWorkoutContext): AiLoadRecommendation {
        val last = context.recentSessions.firstOrNull()
        val failedCount = (last?.partialCount ?: 0) + (last?.skippedCount ?: 0)
        val highSteps = context.stepsToday >= (context.stepGoal * 1.25f)

        val (factor, reason) = when {
            context.perceivedFatigue >= 8 -> 0.80f to "Высокая усталость (${context.perceivedFatigue}/10): объём снижен на 20%."
            failedCount >= 2 -> 0.85f to "На прошлой тренировке были пропуски ($failedCount): нагрузка снижена на 15%."
            failedCount == 1 -> 0.90f to "В прошлой сессии было недовыполнение: рабочие веса снижены на 10%."
            highSteps -> 0.95f to "Сегодня уже пройдено ${context.stepsToday} шагов: нагрузка слегка облегчена (-5%)."
            context.hasStrengthPlateau -> 0.95f to "Замечено плато за 3 сессии: рекомендована лёгкая разгрузка (-5%)."
            context.perceivedFatigue <= 3 && last != null -> 1.05f to "Хорошее восстановление: прогрессия нагрузки +5%."
            else -> 1.00f to "Стабильный режим: базовая нагрузка (коэффициент 1.0)."
        }

        return AiLoadRecommendation(
            loadFactor = factor,
            advice = "[Офлайн-режим ИИ] $reason",
            fromAi = false
        )
    }

    override suspend fun generateDailyMealPlan(context: AiNutritionContext): AiMealPlanResult {
        return AiMealPlanResult(
            meals = emptyList(),
            advice = "[Офлайн-режим ИИ] Сервер Ollama выключен — подобран базовый локальный рацион под ${context.targetPlan.targetCalories} ккал.",
            fromAi = false
        )
    }

    override suspend fun requestOverLimitAdvice(
        profile: UserProfile,
        consumedKcal: Int,
        targetKcal: Int,
        stepsToday: Int,
        hadWorkoutToday: Boolean
    ): String {
        val excess = (consumedKcal - targetKcal).coerceAtLeast(1)
        val walkMinutes = (excess / 6).coerceIn(15, 60)
        return "[Офлайн-режим ИИ] Лимит превышен на $excess ккал. Рекомендуется $walkMinutes мин быстрой ходьбы и лёгкий белковый ужин."
    }
}

/**
 * Автономная заглушка для ICloudBackup (альтернативная ветка UC3 — офлайн-очередь).
 */
class StubCloudBackupService : ICloudBackup {

    override var serverBaseUrl: String = "offline://stub"

    override fun isNetworkAvailable(): Boolean = false

    override suspend fun uploadBackupToServer(userKey: String, payload: BackupPayload): Result<String> {
        return Result.failure(IllegalStateException("Сервер Flask отключён в панели администратора"))
    }

    override suspend fun restoreProfileFromServer(userKey: String): Result<BackupPayload> {
        return Result.failure(IllegalStateException("Восстановление недоступно: сервер Flask отключён"))
    }

    override suspend fun uploadAvatarToServer(userKey: String, imageFile: File): Result<Unit> {
        return Result.failure(IllegalStateException("Сервер Flask отключён"))
    }

    override suspend fun downloadAvatarFromServer(userKey: String, targetFile: File): Result<File> {
        return Result.failure(IllegalStateException("Сервер Flask отключён"))
    }
}