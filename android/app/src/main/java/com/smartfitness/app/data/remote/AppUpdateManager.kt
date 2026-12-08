package com.smartfitness.app.data.remote

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

data class RemoteVersionInfo(
    val versionCode: Long = 0L,
    val versionName: String = "",
    val changelog: String = "",
    val apkUrl: String = ""
)

data class DownloadProgress(
    val progress: Float,      // 0f..1f (или -1f, если сервер не отдал размер)
    val downloadedMb: Float,
    val totalMb: Float
)

class AppUpdateManager(
    private val context: Context,
    private val versionJsonUrl: String = VERSION_JSON_URL
) {
    private val gson = Gson()

    private val checkClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .build()

    private val downloadClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    fun getCurrentVersionCode(): Long {
        val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(0)
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0)
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkgInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            pkgInfo.versionCode.toLong()
        }
    }

    fun getCurrentVersionName(): String {
        val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(0)
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0)
        }
        return pkgInfo.versionName ?: "1.0.0"
    }

    fun getFormattedVersion(): String =
        "Версия ${getCurrentVersionName()} (${getCurrentVersionCode()})"

    suspend fun checkForUpdateDetailed(): Result<RemoteVersionInfo?> = withContext(Dispatchers.IO) {
        try {
            val urlWithNoCache = "$versionJsonUrl?t=${System.currentTimeMillis()}"
            val request = Request.Builder()
                .url(urlWithNoCache)
                .header("Cache-Control", "no-cache")
                .build()

            checkClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException("HTTP ${response.code}"))
                }
                val body = response.body?.string()
                    ?: return@withContext Result.failure(IllegalStateException("Пустой ответ сервера"))
                val remote = gson.fromJson(body, RemoteVersionInfo::class.java)
                if (remote.versionCode > getCurrentVersionCode() && remote.apkUrl.startsWith("http")) {
                    Result.success(remote)
                } else {
                    Result.success(null)
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun checkForUpdate(): RemoteVersionInfo? = withContext(Dispatchers.IO) {
        try {
            // Добавляем timestamp, чтобы GitHub Raw не отдавал устаревший кэш
            val urlWithNoCache = "$versionJsonUrl?t=${System.currentTimeMillis()}"
            val request = Request.Builder()
                .url(urlWithNoCache)
                .header("Cache-Control", "no-cache")
                .build()

            checkClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val body = response.body?.string() ?: return@withContext null
                val remote = gson.fromJson(body, RemoteVersionInfo::class.java)
                if (remote.versionCode > getCurrentVersionCode() && remote.apkUrl.startsWith("http")) {
                    remote
                } else {
                    null
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun downloadApk(
        apkUrl: String,
        onProgress: (DownloadProgress) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            val targetFile = File(dir, "smartfit_update.apk")
            if (targetFile.exists()) targetFile.delete()

            val request = Request.Builder().url(apkUrl).build()
            downloadClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException("Сервер вернул HTTP ${response.code}"))
                }
                val body = response.body
                    ?: return@withContext Result.failure(IllegalStateException("Пустой файл ответа"))
                val totalBytes = body.contentLength()
                val totalMb = if (totalBytes > 0) totalBytes / (1024f * 1024f) else 0f

                body.byteStream().use { input ->
                    targetFile.outputStream().use { output ->
                        val buffer = ByteArray(8192)
                        var downloaded = 0L
                        var lastUiUpdate = 0L
                        var read: Int
                        while (input.read(buffer).also { read = it } != -1) {
                            output.write(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastUiUpdate >= 100L || downloaded == totalBytes) {
                                lastUiUpdate = now
                                val downloadedMb = downloaded / (1024f * 1024f)
                                val fraction = if (totalBytes > 0) {
                                    (downloaded.toFloat() / totalBytes).coerceIn(0f, 1f)
                                } else {
                                    -1f
                                }
                                onProgress(DownloadProgress(fraction, downloadedMb, totalMb))
                            }
                        }
                    }
                }
            }
            Result.success(targetFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun canInstallPackages(): Boolean = context.packageManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    fun launchInstaller(apkFile: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
    }

    companion object {
        // Вставь сюда свою ссылку на version.json из GitHub Raw
        const val VERSION_JSON_URL =
            "https://raw.githubusercontent.com/PaxShade/kursivaya/refs/heads/main/apk/version.json"
    }
}