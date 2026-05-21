package com.example.syncphoto

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "smb_settings")

class DataStoreManager(private val context: Context) {

    companion object {
        val HOST = stringPreferencesKey("host")
        val SHARE_NAME = stringPreferencesKey("share_name")
        val USERNAME = stringPreferencesKey("username")
        val PASSWORD = stringPreferencesKey("password")
        val REMOTE_PATH = stringPreferencesKey("remote_path")
        val AUTO_SYNC = androidx.datastore.preferences.core.booleanPreferencesKey("auto_sync")
        val DEVICE_NAME = stringPreferencesKey("device_name")
    }

    suspend fun saveConfig(config: AppSmbConfig) {
        context.dataStore.edit { preferences ->
            preferences[HOST] = config.host
            preferences[SHARE_NAME] = config.shareName
            preferences[USERNAME] = config.username
            preferences[PASSWORD] = config.password
            preferences[REMOTE_PATH] = config.remotePath
            preferences[AUTO_SYNC] = config.autoSync
            preferences[DEVICE_NAME] = config.deviceName
        }
    }

    val configFlow: Flow<AppSmbConfig?> = context.dataStore.data.map { preferences ->
        val host = preferences[HOST] ?: return@map null
        val shareName = preferences[SHARE_NAME] ?: return@map null
        val username = preferences[USERNAME] ?: ""
        val password = preferences[PASSWORD] ?: ""
        val remotePath = preferences[REMOTE_PATH] ?: ""
        val autoSync = preferences[AUTO_SYNC] ?: false
        val deviceName = preferences[DEVICE_NAME] ?: android.os.Build.MODEL
        AppSmbConfig(host, shareName, username, password, remotePath, autoSync, deviceName)
    }
}
