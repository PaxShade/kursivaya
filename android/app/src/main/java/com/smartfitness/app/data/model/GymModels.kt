package com.smartfitness.app.data.model

import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

enum class LocationType(val titleRu: String) {
    GYM("Спортзал"),
    HOME("Дом"),
    OUTDOOR("Улица")
}

// Расширенный каталог инвентаря (позволяет гибко настроить конкретный зал)
val ALL_GYM_EQUIPMENT = listOf(
    "Без инвентаря",
    "Гантели",
    "Штанга",
    "Скамья",
    "Турник",
    "Брусья",
    "Тренажёры",
    "Тренажёр Смита",
    "Жим ногами",
    "Кардиозона"
)

data class TrainingLocation(
    val id: String,
    val name: String,
    val type: LocationType,
    val equipment: List<String>,
    val homePrepMinutes: Int = 15,    // Сборы и переодевание дома
    val commuteMinutes: Int = 20,     // Время на дорогу до зала
    val gymChangeMinutes: Int = 10    // Переодевание в раздевалке зала
) {
    val totalLeadMinutes: Int
        get() = when (type) {
            LocationType.GYM -> homePrepMinutes + commuteMinutes + gymChangeMinutes
            LocationType.OUTDOOR -> homePrepMinutes + commuteMinutes
            LocationType.HOME -> homePrepMinutes
        }
}

data class DailyWorkoutSchedule(
    val date: String = LocalDate.now().toString(),
    val locationId: String = "gym_local",
    val startHour: Int = 19,
    val startMinute: Int = 0,
    val muscleFocus: String = "Все",
    val alarmSet: Boolean = false,
    val bagChecklist: Map<String, Boolean> = defaultBagChecklist()
) {
    private val fmt: DateTimeFormatter get() = DateTimeFormatter.ofPattern("HH:mm")

    fun workoutStartTime(): LocalTime = LocalTime.of(startHour.coerceIn(0, 23), startMinute.coerceIn(0, 59))

    fun prepStartTime(location: TrainingLocation): LocalTime =
        workoutStartTime().minusMinutes(location.totalLeadMinutes.toLong())

    fun leaveHomeTime(location: TrainingLocation): LocalTime =
        workoutStartTime().minusMinutes((location.commuteMinutes + location.gymChangeMinutes).toLong())

    fun arriveGymTime(location: TrainingLocation): LocalTime =
        workoutStartTime().minusMinutes(location.gymChangeMinutes.toLong())

    fun formatStart(): String = workoutStartTime().format(fmt)
    fun formatPrep(location: TrainingLocation): String = prepStartTime(location).format(fmt)
    fun formatLeave(location: TrainingLocation): String = leaveHomeTime(location).format(fmt)
    fun formatArrive(location: TrainingLocation): String = arriveGymTime(location).format(fmt)

    companion object {
        fun defaultBagChecklist(): Map<String, Boolean> = linkedMapOf(
            "Спортивная форма" to false,
            "Кроссовки" to false,
            "Бутылка воды" to false,
            "Полотенце" to false,
            "Наушники" to false,
            "Абонемент / пропуск" to false
        )
    }
}

fun defaultTrainingLocations(): List<TrainingLocation> = listOf(
    TrainingLocation(
        id = "gym_big",
        name = "Крупный фитнес-клуб",
        type = LocationType.GYM,
        equipment = ALL_GYM_EQUIPMENT,
        homePrepMinutes = 15,
        commuteMinutes = 25,
        gymChangeMinutes = 10
    ),
    TrainingLocation(
        id = "gym_local",
        name = "Зал у дома (базовый)",
        type = LocationType.GYM,
        equipment = listOf("Без инвентаря", "Гантели", "Штанга", "Скамья", "Турник", "Тренажёры"),
        homePrepMinutes = 10,
        commuteMinutes = 10,
        gymChangeMinutes = 10
    ),
    TrainingLocation(
        id = "home_default",
        name = "Домашняя тренировка",
        type = LocationType.HOME,
        equipment = listOf("Без инвентаря", "Гантели"),
        homePrepMinutes = 5,
        commuteMinutes = 0,
        gymChangeMinutes = 0
    ),
    TrainingLocation(
        id = "outdoor_default",
        name = "Улица / Воркаут",
        type = LocationType.OUTDOOR,
        equipment = listOf("Без инвентаря", "Турник", "Брусья"),
        homePrepMinutes = 10,
        commuteMinutes = 10,
        gymChangeMinutes = 0
    )
)

enum class TrainingMode(val titleRu: String) {
    NORMAL("Обычный режим"),
    TRAVEL_REPLACE("В отъезде (замена упражнений)"),
    PAUSED("Тренировки на паузе")
}

data class TravelPauseState(
    val mode: TrainingMode = TrainingMode.NORMAL,
    val endDateIso: String = "",
    val reason: String = ""
) {
    fun isActiveToday(): Boolean {
        if (mode == TrainingMode.NORMAL || endDateIso.isBlank()) return false
        return runCatching {
            !LocalDate.now().isAfter(LocalDate.parse(endDateIso))
        }.getOrDefault(false)
    }
}