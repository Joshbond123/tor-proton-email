package com.example.proton

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import uniffi.mail_uniffi.DeviceInfo
import uniffi.mail_uniffi.DeviceInfoProvider
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/**
 * Privacy-minimized [DeviceInfoProvider] for Proton Rust Core.
 * Avoids reading hardware ANDROID_ID or enumerating installed keyboard packages.
 */
class TorProtonDeviceInfoProvider(
    private val context: Context
) : DeviceInfoProvider {

    private val prefs by lazy {
        context.getSharedPreferences("tor_proton_device_id", Context.MODE_PRIVATE)
    }

    private val appScopedUuid: String by lazy {
        prefs.getString("uuid", null) ?: UUID.randomUUID().toString().also { generated ->
            prefs.edit().putString("uuid", generated).apply()
        }
    }

    override suspend fun getDeviceInfo(): DeviceInfo {
        val locale = Locale.getDefault()
        val tz = TimeZone.getDefault()
        val nightMode = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        return DeviceInfo(
            language = locale.toLanguageTag(),
            timezone = tz.id,
            timezoneOffset = tz.rawOffset / 60_000,
            model = Build.MODEL ?: "Android",
            brand = Build.BRAND ?: "Android",
            codename = Build.DEVICE ?: "generic",
            uuid = appScopedUuid,
            country = locale.country.ifBlank { "US" },
            rooted = false,
            fontScale = context.resources.configuration.fontScale.toString(),
            storage = 0.0,
            darkMode = nightMode,
            keyboards = emptyList()
        )
    }
}
