package com.smartfitness.app.data.local

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

data class LocalUserAccount(
    val login: String,
    val name: String,
    val email: String,
    val password: String
)

class AuthManager(context: Context) {
    private val prefs = context.getSharedPreferences("smart_fitness_auth", Context.MODE_PRIVATE)
    private val gson = Gson()

    fun isLoggedIn(): Boolean = prefs.getBoolean(KEY_LOGGED_IN, false)
    fun isGuest(): Boolean = prefs.getBoolean(KEY_IS_GUEST, false)
    fun isTestAccount(): Boolean = getCurrentUserKey() == TEST_LOGIN
    fun getCurrentUserKey(): String = prefs.getString(KEY_CURRENT_KEY, GUEST_KEY) ?: GUEST_KEY
    fun getSavedLogin(): String = prefs.getString(KEY_LOGIN, "") ?: ""
    fun getSavedName(): String = prefs.getString(KEY_NAME, "") ?: ""
    fun getSavedEmail(): String = prefs.getString(KEY_EMAIL, "") ?: ""

    fun register(login: String, name: String, email: String, password: String): Result<Unit> {
        val cleanLogin = login.trim().lowercase()
        val cleanName = name.trim()
        val cleanEmail = email.trim().lowercase()

        if (cleanLogin.length < 3 || !cleanLogin.matches(Regex("^[a-z0-9_.-]+$"))) {
            return Result.failure(
                IllegalArgumentException("Логин: от 3 символов (латиница, цифры, точки или _)")
            )
        }
        if (cleanLogin == TEST_LOGIN || cleanLogin == GUEST_KEY) {
            return Result.failure(IllegalArgumentException("Логин «$cleanLogin» зарезервирован"))
        }
        if (cleanName.length < 2) {
            return Result.failure(IllegalArgumentException("Введите имя (минимум 2 символа)"))
        }
        if (!cleanEmail.contains("@") || !cleanEmail.contains(".")) {
            return Result.failure(IllegalArgumentException("Введите корректный e-mail"))
        }
        if (password.length < 4) {
            return Result.failure(IllegalArgumentException("Пароль должен быть не короче 4 символов"))
        }

        val accounts = loadAccounts().toMutableList()
        if (accounts.any { it.login == cleanLogin }) {
            return Result.failure(IllegalArgumentException("Пользователь с логином «$cleanLogin» уже существует"))
        }

        accounts.add(LocalUserAccount(cleanLogin, cleanName, cleanEmail, password))
        saveAccounts(accounts)

        prefs.edit()
            .putString(KEY_CURRENT_KEY, cleanLogin)
            .putString(KEY_LOGIN, cleanLogin)
            .putString(KEY_NAME, cleanName)
            .putString(KEY_EMAIL, cleanEmail)
            .putBoolean(KEY_IS_GUEST, false)
            .putBoolean(KEY_LOGGED_IN, true)
            .apply()

        return Result.success(Unit)
    }

    fun login(loginInput: String, password: String): Result<Unit> {
        val cleanLogin = loginInput.trim().lowercase()

        // Предзарегистрированный тестовый аккаунт
        if (cleanLogin == TEST_LOGIN && password == TEST_PASSWORD) {
            prefs.edit()
                .putString(KEY_CURRENT_KEY, TEST_LOGIN)
                .putString(KEY_LOGIN, TEST_LOGIN)
                .putString(KEY_NAME, TEST_NAME)
                .putString(KEY_EMAIL, TEST_EMAIL)
                .putBoolean(KEY_IS_GUEST, false)
                .putBoolean(KEY_LOGGED_IN, true)
                .apply()
            return Result.success(Unit)
        }

        val account = loadAccounts().firstOrNull {
            (it.login == cleanLogin || it.email == cleanLogin) && it.password == password
        } ?: return Result.failure(IllegalArgumentException("Неверный логин или пароль"))

        prefs.edit()
            .putString(KEY_CURRENT_KEY, account.login)
            .putString(KEY_LOGIN, account.login)
            .putString(KEY_NAME, account.name)
            .putString(KEY_EMAIL, account.email)
            .putBoolean(KEY_IS_GUEST, false)
            .putBoolean(KEY_LOGGED_IN, true)
            .apply()

        return Result.success(Unit)
    }

    fun loginAsGuest() {
        prefs.edit()
            .putString(KEY_CURRENT_KEY, GUEST_KEY)
            .putString(KEY_LOGIN, "")
            .putString(KEY_NAME, "")
            .putString(KEY_EMAIL, "")
            .putBoolean(KEY_IS_GUEST, true)
            .putBoolean(KEY_LOGGED_IN, true)
            .apply()
    }

    fun logout() {
        prefs.edit().putBoolean(KEY_LOGGED_IN, false).apply()
    }

    private fun loadAccounts(): List<LocalUserAccount> {
        val raw = prefs.getString(KEY_ACCOUNTS, null)
        if (!raw.isNullOrBlank()) {
            return runCatching {
                val type = object : TypeToken<List<LocalUserAccount>>() {}.type
                gson.fromJson<List<LocalUserAccount>>(raw, type) ?: emptyList()
            }.getOrDefault(emptyList())
        }
        // Мягкий перенос старого одиночного аккаунта, если был создан ранее
        val oldLogin = prefs.getString(KEY_LOGIN, null)
        val oldPass = prefs.getString(KEY_PASSWORD, null)
        return if (!oldLogin.isNullOrBlank() && !oldPass.isNullOrBlank() && oldLogin != TEST_LOGIN) {
            listOf(
                LocalUserAccount(
                    login = oldLogin,
                    name = prefs.getString(KEY_NAME, oldLogin) ?: oldLogin,
                    email = prefs.getString(KEY_EMAIL, "") ?: "",
                    password = oldPass
                )
            )
        } else {
            emptyList()
        }
    }

    private fun saveAccounts(list: List<LocalUserAccount>) {
        prefs.edit().putString(KEY_ACCOUNTS, gson.toJson(list)).apply()
    }

    companion object {
        const val TEST_LOGIN = "admin"
        const val TEST_PASSWORD = "admin"
        const val TEST_NAME = "Андрей (Тест)"
        const val TEST_EMAIL = "test@smartfit.ru"
        const val GUEST_KEY = "guest"

        private const val KEY_ACCOUNTS = "accounts_json_v2"
        private const val KEY_CURRENT_KEY = "current_user_key"
        private const val KEY_LOGGED_IN = "logged_in"
        private const val KEY_IS_GUEST = "is_guest"
        private const val KEY_LOGIN = "login"
        private const val KEY_NAME = "name"
        private const val KEY_EMAIL = "email"
        private const val KEY_PASSWORD = "password"
    }
}