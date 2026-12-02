package com.example.protonvpn.api

import com.example.protonvpn.model.ProtonServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException

/**
 * Proton API through the web session cookies (cookie mode, 1.0.14).
 *
 * When the web login's token handover fails (Proton's web client did
 * not leave readable session tokens), the account still has a live
 * web session: the AUTH cookies in the WebView. Their free client
 * uses exactly that — cookie-authenticated calls to
 * account.protonvpn.com — and this is our own Kotlin
 * re-implementation of that behavior (not copied code):
 *
 *   GET  /api/vpn/v2                       -> VPN.MaxTier (free = 0)
 *   GET  /api/vpn/v1/logicals?WithIpV6=1   -> LogicalServers
 *   GET  /api/vpn/v2/clientconfig          -> FeatureFlags (best-effort)
 *   POST /api/vpn/v1/certificate           -> ExpirationTime
 *   GET  /core/v4/users (mail-api host)     -> display name (best-effort)
 *
 * Every call goes through the hidden-WebView transport
 * ([WebViewApiTransport]): same-origin fetch() on
 * account.protonvpn.com with credentials:include, so the web
 * session cookies authenticate it — no Bearer token, no password,
 * nothing stored in plain text. Certificates are always validated
 * by the WebView/system trust manager; there is no trust-all TLS
 * anywhere, no fake SNI, no copied secrets.
 *
 * Server selection mirrors their client: Tier <= MaxTier,
 * (Features & 3) == 0, Status != 0; per logical the best physical
 * server (up first, then one with an IPv6 entry); sorted by Proton
 * Score ascending, at most 300 servers.
 */
object ProtonCookieApi {

    sealed interface CookieServersResult {
        data class Success(val servers: List<ProtonServer>) : CookieServersResult
        data object AuthRequired : CookieServersResult
        data class NetworkError(val message: String) : CookieServersResult
        data class Unknown(val code: Int, val message: String) : CookieServersResult
    }

    sealed interface CookieCertResult {
        data class Success(val expiresAtSec: Long) : CookieCertResult
        data class Error(val message: String, val isAuth: Boolean = false) : CookieCertResult
    }

    private const val MAX_SERVERS = 300

    /** Thrown when Proton answers 401 / Code 401 / Code 10013. */
    private class CookieAuthException(message: String) : Exception(message)

    /**
     * One cookie-authenticated JSON call. Returns the parsed object
     * on Code 1000/1001 with HTTP < 400; throws [CookieAuthException]
     * on an auth failure and IOException on anything else.
     */
    private suspend fun callJson(
        method: String,
        urlPath: String,
        uid: String,
        body: JSONObject? = null,
        baseUrl: String? = null
    ): JSONObject {
        val (status, text) = WebViewApiTransport.call(method, urlPath, uid, body, baseUrl)
        val json = try {
            JSONObject(text)
        } catch (_: Exception) {
            throw IOException("پاسخ پروتون قابل خواندن نبود")
        }
        val code = json.optInt("Code", 0)
        if (status == 401 || code == 401 || code == 10013) {
            throw CookieAuthException("auth")
        }
        if (status >= 400 || (code != 1000 && code != 1001)) {
            throw IOException(
                json.optString("Error", "خطای پروتون (کد $code)").ifBlank {
                    "خطای پروتون (کد $code)"
                }
            )
        }
        return json
    }

    /** Free accounts have MaxTier 0; a paid account would see more. */
    private suspend fun fetchMaxTier(uid: String): Int {
        val json = callJson("GET", "/api/vpn/v2", uid)
        return json.optJSONObject("VPN")?.optInt("MaxTier", 0) ?: 0
    }

    /**
     * The account's servers, filtered and sorted like their client.
     * Auth failure (dead web session) is [CookieServersResult.AuthRequired];
     * anything else is a network error the caller may retry.
     */
    suspend fun fetchServers(uid: String): CookieServersResult =
        withContext(Dispatchers.IO) {
            try {
                val maxTier = fetchMaxTier(uid)
                val logicals = callJson(
                    "GET", "/api/vpn/v1/logicals?WithIpV6=1", uid
                )
                CookieServersResult.Success(parseCookieLogicals(logicals, maxTier))
            } catch (e: CookieAuthException) {
                CookieServersResult.AuthRequired
            } catch (e: Exception) {
                CookieServersResult.NetworkError(
                    "اتصال به پروتون برقرار نشد: ${e.message ?: "خطای شبکه"}"
                )
            }
        }

    /**
     * Display name for a cookie account. Best-effort: the users call
     * goes to another Proton host (mail-api), and Proton's CORS may
     * refuse a cross-origin fetch from the downloads page — the
     * caller falls back to a generic label, never fails the login
     * over a missing name.
     */
    suspend fun fetchUsername(uid: String): Result<String> =
        withContext(Dispatchers.IO) {
            try {
                val json = callJson(
                    "GET", "/core/v4/users", uid,
                    baseUrl = "https://mail-api.proton.me"
                )
                val user = json.optJSONObject("User")
                    ?: json.optJSONArray("Users")?.optJSONObject(0)
                val name = user?.optString("Name").orEmpty()
                    .ifBlank { user?.optString("Email").orEmpty() }
                if (name.isBlank()) Result.failure(Exception("نام اکانت پیدا نشد"))
                else Result.success(name)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    /**
     * Register a locally generated Ed25519 public key for this
     * account (persistent certificate, like their client). The
     * clientconfig flags are best-effort: if that call fails, the
     * registration still goes out with the plain feature set.
     * Returns the granted expiry in seconds (0 when Proton did not
     * send one — the caller then assumes a safe horizon).
     */
    suspend fun registerKey(
        uid: String,
        server: ProtonServer?,
        ed25519PublicB64: String
    ): CookieCertResult = withContext(Dispatchers.IO) {
        try {
            val featureFlags = try {
                callJson("GET", "/api/vpn/v2/clientconfig", uid)
                    .optJSONObject("FeatureFlags")
            } catch (_: Exception) {
                null
            }
            val features = JSONObject().apply {
                if (truthy(featureFlags, "PortForwarding")) put("PortForwarding", false)
                if (truthy(featureFlags, "VpnAccelerator")) put("SplitTCP", true)
                if (server != null) {
                    put("peerName", server.name)
                    put("peerIp", server.ip)
                    put("peerPublicKey", server.wgPublicKey)
                }
                put("platform", "Android")
            }
            val body = JSONObject().apply {
                put("ClientPublicKey", ed25519PublicB64)
                put("Mode", "persistent")
                put("DeviceName", "Proton VPN Free")
                put("Features", features)
            }
            val json = callJson("POST", "/api/vpn/v1/certificate", uid, body)
            CookieCertResult.Success(
                expiresAtSec = json.optLong("ExpirationTime", 0L)
            )
        } catch (e: CookieAuthException) {
            CookieCertResult.Error("نشست پروتون معتبر نیست — دوباره وارد شو", isAuth = true)
        } catch (e: Exception) {
            CookieCertResult.Error(e.message ?: "ثبت گواهی نشد")
        }
    }

    private fun parseCookieLogicals(json: JSONObject, maxTier: Int): List<ProtonServer> {
        val scored = mutableListOf<Pair<ProtonServer, Double>>()
        val arr = json.optJSONArray("LogicalServers") ?: return emptyList()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optInt("Tier", Int.MAX_VALUE) > maxTier) continue
            if ((o.optInt("Features", 0) and 3) != 0) continue
            if (o.optInt("Status", 1) == 0) continue
            val servers = o.optJSONArray("Servers") ?: continue
            var best: JSONObject? = null
            for (j in 0 until servers.length()) {
                val s = servers.optJSONObject(j) ?: continue
                val key = s.optString("X25519PublicKey")
                    .ifBlank { s.optString("PublicKey") }
                if (key.isBlank()) continue
                if (s.optString("EntryIP").isBlank()) continue
                if (best == null) {
                    best = s
                    continue
                }
                val sUp = s.optInt("Status", 1) != 0
                val bUp = best.optInt("Status", 1) != 0
                val sHasV6 = s.optString("EntryIPv6").isNotBlank()
                val bHasV6 = best.optString("EntryIPv6").isNotBlank()
                if ((sUp && !bUp) || (sUp == bUp && sHasV6 && !bHasV6)) best = s
            }
            val physical = best ?: continue
            scored += ProtonServer(
                id = o.optString("ID").ifBlank { o.optString("Name") },
                name = o.optString("Name"),
                countryCode = o.optString("ExitCountry")
                    .ifBlank { o.optString("EntryCountry") },
                city = o.optString("City"),
                load = o.optInt("Load", 0),
                ip = physical.optString("EntryIP"),
                domain = physical.optString("Domain")
                    .ifBlank { o.optString("Domain") },
                tier = o.optInt("Tier", 0),
                wgPublicKey = physical.optString("X25519PublicKey")
                    .ifBlank { physical.optString("PublicKey") }
            ) to o.optDouble("Score", Double.MAX_VALUE)
        }
        return scored.sortedBy { it.second }.take(MAX_SERVERS).map { it.first }
    }

    /** Their truthy(): boolean / non-zero number / non-empty, non-"0", non-"false" string. */
    private fun truthy(o: JSONObject?, key: String): Boolean {
        if (o == null) return false
        val value = o.opt(key) ?: return false
        if (value == JSONObject.NULL) return false
        return when (value) {
            is Boolean -> value
            is Number -> value.toDouble() != 0.0
            is String -> value.isNotEmpty() && value != "0" && value != "false"
            else -> true
        }
    }
}
