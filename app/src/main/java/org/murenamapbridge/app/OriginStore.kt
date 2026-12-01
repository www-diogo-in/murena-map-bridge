package org.murenamapbridge.app

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "murena_map_bridge_prefs")

class OriginStore(private val context: Context) {
    private val originKey = stringPreferencesKey("prefilled_origin_street")

    val originFlow: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[originKey] ?: ""
    }

    suspend fun saveOrigin(street: String) {
        context.dataStore.edit { prefs ->
            prefs[originKey] = street.trim()
        }
    }
}
