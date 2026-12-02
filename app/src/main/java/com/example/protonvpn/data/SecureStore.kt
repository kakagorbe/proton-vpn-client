package com.example.protonvpn.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.example.protonvpn.model.ManualServer
import org.json.JSONArray
import org.json.JSONObject

/**
 * Secrets live ONLY here, encrypted on the device.
 *
 * - Up to TWO Proton accounts (Amin asked for a second account next to
 *   the first). Each account keeps ONLY its session tokens
 *   (uid / access token / refresh token) — the account PASSWORD is
 *   never stored anywhere, it only exists inside the login call.
 *   A cookie (web) account (1.0.14) keeps NO tokens at all: it lives
 *   on the web session cookies in the WebView, and its API calls go
 *   through the hidden-WebView transport instead of Bearer auth.
 * - Per-account WireGuard credentials from the API (EC keypair bodies,
 *   derived X25519 private key, certificate serial + expiry). For a
 *   cookie account the "EC bodies" hold the locally generated key
 *   material instead: ecPrivateBody is the 32-byte seed (base64),
 *   ecPublicBody the Ed25519 public key (base64).
 * - Per-account WireGuard credentials from the API (EC keypair bodies,
 *   derived X25519 private key, certificate serial + expiry).
 * - The active WireGuard .conf slot (manual import or auto-generated)
 *   that ProtonVpnService reads.
 *
 * Everything is in EncryptedSharedPreferences (AES256-SIV keys,
 * AES256-GCM values). Nothing here is ever logged or sent anywhere.
 */
data class StoredAccount(
    val id: String, // "1" or "2"
    val username: String,
    val uid: String,
    val accessToken: String,
    val refreshToken: String,
    /**
     * 1.0.14: a web (cookie) account — no Bearer tokens; its API
     * calls go through the hidden-WebView transport with the web
     * session cookies. SRP/token accounts keep this false.
     */
    val isWebCookie: Boolean = false
)

data class StoredWgKeys(
    val ecPrivateBody: String,
    val ecPublicBody: String,
    val x25519Private: String,
    val serialNumber: String,
    val expiresAtMs: Long,
    val certificatePem: String?
)

class SecureStore(context: Context) {

    private val prefs: SharedPreferences by lazy {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "proton_secrets",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    // ---- accounts ------------------------------------------------------

    /** All stored accounts (at most 2), in slot order. */
    fun getAccounts(): List<StoredAccount> {
        val raw = prefs.getString(KEY_ACCOUNTS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                StoredAccount(
                    id = o.optString("id"),
                    username = o.optString("username"),
                    uid = o.optString("uid"),
                    accessToken = o.optString("accessToken"),
                    refreshToken = o.optString("refreshToken"),
                    isWebCookie = o.optBoolean("isWebCookie", false)
                )
            }.filter { it.id.isNotBlank() && (it.accessToken.isNotBlank() || it.isWebCookie) }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun getAccount(id: String): StoredAccount? =
        getAccounts().firstOrNull { it.id == id }

    fun getAccountByUid(uid: String): StoredAccount? =
        getAccounts().firstOrNull { it.uid == uid }

    /**
     * Insert or update an account. Returns the slot id used, or null when
     * both slots are taken by other accounts (max 2).
     */
    fun saveAccount(account: StoredAccount): String? {
        val current = getAccounts().toMutableList()
        val existing = current.indexOfFirst { it.uid == account.uid }
        if (existing >= 0) {
            current[existing] = account.copy(id = current[existing].id)
            persistAccounts(current)
            return current[existing].id
        }
        val freeId = listOf("1", "2").firstOrNull { id ->
            current.none { it.id == id }
        } ?: return null
        current += account.copy(id = freeId)
        persistAccounts(current)
        return freeId
    }

    fun updateAccountTokens(id: String, accessToken: String, refreshToken: String) {
        val current = getAccounts().toMutableList()
        val idx = current.indexOfFirst { it.id == id }
        if (idx < 0) return
        current[idx] = current[idx].copy(accessToken = accessToken, refreshToken = refreshToken)
        persistAccounts(current)
    }

    fun removeAccount(id: String) {
        val current = getAccounts().filter { it.id != id }
        persistAccounts(current)
        prefs.edit().remove(KEY_WG_KEYS_PREFIX + id).apply()
        if (getActiveAccountId() == id) {
            setActiveAccountId(current.firstOrNull()?.id)
        }
    }

    private fun persistAccounts(accounts: List<StoredAccount>) {
        val arr = JSONArray()
        accounts.forEach { a ->
            arr.put(
                JSONObject().apply {
                    put("id", a.id)
                    put("username", a.username)
                    put("uid", a.uid)
                    put("accessToken", a.accessToken)
                    put("refreshToken", a.refreshToken)
                    put("isWebCookie", a.isWebCookie)
                }
            )
        }
        prefs.edit().putString(KEY_ACCOUNTS, arr.toString()).apply()
    }

    fun getActiveAccountId(): String? = prefs.getString(KEY_ACTIVE_ACCOUNT, null)

    fun setActiveAccountId(id: String?) {
        prefs.edit().apply {
            if (id == null) remove(KEY_ACTIVE_ACCOUNT) else putString(KEY_ACTIVE_ACCOUNT, id)
        }.apply()
    }

    fun getActiveAccount(): StoredAccount? {
        val id = getActiveAccountId() ?: return getAccounts().firstOrNull()
        return getAccount(id) ?: getAccounts().firstOrNull()
    }

    // ---- per-account WireGuard API keys --------------------------------

    fun getWgKeys(accountId: String): StoredWgKeys? {
        val raw = prefs.getString(KEY_WG_KEYS_PREFIX + accountId, null) ?: return null
        return try {
            val o = JSONObject(raw)
            StoredWgKeys(
                ecPrivateBody = o.optString("ecPrivateBody"),
                ecPublicBody = o.optString("ecPublicBody"),
                x25519Private = o.optString("x25519Private"),
                serialNumber = o.optString("serialNumber"),
                expiresAtMs = o.optLong("expiresAtMs", 0L),
                certificatePem = o.optString("certificatePem").ifBlank { null }
            ).takeIf { it.x25519Private.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    fun saveWgKeys(accountId: String, keys: StoredWgKeys) {
        val o = JSONObject().apply {
            put("ecPrivateBody", keys.ecPrivateBody)
            put("ecPublicBody", keys.ecPublicBody)
            put("x25519Private", keys.x25519Private)
            put("serialNumber", keys.serialNumber)
            put("expiresAtMs", keys.expiresAtMs)
            put("certificatePem", keys.certificatePem ?: "")
        }
        prefs.edit().putString(KEY_WG_KEYS_PREFIX + accountId, o.toString()).apply()
    }

    fun clearWgKeys(accountId: String) {
        prefs.edit().remove(KEY_WG_KEYS_PREFIX + accountId).apply()
    }

    // ---- manual servers (user-added WireGuard peers) -------------------
    // The whole list (including each server's generated client private
    // key) lives encrypted here, next to the account tokens — never in
    // plain DataStore, never shown on screen.

    /** Manual servers, in the order the user added them. */
    fun getManualServers(): List<ManualServer> {
        val raw = prefs.getString(KEY_MANUAL_SERVERS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            List(arr.length()) { i -> ManualServer.fromJson(arr.getJSONObject(i)) }
                .filterNotNull()
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveManualServers(servers: List<ManualServer>) {
        val arr = JSONArray()
        servers.forEach { arr.put(it.toJson()) }
        prefs.edit().putString(KEY_MANUAL_SERVERS, arr.toString()).apply()
    }

    // ---- active WireGuard .conf slot (manual import OR auto-generated) --

    fun putWgConfig(name: String, text: String) {
        prefs.edit()
            .putString(KEY_WG_NAME, name)
            .putString(KEY_WG_TEXT, text)
            .apply()
    }

    /** Returns (name, text) or null when no config was imported/generated. */
    fun getWgConfig(): Pair<String, String>? {
        val text = prefs.getString(KEY_WG_TEXT, null) ?: return null
        val name = prefs.getString(KEY_WG_NAME, null) ?: "wireguard.conf"
        return name to text
    }

    fun hasWgConfig(): Boolean = prefs.contains(KEY_WG_TEXT)

    fun clearWgConfig() {
        prefs.edit().remove(KEY_WG_NAME).remove(KEY_WG_TEXT).apply()
    }

    private companion object {
        const val KEY_ACCOUNTS = "accounts_json"
        const val KEY_ACTIVE_ACCOUNT = "active_account_id"
        const val KEY_WG_KEYS_PREFIX = "wg_keys_"
        const val KEY_WG_NAME = "wg_config_name"
        const val KEY_WG_TEXT = "wg_config_text"
        const val KEY_MANUAL_SERVERS = "manual_servers_json"
    }
}
