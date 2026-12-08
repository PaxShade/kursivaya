package com.smartfitness.app.data.local

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.smartfitness.app.data.model.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate
import java.util.UUID

class GymScheduleManager(context: Context, userKey: String = "default") {

    private val prefs = context.getSharedPreferences("smart_fitness_gyms_$userKey", Context.MODE_PRIVATE)
    private val gson = Gson()

    private val _locations = MutableStateFlow(loadLocations())
    val locations: StateFlow<List<TrainingLocation>> = _locations.asStateFlow()

    private val _schedule = MutableStateFlow(loadSchedule())
    val schedule: StateFlow<DailyWorkoutSchedule> = _schedule.asStateFlow()

    private val _travelPause = MutableStateFlow(loadTravelPause())
    val travelPause: StateFlow<TravelPauseState> = _travelPause.asStateFlow()

    fun rolloverNewDayIfNeeded() {
        val today = LocalDate.now().toString()
        if (_schedule.value.date != today) {
            updateSchedule(
                _schedule.value.copy(
                    date = today,
                    alarmSet = false,
                    bagChecklist = DailyWorkoutSchedule.defaultBagChecklist()
                )
            )
        }
        if (_travelPause.value.mode != TrainingMode.NORMAL && !_travelPause.value.isActiveToday()) {
            saveTravelPause(TravelPauseState())
        }
    }

    fun replaceLocations(restored: List<TrainingLocation>) {
        if (restored.isEmpty()) return
        _locations.value = restored
        prefs.edit().putString(KEY_LOCATIONS, gson.toJson(restored)).apply()
    }

    fun setTravelMode(days: Int, reason: String) {
        val endDate = LocalDate.now().plusDays(days.coerceIn(1, 60).toLong()).toString()
        saveTravelPause(
            TravelPauseState(
                mode = TrainingMode.TRAVEL_REPLACE,
                endDateIso = endDate,
                reason = reason.trim().ifBlank { "Отъезд из города" }
            )
        )
    }

    fun setPauseMode(days: Int, reason: String) {
        val endDate = LocalDate.now().plusDays(days.coerceIn(1, 60).toLong()).toString()
        saveTravelPause(
            TravelPauseState(
                mode = TrainingMode.PAUSED,
                endDateIso = endDate,
                reason = reason.trim().ifBlank { "Отъезд / восстановление" }
            )
        )
    }

    fun resumeNormalMode() {
        saveTravelPause(TravelPauseState())
    }

    private fun saveTravelPause(state: TravelPauseState) {
        _travelPause.value = state
        prefs.edit().putString(KEY_TRAVEL_PAUSE, gson.toJson(state)).apply()
    }

    private fun loadTravelPause(): TravelPauseState {
        val raw = prefs.getString(KEY_TRAVEL_PAUSE, null) ?: return TravelPauseState()
        val parsed = runCatching { gson.fromJson(raw, TravelPauseState::class.java) }
            .getOrDefault(TravelPauseState())
        return if (parsed.isActiveToday()) parsed else TravelPauseState()
    }

    fun getSelectedLocation(): TrainingLocation {
        val currentId = _schedule.value.locationId
        return _locations.value.firstOrNull { it.id == currentId } ?: _locations.value.first()
    }

    fun selectLocation(locationId: String) {
        updateSchedule(_schedule.value.copy(locationId = locationId, alarmSet = false))
    }

    fun saveLocation(location: TrainingLocation) {
        val current = _locations.value.toMutableList()
        val index = current.indexOfFirst { it.id == location.id }
        if (index >= 0) {
            current[index] = location
        } else {
            current.add(location)
        }
        _locations.value = current
        prefs.edit().putString(KEY_LOCATIONS, gson.toJson(current)).apply()
    }

    fun createNewGym(
        name: String,
        type: LocationType,
        equipment: List<String>,
        homePrep: Int,
        commute: Int,
        gymChange: Int
    ): TrainingLocation {
        val created = TrainingLocation(
            id = "loc_${UUID.randomUUID().toString().take(8)}",
            name = name.trim().ifBlank { "Мой спортзал" },
            type = type,
            equipment = equipment.ifEmpty { listOf("Без инвентаря") },
            homePrepMinutes = homePrep.coerceIn(0, 60),
            commuteMinutes = if (type == LocationType.HOME) 0 else commute.coerceIn(0, 120),
            gymChangeMinutes = if (type == LocationType.GYM) gymChange.coerceIn(0, 45) else 0
        )
        saveLocation(created)
        selectLocation(created.id)
        return created
    }

    fun updateWorkoutTime(hour: Int, minute: Int) {
        updateSchedule(
            _schedule.value.copy(
                date = LocalDate.now().toString(),
                startHour = hour.coerceIn(0, 23),
                startMinute = minute.coerceIn(0, 59),
                alarmSet = false
            )
        )
    }

    fun shiftWorkoutTime(deltaMinutes: Int) {
        val total = (_schedule.value.startHour * 60 + _schedule.value.startMinute + deltaMinutes)
            .let { ((it % 1440) + 1440) % 1440 }
        updateWorkoutTime(total / 60, total % 60)
    }

    fun updateMuscleFocus(muscle: String) {
        updateSchedule(_schedule.value.copy(muscleFocus = muscle))
    }

    fun markAlarmSet(isSet: Boolean) {
        updateSchedule(_schedule.value.copy(alarmSet = isSet))
    }

    fun toggleBagItem(itemName: String) {
        val updatedMap = _schedule.value.bagChecklist.toMutableMap()
        updatedMap[itemName] = !(updatedMap[itemName] ?: false)
        updateSchedule(_schedule.value.copy(bagChecklist = updatedMap))
    }

    private fun updateSchedule(newSchedule: DailyWorkoutSchedule) {
        _schedule.value = newSchedule
        prefs.edit().putString(KEY_SCHEDULE, gson.toJson(newSchedule)).apply()
    }

    private fun loadLocations(): List<TrainingLocation> {
        val raw = prefs.getString(KEY_LOCATIONS, null) ?: return defaultTrainingLocations()
        return runCatching {
            val type = object : TypeToken<List<TrainingLocation>>() {}.type
            val parsed: List<TrainingLocation> = gson.fromJson(raw, type)
            parsed.ifEmpty { defaultTrainingLocations() }
        }.getOrDefault(defaultTrainingLocations())
    }

    private fun loadSchedule(): DailyWorkoutSchedule {
        val raw = prefs.getString(KEY_SCHEDULE, null) ?: return DailyWorkoutSchedule()
        return runCatching {
            val parsed = gson.fromJson(raw, DailyWorkoutSchedule::class.java)
            if (parsed.bagChecklist.isEmpty()) {
                parsed.copy(bagChecklist = DailyWorkoutSchedule.defaultBagChecklist())
            } else parsed
        }.getOrDefault(DailyWorkoutSchedule())
    }

    companion object {
        private const val KEY_LOCATIONS = "training_locations_v1"
        private const val KEY_SCHEDULE = "daily_schedule_v1"
        private const val KEY_TRAVEL_PAUSE = "travel_pause_state_v1"
    }
}