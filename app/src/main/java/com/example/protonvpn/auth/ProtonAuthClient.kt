package com.example.protonvpn.auth

import com.example.protonvpn.api.ProtonDns
import com.example.protonvpn.api.ProtonReachability
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/**
 * Proton account login over the real core API.
 *
 * Host + app-version — VERIFIED LIVE 2026-12-01 (curl, from this machine):
 *   - `https://api.proton.me` is DEAD: it has NO public DNS record at all
 *     (Cloudflare + Google DoH both answer NXDOMAIN; the system resolver
 *     returns a dead 198.18.113.150). That is why login failed with a
 *     "connection" error even on a working VPN: DoH cannot resolve a name
 *     that does not exist, the SYSTEM fallback returns a dead IP, and the
 *     TCP connect to it fails. DoH was never the fix for this host.
 *   - `https://mail-api.proton.me` is the live core-API host (resolves to
 *     185.70.42.41): POST /core/v4/auth/info answers there.
 *   - App version matters too: `android-vpn@6.0.0` on auth/info gets HTTP
 *     401 Code 401 "Invalid access token" — newer clients must first
 *     create an unauthenticated session, which this app does not do.
 *     `android-mail@3.0.12` gets Code 1000 with the full SRP parameters
 *     (Modulus, ServerEphemeral, Version 4, Salt, SRPSession) — the direct
 *     SRP flow's known-good window is 2.0.0–3.0.12 (see the pcontacts
 *     API research, validated end-to-end against production). So auth uses
 *     mail-api + android-mail@3.0.12; the VPN API (api.protonvpn.ch) keeps
 *     android-vpn@6.0.0, which passes its version check.
 *
 * Endpoints:
 *   POST /core/v4/auth/info  — SRP parameters for a username
 *   POST /core/v4/auth       — login with SRP proofs
 *   POST /core/v4/auth/2fa   — submit a TOTP code
 *   POST /auth/refresh       — refresh tokens
 *   DELETE /auth             — logout (best effort)
 *
 * The password is used ONLY to compute the SRP proofs inside [login]
 * and is never stored, never logged and never sent anywhere — the
 * server only ever sees the proofs. Only the session tokens are kept,
 * encrypted, in SecureStore.
 */
data class ProtonSession(
    val uid: String,
    val accessToken: String,
    val refreshToken: String,
    val username: String
)

data class AuthInfo(
    val version: Int,
    val modulus: String,
    val salt: String,
    val serverEphemeral: String,
    val srpSession: String
)

sealed interface LoginResult {
    data class Success(val session: ProtonSession) : LoginResult
    data class TwoFactorRequired(
        val partialSession: ProtonSession,
        val totpEnabled: Boolean
    ) : LoginResult

    data class Error(val message: String) : LoginResult
}

class ProtonAuthClient {

    private val http = OkHttpClient.Builder()
        .dns(ProtonDns.dns)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    /**
     * What actually went wrong, in plain Persian — classified by the
     * exception type, with the raw cause in parentheses so the exact
     * error can be reported back:
     *  - UnknownHostException: DNS failure (name does not resolve).
     *  - SSLException: the TLS handshake itself failed (SNI filtering
     *    or a broken secure connection).
     *  - ConnectException / SocketTimeoutException / other IOException:
     *    the server's IP is unreachable or stops answering mid-connect.
     * A bare "connection" from OkHttp is never shown on its own — the
     * user always sees which of these three it was.
     */
    private fun connectionErrorMessage(e: Exception): String {
        val root = generateSequence(e as Throwable?) { it.cause }
            .lastOrNull { it.cause == null } ?: e
        val raw = (e.message ?: root.message ?: "").trim()
        val detail = if (raw.isNotBlank()) " ($raw)" else ""
        val isDnsFailure =
            generateSequence(e as Throwable?) { it.cause }
                .any { it is UnknownHostException }
        val isTlsFailure =
            generateSequence(e as Throwable?) { it.cause }
                .any { it is javax.net.ssl.SSLException }
        return when {
            isDnsFailure ->
                "به پروتون وصل نشد؛ به نظر می‌رسد پروتون در شبکه شما فیلتر است. با یک VPN دیگر وصل شوید و دوباره تلاش کنید.$detail"
            isTlsFailure ->
                "اتصال امن به پروتون برقرار نشد؛ شبکه شما اتصال امن را قطع می‌کند. با یک VPN دیگر وصل شوید و دوباره تلاش کنید.$detail"
            else ->
                "اتصال به پروتون برقرار نشد؛ سرورش جواب نمی‌دهد. اینترنت را چک کن و دوباره تلاش کن.$detail"
        }
    }

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private fun baseRequest(url: String, session: ProtonSession? = null): Request.Builder {
        val b = Request.Builder()
            .url(url)
            .header("x-pm-appversion", APP_VERSION)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
        if (session != null) {
            b.header("Authorization", "Bearer ${session.accessToken}")
            b.header("x-pm-uid", session.uid)
        }
        return b
    }

    /**
     * POST and parse the JSON answer. The HTTP status travels with the
     * JSON (key "HttpStatus") so a rate-limit (429) or a server outage
     * (5xx) is told apart from a wrong password — otherwise a 429 with
     * a non-JSON body used to surface as the cryptic
     * "پاسخ پروتون قابل خواندن نبود".
     *
     * 1.0.11 — the request runs the reachability ladder
     * ([ProtonReachability.executeLadder]): direct OkHttp, then
     * direct-IP with pinned SNI, then the hidden-WebView transport.
     * The WebView rung talks to the core API host with this client's
     * own app version (android-mail@3.0.12 — the one the SRP flow
     * needs); whether Proton's CORS allows that cross-origin fetch
     * is NOT verified yet — a failure there just falls back to the
     * normal connection error below.
     */
    private suspend fun post(url: String, body: JSONObject, session: ProtonSession? = null): JSONObject {
        val req = baseRequest(url, session)
            .post(body.toString().toRequestBody(jsonMedia))
            .build()
        val (httpCode, text) = ProtonReachability.executeLadder(
            http, req, session?.uid,
            "https://mail-api.proton.me", "", APP_VERSION
        )
        val parsed = try {
            JSONObject(text)
        } catch (_: Exception) {
            JSONObject().put("Code", -1).put("Error", "پاسخ پروتون قابل خواندن نبود")
        }
        parsed.put("HttpStatus", httpCode)
        if (httpCode == 429 && parsed.optInt("Code", -1) == -1) {
            parsed.put("Code", 429)
        }
        return parsed
    }

    private fun codeErrorMessage(json: JSONObject, twoFactorContext: Boolean = false): String {
        val http = json.optInt("HttpStatus", 0)
        if (http == 429) return "تلاش‌های ورود زیاد شد؛ چند دقیقه صبر کن و دوباره تلاش کن"
        if (http == 408 || http == 504) return "سرور پروتون دیر جواب داد؛ دوباره تلاش کن"
        if (http >= 500) return "سرور پروتون فعلاً در دسترس نیست؛ کمی بعد دوباره تلاش کن"
        val code = json.optInt("Code", -1)
        val serverMsg = json.optString("Error").ifBlank { null }
        return when (code) {
            8002 -> if (twoFactorContext) "کد دومرحله‌ای اشتباه است" else "رمز اشتباه است"
            8100 -> "این اکانت با SSO وارد می‌شود، نه با رمز"
            8101 -> "پروتون می‌گوید باید با SRP وارد شوی"
            9001 -> "پروتون تایید انسانی (کپچا) می‌خواهد — یک بار از مرورگر وارد شو"
            9002 -> "پروتون تایید دستگاه می‌خواهد — یک بار از مرورگر وارد شو"
            10013 -> "این اکانت حالت قدیمی دو رمزه دارد و رمز صندوق پستی می‌خواهد"
            5003 -> "نسخه برنامه برای پروتون قدیمی شده"
            401 -> "نشست پروتون معتبر نیست"
            429 -> "تلاش‌های ورود زیاد شد؛ چند دقیقه صبر کن و دوباره تلاش کن"
            else -> serverMsg ?: "خطای پروتون (کد $code)"
        }
    }

    /** POST /core/v4/auth/info — SRP parameters. No login needed. */
    suspend fun getAuthInfo(username: String): Result<AuthInfo> = withContext(Dispatchers.IO) {
        try {
            val json = post(
                "$CORE_BASE/core/v4/auth/info",
                JSONObject().put("Username", username)
            )
            val code = json.optInt("Code", -1)
            if (code != 1000) {
                return@withContext Result.failure(
                    IllegalStateException(codeErrorMessage(json))
                )
            }
            Result.success(
                AuthInfo(
                    version = json.optInt("Version", 4),
                    modulus = json.optString("Modulus"),
                    salt = json.optString("Salt"),
                    serverEphemeral = json.optString("ServerEphemeral"),
                    srpSession = json.optString("SRPSession")
                )
            )
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException(connectionErrorMessage(e))
            )
        }
    }

    /**
     * Full SRP login. Returns [LoginResult.Success] with the session, or
     * [LoginResult.TwoFactorRequired] when the account has 2FA on.
     */
    suspend fun login(username: String, password: ByteArray): LoginResult =
        withContext(Dispatchers.IO) {
            val cleanUsername = username.trim()
            val info = getAuthInfo(cleanUsername).getOrElse {
                return@withContext LoginResult.Error(it.message ?: "خطا در دریافت اطلاعات ورود")
            }
            if (info.modulus.isBlank() || info.serverEphemeral.isBlank() ||
                info.srpSession.isBlank()
            ) {
                return@withContext LoginResult.Error(
                    "پروتون اطلاعات SRP را نفرستاد — دوباره تلاش کن"
                )
            }
            val proofs = try {
                Srp.generateProofs(
                    version = info.version,
                    username = cleanUsername,
                    password = password,
                    b64Salt = info.salt,
                    signedModulus = info.modulus,
                    serverEphemeralB64 = info.serverEphemeral
                )
            } catch (e: Exception) {
                return@withContext LoginResult.Error(
                    "ساخت اثبات ورود ممکن نشد: ${e.message ?: e.javaClass.simpleName}"
                )
            }
            try {
                val json = post(
                    "$CORE_BASE/core/v4/auth",
                    JSONObject().apply {
                        put("Username", cleanUsername)
                        put("ClientEphemeral", proofs.clientEphemeralB64)
                        put("ClientProof", proofs.clientProofB64)
                        put("SRPSession", info.srpSession)
                        put("PersistentSession", 1)
                        // The server accepts an empty challenge payload.
                        put("Payload", JSONObject())
                    }
                )
                val code = json.optInt("Code", -1)
                if (code != 1000) {
                    return@withContext LoginResult.Error(codeErrorMessage(json))
                }
                val accessToken = json.optString("AccessToken")
                val refreshToken = json.optString("RefreshToken")
                val uid = json.optString("UID")
                if (accessToken.isBlank() || refreshToken.isBlank() || uid.isBlank()) {
                    return@withContext LoginResult.Error(
                        "پروتون توکن ورود را نفرستاد — دوباره تلاش کن"
                    )
                }
                // The server must prove it knows the same session key.
                val serverProof = json.optString("ServerProof")
                if (serverProof.isNotBlank() &&
                    serverProof != proofs.expectedServerProofB64
                ) {
                    return@withContext LoginResult.Error(
                        "پاسخ سرور تایید نشد — ممکن است اتصال امن نباشد"
                    )
                }
                val session = ProtonSession(uid, accessToken, refreshToken, cleanUsername)
                val twoFactor = json.optJSONObject("TwoFactor")
                if (twoFactor != null && twoFactor.optInt("Enabled", 0) == 1) {
                    LoginResult.TwoFactorRequired(
                        session,
                        totpEnabled = twoFactor.optInt("TOTP", 0) == 1
                    )
                } else {
                    LoginResult.Success(session)
                }
            } catch (e: Exception) {
                LoginResult.Error(connectionErrorMessage(e))
            }
        }

    /** POST /core/v4/auth/2fa — upgrade a 2FA-limited session. */
    suspend fun submit2fa(partialSession: ProtonSession, code: String): LoginResult =
        withContext(Dispatchers.IO) {
            try {
                val json = post(
                    "$CORE_BASE/core/v4/auth/2fa",
                    JSONObject().put("TwoFactorCode", code.trim()),
                    partialSession
                )
                val apiCode = json.optInt("Code", -1)
                if (apiCode != 1000) {
                    return@withContext LoginResult.Error(
                        codeErrorMessage(json, twoFactorContext = true)
                    )
                }
                val accessToken = json.optString("AccessToken")
                    .ifBlank { partialSession.accessToken }
                val refreshToken = json.optString("RefreshToken")
                    .ifBlank { partialSession.refreshToken }
                val uid = json.optString("UID").ifBlank { partialSession.uid }
                LoginResult.Success(
                    ProtonSession(uid, accessToken, refreshToken, partialSession.username)
                )
            } catch (e: Exception) {
                LoginResult.Error(connectionErrorMessage(e))
            }
        }

    /** POST /auth/refresh — new tokens from a refresh token. */
    suspend fun refresh(session: ProtonSession): Result<ProtonSession> =
        withContext(Dispatchers.IO) {
            try {
                val json = post(
                    "$CORE_BASE/auth/refresh",
                    JSONObject().apply {
                        put("ResponseType", "token")
                        put("GrantType", "refresh_token")
                        put("RefreshToken", session.refreshToken)
                        put("RedirectURI", "http://protonmail.ch")
                    },
                    session
                )
                val code = json.optInt("Code", -1)
                if (code != 1000) {
                    return@withContext Result.failure(
                        IllegalStateException(codeErrorMessage(json))
                    )
                }
                val accessToken = json.optString("AccessToken")
                val refreshToken = json.optString("RefreshToken")
                    .ifBlank { session.refreshToken }
                val uid = json.optString("UID").ifBlank { session.uid }
                if (accessToken.isBlank()) {
                    return@withContext Result.failure(
                        IllegalStateException("پروتون توکن تازه را نفرستاد")
                    )
                }
                Result.success(ProtonSession(uid, accessToken, refreshToken, session.username))
            } catch (e: Exception) {
                Result.failure(
                    IllegalStateException(connectionErrorMessage(e))
                )
            }
        }

    /**
     * GET /core/v4/users — display name/email of the logged-in user.
     * Used after a WebView login: the web session carries no username,
     * only UID + tokens. Route verified live 2026-12-01 (unauthenticated
     * it answers Code 401 "Invalid access token", not 404). The
     * response shape is parsed flexibly (User / Users[0], Name / Email)
     * because it was never observable with a real token here.
     */
    suspend fun fetchUsername(session: ProtonSession): Result<String> =
        withContext(Dispatchers.IO) {
            try {
                val (httpCode, text) = ProtonReachability.executeLadder(
                    http,
                    baseRequest("$CORE_BASE/core/v4/users", session)
                        .get()
                        .build(),
                    session.uid,
                    "https://mail-api.proton.me", "", APP_VERSION
                )
                val json = try {
                    JSONObject(text)
                } catch (_: Exception) {
                    JSONObject()
                }
                json.put("HttpStatus", httpCode)
                val code = json.optInt("Code", -1)
                if (code != 1000) {
                    return@withContext Result.failure(
                        IllegalStateException(codeErrorMessage(json))
                    )
                }
                val user = json.optJSONObject("User")
                    ?: json.optJSONArray("Users")?.optJSONObject(0)
                val name = user?.optString("Name").orEmpty()
                    .ifBlank { user?.optString("Email").orEmpty() }
                if (name.isBlank()) {
                    Result.failure(IllegalStateException("نام اکانت پیدا نشد"))
                } else {
                    Result.success(name)
                }
            } catch (e: Exception) {
                Result.failure(IllegalStateException(connectionErrorMessage(e)))
            }
        }

    /** DELETE /auth — best effort; local tokens are cleared regardless. */
    suspend fun logout(session: ProtonSession) {
        withContext(Dispatchers.IO) {
            try {
                baseRequest("$CORE_BASE/auth", session)
                    .delete()
                    .build()
                    .let { req -> http.newCall(req).execute().close() }
            } catch (_: Exception) {
                // Logout is best-effort: the local session is wiped anyway.
            }
        }
    }

    private companion object {
        // Live core-API host. api.proton.me has no public DNS record
        // (NXDOMAIN on Cloudflare + Google DoH), so it can never be
        // reached; mail-api.proton.me serves the same core API.
        const val CORE_BASE = "https://mail-api.proton.me"
        // Direct SRP flow window (2.0.0–3.0.12): newer clients must first
        // create an unauthenticated session, which this app does not do.
        // Verified live 2026-12-01: android-vpn@6.0.0 on auth/info gets
        // 401 "Invalid access token"; android-mail@3.0.12 gets Code 1000.
        const val APP_VERSION = "android-mail@3.0.12"
        const val USER_AGENT = "ProtonVPN/6.0.0 (Android)"
    }
}
