package com.smartfitness.app.data.remote

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.smartfitness.app.data.local.NutritionPreferences
import com.smartfitness.app.data.local.StepsState
import com.smartfitness.app.data.model.NutritionPlanWithMeals
import com.smartfitness.app.data.model.TrainingLocation
import com.smartfitness.app.data.model.UserProfile
import com.smartfitness.app.data.model.WorkoutSessionWithItems
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.*
import java.io.File
import java.util.concurrent.TimeUnit

data class BackupPayload(
    val userKey: String = "default",
    val profile: UserProfile,
    val sessions: List<WorkoutSessionWithItems> = emptyList(),
    val nutritionPlans: List<NutritionPlanWithMeals> = emptyList(),
    val nutritionPrefs: NutritionPreferences? = null,
    val stepsState: StepsState? = null,
    val locations: List<TrainingLocation> = emptyList(),
    val hasAvatar: Boolean = false,
    val syncedAt: String? = null
)

data class BackupResponse(
    val status: String,
    val syncedAt: String
)

interface FlaskBackupApi {
    @GET("api/health")
    suspend fun health(): Response<Any>

    @POST("api/backup/{userKey}")
    suspend fun uploadBackup(
        @Path("userKey") userKey: String,
        @Body payload: BackupPayload
    ): Response<BackupResponse>

    @GET("api/backup/{userKey}")
    suspend fun restoreBackup(
        @Path("userKey") userKey: String
    ): Response<BackupPayload>

    @Multipart
    @POST("api/avatar/{userKey}")
    suspend fun uploadAvatar(
        @Path("userKey") userKey: String,
        @Part file: MultipartBody.Part
    ): Response<Any>

    @GET("api/avatar/{userKey}")
    suspend fun downloadAvatar(
        @Path("userKey") userKey: String
    ): Response<ResponseBody>
}

interface ICloudBackup {
    var serverBaseUrl: String
    fun isNetworkAvailable(): Boolean
    suspend fun uploadBackupToServer(userKey: String, payload: BackupPayload): Result<String>
    suspend fun restoreProfileFromServer(userKey: String): Result<BackupPayload>
    suspend fun uploadAvatarToServer(userKey: String, imageFile: File): Result<Unit>
    suspend fun downloadAvatarFromServer(userKey: String, targetFile: File): Result<File>
}

class CloudSyncService(
    private val context: Context,
    override var serverBaseUrl: String = "http://192.168.1.100:5000/"
) : ICloudBackup {

    private fun buildApi(targetUrl: String = serverBaseUrl): FlaskBackupApi {
        val normalizedUrl = targetUrl.trim().let { url ->
            val withScheme = if (url.startsWith("http://") || url.startsWith("https://")) url else "http://$url"
            if (withScheme.endsWith("/")) withScheme else "$withScheme/"
        }

        val client = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()

        return Retrofit.Builder()
            .baseUrl(normalizedUrl)
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(FlaskBackupApi::class.java)
    }

    suspend fun checkHealthForUrl(targetUrl: String): Pair<Boolean, String> {
        if (!isNetworkAvailable()) {
            return false to "Нет подключения к интернету на устройстве."
        }
        return try {
            val response = buildApi(targetUrl).health()
            if (response.isSuccessful) {
                true to "Сервер Flask доступен и отвечает (HTTP ${response.code()})."
            } else {
                false to "Сервер Flask вернул ошибку HTTP ${response.code()}."
            }
        } catch (e: Exception) {
            false to "Flask недоступен: ${e.localizedMessage ?: e.javaClass.simpleName}"
        }
    }

    override fun isNetworkAvailable(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    suspend fun checkHealth(): Boolean = isNetworkAvailable() && try {
        buildApi().health().isSuccessful
    } catch (_: Exception) {
        false
    }

    override suspend fun uploadBackupToServer(userKey: String, payload: BackupPayload): Result<String> {
        if (!isNetworkAvailable()) {
            return Result.failure(IllegalStateException("Нет подключения к сети"))
        }
        return try {
            val response = buildApi().uploadBackup(userKey, payload)
            if (response.isSuccessful && response.body() != null) {
                Result.success(response.body()!!.syncedAt)
            } else {
                Result.failure(IllegalStateException("Ошибка сервера: HTTP ${response.code()}"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun restoreProfileFromServer(userKey: String): Result<BackupPayload> {
        if (!isNetworkAvailable()) {
            return Result.failure(IllegalStateException("Нет подключения к сети"))
        }
        return try {
            val response = buildApi().restoreBackup(userKey)
            val body = response.body()
            if (response.isSuccessful && body != null) {
                Result.success(body)
            } else {
                Result.failure(IllegalStateException("Резервная копия не найдена (HTTP ${response.code()})"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun uploadAvatarToServer(userKey: String, imageFile: File): Result<Unit> {
        if (!isNetworkAvailable()) {
            return Result.failure(IllegalStateException("Нет подключения к сети"))
        }
        if (!imageFile.exists()) {
            return Result.failure(IllegalArgumentException("Файл фото не найден"))
        }
        return try {
            val body = imageFile.asRequestBody("image/jpeg".toMediaTypeOrNull())
            val part = MultipartBody.Part.createFormData("file", imageFile.name, body)
            val response = buildApi().uploadAvatar(userKey, part)
            if (response.isSuccessful) Result.success(Unit)
            else Result.failure(IllegalStateException("Ошибка загрузки фото: HTTP ${response.code()}"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun downloadAvatarFromServer(userKey: String, targetFile: File): Result<File> {
        if (!isNetworkAvailable()) {
            return Result.failure(IllegalStateException("Нет подключения к сети"))
        }
        return try {
            val response = buildApi().downloadAvatar(userKey)
            val body = response.body()
            if (response.isSuccessful && body != null) {
                body.byteStream().use { input ->
                    targetFile.outputStream().use { output -> input.copyTo(output) }
                }
                Result.success(targetFile)
            } else {
                Result.failure(IllegalStateException("Фото на сервере не найдено (HTTP ${response.code()})"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}