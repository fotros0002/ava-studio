package com.ava.studio.core.security

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.ava.studio.di.AvaFilesDir
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** وضعیت نشست — فقط منبع محلی حقیقت دربارهٔ «لاگین بودن». */
sealed interface SessionState {
    data object Loading : SessionState
    data object LoggedOut : SessionState
    data class LoggedIn(val userId: Int, val phone: String) : SessionState
}

/**
 * ذخیره‌سازی امن توکن + وضعیت نشست.
 *
 * توکن هرگز در لاگ، ANR report یا crash reporter نوشته نمی‌شود (مأموریت §16).
 * DataStore خصوصی اپ (فایل app-private) — طبق جدول سازگاری بک‌اند
 * (EncryptedSharedPreferences یا DataStore؛ DataStore برای پایداری بین نسخه‌ها
 * و تست‌پذیری JVM انتخاب شد).
 */
@Singleton
class SessionManager @Inject constructor(
    @AvaFilesDir filesDir: File
) {
    private object Keys {
        val TOKEN = stringPreferencesKey("token")
        val EXPIRES = longPreferencesKey("expires_at_ms")
        val USER_ID = intPreferencesKey("user_id")
        val PHONE = stringPreferencesKey("phone")
    }

    private val ioScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val store: DataStore<Preferences> = PreferenceDataStoreFactory.create(
        scope = ioScope
    ) { File(filesDir, "ava_session.preferences_pb") }

    private val _state = MutableStateFlow<SessionState>(SessionState.Loading)
    val state: StateFlow<SessionState> = _state.asStateFlow()

    /** توکن جاری بدون تعلیق — برای interceptor (نخ‌های OkHttp). */
    @Volatile
    private var cachedToken: String? = null

    /** جلوگیری از دو refresh هم‌زمان روی 401های موازی. */
    val refreshMutex = Mutex()

    /** در AvaApplication.onCreate صدا زده می‌شود تا وضعیت از دیسک بخواند. */
    suspend fun initSession() {
        val p = runCatching {
            store.data.catch { emit(emptyPreferences()) }.first()
        }.getOrDefault(emptyPreferences())
        cachedToken = p[Keys.TOKEN]
        val userId = p[Keys.USER_ID]
        val phone = p[Keys.PHONE]
        _state.value = if (cachedToken != null && userId != null) {
            SessionState.LoggedIn(userId, phone ?: "")
        } else {
            SessionState.LoggedOut
        }
    }

    /** توکن برای interceptor — بلاک‌کنندهٔ کوتاه فقط نخ‌های بارگیری OkHttp. */
    fun tokenBlocking(): String? {
        if (cachedToken == null && _state.value == SessionState.Loading) {
            cachedToken = runBlocking {
                runCatching { store.data.catch { emit(emptyPreferences()) }.first()[Keys.TOKEN] }.getOrNull()
            }
        }
        return cachedToken
    }

    fun tokenForRequest(): String? = cachedToken

    suspend fun save(token: String, expiresAtMs: Long, userId: Int, phone: String) {
        cachedToken = token
        store.edit {
            it[Keys.TOKEN] = token
            it[Keys.EXPIRES] = expiresAtMs
            it[Keys.USER_ID] = userId
            it[Keys.PHONE] = phone
        }
        _state.value = SessionState.LoggedIn(userId, phone)
    }

    /**
     * ذخیرهٔ توکن تازهٔ refresh بدون تغییر کاربر — هویت فعلی حفظ می‌شود.
     * اگر نشست قبلاً پاک شده باشد، کاری انجام نمی‌دهد.
     */
    suspend fun saveRefreshedToken(token: String, expiresAtMs: Long) {
        val current = _state.value
        if (current is SessionState.LoggedIn) {
            cachedToken = token
            store.edit {
                it[Keys.TOKEN] = token
                it[Keys.EXPIRES] = expiresAtMs
                it[Keys.USER_ID] = current.userId
                it[Keys.PHONE] = current.phone
            }
        }
    }

    suspend fun clear() {
        cachedToken = null
        store.edit { it.clear() }
        _state.value = SessionState.LoggedOut
    }
}
