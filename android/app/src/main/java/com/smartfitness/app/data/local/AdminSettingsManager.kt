package com.smartfitness.app.data.local

import android.content.Context
import com.google.gson.Gson
import com.smartfitness.app.data.model.NutritionPlan
import com.smartfitness.app.data.model.UserProfile
import com.smartfitness.app.data.model.WorkoutSessionWithItems
import com.smartfitness.app.data.remote.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

data class AdminSettings(
    val useFlaskServer: Boolean = false,
    val useOllamaServer: Boolean = false,
    val ollamaHost: String = "192.168.1.100",
    val ollamaPort: Int = 11434,
    val ollamaModel: String = "qwen3.5:4b",
    val flaskBaseUrl: String = "http://192.168.1.100:5000/",
    val avatarUri: String? = null,
    val avatarsByUser: Map<String, String>? = emptyMap()
) {
    fun getAvatarFor(userKey: String): String? = avatarsByUser?.get(userKey)
}

class AdminSettingsManager(context: Context) {

    private val prefs = context.getSharedPreferences("smart_fitness_admin", Context.MODE_PRIVATE)
    private val gson = Gson()

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AdminSettings> = _settings.asStateFlow()

    fun verifyPin(pin: String): Boolean = pin.trim() == ADMIN_PIN

    fun updateFlaskSettings(useFlaskServer: Boolean, flaskBaseUrl: String) {
        save(
            _settings.value.copy(
                useFlaskServer = useFlaskServer,
                flaskBaseUrl = flaskBaseUrl.trim().ifBlank { "http://192.168.1.100:5000/" }
            )
        )
    }

    fun updateOllamaSettings(
        useOllamaServer: Boolean,
        ollamaHost: String,
        ollamaPort: Int,
        ollamaModel: String
    ) {
        save(
            _settings.value.copy(
                useOllamaServer = useOllamaServer,
                ollamaHost = ollamaHost.trim().ifBlank { "192.168.1.100" },
                ollamaPort = ollamaPort.coerceIn(1, 65535),
                ollamaModel = ollamaModel.trim().ifBlank { "qwen2.5:3b" }
            )
        )
    }

    fun updateServerSettings(
        useFlaskServer: Boolean,
        useOllamaServer: Boolean,
        ollamaHost: String,
        ollamaPort: Int,
        ollamaModel: String,
        flaskBaseUrl: String
    ) {
        save(
            _settings.value.copy(
                useFlaskServer = useFlaskServer,
                useOllamaServer = useOllamaServer,
                ollamaHost = ollamaHost.trim().ifBlank { "192.168.1.100" },
                ollamaPort = ollamaPort.coerceIn(1, 65535),
                ollamaModel = ollamaModel.trim().ifBlank { "qwen2.5:3b" },
                flaskBaseUrl = flaskBaseUrl.trim().ifBlank { "http://192.168.1.100:5000/" }
            )
        )
    }

    fun saveAvatarFor(userKey: String, path: String?) {
        val updated = (_settings.value.avatarsByUser ?: emptyMap()).toMutableMap()
        if (path == null) updated.remove(userKey) else updated[userKey] = path
        save(_settings.value.copy(avatarsByUser = updated))
    }

    private fun save(newSettings: AdminSettings) {
        _settings.value = newSettings
        prefs.edit().putString(KEY_ADMIN, gson.toJson(newSettings)).apply()
    }

    private fun load(): AdminSettings {
        val raw = prefs.getString(KEY_ADMIN, null) ?: return AdminSettings()
        val parsed = runCatching { gson.fromJson(raw, AdminSettings::class.java) }
            .getOrDefault(AdminSettings())
        return parsed.copy(avatarsByUser = parsed.avatarsByUser ?: emptyMap())
    }

    companion object {
        const val ADMIN_PIN = "1234"
        private const val KEY_ADMIN = "admin_settings_v1"
    }
}

class DynamicAiAdvisorService(
    private val adminSettings: AdminSettingsManager,
    private val stub: StubAiAdvisorService,
    private val ollama: OllamaNetworkClient
) : IAiAdvisorService {

    suspend fun checkOllamaReachable(host: String, port: Int): Pair<Boolean, String> =
        ollama.checkHealth(host, port)

    private fun syncOllamaConfig() {
        val cfg = adminSettings.settings.value
        ollama.overrideHost = cfg.ollamaHost
        ollama.port = cfg.ollamaPort
        ollama.modelName = cfg.ollamaModel
    }

    override suspend fun requestLoadFactor(context: AiWorkoutContext): AiLoadRecommendation {
        return if (!adminSettings.settings.value.useOllamaServer) {
            stub.requestLoadFactor(context)
        } else {
            syncOllamaConfig()
            ollama.requestLoadFactor(context)
        }
    }

    override suspend fun generateDailyMealPlan(context: AiNutritionContext): AiMealPlanResult {
        return if (!adminSettings.settings.value.useOllamaServer) {
            stub.generateDailyMealPlan(context)
        } else {
            syncOllamaConfig()
            ollama.generateDailyMealPlan(context)
        }
    }

    override suspend fun requestOverLimitAdvice(
        profile: UserProfile,
        consumedKcal: Int,
        targetKcal: Int,
        stepsToday: Int,
        hadWorkoutToday: Boolean
    ): String {
        return if (!adminSettings.settings.value.useOllamaServer) {
            stub.requestOverLimitAdvice(profile, consumedKcal, targetKcal, stepsToday, hadWorkoutToday)
        } else {
            syncOllamaConfig()
            ollama.requestOverLimitAdvice(profile, consumedKcal, targetKcal, stepsToday, hadWorkoutToday)
        }
    }
}

class DynamicCloudBackupService(
    private val adminSettings: AdminSettingsManager,
    private val stub: StubCloudBackupService,
    private val realService: CloudSyncService
) : ICloudBackup {

    suspend fun checkUrlReachable(targetUrl: String): Pair<Boolean, String> =
        realService.checkHealthForUrl(targetUrl)

    override var serverBaseUrl: String
        get() = adminSettings.settings.value.flaskBaseUrl
        set(value) {
            realService.serverBaseUrl = value
        }

    override fun isNetworkAvailable(): Boolean {
        return if (!adminSettings.settings.value.useFlaskServer) {
            false
        } else {
            realService.isNetworkAvailable()
        }
    }

    suspend fun checkServerReachable(): Boolean {
        val cfg = adminSettings.settings.value
        if (!cfg.useFlaskServer) return false
        realService.serverBaseUrl = cfg.flaskBaseUrl
        return realService.checkHealth()
    }

    override suspend fun uploadBackupToServer(userKey: String, payload: BackupPayload): Result<String> {
        val cfg = adminSettings.settings.value
        return if (!cfg.useFlaskServer) {
            stub.uploadBackupToServer(userKey, payload)
        } else {
            realService.serverBaseUrl = cfg.flaskBaseUrl
            realService.uploadBackupToServer(userKey, payload)
        }
    }

    override suspend fun restoreProfileFromServer(userKey: String): Result<BackupPayload> {
        val cfg = adminSettings.settings.value
        return if (!cfg.useFlaskServer) {
            stub.restoreProfileFromServer(userKey)
        } else {
            realService.serverBaseUrl = cfg.flaskBaseUrl
            realService.restoreProfileFromServer(userKey)
        }
    }

    override suspend fun uploadAvatarToServer(userKey: String, imageFile: File): Result<Unit> {
        val cfg = adminSettings.settings.value
        return if (!cfg.useFlaskServer) {
            stub.uploadAvatarToServer(userKey, imageFile)
        } else {
            realService.serverBaseUrl = cfg.flaskBaseUrl
            realService.uploadAvatarToServer(userKey, imageFile)
        }
    }

    override suspend fun downloadAvatarFromServer(userKey: String, targetFile: File): Result<File> {
        val cfg = adminSettings.settings.value
        return if (!cfg.useFlaskServer) {
            stub.downloadAvatarFromServer(userKey, targetFile)
        } else {
            realService.serverBaseUrl = cfg.flaskBaseUrl
            realService.downloadAvatarFromServer(userKey, targetFile)
        }
    }


}