package com.smartfitness.app.data.local

import android.Manifest
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.work.*
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.math.roundToInt

enum class StepTrackingMode(val titleRu: String) {
    AUTO("Автовыбор"),
    HARDWARE("Датчик телефона"),
    ACCELEROMETER("Акселерометр (резерв)")
}

enum class StepSensitivity(val titleRu: String, val threshold: Float) {
    LOW("Низкая (меньше ложных)", 3.2f),
    MEDIUM("Средняя", 2.3f),
    HIGH("Высокая (мягкая походка)", 1.6f)
}

data class StepsState(
    val stepGoal: Int = 8000,
    val stepsHistory: Map<String, Int> = emptyMap(),
    val lastSensorTotal: Int = -1,
    val lastSensorDateIso: String = LocalDate.now().toString(),
    val lastSyncTimeText: String = "",
    val trackingMode: StepTrackingMode = StepTrackingMode.AUTO,
    val syncIntervalMinutes: Int = 60, // 0 = выкл, 15, 30, 60, 120
    val fallbackServiceEnabled: Boolean = false,
    val sensitivity: StepSensitivity = StepSensitivity.MEDIUM
) {
    fun getStepsForDate(dateIso: String): Int = stepsHistory[dateIso] ?: 0
    fun distanceKm(steps: Int): Float = ((steps * 0.00075f) * 100f).roundToInt() / 100f
    fun burnedCalories(steps: Int): Int = (steps * 0.04f).roundToInt()
}

class StepsManager(
    private val context: Context,
    val userKey: String = "default"
) : SensorEventListener {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("smart_fitness_steps_$userKey", Context.MODE_PRIVATE)
    private val gson = Gson()
    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")
    private val sensorManager = appContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val counterSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
    private val detectorSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
    private val accelSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private var isRegistered = false

    val hasHardwareSensor: Boolean
        get() = counterSensor != null || detectorSensor != null

    val hasAccelerometer: Boolean
        get() = accelSensor != null

    private val _state = MutableStateFlow(load())
    val state: StateFlow<StepsState> = _state.asStateFlow()

    // Синхронизирует StateFlow при записи из WorkManager или фонового сервиса
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == KEY_STEPS) {
            _state.value = load()
        }
    }

    init {
        prefs.registerOnSharedPreferenceChangeListener(prefsListener)
    }

    fun isUsingAccelerometerMode(): Boolean = when (_state.value.trackingMode) {
        StepTrackingMode.ACCELEROMETER -> true
        StepTrackingMode.HARDWARE -> false
        StepTrackingMode.AUTO -> !hasHardwareSensor
    }

    fun hasActivityPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return true
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACTIVITY_RECOGNITION
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun startListening() {
        _state.value = load()
        if (isUsingAccelerometerMode()) {
            stopListening()
            if (_state.value.fallbackServiceEnabled) {
                StepCounterForegroundService.start(appContext, userKey)
            }
            return
        }
        if (isRegistered || !hasHardwareSensor || !hasActivityPermission()) return
        val sensor = counterSensor ?: detectorSensor ?: return
        isRegistered = sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)
    }

    fun stopListening() {
        if (!isRegistered) return
        sensorManager.unregisterListener(this)
        isRegistered = false
    }

    fun release() {
        stopListening()
        prefs.unregisterOnSharedPreferenceChangeListener(prefsListener)
    }

    fun checkNewDay() {
        val today = LocalDate.now().toString()
        val current = load()
        if (current.lastSensorDateIso != today) {
            save(current.copy(lastSensorDateIso = today))
        }
    }

    /**
     * Принудительно считывает текущее значение аппаратного датчика прямо сейчас и сохраняет в БД.
     */
    suspend fun syncHardwareStepsNow(): Pair<Boolean, String> {
        if (!hasHardwareSensor) {
            return false to "Аппаратный датчик шагов не найден. Используйте резервный режим акселерометра."
        }
        if (!hasActivityPermission()) {
            return false to "Сначала выдайте разрешение на физическую активность."
        }
        val sensor = counterSensor
            ?: return false to "Датчик поддерживает только подсчёт во время ходьбы."

        val reading = withTimeoutOrNull(2000L) {
            suspendCancellableCoroutine<Int?> { cont ->
                val oneShot = object : SensorEventListener {
                    override fun onSensorChanged(event: SensorEvent?) {
                        val value = event?.values?.firstOrNull()?.toInt()
                        sensorManager.unregisterListener(this)
                        if (cont.isActive) cont.resume(value)
                    }
                    override fun onAccuracyChanged(s: Sensor?, accuracy: Int) = Unit
                }
                val ok = sensorManager.registerListener(oneShot, sensor, SensorManager.SENSOR_DELAY_FASTEST)
                if (!ok) {
                    if (cont.isActive) cont.resume(null)
                } else {
                    sensorManager.flush(oneShot)
                }
                cont.invokeOnCancellation { sensorManager.unregisterListener(oneShot) }
            }
        }

        if (reading == null) {
            return false to "Датчик не ответил. Сделайте пару шагов и попробуйте снова."
        }

        val added = recordHardwareCounterValue(reading)
        return true to if (added > 0) {
            "Шаги обновлены: +$added (всего сегодня: ${load().getStepsForDate(LocalDate.now().toString())})."
        } else {
            "Шаги синхронизированы (новых шагов с прошлого замера нет)."
        }
    }

    fun recordHardwareCounterValue(totalSinceBoot: Int): Int {
        val today = LocalDate.now().toString()
        val nowTime = LocalTime.now().format(timeFmt)
        val current = load()
        val prevTotal = current.lastSensorTotal

        if (prevTotal < 0) {
            save(
                current.copy(
                    lastSensorTotal = totalSinceBoot,
                    lastSensorDateIso = today,
                    lastSyncTimeText = nowTime
                )
            )
            return 0
        }

        val delta = if (totalSinceBoot >= prevTotal) totalSinceBoot - prevTotal else totalSinceBoot
        val map = current.stepsHistory.toMutableMap()
        if (delta > 0) {
            map[today] = ((map[today] ?: 0) + delta).coerceIn(0, 100_000)
        }
        save(
            current.copy(
                stepsHistory = map,
                lastSensorTotal = totalSinceBoot,
                lastSensorDateIso = today,
                lastSyncTimeText = nowTime
            )
        )
        return delta
    }

    fun addManualSteps(delta: Int, dateIso: String = LocalDate.now().toString()) {
        if (delta == 0) return
        val current = load()
        val map = current.stepsHistory.toMutableMap()
        val updated = ((map[dateIso] ?: 0) + delta).coerceIn(0, 100_000)
        map[dateIso] = updated
        save(
            current.copy(
                stepsHistory = map,
                lastSyncTimeText = LocalTime.now().format(timeFmt)
            )
        )
    }

    fun setStepGoal(goal: Int) {
        save(load().copy(stepGoal = goal.coerceIn(1000, 50_000)))
    }

    fun setTrackingMode(mode: StepTrackingMode) {
        val current = load()
        val updated = current.copy(trackingMode = mode)
        save(updated)
        if (mode == StepTrackingMode.HARDWARE || (mode == StepTrackingMode.AUTO && hasHardwareSensor)) {
            StepCounterForegroundService.stop(appContext)
            schedulePeriodicSync(updated.syncIntervalMinutes)
            startListening()
        } else {
            cancelPeriodicSync()
            stopListening()
            if (updated.fallbackServiceEnabled) {
                StepCounterForegroundService.start(appContext, userKey)
            }
        }
    }

    fun setSyncIntervalMinutes(minutes: Int) {
        val valid = if (minutes <= 0) 0 else minutes.coerceAtLeast(15)
        save(load().copy(syncIntervalMinutes = valid))
        if (!isUsingAccelerometerMode()) {
            schedulePeriodicSync(valid)
        }
    }

    fun setFallbackServiceEnabled(enabled: Boolean) {
        save(load().copy(fallbackServiceEnabled = enabled))
        if (enabled && isUsingAccelerometerMode()) {
            StepCounterForegroundService.start(appContext, userKey)
        } else {
            StepCounterForegroundService.stop(appContext)
        }
    }

    fun setSensitivity(sensitivity: StepSensitivity) {
        save(load().copy(sensitivity = sensitivity))
        if (_state.value.fallbackServiceEnabled && isUsingAccelerometerMode()) {
            // Перезапускаем сервис, чтобы применился новый порог
            StepCounterForegroundService.start(appContext, userKey)
        }
    }

    fun ensureBackgroundSchedule() {
        val current = load()
        if (!isUsingAccelerometerMode()) {
            schedulePeriodicSync(current.syncIntervalMinutes)
        } else {
            cancelPeriodicSync()
            if (current.fallbackServiceEnabled) {
                StepCounterForegroundService.start(appContext, userKey)
            }
        }
    }

    private fun schedulePeriodicSync(minutes: Int) {
        val wm = WorkManager.getInstance(appContext)
        val uniqueName = "smartfit_step_sync_$userKey"
        if (minutes <= 0 || !hasHardwareSensor) {
            wm.cancelUniqueWork(uniqueName)
            return
        }
        val data = workDataOf(StepSyncWorker.KEY_USER to userKey)
        val request = PeriodicWorkRequestBuilder<StepSyncWorker>(minutes.toLong(), TimeUnit.MINUTES)
            .setInputData(data)
            .build()
        wm.enqueueUniquePeriodicWork(
            uniqueName,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    private fun cancelPeriodicSync() {
        WorkManager.getInstance(appContext).cancelUniqueWork("smartfit_step_sync_$userKey")
    }

    fun seedDemoSteps(entries: Map<String, Int>) {
        val current = load()
        val merged = current.stepsHistory.toMutableMap()
        entries.forEach { (date, count) ->
            if (!merged.containsKey(date)) merged[date] = count
        }
        save(current.copy(stepsHistory = merged))
    }

    override fun onSensorChanged(event: SensorEvent?) {
        event ?: return
        when (event.sensor.type) {
            Sensor.TYPE_STEP_COUNTER -> {
                val totalSinceBoot = event.values.firstOrNull()?.toInt() ?: return
                recordHardwareCounterValue(totalSinceBoot)
            }
            Sensor.TYPE_STEP_DETECTOR -> {
                val detected = event.values.firstOrNull()?.toInt() ?: 1
                addManualSteps(detected)
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun save(newState: StepsState) {
        _state.value = newState
        prefs.edit().putString(KEY_STEPS, gson.toJson(newState)).apply()
    }

    private fun load(): StepsState {
        val raw = prefs.getString(KEY_STEPS, null) ?: return StepsState()
        return runCatching {
            val type = object : TypeToken<StepsState>() {}.type
            gson.fromJson<StepsState>(raw, type)
        }.getOrDefault(StepsState())
    }

    companion object {
        private const val KEY_STEPS = "steps_state_v1"
    }

    fun restoreStepsData(restored: StepsState) {
        val current = load()
        save(
            current.copy(
                stepGoal = restored.stepGoal.coerceIn(1000, 50_000),
                stepsHistory = restored.stepsHistory
            )
        )
    }

    fun clearStepsForDate(dateIso: String = LocalDate.now().toString()) {
        val current = load()
        val map = current.stepsHistory.toMutableMap()
        map.remove(dateIso)
        save(current.copy(stepsHistory = map))
    }
}