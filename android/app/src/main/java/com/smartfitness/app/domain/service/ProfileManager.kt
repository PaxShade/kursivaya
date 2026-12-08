package com.smartfitness.app.domain.service

import com.smartfitness.app.data.local.*
import com.smartfitness.app.data.model.ProfileSyncStatus
import com.smartfitness.app.data.model.UserProfile
import com.smartfitness.app.data.remote.BackupPayload
import com.smartfitness.app.data.remote.ICloudBackup
import kotlinx.coroutines.flow.Flow
import java.io.File

data class ProfileSaveResult(
    val success: Boolean,
    val message: String,
    val syncStatus: ProfileSyncStatus
)

interface IProfileService {
    fun observeProfile(): Flow<UserProfile?>
    suspend fun saveAndSyncProfile(profile: UserProfile, syncWithServer: Boolean = true): ProfileSaveResult
    suspend fun syncPendingData(): ProfileSaveResult
    suspend fun syncPendingIfNeeded()
    suspend fun uploadAvatar(localFile: File): Result<Unit>
    suspend fun restoreFromServer(): Result<UserProfile>
}

class ProfileManager(
    private val userKey: String,
    private val dao: FitnessDao,
    private val cloudBackup: ICloudBackup,
    private val nutritionPrefsManager: NutritionPrefsManager,
    private val stepsManager: StepsManager,
    private val gymScheduleManager: GymScheduleManager,
    private val adminSettingsManager: AdminSettingsManager,
    private val filesDir: File
) : IProfileService {

    override fun observeProfile(): Flow<UserProfile?> = dao.observeProfile()

    override suspend fun saveAndSyncProfile(
        profile: UserProfile,
        syncWithServer: Boolean
    ): ProfileSaveResult {
        if (!profile.validateEntity()) {
            return ProfileSaveResult(
                success = false,
                message = "Проверьте корректность данных: имя не пустое, возраст 12–100, вес 25–300 кг, рост 100–250 см.",
                syncStatus = ProfileSyncStatus.DRAFT
            )
        }

        val localProfile = profile.copy(syncStatus = ProfileSyncStatus.SAVED_LOCALLY)
        dao.upsertProfile(localProfile)

        if (!syncWithServer) {
            return ProfileSaveResult(
                success = true,
                message = "Профиль сохранён локально (ИМТ: ${localProfile.calculateBodyMassIndex()}).",
                syncStatus = ProfileSyncStatus.SAVED_LOCALLY
            )
        }

        return uploadCurrentState(localProfile)
    }

    override suspend fun syncPendingData(): ProfileSaveResult {
        val profile = dao.getProfile()
            ?: return ProfileSaveResult(false, "Сначала заполните профиль.", ProfileSyncStatus.DRAFT)
        return uploadCurrentState(profile)
    }

    override suspend fun syncPendingIfNeeded() {
        val profile = dao.getProfile() ?: return
        if (profile.syncStatus == ProfileSyncStatus.WAITING_NETWORK && cloudBackup.isNetworkAvailable()) {
            uploadCurrentState(profile)
        }
    }

    override suspend fun uploadAvatar(localFile: File): Result<Unit> {
        return cloudBackup.uploadAvatarToServer(userKey, localFile)
    }

    private suspend fun uploadCurrentState(profile: UserProfile): ProfileSaveResult {
        if (!cloudBackup.isNetworkAvailable()) {
            val queued = profile.copy(syncStatus = ProfileSyncStatus.WAITING_NETWORK)
            dao.upsertProfile(queued)
            return ProfileSaveResult(
                success = true,
                message = "Профиль сохранён локально и поставлен в очередь синхронизации.",
                syncStatus = ProfileSyncStatus.WAITING_NETWORK
            )
        }

        val sessions = dao.getAllSessionsOnce()
        val plans = dao.getAllNutritionPlansOnce()
        val avatarPath = adminSettingsManager.settings.value.getAvatarFor(userKey)
        val avatarFile = avatarPath?.let { File(it) }?.takeIf { it.exists() }

        val payload = BackupPayload(
            userKey = userKey,
            profile = profile,
            sessions = sessions,
            nutritionPlans = plans,
            nutritionPrefs = nutritionPrefsManager.state.value,
            stepsState = stepsManager.state.value,
            locations = gymScheduleManager.locations.value,
            hasAvatar = avatarFile != null
        )

        val result = cloudBackup.uploadBackupToServer(userKey, payload)

        return if (result.isSuccess) {
            avatarFile?.let { cloudBackup.uploadAvatarToServer(userKey, it) }
            val synced = profile.copy(syncStatus = ProfileSyncStatus.SYNCED)
            dao.upsertProfile(synced)
            ProfileSaveResult(
                success = true,
                message = "Резервная копия сохранена на сервере Flask (тренировок: ${sessions.size}, рационов: ${plans.size}).",
                syncStatus = ProfileSyncStatus.SYNCED
            )
        } else {
            val queued = profile.copy(syncStatus = ProfileSyncStatus.WAITING_NETWORK)
            dao.upsertProfile(queued)
            ProfileSaveResult(
                success = true,
                message = "Сохранено локально. Сервер недоступен (${result.exceptionOrNull()?.message}).",
                syncStatus = ProfileSyncStatus.WAITING_NETWORK
            )
        }
    }

    override suspend fun restoreFromServer(): Result<UserProfile> {
        val result = cloudBackup.restoreProfileFromServer(userKey)
        val payload = result.getOrElse { return Result.failure(it) }

        val restoredProfile = payload.profile.copy(id = 1, syncStatus = ProfileSyncStatus.SYNCED)
        dao.upsertProfile(restoredProfile)

        // Восстанавливаем историю тренировок с перепривязкой ID
        if (payload.sessions.isNotEmpty()) {
            dao.clearWorkoutItems()
            dao.clearWorkoutSessions()
            payload.sessions.forEach { wrapper ->
                val newSessionId = dao.insertSession(wrapper.session.copy(id = 0)).toInt()
                val remappedItems = wrapper.items.map { it.copy(id = 0, sessionId = newSessionId) }
                if (remappedItems.isNotEmpty()) dao.insertWorkoutItems(remappedItems)
            }
        }

        // Восстанавливаем историю питания с перепривязкой ID
        if (payload.nutritionPlans.isNotEmpty()) {
            dao.clearMealItems()
            dao.clearNutritionPlans()
            payload.nutritionPlans.forEach { wrapper ->
                val newPlanId = dao.insertNutritionPlan(wrapper.plan.copy(id = 0)).toInt()
                val remappedMeals = wrapper.meals.map { it.copy(id = 0, planId = newPlanId) }
                if (remappedMeals.isNotEmpty()) dao.insertMealItems(remappedMeals)
            }
        }

        payload.nutritionPrefs?.let { nutritionPrefsManager.replaceState(it) }
        payload.stepsState?.let { stepsManager.restoreStepsData(it) }
        if (payload.locations.isNotEmpty()) {
            gymScheduleManager.replaceLocations(payload.locations)
        }

        if (payload.hasAvatar) {
            val targetAvatar = File(filesDir, "avatar_${userKey}_restored.jpg")
            cloudBackup.downloadAvatarFromServer(userKey, targetAvatar).onSuccess { file ->
                adminSettingsManager.saveAvatarFor(userKey, file.absolutePath)
            }
        }

        return Result.success(restoredProfile)
    }
}