package com.example.protonvpn.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.protonvpn.model.ProtonServer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

/**
 * Durable (non-secret) app state — this is the lock/exit/process-death fix.
 *
 * Everything the old file kept in `remember` (server list, pings, selected
 * server, auto-select, last refresh) now lives in DataStore
 * on disk. Locking the phone, closing the app, rotating the screen or the
 * system killing the process can no longer wipe it: on launch the cached
 * list + pings are restored immediately, and the API is only re-fetched
 * when the cache is empty or stale — never as if it were first run.
 * Account tokens live in SecureStore, not here.
 */
private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "proton_prefs")

class AppStore(private val context: Context) {

    private object Keys {
        val SERVERS_JSON = stringPreferencesKey("servers_json")
        val PINGS_JSON = stringPreferencesKey("pings_json")
        val SELECTED_ID = stringPreferencesKey("selected_server_id")
        val AUTO_SELECT = booleanPreferencesKey("auto_select")
        val LAST_REFRESH_MS = longPreferencesKey("last_refresh_ms")
        val WAS_CONNECTED = booleanPreferencesKey("was_connected")
        val SELECTED_MANUAL_ID = stringPreferencesKey("selected_manual_server_id")
    }

    val serversFlow: Flow<List<ProtonServer>> = context.dataStore.data.map { prefs ->
        val raw = prefs[Keys.SERVERS_JSON].orEmpty()
        if (raw.isBlank()) return@map emptyList()
        try {
            val arr = JSONArray(raw)
            List(arr.length()) { ProtonServer.fromJson(arr.getJSONObject(it)) }
        } catch (_: Exception) {
            emptyList()
        }
    }

    val pingsFlow: Flow<Map<String, Long>> = context.dataStore.data.map { prefs ->
        val raw = prefs[Keys.PINGS_JSON].orEmpty()
        if (raw.isBlank()) return@map emptyMap()
        try {
            val obj = JSONObject(raw)
            val out = mutableMapOf<String, Long>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                out[k] = obj.optLong(k, -1L)
            }
            out
        } catch (_: Exception) {
            emptyMap()
        }
    }

    val selectedIdFlow: Flow<String?> =
        context.dataStore.data.map { it[Keys.SELECTED_ID] }

    val autoSelectFlow: Flow<Boolean> =
        context.dataStore.data.map { it[Keys.AUTO_SELECT] ?: true }

    val lastRefreshFlow: Flow<Long> =
        context.dataStore.data.map { it[Keys.LAST_REFRESH_MS] ?: 0L }

    val wasConnectedFlow: Flow<Boolean> =
        context.dataStore.data.map { it[Keys.WAS_CONNECTED] ?: false }

    val selectedManualIdFlow: Flow<String?> =
        context.dataStore.data.map { it[Keys.SELECTED_MANUAL_ID] }

    suspend fun saveServers(servers: List<ProtonServer>) {
        val arr = JSONArray()
        servers.forEach { arr.put(it.toJson()) }
        context.dataStore.edit { prefs ->
            prefs[Keys.SERVERS_JSON] = arr.toString()
            prefs[Keys.LAST_REFRESH_MS] = System.currentTimeMillis()
        }
    }

    suspend fun savePings(pings: Map<String, Long>) {
        val obj = JSONObject()
        pings.forEach { (k, v) -> obj.put(k, v) }
        context.dataStore.edit { prefs -> prefs[Keys.PINGS_JSON] = obj.toString() }
    }

    suspend fun saveSelectedId(id: String?) {
        context.dataStore.edit { prefs ->
            if (id == null) prefs.remove(Keys.SELECTED_ID) else prefs[Keys.SELECTED_ID] = id
        }
    }

    suspend fun saveAutoSelect(value: Boolean) {
        context.dataStore.edit { prefs -> prefs[Keys.AUTO_SELECT] = value }
    }

    suspend fun saveWasConnected(value: Boolean) {
        context.dataStore.edit { prefs -> prefs[Keys.WAS_CONNECTED] = value }
    }

    suspend fun saveSelectedManualId(id: String?) {
        context.dataStore.edit { prefs ->
            if (id == null) prefs.remove(Keys.SELECTED_MANUAL_ID) else prefs[Keys.SELECTED_MANUAL_ID] = id
        }
    }
}
