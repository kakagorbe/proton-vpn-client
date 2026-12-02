package com.example.protonvpn.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.net.VpnService
import android.webkit.CookieManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.example.protonvpn.api.CertKeyResult
import com.example.protonvpn.api.CertificateResult
import com.example.protonvpn.api.LogicalResult
import com.example.protonvpn.api.ProtonApiClient
import com.example.protonvpn.api.ProtonCookieApi
import com.example.protonvpn.auth.LoginResult
import com.example.protonvpn.auth.ProtonAuthClient
import com.example.protonvpn.auth.ProtonSession
import com.example.protonvpn.auth.readWebAuthUids
import com.example.protonvpn.data.AppStore
import com.example.protonvpn.data.SecureStore
import com.example.protonvpn.data.StoredAccount
import com.example.protonvpn.data.StoredWgKeys
import com.example.protonvpn.model.ManualServer
import com.example.protonvpn.model.ProtonServer
import com.example.protonvpn.vpn.ProtonVpnService
import com.example.protonvpn.vpn.VpnState
import com.example.protonvpn.vpn.VpnStateHolder
import com.example.protonvpn.vpn.WireGuardTunnelManager
import com.example.protonvpn.vpn.WgParseResult
import com.example.protonvpn.vpn.WireGuardAutoConfig
import com.example.protonvpn.vpn.parseWireGuardConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class AccountInfo(
    val id: String,
    val username: String,
    val isActive: Boolean
)

data class ProtonUiState(
    val servers: List<ProtonServer> = emptyList(),
    val isLoadingServers: Boolean = false,
    val isMeasuringPing: Boolean = false,
    val pingProgress: Int = 0,
    val pingTotal: Int = 0,
    val serversError: String? = null,
    val apiAuthRequired: Boolean = false,
    val selectedServerId: String? = null,
    val autoSelect: Boolean = true,
    val searchQuery: String = "",
    val hasWgConfig: Boolean = false,
    val wgConfigName: String? = null,
    val wgEndpoint: String? = null,
    val autoConfigForAccountId: String? = null,
    val connectionState: VpnState = VpnState.Disconnected,
    val statusMessage: String = "آماده",
    val wasConnectedBeforeRestart: Boolean = false,
    val lastRefreshLabel: String = "",
    // Accounts (separate tab — see MainActivity).
    val accounts: List<AccountInfo> = emptyList(),
    val activeAccountId: String? = null,
    val isLoggingIn: Boolean = false,
    val loginError: String? = null,
    val needs2fa: Boolean = false,
    val isPreparingConnection: Boolean = false,
    // Live transfer speeds (bytes/s) while connected — feeds the ↓/↑
    // stat chips on the main screen. Zero when not connected.
    val rxBps: Long = 0,
    val txBps: Long = 0,
    // Manual servers the user added himself (Servers tab, second
    // section). Exactly one target is selected at a time: a manual
    // server OR a Proton server — selecting one clears the other.
    val manualServers: List<ManualServer> = emptyList(),
    val selectedManualId: String? = null
) {
    val isLoggedIn: Boolean get() = activeAccountId != null && accounts.isNotEmpty()
    val activeAccount: AccountInfo? get() = accounts.firstOrNull { it.id == activeAccountId }
    val selectedServer: ProtonServer? get() = servers.firstOrNull { it.id == selectedServerId }
    val selectedManualServer: ManualServer?
        get() = manualServers.firstOrNull { it.id == selectedManualId }
    val filteredServers: List<ProtonServer>
        get() {
            val q = searchQuery.trim()
            if (q.isBlank()) return servers
            return servers.filter {
                it.countryCode.contains(q, ignoreCase = true) ||
                    it.countryName.contains(q) ||
                    it.name.contains(q, ignoreCase = true) ||
                    it.city.contains(q, ignoreCase = true)
            }
        }
}

sealed interface AutoConfigResult {
    data object Ok : AutoConfigResult
    data class Error(val message: String) : AutoConfigResult
}

/**
 * All UI state lives here — NOT in Compose `remember`.
 *
 * - Rotation: ViewModel survives.
 * - Lock / exit / process death: selection, auto-select, server list,
 *   ping results and last-refresh are in DataStore on disk and restored
 *   on launch. The cached list is shown immediately; the API is only
 *   re-fetched when the cache is empty or older than 6 hours — the
 *   "دریافت سرورهای جدید" button always forces a live fetch.
 * - Search text: SavedStateHandle (survives rotation + process death).
 * - Tokens + WireGuard keys: EncryptedSharedPreferences only, in
 *   SecureStore. The account password is NEVER stored: it only exists
 *   inside the [login] call while the SRP proofs are computed.
 */
class ProtonViewModel(
    private val app: Application,
    private val savedStateHandle: SavedStateHandle
) : AndroidViewModel(app) {

    private val store = AppStore(app)
    private val secureStore = SecureStore(app)
    private val api = ProtonApiClient()
    private val auth = ProtonAuthClient()

    /** Partial session waiting for a 2FA code (kept in memory only). */
    private var pending2faSession: ProtonSession? = null

    /** Polls the tunnel's transfer totals once a second while connected. */
    private var statsJob: Job? = null

    private val _uiState = MutableStateFlow(
        ProtonUiState(searchQuery = savedStateHandle.get<String>(KEY_SEARCH).orEmpty())
    )
    val uiState = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            // 1) Restore everything from disk first — never start empty.
            val cachedServers = store.serversFlow.first()
            val cachedPings = store.pingsFlow.first()
            val selectedId = store.selectedIdFlow.first()
            val autoSelect = store.autoSelectFlow.first()
            val lastRefresh = store.lastRefreshFlow.first()
            val wasConnected = store.wasConnectedFlow.first()
            val manualServers = secureStore.getManualServers()
            val selectedManualId = store.selectedManualIdFlow.first()
                ?.takeIf { id -> manualServers.any { it.id == id } }
            val accounts = secureStore.getAccounts()
            val activeId = secureStore.getActiveAccountId()
                ?: accounts.firstOrNull()?.id
            val conf = secureStore.getWgConfig()

            val restored = cachedServers.map { srv ->
                cachedPings[srv.id]?.let { srv.copy(pingMs = it) } ?: srv
            }
            _uiState.update {
                it.copy(
                    servers = restored,
                    selectedServerId = if (selectedManualId != null) {
                        // Manual target wins: exactly one target selected.
                        null
                    } else {
                        selectedId?.takeIf { id ->
                            restored.any { s -> s.id == id }
                        }
                    },
                    manualServers = manualServers,
                    selectedManualId = selectedManualId,
                    autoSelect = autoSelect,
                    hasWgConfig = conf != null,
                    wgConfigName = conf?.first,
                    wgEndpoint = conf?.second?.let { text ->
                        when (val r = parseWireGuardConfig(text)) {
                            is WgParseResult.Ok -> "${r.info.endpointHost}:${r.info.endpointPort}"
                            is WgParseResult.Error -> null
                        }
                    },
                    wasConnectedBeforeRestart = wasConnected,
                    lastRefreshLabel = formatRefresh(lastRefresh),
                    accounts = accounts.map { a ->
                        AccountInfo(a.id, a.username, a.id == activeId)
                    },
                    activeAccountId = activeId,
                    statusMessage = if (wasConnected) {
                        "دفعه قبل وصل بودی ولی برنامه بسته شد؛ برای اتصال دوباره دکمه را بزن"
                    } else if (restored.isEmpty()) {
                        "در حال دریافت لیست سرورها…"
                    } else {
                        "${restored.size} سرور از حافظه برگردانده شد"
                    }
                )
            }
            if (wasConnected) {
                // Shown once; the next launch starts clean.
                store.saveWasConnected(false)
            }
            // 2) Refresh from the live API only when needed.
            val stale = System.currentTimeMillis() - lastRefresh > STALE_MS
            if (restored.isEmpty()) {
                fetchServers()
            } else if (stale) {
                fetchServers(silent = true)
            }
        }
        viewModelScope.launch {
            VpnStateHolder.state.collect { vpn ->
                _uiState.update { state ->
                    when (vpn) {
                        is VpnState.Connected -> state.copy(
                            connectionState = vpn,
                            statusMessage = "متصل به ${vpn.label}"
                        )
                        VpnState.Connecting -> state.copy(
                            connectionState = vpn,
                            statusMessage = "در حال اتصال…"
                        )
                        is VpnState.Failed -> state.copy(
                            connectionState = vpn,
                            statusMessage = vpn.message
                        )
                        VpnState.Disconnected -> state.copy(
                            connectionState = vpn,
                            statusMessage = if (state.connectionState is VpnState.Connected) {
                                "اتصال قطع شد"
                            } else {
                                state.statusMessage
                            }
                        )
                    }
                }
                if (vpn is VpnState.Connected) {
                    store.saveWasConnected(true)
                    startStatsPolling()
                } else {
                    stopStatsPolling()
                }
            }
        }
    }

    /**
     * Live ↓/↑ speeds for the stat chips: read the WireGuard backend's
     * transfer totals once a second and publish the per-second deltas.
     * Read-only — it never touches the tunnel itself. Any failure just
     * leaves the previous speeds in place; disconnecting zeroes them.
     */
    private fun startStatsPolling() {
        if (statsJob?.isActive == true) return
        statsJob = viewModelScope.launch(Dispatchers.IO) {
            var lastRx = -1L
            var lastTx = -1L
            var lastAt = 0L
            while (true) {
                delay(1000)
                if (_uiState.value.connectionState !is VpnState.Connected) break
                val now = System.currentTimeMillis()
                val (rx, tx) = WireGuardTunnelManager.currentStats() ?: continue
                if (lastRx >= 0 && lastAt > 0) {
                    val dt = (now - lastAt).coerceAtLeast(1) / 1000.0
                    val rxBps = ((rx - lastRx).coerceAtLeast(0) / dt).toLong()
                    val txBps = ((tx - lastTx).coerceAtLeast(0) / dt).toLong()
                    _uiState.update { it.copy(rxBps = rxBps, txBps = txBps) }
                }
                lastRx = rx
                lastTx = tx
                lastAt = now
            }
        }
    }

    private fun stopStatsPolling() {
        statsJob?.cancel()
        statsJob = null
        _uiState.update { it.copy(rxBps = 0, txBps = 0) }
    }

    // ---- Accounts ------------------------------------------------------

    private fun activeStoredAccount(): StoredAccount? =
        secureStore.getActiveAccount()

    private fun refreshAccountState() {
        val accounts = secureStore.getAccounts()
        val activeId = secureStore.getActiveAccountId()
            ?: accounts.firstOrNull()?.id
        _uiState.update {
            it.copy(
                accounts = accounts.map { a ->
                    AccountInfo(a.id, a.username, a.id == activeId)
                },
                activeAccountId = activeId
            )
        }
    }

    /**
     * In-app Proton login (SRP). The password lives only in this call.
     * On success the session tokens are stored encrypted and the server
     * list is fetched with the new token right away.
     */
    fun login(username: String, password: String) {
        if (_uiState.value.isLoggingIn) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoggingIn = true, loginError = null, needs2fa = false) }
            pending2faSession = null
            when (val result = auth.login(username, password.toByteArray(Charsets.UTF_8))) {
                is LoginResult.Success -> onLoginSuccess(result.session)
                is LoginResult.TwoFactorRequired -> {
                    pending2faSession = result.partialSession
                    _uiState.update {
                        it.copy(
                            isLoggingIn = false,
                            needs2fa = true,
                            loginError = "کد دومرحله‌ای اکانتت را وارد کن"
                        )
                    }
                }
                is LoginResult.Error -> {
                    _uiState.update {
                        it.copy(isLoggingIn = false, loginError = result.message)
                    }
                }
            }
        }
    }

    fun submit2fa(code: String) {
        val partial = pending2faSession ?: run {
            setStatus("اول دوباره وارد شو")
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoggingIn = true, loginError = null) }
            when (val result = auth.submit2fa(partial, code)) {
                is LoginResult.Success -> {
                    pending2faSession = null
                    onLoginSuccess(result.session)
                }
                is LoginResult.TwoFactorRequired -> {
                    _uiState.update {
                        it.copy(isLoggingIn = false, loginError = "کد دومرحله‌ای اشتباه است")
                    }
                }
                is LoginResult.Error -> {
                    _uiState.update {
                        it.copy(isLoggingIn = false, loginError = result.message)
                    }
                }
            }
        }
    }

    /**
     * Login from the in-app browser (WebView). The WebView solved any
     * CAPTCHA itself; here we only receive the session tokens it
     * captured from Proton's web client storage. The tokens are stored
     * exactly like the native SRP login stores them, and the server
     * list is fetched right away — same path as [onLoginSuccess].
     * The web session carries no username, so it is fetched from the
     * API; the on-page email hint (if any) and a generic label are
     * the fallbacks. The username is display-only; the UID is the
     * identity.
     */
    fun loginWithWebSession(
        uid: String,
        accessToken: String,
        refreshToken: String,
        usernameHint: String?
    ) {
        if (_uiState.value.isLoggingIn) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoggingIn = true, loginError = null, needs2fa = false) }
            val session = ProtonSession(uid, accessToken, refreshToken, "")
            val usernameResult = auth.fetchUsername(session)
            if (usernameResult.isFailure &&
                usernameResult.exceptionOrNull()?.message == "نشست پروتون معتبر نیست"
            ) {
                // The captured web tokens are not valid — do not store
                // a dead session that would die confusingly later.
                _uiState.update {
                    it.copy(
                        isLoggingIn = false,
                        loginError = "نشست گرفته‌شده از مرورگر معتبر نیست؛ یک بار دیگر از طریق مرورگر وارد شو"
                    )
                }
                return@launch
            }
            val username = usernameResult.getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?: usernameHint?.takeIf { it.isNotBlank() }
                ?: "اکانت پروتون"
            onLoginSuccess(session.copy(username = username))
        }
    }

    /**
     * Web login, cookie mode (1.0.14): the token handover failed, so
     * this account lives on the web session cookies instead of Bearer
     * tokens. Username + servers come from the hidden-WebView
     * transport ([ProtonCookieApi]); the account is stored with no
     * tokens ([StoredAccount.isWebCookie]) and its server list is
     * used exactly like a token account's. SRP/token accounts are
     * untouched. The screen watches the same state signals as the
     * token path (servers + active account = ready, loginError =
     * failed), so one outcome watcher serves both paths.
     */
    fun loginWithWebCookie(uid: String) {
        if (_uiState.value.isLoggingIn) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoggingIn = true, loginError = null, needs2fa = false) }
            val username = ProtonCookieApi.fetchUsername(uid).getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?: "اکانت پروتون"
            when (val result = ProtonCookieApi.fetchServers(uid)) {
                is ProtonCookieApi.CookieServersResult.Success -> {
                    val slotId = secureStore.saveAccount(
                        StoredAccount("", username, uid, "", "", isWebCookie = true)
                    )
                    if (slotId == null) {
                        _uiState.update {
                            it.copy(
                                isLoggingIn = false,
                                loginError = "حداکثر ۲ اکانت می‌شود داشت؛ اول یکی را حذف کن"
                            )
                        }
                        return@launch
                    }
                    secureStore.setActiveAccountId(slotId)
                    refreshAccountState()
                    _uiState.update {
                        it.copy(
                            isLoggingIn = false,
                            needs2fa = false,
                            loginError = null,
                            apiAuthRequired = false,
                            statusMessage = "وارد شدی ($username) — در حال دریافت سرورها…"
                        )
                    }
                    applyServersResult(result.servers)
                }
                is ProtonCookieApi.CookieServersResult.AuthRequired -> {
                    _uiState.update {
                        it.copy(
                            isLoggingIn = false,
                            loginError = "نشست پروتون معتبر نیست — دوباره وارد شو"
                        )
                    }
                }
                is ProtonCookieApi.CookieServersResult.NetworkError -> {
                    _uiState.update {
                        it.copy(isLoggingIn = false, loginError = result.message)
                    }
                }
                is ProtonCookieApi.CookieServersResult.Unknown -> {
                    _uiState.update {
                        it.copy(
                            isLoggingIn = false,
                            loginError = "خطا از پروتون: ${result.message}"
                        )
                    }
                }
            }
        }
    }

    private fun onLoginSuccess(session: ProtonSession) {
        viewModelScope.launch {
            val existing = secureStore.getAccountByUid(session.uid)
            val slotId = secureStore.saveAccount(
                StoredAccount(
                    id = existing?.id ?: "",
                    username = session.username,
                    uid = session.uid,
                    accessToken = session.accessToken,
                    refreshToken = session.refreshToken
                )
            )
            if (slotId == null) {
                _uiState.update {
                    it.copy(
                        isLoggingIn = false,
                        loginError = "حداکثر ۲ اکانت می‌شود داشت؛ اول یکی را حذف کن"
                    )
                }
                return@launch
            }
            secureStore.setActiveAccountId(slotId)
            pending2faSession = null
            refreshAccountState()
            _uiState.update {
                it.copy(
                    isLoggingIn = false,
                    needs2fa = false,
                    loginError = null,
                    apiAuthRequired = false,
                    statusMessage = "وارد شدی (${session.username}) — در حال دریافت سرورها…"
                )
            }
            fetchServers(force = true)
        }
    }

    fun switchAccount(id: String) {
        if (_uiState.value.activeAccountId == id) return
        val state = _uiState.value
        if (state.connectionState is VpnState.Connected ||
            state.connectionState is VpnState.Connecting
        ) {
            setStatus("اول اتصال را قطع کن، بعد اکانت را عوض کن")
            return
        }
        secureStore.setActiveAccountId(id)
        // The active .conf may belong to the other account — drop it; the
        // next connect rebuilds it automatically for the new account.
        if (state.autoConfigForAccountId != null &&
            state.autoConfigForAccountId != id
        ) {
            secureStore.clearWgConfig()
            _uiState.update {
                it.copy(
                    hasWgConfig = false,
                    wgConfigName = null,
                    wgEndpoint = null,
                    autoConfigForAccountId = null
                )
            }
        }
        refreshAccountState()
        setStatus("اکانت عوض شد — در حال دریافت سرورها…")
        fetchServers(force = true)
    }

    fun logout(accountId: String) {
        viewModelScope.launch {
            val account = secureStore.getAccount(accountId) ?: return@launch
            val state = _uiState.value
            if (state.connectionState is VpnState.Connected ||
                state.connectionState is VpnState.Connecting
            ) {
                setStatus("اول اتصال را قطع کن، بعد خارج شو")
                return@launch
            }
            auth.logout(
                ProtonSession(
                    account.uid,
                    account.accessToken,
                    account.refreshToken,
                    account.username
                )
            )
            secureStore.removeAccount(accountId)
            // 1.0.11: log the web session out too, so the next login
            // screen really starts logged-out.
            expireWebAuthCookies()
            if (state.autoConfigForAccountId == accountId) {
                secureStore.clearWgConfig()
                _uiState.update {
                    it.copy(
                        hasWgConfig = false,
                        wgConfigName = null,
                        wgEndpoint = null,
                        autoConfigForAccountId = null
                    )
                }
            }
            pending2faSession = null
            refreshAccountState()
            val remaining = secureStore.getAccounts()
            if (remaining.isNotEmpty()) {
                setStatus("از ${account.username} خارج شدی")
                fetchServers(force = true)
            } else {
                _uiState.update {
                    it.copy(
                        apiAuthRequired = true,
                        statusMessage = "خارج شدی — برای لیست تازه وارد شو"
                    )
                }
            }
        }
    }

    /**
     * Log the web session out too: expire every AUTH-<uid> cookie on
     * the Proton web hosts, so the next login screen really starts
     * logged-out (their client does exactly this on forgetSession).
     * Best-effort — a failure here must never fail the logout
     * itself. Runs on the main thread (viewModelScope), which is
     * where CookieManager belongs.
     */
    private fun expireWebAuthCookies() {
        try {
            val cm = CookieManager.getInstance()
            val uids = readWebAuthUids()
            if (uids.isEmpty()) return
            val hosts = listOf(
                "https://account.protonvpn.com",
                "https://account.proton.me",
                "https://protonvpn.com",
                "https://proton.me"
            )
            for (host in hosts) {
                for (uid in uids) {
                    cm.setCookie(
                        host,
                        "AUTH-$uid=; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/"
                    )
                }
            }
            cm.flush()
        } catch (_: Exception) {
            // Best-effort only.
        }
    }

    /**
     * Expire the web session cookies (used when the old web session
     * turned out dead: the login page then shows the form again
     * instead of a stale logged-in state).
     */
    fun forgetWebSession() {
        expireWebAuthCookies()
    }

    fun clearLoginError() {
        _uiState.update { it.copy(loginError = null) }
    }

    // ---- Servers -------------------------------------------------------

    /**
     * Fetch the server list. [force] = the "دریافت سرورهای جدید" button:
     * always hits the live API, ignoring the 6-hour cache rule.
     * With a login token the request is authenticated; on 401 the token
     * is refreshed once and the call retried.
     */
    fun fetchServers(force: Boolean = false, silent: Boolean = false) {
        viewModelScope.launch {
            if (!silent) {
                _uiState.update { it.copy(isLoadingServers = true, serversError = null) }
            }
            var account = activeStoredAccount()
            // 1.0.14: a cookie (web) account has no Bearer token — its
            // server list comes from the web session cookies, through
            // the hidden-WebView transport.
            if (account?.isWebCookie == true) {
                when (val cookieResult = ProtonCookieApi.fetchServers(account.uid)) {
                    is ProtonCookieApi.CookieServersResult.Success ->
                        applyServersResult(cookieResult.servers)
                    is ProtonCookieApi.CookieServersResult.AuthRequired -> {
                        secureStore.removeAccount(account.id)
                        refreshAccountState()
                        _uiState.update {
                            it.copy(
                                isLoadingServers = false,
                                apiAuthRequired = true,
                                statusMessage = "نشست ${account.username} منقضی شد؛ دوباره وارد شو",
                                serversError = "نشست پروتون منقضی شد — دوباره وارد شو"
                            )
                        }
                    }
                    is ProtonCookieApi.CookieServersResult.NetworkError -> {
                        _uiState.update {
                            it.copy(isLoadingServers = false, serversError = cookieResult.message)
                        }
                    }
                    is ProtonCookieApi.CookieServersResult.Unknown -> {
                        _uiState.update {
                            it.copy(
                                isLoadingServers = false,
                                serversError = "خطا از پروتون: ${cookieResult.message}"
                            )
                        }
                    }
                }
                return@launch
            }
            var result = api.fetchFreeServers(account?.accessToken, account?.uid)
            if (result is LogicalResult.AuthRequired && account != null) {
                // Token may have expired — refresh once and retry.
                val refreshed = auth.refresh(
                    ProtonSession(
                        account.uid,
                        account.accessToken,
                        account.refreshToken,
                        account.username
                    )
                ).getOrNull()
                if (refreshed != null) {
                    secureStore.updateAccountTokens(
                        account.id,
                        refreshed.accessToken,
                        refreshed.refreshToken
                    )
                    account = secureStore.getAccount(account.id)
                    result = api.fetchFreeServers(account?.accessToken, account?.uid)
                } else {
                    // Refresh failed: the session is dead — drop it and
                    // point the user back to login. The banner is set
                    // here too, not only by the follow-up call below,
                    // so it shows even if that call fails on network.
                    secureStore.removeAccount(account.id)
                    refreshAccountState()
                    val noAccountsLeft = secureStore.getAccounts().isEmpty()
                    result = api.fetchFreeServers(null, null)
                    _uiState.update {
                        it.copy(
                            statusMessage = "نشست ${account.username} منقضی شد؛ دوباره وارد شو",
                            apiAuthRequired = noAccountsLeft || it.apiAuthRequired
                        )
                    }
                }
            }
            when (result) {
                is LogicalResult.Success -> applyServersResult(result.servers)
                LogicalResult.AuthRequired -> {
                    _uiState.update {
                        it.copy(
                            isLoadingServers = false,
                            apiAuthRequired = true,
                            serversError = "پروتون بدون ورود، لیست سرور نمی‌دهد — لیست بالا از حافظه است. از تب «اکانت‌ها» وارد شو."
                        )
                    }
                }
                LogicalResult.UnsupportedAppVersion -> {
                    _uiState.update {
                        it.copy(
                            isLoadingServers = false,
                            serversError = "نسخه برنامه برای پروتون قدیمی شده؛ برنامه را به‌روز کن"
                        )
                    }
                }
                is LogicalResult.NetworkError -> {
                    _uiState.update {
                        it.copy(isLoadingServers = false, serversError = result.message)
                    }
                }
                is LogicalResult.Unknown -> {
                    _uiState.update {
                        it.copy(
                            isLoadingServers = false,
                            serversError = "خطا از پروتون: ${result.message}"
                        )
                    }
                }
            }
        }
    }

    /**
     * Shared Success handling for both server sources (Bearer token
     * and cookie mode): keep measured pings, persist the list, pick
     * the selected/auto server, update the state.
     */
    private suspend fun applyServersResult(servers: List<ProtonServer>) {
        val oldPings = _uiState.value.servers
            .mapNotNull { s -> s.pingMs?.let { s.id to it } }.toMap()
        val merged = servers.map { srv ->
            oldPings[srv.id]?.let { srv.copy(pingMs = it) } ?: srv
        }
        store.saveServers(merged)
        _uiState.update { state ->
            val selected = state.selectedServerId
                ?.takeIf { id -> merged.any { s -> s.id == id } }
                ?: if (state.autoSelect) bestServer(merged)?.id else null
            state.copy(
                servers = merged,
                isLoadingServers = false,
                serversError = null,
                apiAuthRequired = false,
                selectedServerId = selected,
                lastRefreshLabel = formatRefresh(System.currentTimeMillis()),
                statusMessage = "${merged.size} سرور رایگان پروتون لود شد"
            )
        }
        selectedId()?.let { store.saveSelectedId(it) }
    }

    fun measurePings() {
        val servers = _uiState.value.servers
        if (servers.isEmpty()) {
            setStatus("اول سرورها را لود کن")
            return
        }
        if (_uiState.value.isMeasuringPing) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(isMeasuringPing = true, pingProgress = 0, pingTotal = servers.size)
            }
            val semaphore = Semaphore(20)
            val mutex = Mutex()
            val results = mutableMapOf<String, Long>()
            val jobs = servers.map { srv ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        val ping = api.measureTcpPing(srv.ip)
                        mutex.withLock {
                            results[srv.id] = ping
                            _uiState.update { state ->
                                state.copy(pingProgress = results.size)
                            }
                        }
                    }
                }
            }
            jobs.awaitAll()
            val updated = _uiState.value.servers.map { srv ->
                results[srv.id]?.let { srv.copy(pingMs = it) } ?: srv
            }.sortedWith(
                compareBy({ it.pingMs == null || it.pingMs < 0 }, { it.pingMs ?: Long.MAX_VALUE })
            )
            store.savePings(results)
            _uiState.update { state ->
                val selected = if (state.autoSelect) {
                    bestServer(updated)?.id ?: state.selectedServerId
                } else {
                    state.selectedServerId
                }
                state.copy(
                    servers = updated,
                    isMeasuringPing = false,
                    selectedServerId = selected,
                    statusMessage = "پینگ ${results.size} سرور اندازه گرفته شد"
                )
            }
            selectedId()?.let { store.saveSelectedId(it) }
        }
    }

    private fun bestServer(list: List<ProtonServer>): ProtonServer? =
        list.filter { (it.pingMs ?: -1L) >= 0L }.minByOrNull { it.pingMs ?: Long.MAX_VALUE }
            ?: list.firstOrNull()

    private fun selectedId(): String? = _uiState.value.selectedServerId

    // ---- Selection / search --------------------------------------------

    fun selectServer(id: String, manual: Boolean = true) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    selectedServerId = id,
                    selectedManualId = null,
                    autoSelect = if (manual) false else it.autoSelect
                )
            }
            store.saveSelectedId(id)
            store.saveSelectedManualId(null)
            if (manual) store.saveAutoSelect(false)
        }
    }

    fun toggleAutoSelect(on: Boolean) {
        viewModelScope.launch {
            val best = if (on) bestServer(_uiState.value.servers)?.id else _uiState.value.selectedServerId
            _uiState.update {
                it.copy(
                    autoSelect = on,
                    selectedServerId = best ?: it.selectedServerId,
                    // Auto-select only applies to the Proton list.
                    selectedManualId = if (on) null else it.selectedManualId
                )
            }
            store.saveAutoSelect(on)
            if (on) store.saveSelectedManualId(null)
            best?.let { store.saveSelectedId(it) }
        }
    }

    fun setSearchQuery(query: String) {
        savedStateHandle[KEY_SEARCH] = query
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun setStatus(message: String) {
        _uiState.update { it.copy(statusMessage = message) }
    }

    // ---- Manual servers ------------------------------------------------

    /**
     * Add a manual WireGuard server. Returns null on success, or a
     * Persian error message when a field is missing/invalid. The
     * client private key is generated once here and stored encrypted
     * with the record — it is never shown anywhere.
     */
    fun addManualServer(
        name: String,
        endpoint: String,
        publicKey: String,
        presharedKey: String
    ): String? {
        val cleanName = name.trim()
        if (cleanName.isBlank()) return "نام سرور را بنویس"
        val endpointText = endpoint.trim()
        val host = endpointText.substringBefore(":").trim()
        val port = endpointText.substringAfter(":", "").trim().toIntOrNull()
        if (host.isBlank() || port == null || port !in 1..65535) {
            return "آدرس سرور درست نیست؛ باید host:port باشد (مثلاً 1.2.3.4:51820)"
        }
        val cleanPublicKey = publicKey.trim()
        if (cleanPublicKey.length < 40) {
            return "کلید عمومی سرور (PublicKey) درست نیست؛ باید کلید base64 کامل باشد"
        }
        val cleanPreshared = presharedKey.trim()
        if (cleanPreshared.isNotEmpty() && cleanPreshared.length < 40) {
            return "کلید پیش‌اشتراکی (PresharedKey) درست نیست؛ یا خالی بگذار یا کلید کامل را بده"
        }
        val server = ManualServer(
            id = ManualServer.newId(),
            name = cleanName,
            endpointHost = host,
            endpointPort = port,
            publicKey = cleanPublicKey,
            presharedKey = cleanPreshared,
            clientPrivateKey = generateClientPrivateKey()
        )
        val updated = _uiState.value.manualServers + server
        secureStore.saveManualServers(updated)
        _uiState.update {
            it.copy(
                manualServers = updated,
                statusMessage = "سرور دستی «$cleanName» اضافه شد"
            )
        }
        return null
    }

    /** 32 random bytes, clamped like WireGuard keys, base64. */
    private fun generateClientPrivateKey(): String {
        val bytes = ByteArray(32)
        java.security.SecureRandom().nextBytes(bytes)
        bytes[0] = (bytes[0].toInt() and 0xf8).toByte()
        bytes[31] = ((bytes[31].toInt() and 0x7f) or 0x40).toByte()
        return java.util.Base64.getEncoder().encodeToString(bytes)
    }

    fun removeManualServer(id: String) {
        val state = _uiState.value
        if (state.connectionState is VpnState.Connected ||
            state.connectionState is VpnState.Connecting
        ) {
            setStatus("اول اتصال را قطع کن، بعد سرور دستی را حذف کن")
            return
        }
        val updated = state.manualServers.filter { it.id != id }
        secureStore.saveManualServers(updated)
        viewModelScope.launch {
            if (state.selectedManualId == id) store.saveSelectedManualId(null)
        }
        _uiState.update {
            it.copy(
                manualServers = updated,
                selectedManualId = if (it.selectedManualId == id) null else it.selectedManualId,
                statusMessage = "سرور دستی حذف شد"
            )
        }
    }

    fun selectManualServer(id: String) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    selectedManualId = id,
                    selectedServerId = null,
                    autoSelect = false
                )
            }
            store.saveSelectedManualId(id)
            store.saveSelectedId(null)
            store.saveAutoSelect(false)
        }
    }

    /** .conf for a manual server, from its stored fields + client key. */
    private fun buildManualConfig(server: ManualServer): String {
        val sb = StringBuilder()
        sb.append("[Interface]\n")
        sb.append("PrivateKey = ${server.clientPrivateKey}\n")
        sb.append("Address = 10.2.0.2/32\n")
        sb.append("DNS = 10.2.0.1\n")
        sb.append("[Peer]\n")
        sb.append("PublicKey = ${server.publicKey}\n")
        if (server.presharedKey.isNotBlank()) {
            sb.append("PresharedKey = ${server.presharedKey}\n")
        }
        sb.append("AllowedIPs = 0.0.0.0/0, ::/0\n")
        sb.append("Endpoint = ${server.endpoint}\n")
        // 1.0.11: keep the tunnel alive through NATs that drop idle UDP.
        sb.append("PersistentKeepalive = 25\n")
        return sb.toString()
    }

    // ---- WireGuard config (manual fallback) ------------------------------

    fun importWgConfigText(text: String, name: String) {
        when (val parsed = parseWireGuardConfig(text)) {
            is WgParseResult.Error -> setStatus(parsed.message)
            is WgParseResult.Ok -> {
                secureStore.putWgConfig(name, parsed.info.originalText)
                _uiState.update {
                    it.copy(
                        hasWgConfig = true,
                        wgConfigName = name,
                        wgEndpoint = "${parsed.info.endpointHost}:${parsed.info.endpointPort}",
                        autoConfigForAccountId = null,
                        statusMessage = "کانفیگ WireGuard ذخیره شد (رمزگذاری‌شده)"
                    )
                }
            }
        }
    }

    fun importWgConfigUri(uri: Uri) {
        viewModelScope.launch {
            val text = withContext(Dispatchers.IO) {
                try {
                    app.contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
                } catch (_: Exception) {
                    null
                }
            }
            if (text.isNullOrBlank()) {
                setStatus("خواندن فایل ممکن نشد")
                return@launch
            }
            val name = uri.lastPathSegment?.substringAfterLast("/") ?: "wireguard.conf"
            importWgConfigText(text, name)
        }
    }

    fun removeWgConfig() {
        val state = _uiState.value.connectionState
        if (state is VpnState.Connected || state is VpnState.Connecting) {
            setStatus("اول اتصال را قطع کن، بعد کانفیگ را حذف کن")
            return
        }
        secureStore.clearWgConfig()
        _uiState.update {
            it.copy(
                hasWgConfig = false,
                wgConfigName = null,
                wgEndpoint = null,
                autoConfigForAccountId = null,
                statusMessage = "کانفیگ حذف شد"
            )
        }
    }

    // ---- Automatic WireGuard config (main flow) --------------------------

    /**
     * Build the WireGuard config for [server] from the Proton API, for
     * [account]. Reuses the account's registered keypair/certificate
     * while it is still valid; otherwise fetches a fresh keypair and
     * registers it. The generated .conf goes into the same slot the
     * tunnel reads. Returns Ok only when a config is ready.
     */
    private suspend fun ensureAutoConfig(
        account: StoredAccount,
        server: ProtonServer
    ): AutoConfigResult {
        val now = System.currentTimeMillis()
        var keys = secureStore.getWgKeys(account.id)
        if (keys == null || keys.expiresAtMs < now + 5 * 60 * 1000L) {
            if (account.isWebCookie) {
                // 1.0.14: a cookie account has no server-generated EC
                // key — the keypair is generated on the phone and
                // registered with the web session (their client's flow).
                val local = try {
                    WireGuardAutoConfig.generateLocalKeys()
                } catch (e: Exception) {
                    return AutoConfigResult.Error(
                        "ساخت کلید ممکن نشد: ${e.message ?: e.javaClass.simpleName}"
                    )
                }
                val certResult = ProtonCookieApi.registerKey(
                    account.uid, server, local.ed25519PublicB64
                )
                if (certResult is ProtonCookieApi.CookieCertResult.Error) {
                    return AutoConfigResult.Error(
                        "ثبت گواهی در پروتون نشد: ${certResult.message}"
                    )
                }
                certResult as ProtonCookieApi.CookieCertResult.Success
                val expiresAtMs = if (certResult.expiresAtSec > 0) {
                    certResult.expiresAtSec * 1000L
                } else {
                    now + 7 * 24 * 3600 * 1000L
                }
                keys = StoredWgKeys(
                    ecPrivateBody = local.seedB64,
                    ecPublicBody = local.ed25519PublicB64,
                    x25519Private = local.x25519PrivateB64,
                    serialNumber = "",
                    expiresAtMs = expiresAtMs,
                    certificatePem = null
                )
                secureStore.saveWgKeys(account.id, keys)
            } else {
            // Fresh keypair + certificate registration.
            val keyResult = api.fetchCertificateKey(account.accessToken, account.uid)
            if (keyResult is CertKeyResult.Error) {
                return AutoConfigResult.Error("گرفتن کلید از پروتون نشد: ${keyResult.message}")
            }
            keyResult as CertKeyResult.Success
            val x25519 = try {
                WireGuardAutoConfig.x25519PrivateKeyFromEcPemBody(keyResult.privateKeyBody)
            } catch (e: Exception) {
                return AutoConfigResult.Error(
                    "تبدیل کلید پروتون ممکن نشد: ${e.message ?: e.javaClass.simpleName}"
                )
            }
            val expiresAtSec = now / 1000L + 7 * 24 * 3600L // session cert max: 7 days
            val certResult = api.registerCertificate(
                account.accessToken,
                account.uid,
                keyResult.publicKeyBody,
                "ProtonVPN Android",
                expiresAtSec
            )
            if (certResult is CertificateResult.Error) {
                return AutoConfigResult.Error("ثبت گواهی در پروتون نشد: ${certResult.message}")
            }
            certResult as CertificateResult.Success
            keys = StoredWgKeys(
                ecPrivateBody = keyResult.privateKeyBody,
                ecPublicBody = keyResult.publicKeyBody,
                x25519Private = x25519,
                serialNumber = certResult.serialNumber,
                expiresAtMs = certResult.expiresAtMs,
                certificatePem = certResult.certificatePem
            )
            secureStore.saveWgKeys(account.id, keys)
            }
        }
        val confText = try {
            WireGuardAutoConfig.buildConfig(keys.x25519Private, server)
        } catch (e: Exception) {
            return AutoConfigResult.Error(
                "ساخت کانفیگ ممکن نشد: ${e.message ?: e.javaClass.simpleName}"
            )
        }
        secureStore.putWgConfig("auto-${server.name}.conf", confText)
        _uiState.update {
            it.copy(
                hasWgConfig = true,
                wgConfigName = "auto-${server.name}.conf",
                wgEndpoint = "${server.ip}:51820",
                autoConfigForAccountId = account.id,
                statusMessage = "کانفیگ خودکار برای ${server.name} ساخته شد"
            )
        }
        return AutoConfigResult.Ok
    }

    // ---- Connect / disconnect ------------------------------------------

    /**
     * Main connect flow. A selected manual server builds its .conf
     * straight into the tunnel slot (no Proton account needed). For a
     * Proton server, if logged in and the server has a WireGuard
     * public key, the config is generated automatically from the API;
     * otherwise the manual .conf (if imported) is used. The tunnel is
     * only reported connected when it is really UP — never faked.
     */
    fun prepareAndConnect(onNeedPermission: (Intent) -> Unit) {
        viewModelScope.launch {
            val state = _uiState.value
            if (state.connectionState is VpnState.Connecting ||
                state.connectionState is VpnState.Connected ||
                state.isPreparingConnection
            ) {
                return@launch
            }
            // Manual server selected? Build its .conf straight into the
            // same slot the tunnel reads — no Proton account needed.
            val manual = state.selectedManualServer
            if (manual != null) {
                _uiState.update { it.copy(isPreparingConnection = true) }
                secureStore.putWgConfig(
                    "manual-${manual.name}.conf",
                    buildManualConfig(manual)
                )
                _uiState.update {
                    it.copy(
                        hasWgConfig = true,
                        wgConfigName = "manual-${manual.name}.conf",
                        wgEndpoint = manual.endpoint,
                        autoConfigForAccountId = null,
                        isPreparingConnection = false,
                        statusMessage = "کانفیگ سرور دستی «${manual.name}» آماده شد"
                    )
                }
                val prep = VpnService.prepare(app)
                if (prep != null) {
                    onNeedPermission(prep)
                } else {
                    startConnectService()
                }
                return@launch
            }
            val server = state.selectedServer
            if (server == null) {
                setStatus("اول یک سرور انتخاب کن")
                return@launch
            }
            _uiState.update { it.copy(isPreparingConnection = true) }
            var haveConfig = state.hasWgConfig
            val account = activeStoredAccount()
            if (account != null && server.wgPublicKey.isNotBlank()) {
                setStatus("در حال آماده‌سازی کانفیگ خودکار برای ${server.name}…")
                when (val prep = ensureAutoConfig(account, server)) {
                    is AutoConfigResult.Ok -> haveConfig = true
                    is AutoConfigResult.Error -> {
                        setStatus(
                            "کانفیگ خودکار نشد: ${prep.message}" +
                                if (haveConfig) " — از کانفیگ دستی استفاده می‌شود" else ""
                        )
                        if (!haveConfig) {
                            _uiState.update { it.copy(isPreparingConnection = false) }
                            return@launch
                        }
                    }
                }
            }
            _uiState.update { it.copy(isPreparingConnection = false) }
            if (!haveConfig) {
                setStatus(
                    if (account == null) {
                        "اول از تب «اکانت‌ها» وارد شو تا کانفیگ خودکار ساخته شود"
                    } else {
                        "برای این سرور کلید WireGuard نیست — کانفیگ دستی وارد کن"
                    }
                )
                return@launch
            }
            val prep = VpnService.prepare(app)
            if (prep != null) {
                onNeedPermission(prep)
            } else {
                startConnectService()
            }
        }
    }

    fun startConnectService() {
        val label = _uiState.value.selectedManualServer?.name
            ?: _uiState.value.selectedServer?.name
            ?: _uiState.value.wgConfigName
            ?: "پروتون"
        ContextCompat.startForegroundService(
            app,
            ProtonVpnService.connectIntent(app, label)
        )
    }

    fun disconnect() {
        viewModelScope.launch { store.saveWasConnected(false) }
        app.startService(ProtonVpnService.disconnectIntent(app))
    }

    private fun formatRefresh(ms: Long): String {
        if (ms <= 0L) return ""
        val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))
        return "آخرین به‌روزرسانی: $time"
    }

    class Factory(private val app: Application) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
            val handle = extras.createSavedStateHandle()
            return ProtonViewModel(app, handle) as T
        }
    }

    private companion object {
        const val KEY_SEARCH = "search_query"
        const val STALE_MS = 6 * 60 * 60 * 1000L
    }
}
