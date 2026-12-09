package com.example.tor

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.torPrefsDataStore by preferencesDataStore(name = "tor_proton_preferences")

enum class ThemePreference { SYSTEM, DARK, LIGHT }

data class TorUserPreferences(
    val transportMode: TorTransportMode = TorTransportMode.AUTOMATIC,
    val obfs4Bridges: String = "",
    val webTunnelBridges: String = "",
    val customSnowflakeBridge: String = "",
    val blockRemoteEmailImages: Boolean = true,
    val themePreference: ThemePreference = ThemePreference.DARK
)

class TorSettingsStore(private val context: Context) {

    private object Keys {
        val TRANSPORT_MODE = stringPreferencesKey("transport_mode")
        val OBFS4_BRIDGES = stringPreferencesKey("obfs4_bridges")
        val WEBTUNNEL_BRIDGES = stringPreferencesKey("webtunnel_bridges")
        val SNOWFLAKE_BRIDGE = stringPreferencesKey("snowflake_bridge")
        val BLOCK_REMOTE_IMAGES = booleanPreferencesKey("block_remote_images")
        val THEME_PREFERENCE = stringPreferencesKey("theme_preference")
    }

    val preferencesFlow: Flow<TorUserPreferences> = context.torPrefsDataStore.data.map { prefs ->
        TorUserPreferences(
            transportMode = prefs[Keys.TRANSPORT_MODE]
                ?.let { runCatching { TorTransportMode.valueOf(it) }.getOrNull() }
                ?: TorTransportMode.AUTOMATIC,
            obfs4Bridges = prefs[Keys.OBFS4_BRIDGES] ?: "",
            webTunnelBridges = prefs[Keys.WEBTUNNEL_BRIDGES] ?: "",
            customSnowflakeBridge = prefs[Keys.SNOWFLAKE_BRIDGE] ?: "",
            blockRemoteEmailImages = prefs[Keys.BLOCK_REMOTE_IMAGES] ?: true,
            themePreference = prefs[Keys.THEME_PREFERENCE]
                ?.let { runCatching { ThemePreference.valueOf(it) }.getOrNull() }
                ?: ThemePreference.DARK
        )
    }

    suspend fun getSnapshot(): TorUserPreferences = preferencesFlow.first()

    suspend fun setTransportMode(mode: TorTransportMode) {
        context.torPrefsDataStore.edit { it[Keys.TRANSPORT_MODE] = mode.name }
    }

    suspend fun setObfs4Bridges(bridges: String) {
        context.torPrefsDataStore.edit { it[Keys.OBFS4_BRIDGES] = bridges }
    }

    suspend fun setWebTunnelBridges(bridges: String) {
        context.torPrefsDataStore.edit { it[Keys.WEBTUNNEL_BRIDGES] = bridges }
    }

    suspend fun setCustomSnowflakeBridge(bridge: String) {
        context.torPrefsDataStore.edit { it[Keys.SNOWFLAKE_BRIDGE] = bridge }
    }

    suspend fun setBlockRemoteImages(block: Boolean) {
        context.torPrefsDataStore.edit { it[Keys.BLOCK_REMOTE_IMAGES] = block }
    }

    suspend fun setThemePreference(theme: ThemePreference) {
        context.torPrefsDataStore.edit { it[Keys.THEME_PREFERENCE] = theme.name }
    }
}
