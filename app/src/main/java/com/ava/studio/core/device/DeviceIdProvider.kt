package com.ava.studio.core.device

import android.content.Context
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.ava.studio.di.AvaFilesDir
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * شناسهٔ پایدار دستگاه — UUIDv4 که یک‌بار تولید و در DataStore ذخیره می‌شود.
 *
 * عمداً هیچ شناسهٔ سخت‌افزاری (IMEI/ANDROID_ID/serial) خوانده نمی‌شود؛ سرور
 * فقط یک رشتهٔ فرمت^[A-Za-z0-9_\-.:]{6,64}$ می‌پذیرد و تنها برای نمایش دستگاه
 * در پنل استفاده می‌کند. UUID پایدار، نصب مجدد با همان profile را هم پوشش
 * می‌دهد (سازگاری: docs/integration/DEVICE_FLOW.md).
 */
@Singleton
class DeviceIdProvider @Inject constructor(
    @AvaFilesDir filesDir: File
) {
    private val ioScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val key = stringPreferencesKey("device_uuid_v4")
    private val mutex = Mutex()

    private val store: DataStore<Preferences> = PreferenceDataStoreFactory.create(
        scope = ioScope
    ) { File(filesDir, "ava_device.preferences_pb") }

    @Volatile
    private var cached: String? = null

    suspend fun deviceId(): String {
        cached?.let { return it }
        return mutex.withLock {
            cached?.let { return it }
            val existing = store.data.first()[key]
            val id = if (existing != null && UUID_PATTERN.matches(existing)) {
                existing
            } else {
                val fresh = UUID.randomUUID().toString()
                store.edit { it[key] = fresh }
                fresh
            }
            cached = id
            id
        }
    }

    /** نام نمایشی صرفاً برای پنل — بدون دادهٔ حساس سخت‌افزاری. */
    fun displayName(): String = runCatching {
        "${Build.MANUFACTURER ?: "?"} ${Build.MODEL ?: "?"}".trim().take(64)
    }.getOrDefault("اندروید")

    fun osLabel(): String = "Android ${Build.VERSION.RELEASE ?: "?"}"

    companion object {
        /** همان قاعدهٔ Validator سمت سرور (device.uuid). */
        val UUID_PATTERN = Regex("^[A-Za-z0-9_\\-.:]{6,64}$")
    }
}
