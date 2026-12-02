package com.example.protonvpn.ui

import android.net.http.SslError
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.protonvpn.auth.WEB_LOGIN_URL_VPN
import com.example.protonvpn.auth.WEB_SESSION_JS
import com.example.protonvpn.auth.WebSession
import com.example.protonvpn.auth.parseWebSessionResult
import com.example.protonvpn.auth.readWebAuthUids
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Web login, rebuilt from scratch in 1.0.14 as an exact copy of the
 * working Proton VPN Free login (ProtonLoginActivity) — same
 * behavior, same layout values:
 *
 *   - Plain WebView: JavaScript + DOM storage + database only.
 *     Default user agent, default viewport, no popups, no
 *     mixed-content mode, no cookie wipe, no JS injection into the
 *     login page, no watchdog, no console-error display.
 *   - Loads ONLY https://account.protonvpn.com/downloads
 *     (the WireGuard section). No proton.me page at all.
 *   - Cookie polling every 1.5 s: a new AUTH-<uid> cookie means the
 *     user just logged in; an old one is validated once.
 *   - After login the servers are fetched with up to 3 retries,
 *     5 s apart; the Done button turns purple only when they are
 *     ready. Closing returns serversReady (the caller just hides
 *     this screen; the servers already live in the ViewModel state).
 *
 * Layout — their exact values (dp, so it renders the same on any
 * phone): root column, background #0F1113; header padding 16dp
 * sides / 12dp top / 8dp bottom, 28dp spacer, title "حساب Proton
 * VPN" white 20sp bold centered (weight 1), "›" white 30sp, 28dp
 * wide, tap = close; subtitle #A1A1AA 13sp centered, padding 8dp
 * sides / 6dp top / 4dp bottom; WebView fills the middle; status
 * line white 14sp centered, padding 16dp sides / 10dp top / 6dp
 * bottom, hidden until needed; Done "تمام" white 17sp, full width,
 * background #8A8A8E while not ready / #6D4AFF when ready, container
 * padding 16dp sides / 4dp top / 16dp bottom.
 *
 * The one part that stays OURS (1.0.14, token path first): after
 * cookie detection confirms login, ONE storage read takes the
 * session tokens and hands them to the existing onLoginSuccess path
 * (same as SRP login) — our API layer uses Bearer tokens. If no
 * tokens come out within ~10 s, the screen switches automatically
 * to cookie mode for this account ([ProtonViewModel.loginWithWebCookie]):
 * username + servers + certificate come from the hidden-WebView
 * transport with the web session cookies, and the account is stored
 * with no tokens. No user action, no error shown for the token
 * failure itself — an error only appears if BOTH paths fail.
 *
 * Honest limitation, unchanged: a WebView uses the phone's SYSTEM
 * DNS, not the app's DNS-over-HTTPS, so this screen only loads
 * when the phone's own internet can reach Proton (e.g. while on
 * another VPN). If the page fails to load, the status line says so
 * plainly.
 */
@Composable
fun WebLoginScreen(vm: ProtonViewModel, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uiState by vm.uiState.collectAsState()

    var done by remember { mutableStateOf(false) }
    var pageLoaded by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var serversReady by remember { mutableStateOf(false) }
    var fetching by remember { mutableStateOf(false) }
    var fetchRetries by remember { mutableStateOf(0) }
    var oldSessionChecked by remember { mutableStateOf(false) }
    var oldSessionFlow by remember { mutableStateOf(false) }
    var loginSeenRunning by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    // Web-session UIDs that existed BEFORE this screen loaded. A UID
    // that appears later means the user just logged in here.
    val initialAuthUids = remember { readWebAuthUids() }

    val close: () -> Unit = {
        if (!done) {
            done = true
            try {
                CookieManager.getInstance().flush()
            } catch (_: Exception) {
            }
            onClose()
        }
    }

    // One storage read: the tokens come from Proton's web client
    // storage ([WEB_SESSION_JS]). Suspends until the page answers
    // (or the view is gone, then null). Used once per handover
    // attempt — never in a loop.
    val readSessionOnce: suspend () -> WebSession? = {
        val view = webViewRef
        if (view == null) {
            null
        } else {
            suspendCancellableCoroutine { cont ->
                try {
                    view.evaluateJavascript(WEB_SESSION_JS) { raw ->
                        if (cont.isActive) cont.resume(parseWebSessionResult(raw))
                    }
                } catch (_: Exception) {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
    }

    // Hand the login over to the ViewModel. First the token path
    // (one storage read, then the same onLoginSuccess path as SRP);
    // if no tokens come out within [tokenWaitMs], the cookie path
    // (username + servers through the hidden-WebView transport).
    // [isOldSession] marks the old-session validation flow, whose
    // auth failure also forgets the dead web session.
    val attemptHandover: (Long, Boolean) -> Unit = { tokenWaitMs, isOldSession ->
        if (!done && !fetching) {
            fetching = true
            oldSessionFlow = isOldSession
            status = if (isOldSession) {
                "در حال بررسی نشست قبلی…"
            } else {
                "در حال گرفتن سرورهای رایگان حسابت…"
            }
            scope.launch {
                var session: WebSession? = null
                var waited = 0L
                while (session == null && waited <= tokenWaitMs && !done) {
                    session = readSessionOnce()
                    if (session == null && waited < tokenWaitMs) {
                        delay(2000)
                        waited += 2000
                    }
                }
                if (done) return@launch
                if (session != null) {
                    loginSeenRunning = true
                    vm.loginWithWebSession(
                        uid = session.uid,
                        accessToken = session.accessToken,
                        refreshToken = session.refreshToken,
                        usernameHint = session.usernameHint
                    )
                } else {
                    val uid = readWebAuthUids()
                        .firstOrNull { it !in initialAuthUids }
                        ?: readWebAuthUids().firstOrNull()
                    if (uid == null) {
                        fetching = false
                        status = "نشست به برنامه نرسید — صفحه را ببند و دوباره وارد شو"
                    } else {
                        loginSeenRunning = true
                        vm.loginWithWebCookie(uid)
                    }
                }
            }
        }
    }

    // Transient failure: retry the whole handover up to 3 times,
    // 5 s apart; then give up with an honest message. A retry does
    // one immediate token read (the first attempt already waited
    // the full ~10 s window) and falls back to cookie mode again.
    val retryOrGiveUp: (String) -> Unit = { message ->
        if (fetchRetries < 3) {
            fetchRetries++
            status = "گرفتن سرورها ناموفق — تلاش دوباره…"
            loginSeenRunning = false
            val wasOldSession = oldSessionFlow
            scope.launch {
                delay(5000)
                if (!done) attemptHandover(0, wasOldSession)
            }
        } else {
            fetching = false
            oldSessionChecked = true
            status = "گرفتن سرورها ناموفق: $message — «تمام» را بزن و از صفحه‌ی اصلی دوباره تلاش کن"
            Toast.makeText(context, "گرفتن سرورها ناموفق", Toast.LENGTH_LONG).show()
        }
    }

    // Their checkSignedIn(): a UID that was not there before the
    // page loaded means the user just logged in; an old UID is
    // validated once (only after the page booted, so its storage
    // exists). Skipped while a fetch runs or the servers are ready
    // (their client would otherwise re-fetch every poll tick).
    val checkSignedIn: () -> Unit = {
        if (!done && !fetching && !serversReady) {
            val uids = readWebAuthUids()
            if (uids.isNotEmpty()) {
                if (uids.any { it !in initialAuthUids }) {
                    try {
                        CookieManager.getInstance().flush()
                    } catch (_: Exception) {
                    }
                    attemptHandover(10_000, false)
                } else if (!oldSessionChecked && pageLoaded) {
                    attemptHandover(10_000, true)
                }
            }
        }
    }

    // Cookie poll, every 1.5 s, until the screen closes.
    LaunchedEffect(Unit) {
        while (true) {
            delay(1500)
            if (done) break
            checkSignedIn()
        }
    }

    // Outcome of the handover the screen started: success is
    // servers + an active account (either path); a "session not
    // valid" error is the dead-session message (and, for an old
    // session, the dead cookies are forgotten so the login form
    // comes back); anything else is retried, then reported.
    LaunchedEffect(
        uiState.isLoggingIn,
        uiState.servers.size,
        uiState.loginError,
        uiState.serversError,
        uiState.isLoadingServers,
        uiState.activeAccountId,
        uiState.statusMessage
    ) {
        if (!fetching || done) return@LaunchedEffect
        // Still working: the login or the server fetch is in flight.
        if (uiState.isLoggingIn || uiState.isLoadingServers) return@LaunchedEffect
        // The ViewModel has not started the login yet.
        if (!loginSeenRunning) return@LaunchedEffect
        if (uiState.servers.isNotEmpty() && uiState.activeAccountId != null) {
            fetching = false
            serversReady = true
            status = null
            oldSessionChecked = true
            try {
                CookieManager.getInstance().flush()
            } catch (_: Exception) {
            }
            Toast.makeText(context, "سرور Proton اضافه شد", Toast.LENGTH_SHORT).show()
            return@LaunchedEffect
        }
        val loginError = uiState.loginError
        if (loginError != null) {
            if (loginError.contains("معتبر نیست")) {
                fetching = false
                oldSessionChecked = true
                status = "نشست پروتون تمام شده — با ایمیل و رمز وارد شو"
                if (oldSessionFlow) {
                    vm.forgetWebSession()
                    Toast.makeText(
                        context,
                        "نشست قبلی تمام شده — دوباره وارد شو",
                        Toast.LENGTH_LONG
                    ).show()
                }
            } else {
                retryOrGiveUp(loginError)
            }
            return@LaunchedEffect
        }
        if (uiState.servers.isEmpty()) {
            if (uiState.statusMessage.contains("منقضی شد")) {
                fetching = false
                oldSessionChecked = true
                status = "نشست پروتون تمام شده — با ایمیل و رمز وارد شو"
                if (oldSessionFlow) {
                    vm.forgetWebSession()
                    Toast.makeText(
                        context,
                        "نشست قبلی تمام شده — دوباره وارد شو",
                        Toast.LENGTH_LONG
                    ).show()
                }
            } else {
                retryOrGiveUp(uiState.serversError ?: "گرفتن سرورها ناموفق")
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0F1113))
    ) {
        // Header: 16dp sides, 12dp top, 8dp bottom.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Spacer(modifier = Modifier.width(28.dp))
                Text(
                    text = "حساب Proton VPN",
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .width(28.dp)
                        .clickable { close() },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "›",
                        color = Color.White,
                        fontSize = 30.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
            Text(
                text = "وارد شو یا حساب رایگان بساز. وقتی وارد شدی، برنامه سرورهای رایگان حسابت را خودش برمی‌دارد.",
                color = Color(0xFFA1A1AA),
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 4.dp)
            )
        }
        // WebView fills all remaining middle space.
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        // The app is dark-only: a dark canvas while
                        // the page loads, instead of a white flash.
                        setBackgroundColor(Color(0xFF0C0913).toArgb())
                        // Plain WebView, exactly like their client:
                        // JavaScript + DOM storage + database only.
                        // Default user agent, default viewport, no
                        // popups, no mixed-content mode, no cookie
                        // wipe, no JS injection into the login page.
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            databaseEnabled = true
                        }
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance()
                            .setAcceptThirdPartyCookies(this, true)
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView, url: String?) {
                                pageLoaded = true
                                checkSignedIn()
                            }

                            override fun onReceivedError(
                                view: WebView,
                                request: WebResourceRequest,
                                error: WebResourceError
                            ) {
                                if (request.isForMainFrame) {
                                    status = "صفحه باز نشد: ${error.description} — اینترنت را چک کن یا در مرورگر وارد شو"
                                }
                            }

                            override fun onReceivedSslError(
                                view: WebView,
                                handler: SslErrorHandler,
                                error: SslError
                            ) {
                                status = "اتصال امن به پروتون تایید نشد؛ شبکه گواهی را قبول نمی‌کند. با یک VPN دیگر وصل شو و دوباره تلاش کن."
                                // Never ignore a certificate error on a
                                // login page: the load is cancelled.
                                handler.cancel()
                            }

                            override fun shouldOverrideUrlLoading(
                                view: WebView,
                                request: WebResourceRequest
                            ): Boolean {
                                // Their client lets the WebView handle
                                // every link (including sign-up).
                                return false
                            }
                        }
                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView, newProgress: Int) {
                                if (newProgress >= 100) checkSignedIn()
                            }
                        }
                        // Load exactly once: the factory must never
                        // run a second load (e.g. if the view is ever
                        // recreated).
                        if (url == null) loadUrl(WEB_LOGIN_URL_VPN)
                        webViewRef = this
                    }
                },
                onRelease = { view ->
                    view.stopLoading()
                    view.destroy()
                },
                modifier = Modifier.fillMaxSize()
            )
        }
        // Status line: hidden until needed.
        if (status != null) {
            Text(
                text = status ?: "",
                color = Color.White,
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 6.dp)
            )
        }
        // Done button: grey until the servers are ready, then
        // purple. Always closes the screen (result = serversReady).
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp)
        ) {
            Button(
                onClick = { close() },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (serversReady) {
                        Color(0xFF6D4AFF)
                    } else {
                        Color(0xFF8A8A8E)
                    },
                    contentColor = Color.White
                ),
                shape = RectangleShape,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "تمام",
                    color = Color.White,
                    fontSize = 17.sp
                )
            }
        }
    }
}
