import java.io.File
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.10"
    id("com.google.devtools.ksp") version "2.3.6"
}

val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) {
        keystorePropsFile.inputStream().use { load(it) }
    }
}

android {
    namespace = "com.smartfitness.app"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.smartfitness.app"
        minSdk = 26
        targetSdk = 37
        versionCode = 10
        versionName = "1.4.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures {
        compose = true
    }

    signingConfigs {
        create("release") {
            if (keystorePropsFile.exists()) {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = if (keystorePropsFile.exists()) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
            isMinifyEnabled = false
            isShrinkResources = false
            optimization {
                enable = false
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)

    // Jetpack Compose + Material Design 3 (UI_Presentation)
    val composeBom = platform("androidx.compose:compose-bom:2025.05.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.navigation:navigation-compose:2.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.0")

    // Локальная БД Room / SQLite (RoomDataAccess -> fitness_app.db)
    val roomVersion = "2.7.1"
    implementation("androidx.room:room-runtime:$roomVersion")
    implementation("androidx.room:room-ktx:$roomVersion")
    ksp("androidx.room:room-compiler:$roomVersion")

    // Сеть для Ollama REST API и бэкапа (OllamaAiClient / CloudSyncModule)
    implementation("com.squareup.retrofit2:retrofit:2.11.0")
    implementation("com.squareup.retrofit2:converter-gson:2.11.0")
    implementation("com.squareup.okhttp3:logging-interceptor:4.12.0")

    // Графики прогресса (MPAndroidChart_Lib)
    implementation("com.github.PhilJay:MPAndroidChart:v3.1.0")

    // Асинхронность (Coroutines & Flow)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.1")

    implementation("androidx.work:work-runtime-ktx:2.9.1")
}

tasks.register("publishUpdate") {
    group = "publishing"
    description = "Собирает подписанный release APK, обновляет apk/version.json и пушит на GitHub"

    val buildVariant = "release"
    val githubUser = "PaxShade"          // Замените на ваш логин GitHub
    val githubRepo = "kursivaya"          // Замените на название репозитория
    val gitBranch = "main"
    val apkFolderName = "apk"
    val apkTargetName = "SmartFit-latest.apk"
    val autoPushToGithub = true

    val parentDir = rootProject.projectDir.parentFile
    val updatesRepoDir = if (File(parentDir, ".git").exists()) {
        parentDir
    } else {
        File(parentDir, githubRepo)
    }

    val changelogFile = File(rootProject.projectDir, "changelog.txt")
    val vCode = android.defaultConfig.versionCode ?: 1
    val vName = android.defaultConfig.versionName ?: "1.0.0"
    val apkProvider = layout.buildDirectory.file("outputs/apk/$buildVariant/app-$buildVariant.apk")

    dependsOn("assemble${buildVariant.replaceFirstChar { it.uppercase() }}")

    doLast {
        val sourceApk = apkProvider.get().asFile
        require(sourceApk.exists()) { "APK не найден: ${sourceApk.absolutePath}" }
        require(updatesRepoDir.exists()) {
            "Папка репозитория не найдена: ${updatesRepoDir.absolutePath}"
        }

        val apkSubDir = File(updatesRepoDir, apkFolderName).apply { mkdirs() }
        val targetApk = File(apkSubDir, apkTargetName)
        sourceApk.copyTo(targetApk, overwrite = true)

        val rawChangelog = if (changelogFile.exists()) {
            changelogFile.readText(Charsets.UTF_8).trim()
        } else {
            "Исправления ошибок и улучшения."
        }
        val escapedChangelog = rawChangelog
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\r\n", "\\n")
            .replace("\n", "\\n")

        val apkUrl = "https://raw.githubusercontent.com/$githubUser/$githubRepo/$gitBranch/$apkFolderName/$apkTargetName"
        val jsonContent = """
            {
              "versionCode": $vCode,
              "versionName": "$vName",
              "changelog": "$escapedChangelog",
              "apkUrl": "$apkUrl"
            }
        """.trimIndent() + "\n"
        File(apkSubDir, "version.json").writeText(jsonContent, Charsets.UTF_8)

        println("Собрано обновление v$vName (versionCode=$vCode) в ${apkSubDir.absolutePath}")

        if (autoPushToGithub) {
            require(File(updatesRepoDir, ".git").exists()) {
                "В папке ${updatesRepoDir.absolutePath} нет .git — проверьте путь к репозиторию."
            }

            fun runGit(vararg args: String): Int =
                ProcessBuilder(listOf("git") + args)
                    .directory(updatesRepoDir)
                    .inheritIO()
                    .start()
                    .waitFor()

            val apkRelPath = "$apkFolderName/$apkTargetName"
            val jsonRelPath = "$apkFolderName/version.json"

            runGit("pull", "--rebase", "origin", gitBranch)
            check(runGit("add", "--", apkRelPath, jsonRelPath) == 0) { "Ошибка git add" }

            val commitCode = runGit(
                "commit", "-m", "Release v$vName (code $vCode)", "--", apkRelPath, jsonRelPath
            )
            if (commitCode == 0) {
                check(runGit("push", "origin", gitBranch) == 0) {
                    "Ошибка git push. Проверьте доступ к GitHub и имя ветки ($gitBranch)."
                }
                println("Обновление v$vName успешно опубликовано на GitHub.")
            } else {
                println("В папке apk/ нет новых изменений для коммита.")
            }
        }
    }
}