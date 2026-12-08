package com.smartfitness.app.data.model

// Перечисление из диаграммы классов (UC5, UC6)
enum class CompletionStatus {
    COMPLETED, // Выполнено полностью
    PARTIAL,   // Выполнено частично (требует skipReason, actualReps > 0)
    SKIPPED    // Пропущено (требует skipReason, actualReps == 0)
}

// Состояния из диаграммы состояний WorkoutSession
enum class SessionState {
    PLANNED,
    ACTIVE,
    PAUSED,
    COMPLETED,
    CANCELLED
}

// Состояния из диаграммы состояний UserProfile
enum class ProfileSyncStatus {
    DRAFT,            // ЗаполняетсяАнкета
    SAVED_LOCALLY,    // СохраненЛокально
    WAITING_NETWORK,  // ОжидаетСети (офлайн-очередь)
    SYNCED            // СинхронизированСОблаком
}

enum class AthleteLevel(val titleRu: String) {
    BEGINNER("Новичок"),
    PRO("Опытный атлет")
}

enum class FitnessGoal(val titleRu: String, val calorieMultiplier: Float) {
    WEIGHT_LOSS("Похудение", 0.85f),
    MAINTENANCE("Поддержание формы", 1.0f),
    MUSCLE_GAIN("Набор массы", 1.15f)
}

enum class Gender(val titleRu: String) {
    MALE("Мужской"),
    FEMALE("Женский")
}