package com.smartfitness.app.data.local

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

enum class DietType(val titleRu: String) {
    BALANCED("Обычное"),
    HIGH_PROTEIN("Высокобелковое"),
    VEGETARIAN("Вегетарианское"),
    LACTOSE_FREE("Без лактозы"),
    CUSTOM("Свой рацион")
}

data class WaterLogEntry(
    val id: Long,
    val dateIso: String,
    val timeText: String,
    val deltaMl: Int
)

data class NutritionPreferences(
    val dietType: DietType = DietType.BALANCED,
    val allergensText: String = "",
    val preferencesText: String = "",
    val customWaterGoalMl: Int? = null,
    val waterHistory: Map<String, Int> = emptyMap(),
    val waterLogs: List<WaterLogEntry> = emptyList(),
    val templateVariant: Int = 0
) {
    fun getWaterForDate(dateIso: String): Int = waterHistory[dateIso] ?: 0

    fun getLogsForDate(dateIso: String): List<WaterLogEntry> =
        waterLogs.filter { it.dateIso == dateIso }.sortedByDescending { it.id }

    fun parsedAllergens(): List<String> = allergensText
        .split(",", ";", "\n")
        .map { it.trim() }
        .filter { it.isNotBlank() }
}

class NutritionPrefsManager(context: Context, userKey: String = "default") {

    private val prefs = context.getSharedPreferences("smart_fitness_nutrition_$userKey", Context.MODE_PRIVATE)
    private val gson = Gson()
    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")

    private val _state = MutableStateFlow(loadState())
    val state: StateFlow<NutritionPreferences> = _state.asStateFlow()

    fun setDietType(diet: DietType) {
        update(_state.value.copy(dietType = diet))
    }

    fun setAllergensText(text: String) {
        update(_state.value.copy(allergensText = text))
    }

    fun setPreferencesText(text: String) {
        update(_state.value.copy(preferencesText = text))
    }

    fun setCustomWaterGoal(goalMl: Int?) {
        val valid = goalMl?.coerceIn(1000, 6000)
        update(_state.value.copy(customWaterGoalMl = valid))
    }

    fun replaceState(restored: NutritionPreferences) {
        update(restored)
    }

    fun clearDataForDate(dateIso: String = LocalDate.now().toString()) {
        val currentMap = _state.value.waterHistory.toMutableMap()
        currentMap.remove(dateIso)
        val filteredLogs = _state.value.waterLogs.filterNot { it.dateIso == dateIso }
        update(_state.value.copy(waterHistory = currentMap, waterLogs = filteredLogs))
    }

    fun addWater(deltaMl: Int, dateIso: String = LocalDate.now().toString()) {
        if (deltaMl == 0) return
        val currentMap = _state.value.waterHistory.toMutableMap()
        val oldVal = currentMap[dateIso] ?: 0
        val newVal = (oldVal + deltaMl).coerceIn(0, 8000)
        val actualDelta = newVal - oldVal
        if (actualDelta == 0) return

        currentMap[dateIso] = newVal
        val newEntry = WaterLogEntry(
            id = System.currentTimeMillis(),
            dateIso = dateIso,
            timeText = LocalTime.now().format(timeFmt),
            deltaMl = actualDelta
        )
        val trimmedLogs = (_state.value.waterLogs + newEntry).takeLast(40)
        update(_state.value.copy(waterHistory = currentMap, waterLogs = trimmedLogs))
    }

    fun undoWaterLog(entry: WaterLogEntry) {
        val currentMap = _state.value.waterHistory.toMutableMap()
        val oldVal = currentMap[entry.dateIso] ?: 0
        currentMap[entry.dateIso] = (oldVal - entry.deltaMl).coerceIn(0, 8000)
        val remaining = _state.value.waterLogs.filterNot { it.id == entry.id }
        update(_state.value.copy(waterHistory = currentMap, waterLogs = remaining))
    }

    fun seedDemoWaterHistory(entries: Map<String, Int>) {
        val merged = _state.value.waterHistory.toMutableMap()
        entries.forEach { (date, ml) ->
            if (!merged.containsKey(date)) merged[date] = ml
        }
        update(_state.value.copy(waterHistory = merged))
    }

    fun nextTemplateVariant(): Int {
        val next = (_state.value.templateVariant + 1) % 3
        update(_state.value.copy(templateVariant = next))
        return next
    }

    private fun update(newState: NutritionPreferences) {
        _state.value = newState
        prefs.edit().putString(KEY_PREFS, gson.toJson(newState)).apply()
    }

    private fun loadState(): NutritionPreferences {
        val raw = prefs.getString(KEY_PREFS, null) ?: return NutritionPreferences()
        return runCatching {
            val type = object : TypeToken<NutritionPreferences>() {}.type
            gson.fromJson<NutritionPreferences>(raw, type)
        }.getOrDefault(NutritionPreferences())
    }

    companion object {
        private const val KEY_PREFS = "nutrition_prefs_v2"
    }
}