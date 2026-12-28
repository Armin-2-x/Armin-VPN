package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.model.AppLanguage
import com.example.core.model.AppThemeMode
import com.example.core.model.UserSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.arminVpnDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "arminvpn_settings"
)

class SettingsDataStore(private val context: Context) {

    private object Keys {
        val LANGUAGE = stringPreferencesKey("language")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val AUTO_CONNECT = booleanPreferencesKey("auto_connect")
        val RECONNECT_GUARD = booleanPreferencesKey("reconnect_guard")
        val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
        val SELECTED_SERVER_ID = stringPreferencesKey("selected_server_id")
    }

    val settingsFlow: Flow<UserSettings> = context.arminVpnDataStore.data.map { prefs ->
        UserSettings(
            language = AppLanguage.fromCode(prefs[Keys.LANGUAGE]),
            themeMode = AppThemeMode.fromName(prefs[Keys.THEME_MODE]),
            autoConnect = prefs[Keys.AUTO_CONNECT] ?: false,
            reconnectGuard = prefs[Keys.RECONNECT_GUARD] ?: true,
            notificationsEnabled = prefs[Keys.NOTIFICATIONS_ENABLED] ?: true,
            selectedServerId = prefs[Keys.SELECTED_SERVER_ID]
        )
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.arminVpnDataStore.edit { it[Keys.LANGUAGE] = language.code }
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.arminVpnDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setAutoConnect(enabled: Boolean) {
        context.arminVpnDataStore.edit { it[Keys.AUTO_CONNECT] = enabled }
    }

    suspend fun setReconnectGuard(enabled: Boolean) {
        context.arminVpnDataStore.edit { it[Keys.RECONNECT_GUARD] = enabled }
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        context.arminVpnDataStore.edit { it[Keys.NOTIFICATIONS_ENABLED] = enabled }
    }

    suspend fun setSelectedServerId(serverId: String?) {
        context.arminVpnDataStore.edit { prefs ->
            if (serverId == null) prefs.remove(Keys.SELECTED_SERVER_ID)
            else prefs[Keys.SELECTED_SERVER_ID] = serverId
        }
    }
}
