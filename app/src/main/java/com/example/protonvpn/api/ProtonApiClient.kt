package com.example.protonvpn.api

import com.example.protonvpn.model.ProtonServer
import com.example.protonvpn.vpn.WireGuardAutoConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.TimeUnit

/**
 * Live Proton VPN server list + WireGuard certificate API.
 *
 * Endpoints verified live on 2026-12-01 from this machine:
 *   GET https://api.protonvpn.ch/vpn/logicals?Tier=0
 *   Header: x-pm-appversion: android-vpn@6.0.0
 * Old app versions (4.x / 5.x) are rejected with Code 5003.
 * Without an authenticated access token the API answers HTTP 401
 * Code 401 ("Invalid access token") — the free list is NOT public
 * anymore. So the app NEVER invents servers: on 401 it says so
 * honestly and keeps the last cached list (if any) for display/ping.
 *
 * With a login token (Authorization: Bearer + x-pm-uid) the same call
 * should return the real list — that part is NOT verified live here
 * (no real account was used); the app reports the real result either
 * way.
 *
 * WireGuard auto-config endpoints (from Proton's official
 * python-proton-vpn-api-core usage):
 *   GET  /vpn/v1/certificate/key/EC  — server-generated EC keypair
 *   POST /vpn/v1/certificate         — register the public key
 * These two are also NOT verified live here yet.
 *
 * 1.0.11 — every call runs the reachability ladder
 * ([ProtonReachability.executeLadder]): direct OkHttp, then
 * direct-IP with pinned SNI, then the hidden-WebView transport
 * (web session cookies on account.protonvpn.com). The parsing
 * below is unchanged — only how the (status, body) arrives.
 */
sealed interface LogicalResult {
    data class Success(val servers: List<ProtonServer>) : LogicalResult
    /** Proton refused without a (valid) login token (HTTP 401). */
    data object AuthRequired : LogicalResult
    /** Our app version is too old for Proton (Code 5003). */
    data object UnsupportedAppVersion : LogicalResult
    data class NetworkError(val message: String) : LogicalResult
    data class Unknown(val code: Int, val message: String) : LogicalResult
}

sealed interface CertKeyResult {
    /** PEM bodies (base64 only, no headers) of the EC keypair. */
    data class Success(val privateKeyBody: String, val publicKeyBody: String) : CertKeyResult
    data class Error(val message: String) : CertKeyResult
}

sealed interface CertificateResult {
    data class Success(
        val serialNumber: String,
        val certificatePem: String?,
        val expiresAtMs: Long
    ) : CertificateResult

    data class Error(val message: String) : CertificateResult
}

class ProtonApiClient {

    private val http = OkHttpClient.Builder()
        .dns(ProtonDns.dns)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private companion object {
        const val APP_VERSION = "android-vpn@6.0.0"
        const val USER_AGENT = "ProtonVPN/6.0.0 (Android)"
    }

    private fun authedJsonRequest(
        url: String,
        accessToken: String?,
        uid: String?,
        body: JSONObject? = null
    ): Request {
        val b = Request.Builder()
            .url(url)
            .header("x-pm-appversion", APP_VERSION)
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
        if (!accessToken.isNullOrBlank()) {
            b.header("Authorization", "Bearer $accessToken")
        }
        if (!uid.isNullOrBlank()) {
            b.header("x-pm-uid", uid)
        }
        if (body != null) {
            b.header("Content-Type", "application/json; charset=utf-8")
            b.post(body.toString().toRequestBody(jsonMedia))
        } else {
            b.get()
        }
        return b.build()
    }

    private fun errorText(json: JSONObject): String {
        val code = json.optInt("Code", -1)
        val serverMsg = json.optString("Error").ifBlank { null }
        return when (code) {
            401 -> "نشست پروتون معتبر نیست — دوباره وارد شو"
            5003 -> "نسخه برنامه برای پروتون قدیمی شده"
            9100 -> "برای این کار تایید دومرحله‌ای لازم است"
            2001 -> serverMsg ?: "درخواست گواهی رد شد (کد 2001)"
            else -> serverMsg ?: "خطای پروتون (کد $code)"
        }
    }

    suspend fun fetchFreeServers(
        accessToken: String? = null,
        uid: String? = null
    ): LogicalResult = withContext(Dispatchers.IO) {
        val request = authedJsonRequest(
            "https://api.protonvpn.ch/vpn/logicals?Tier=0",
            accessToken, uid
        )
        try {
            val (status, body) = ProtonReachability.executeLadder(
                http, request, uid,
                "https://account.protonvpn.com", "/api",
                WebViewApiTransport.WEB_API_APP_VERSION
            )
            if (body.isBlank()) {
                return@withContext LogicalResult.NetworkError("پاسخ خالی از سرور پروتون")
            }
            val json = try {
                JSONObject(body)
            } catch (_: Exception) {
                return@withContext LogicalResult.Unknown(
                    status,
                    "پاسخ پروتون قابل خواندن نبود"
                )
            }
            val code = json.optInt("Code", -1)
            when {
                status == 401 || code == 401 -> LogicalResult.AuthRequired
                code == 5003 -> LogicalResult.UnsupportedAppVersion
                code == 1000 -> {
                    val list = parseLogicalServers(json)
                        .filter { it.tier == 0 }
                        .sortedWith(compareBy({ it.countryCode }, { it.name }))
                    LogicalResult.Success(list)
                }
                else -> LogicalResult.Unknown(
                    code,
                    json.optString("Error", "خطای نامشخص از پروتون (کد $code)")
                )
            }
        } catch (e: Exception) {
            LogicalResult.NetworkError("اتصال به پروتون برقرار نشد: ${e.message ?: "خطای شبکه"}")
        }
    }

    /**
     * GET /vpn/v1/certificate/key/EC — the server generates an EC
     * (Ed25519) keypair for this account. Returns the PEM bodies.
     */
    suspend fun fetchCertificateKey(
        accessToken: String,
        uid: String
    ): CertKeyResult = withContext(Dispatchers.IO) {
        try {
            val request = authedJsonRequest(
                "https://api.protonvpn.ch/vpn/v1/certificate/key/EC",
                accessToken, uid
            )
            val (_, body) = ProtonReachability.executeLadder(
                http, request, uid,
                "https://account.protonvpn.com", "/api",
                WebViewApiTransport.WEB_API_APP_VERSION
            )
            val json = try {
                JSONObject(body)
            } catch (_: Exception) {
                return@withContext CertKeyResult.Error("پاسخ پروتون قابل خواندن نبود")
            }
            val code = json.optInt("Code", -1)
            if (code != 1000) {
                return@withContext CertKeyResult.Error(errorText(json))
            }
            val privatePem = json.optString("PrivateKey")
            val publicPem = json.optString("PublicKey")
            if (privatePem.isBlank() || publicPem.isBlank()) {
                return@withContext CertKeyResult.Error(
                    "پروتون کلید را نفرستاد — دوباره تلاش کن"
                )
            }
            CertKeyResult.Success(
                privateKeyBody = WireGuardAutoConfig.pemBody(privatePem),
                publicKeyBody = WireGuardAutoConfig.pemBody(publicPem)
            )
        } catch (e: Exception) {
            CertKeyResult.Error("اتصال به پروتون برقرار نشد: ${e.message ?: "خطای شبکه"}")
        }
    }

    /**
     * POST /vpn/v1/certificate — register our public key for this
     * account (session certificate, 7 days max). Returns the serial
     * number and the granted expiry.
     */
    suspend fun registerCertificate(
        accessToken: String,
        uid: String,
        clientPublicKeyBody: String,
        deviceName: String,
        expiresAtSeconds: Long
    ): CertificateResult = withContext(Dispatchers.IO) {
        try {
            val body = JSONObject().apply {
                put("ClientPublicKey", clientPublicKeyBody)
                put("ClientPublicKeyMode", "EC")
                put("Mode", "session")
                put("DeviceName", deviceName)
                put("ExpirationTime", expiresAtSeconds)
                put("Features", JSONObject().apply {
                    put("NetShieldLevel", 0)
                    put("RandomNAT", false)
                    put("PortForwarding", false)
                    put("SplitTCP", true)
                })
            }
            val request = authedJsonRequest(
                "https://api.protonvpn.ch/vpn/v1/certificate",
                accessToken, uid, body
            )
            val (_, text) = ProtonReachability.executeLadder(
                http, request, uid,
                "https://account.protonvpn.com", "/api",
                WebViewApiTransport.WEB_API_APP_VERSION
            )
            val json = try {
                JSONObject(text)
            } catch (_: Exception) {
                return@withContext CertificateResult.Error("پاسخ پروتون قابل خواندن نبود")
            }
            val code = json.optInt("Code", -1)
            if (code != 1000) {
                return@withContext CertificateResult.Error(errorText(json))
            }
            val serial = json.optString("SerialNumber")
            if (serial.isBlank()) {
                return@withContext CertificateResult.Error(
                    "پروتون گواهی را ثبت نکرد — دوباره تلاش کن"
                )
            }
            val grantedExpirySec = json.optLong("ExpirationTime", 0L)
            CertificateResult.Success(
                serialNumber = serial,
                certificatePem = json.optString("Certificate").ifBlank { null },
                expiresAtMs = if (grantedExpirySec > 0) {
                    grantedExpirySec * 1000L
                } else {
                    expiresAtSeconds * 1000L
                }
            )
        } catch (e: Exception) {
            CertificateResult.Error("اتصال به پروتون برقرار نشد: ${e.message ?: "خطای شبکه"}")
        }
    }

    private fun parseLogicalServers(json: JSONObject): List<ProtonServer> {
        val out = mutableListOf<ProtonServer>()
        val arr = json.optJSONArray("LogicalServers") ?: return out
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optInt("Status", 0) != 1) continue
            val servers = o.optJSONArray("Servers")
            var ip = ""
            var wgKey = ""
            if (servers != null) {
                for (j in 0 until servers.length()) {
                    val s = servers.optJSONObject(j) ?: continue
                    if (s.optInt("Status", 0) == 1) {
                        ip = s.optString("EntryIP").ifBlank { s.optString("ExitIP") }
                        wgKey = firstNonBlank(
                            s.optString("PublicKey"),
                            s.optString("WGPublicKey"),
                            s.optString("X25519PublicKey"),
                            s.optString("WireGuardPublicKey")
                        )
                        if (ip.isNotBlank()) break
                    }
                }
            }
            if (ip.isBlank()) continue
            if (wgKey.isBlank()) {
                // Some responses carry the key on the logical itself.
                wgKey = firstNonBlank(
                    o.optString("PublicKey"),
                    o.optString("WGPublicKey"),
                    o.optString("X25519PublicKey"),
                    o.optString("WireGuardPublicKey")
                )
            }
            val country = o.optString("ExitCountry")
                .ifBlank { o.optString("EntryCountry") }
                .ifBlank { o.optString("Country") }
            out += ProtonServer(
                id = o.optString("ID").ifBlank { o.optString("Name") },
                name = o.optString("Name"),
                countryCode = country,
                city = o.optString("City"),
                load = o.optInt("Load", 0),
                ip = ip,
                domain = o.optString("Domain"),
                tier = o.optInt("Tier", 0),
                wgPublicKey = wgKey
            )
        }
        return out
    }

    private fun firstNonBlank(vararg values: String): String =
        values.firstOrNull { it.isNotBlank() }.orEmpty()

    /** Real TCP connect-time ping, same method as the old file (port 443, 1500 ms). */
    suspend fun measureTcpPing(host: String, port: Int = 443, timeoutMs: Int = 1500): Long =
        withContext(Dispatchers.IO) {
            try {
                val start = System.currentTimeMillis()
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(host, port), timeoutMs)
                }
                System.currentTimeMillis() - start
            } catch (_: Exception) {
                -1L
            }
        }
}
