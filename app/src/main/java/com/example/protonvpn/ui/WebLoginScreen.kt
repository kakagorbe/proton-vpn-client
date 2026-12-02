package com.example.protonvpn.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.net.http.SslError
import android.os.Message
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.protonvpn.auth.WEB_LOGIN_URL
import com.example.protonvpn.auth.WEB_LOGIN_URL_VPN
import com.example.protonvpn.auth.WEB_SESSION_JS
import com.example.protonvpn.auth.parseWebSessionResult
import com.example.protonvpn.auth.readWebAuthUids

/**
 * Login through Proton's own page, inside the app.
 *
 * Amin's SRP login hits Proton's human-verification (CAPTCHA) wall,
 * which only a real browser flow can pass. Here the user types their
 * credentials and solves any CAPTCHA inside this WebView, exactly
 * like in a browser. As soon as Proton's web client stores its
 * session, the tokens are captured ([WEB_SESSION_JS]) and handed to
 * the app — the password never leaves the WebView and is never
 * stored anywhere.
 *
 * Honest limitation: a WebView uses the phone's SYSTEM DNS, not the
 * app's DNS-over-HTTPS. So this screen only loads when the phone's
 * own internet can reach Proton (e.g. while Amin is on his Sanaei
 * VPN). If the page fails to load, the screen says so plainly.
 *
 * Failure handling (every way this page used to go silently white):
 *  - HTTP errors (403/429/5xx) on the main document surface as a
 *    message + retry instead of a blank page ([onReceivedHttpError]).
 *  - SSL errors surface as a message; the certificate is never
 *    blindly accepted on a login page ([onReceivedSslError]).
 *  - A hung load gets a ~30 s timeout with a message + retry.
 *  - A page that "finished" but rendered almost no text is treated
 *    as blank and reported, instead of sitting white forever.
 *  - The WebView canvas is dark (the app is dark-only), so a loading
 *    page never flashes white.
 *  - If the user visibly logged in (left /login) but no session was
 *    captured, a card offers a manual session re-check.
 *
 * 1.0.7 — the page still went white in the WebView although the same
 * URL works in Chrome on the same phone/VPN (Amin, 1.0.6): the page
 * reaches Proton and shows its own "Loading Proton Account..." shell,
 * then the SPA never finishes booting and the body goes white. The
 * 1.0.6 nets all missed that exact sequence: the one-shot blank
 * check runs 5 s after load and passes on the loading shell itself
 * (it is >30 chars), and the 30 s timeout is dead once
 * onPageFinished already cleared pageLoading — so a page that goes
 * white afterwards was never reported. Fixed here:
 *  - A repeating watchdog checks every 5 s whether the login form
 *    ever appeared; if nothing appears within ~25 s it reports a
 *    stuck page with a retry instead of sitting white forever.
 *  - A Chrome-like user agent: the default WebView UA carries the
 *    "wv" / "Version/4.0" markers, so Proton is now served (and
 *    boots) exactly like in Chrome.
 *  - Popup windows (hCaptcha and other Proton flows can open one)
 *    are now supported through WebChromeClient.onCreateWindow
 *    instead of being silently dropped.
 *  - loadUrl is guarded so the page can only ever load once, even
 *    if the view is ever recreated (a reload would restart the SPA
 *    boot from scratch each time).
 *
 * 1.0.10 — the 1.0.9 diagnostics showed a CSP error from a sub-frame
 * (not the login document), but only the LAST console error was kept
 * (takeLast(3)) and shown, so the real boot error — if any — stayed
 * hidden. Now the last 10 console errors are all shown, plus the
 * current page URL, so the actual boot failure can be seen.
 *
 * 1.0.11 — fallback login page + cookie polling (technique from a
 * working free Proton client):
 *  - A second login page (account.protonvpn.com/downloads, the
 *    WireGuard section) is offered when the proton.me SPA stays
 *    white; it is a much lighter page and boots where the SPA does
 *    not. protonvpn.com is now allowed to stay in this WebView.
 *  - Session detection also polls CookieManager for a new AUTH-<uid>
 *    cookie every poll tick: a UID that was not there before the
 *    page loaded means the user logged in, even if the storage
 *    scraping cannot read the tokens yet.
 *  - Cookies/storage are NO LONGER wiped on every open: the wipe
 *    destroyed the previous web session each time (and could land
 *    after the fresh login). Wiping now only happens on the explicit
 *    "other account" action, sequenced through the wipe callback
 *    before the reload.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WebLoginScreen(vm: ProtonViewModel, onClose: () -> Unit) {
    var pageLoading by remember { mutableStateOf(true) }
    var pageError by remember { mutableStateOf<String?>(null) }
    var showCaptureHelp by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var currentUrl by remember { mutableStateOf<String?>(null) }
    var popupWebView by remember { mutableStateOf<WebView?>(null) }
    var watchdogRunnable by remember { mutableStateOf<Runnable?>(null) }
    var captureCheckRunnable by remember { mutableStateOf<Runnable?>(null) }
    // JS console errors from the page (diagnostic: tells us exactly why
    // Proton's app does not boot inside this WebView) and the WebView
    // package version (an outdated System WebView is the usual suspect).
    var consoleErrors by remember { mutableStateOf<List<String>>(emptyList()) }
    var webViewVersion by remember { mutableStateOf<String?>(null) }
    val captured = remember { mutableStateOf(false) }
    val vmRef = rememberUpdatedState(vm)
    val onCloseRef = rememberUpdatedState(onClose)
    // 1.0.11: the login page currently loaded (proton.me or the
    // protonvpn.com fallback) — the "other account" wipe reloads this one.
    var currentLoginUrl by remember { mutableStateOf(WEB_LOGIN_URL) }
    // 1.0.11: web-session UIDs that existed BEFORE this screen loaded.
    // A UID that appears later means the user just logged in here.
    val initialAuthUids = remember { readWebAuthUids() }

    // Closes (and destroys) a popup window opened by the page, e.g.
    // the hCaptcha challenge. The state is cleared first so the
    // dialog goes away, then the detached view is destroyed.
    val closePopup: () -> Unit = {
        val popup = popupWebView
        popupWebView = null
        popup?.let { it.stopLoading(); it.destroy() }
    }

    // One-shot + periodic capture: the web client writes its session
    // asynchronously after login, so we check on every page load and
    // keep checking every 2.5 s for up to ~100 s while the screen is open.
    val tryCapture: (WebView) -> Unit = remember {
        { view ->
            if (!captured.value) {
                view.evaluateJavascript(WEB_SESSION_JS) { raw ->
                    if (captured.value) return@evaluateJavascript
                    val session = parseWebSessionResult(raw) ?: return@evaluateJavascript
                    captured.value = true
                    vmRef.value.loginWithWebSession(
                        uid = session.uid,
                        accessToken = session.accessToken,
                        refreshToken = session.refreshToken,
                        usernameHint = session.usernameHint
                    )
                    onCloseRef.value()
                }
            }
        }
    }

    // Manual re-check: the user visibly logged in on the page but the
    // session was not captured (e.g. Proton changed its storage
    // format). Tries once now and keeps trying briefly.
    val recheckCapture: () -> Unit = {
        webViewRef?.let { view ->
            showCaptureHelp = false
            var attempts = 0
            val loop = object : Runnable {
                override fun run() {
                    if (captured.value) return
                    if (attempts >= 12) {
                        showCaptureHelp = true
                        return
                    }
                    attempts++
                    tryCapture(view)
                    view.postDelayed(this, 2500)
                }
            }
            tryCapture(view)
            view.postDelayed(loop, 2500)
        }
    }

    // 1.0.11: load another login page in the same WebView (the
    // protonvpn.com fallback). Resets the error state; onPageStarted
    // resets the watchdog counter.
    val loadLoginPage: (String) -> Unit = { url ->
        webViewRef?.let { view ->
            pageError = null
            pageLoading = true
            showCaptureHelp = false
            currentLoginUrl = url
            view.loadUrl(url)
        }
    }

    // 1.0.11: "log in as a different account": wipe the web session
    // and reload the current login page. The wipe is sequenced
    // through removeAllCookies' callback BEFORE the reload, so it
    // can never land after (and kill) the fresh login — the old code
    // wiped on every open with a null callback and raced the load.
    val wipeForOtherAccount: () -> Unit = {
        webViewRef?.let { view ->
            view.stopLoading()
            pageError = null
            pageLoading = true
            showCaptureHelp = false
            CookieManager.getInstance().removeAllCookies {
                WebStorage.getInstance().deleteAllData()
                view.clearCache(true)
                view.post { view.loadUrl(currentLoginUrl) }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("ورود از طریق مرورگر") },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.Default.Close, contentDescription = "بستن")
                    }
                },
                actions = {
                    // Reload is always available, not only on error:
                    // a blank or half-loaded page is fixed by one tap.
                    IconButton(onClick = { webViewRef?.reload() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "بارگذاری دوباره")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Text(
                "اینجا صفحه ورود خود پروتون است — اگر کپچا خواست، همین‌جا حلش کن. " +
                    "بعد از ورود، نشست به برنامه داده می‌شود و رمزت هیچ‌جا ذخیره نمی‌شود. " +
                    "اگر صفحه باز نشد، اول با یک VPN دیگر وصل شو.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
            )
            Row(modifier = Modifier.padding(horizontal = 14.dp)) {
                OutlinedButton(onClick = wipeForOtherAccount) {
                    Text("ورود با اکانت دیگر")
                }
            }
            if (webViewVersion != null) {
                Text(
                    "نسخه WebView گوشی: $webViewVersion",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 14.dp)
                )
            }
            if (currentUrl != null) {
                Text(
                    "آدرس صفحه: $currentUrl",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 14.dp)
                )
            }
            if (pageLoading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            Box(modifier = Modifier.fillMaxSize()) {
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            // The app is dark-only: a dark canvas while
                            // the page loads, instead of a white flash.
                            setBackgroundColor(Color.parseColor("#0C0913"))
                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                databaseEnabled = true
                                javaScriptCanOpenWindowsAutomatically = true
                                setSupportMultipleWindows(true)
                                // Proton serves everything over HTTPS, but
                                // tolerate mixed content the way a browser
                                // does instead of silently blanking the page.
                                mixedContentMode =
                                    WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                // Look like Chrome, not like an embedded
                                // view: Proton's web app boots as in
                                // Chrome when the "wv" / "Version/4.0"
                                // markers are gone.
                                userAgentString = chromeLikeUa(ctx)
                                // Fit the page to the phone screen the way
                                // Chrome does: respect the viewport tag and
                                // zoom out so the whole login form lands
                                // inside the visible area instead of off-screen.
                                useWideViewPort = true
                                loadWithOverviewMode = true
                            }
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance()
                                .setAcceptThirdPartyCookies(this, true)
                            // Counts consecutive watchdog checks that saw
                            // no login form; reset on every new page load.
                            var watchdogBad = 0
                            // 1.0.11: set once a new AUTH-<uid> cookie is
                            // seen (the user logged in here) — the
                            // watchdog must not report "blank page" for a
                            // logged-in page, and the cookie poll below
                            // fires only once per login.
                            var cookieLoginSeen = false
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView,
                                    request: WebResourceRequest
                                ): Boolean {
                                    val uri = request.url ?: return false
                                    val scheme = uri.scheme ?: return false
                                    if (scheme != "http" && scheme != "https") {
                                        // mailto:, tel: … — hand it to the
                                        // system, never to this WebView.
                                        try {
                                            view.context.startActivity(
                                                Intent(Intent.ACTION_VIEW, uri)
                                            )
                                        } catch (_: Exception) {
                                        }
                                        return true
                                    }
                                    val host = uri.host.orEmpty()
                                    val staysInApp = host == "proton.me" ||
                                        host.endsWith(".proton.me") ||
                                        host == "protonvpn.com" ||
                                        host.endsWith(".protonvpn.com") ||
                                        host == "protonmail.com" ||
                                        host.endsWith(".protonmail.com") ||
                                        host == "hcaptcha.com" ||
                                        host.endsWith(".hcaptcha.com")
                                    if (staysInApp) return false
                                    // Any other link (help pages, opening
                                    // the reset flow in a browser…) opens
                                    // in the phone's browser instead of
                                    // hijacking this login.
                                    return try {
                                        view.context.startActivity(
                                            Intent(
                                                Intent.ACTION_VIEW,
                                                Uri.parse(uri.toString())
                                            )
                                        )
                                        true
                                    } catch (_: Exception) {
                                        false
                                    }
                                }

                                override fun onPageStarted(
                                    view: WebView,
                                    url: String?,
                                    favicon: Bitmap?
                                ) {
                                    pageLoading = true
                                    pageError = null
                                    showCaptureHelp = false
                                    currentUrl = url
                                    watchdogBad = 0
                                }

                                override fun onPageFinished(view: WebView, url: String?) {
                                    pageLoading = false
                                    currentUrl = url
                                    view.postDelayed({ tryCapture(view) }, 1200)
                                    // Blank-page guard: a page that
                                    // "finished" but rendered almost no
                                    // text used to sit white forever. If
                                    // almost nothing rendered a few
                                    // seconds after load, say so plainly.
                                    view.postDelayed({
                                        if (!captured.value && pageError == null) {
                                            view.evaluateJavascript(
                                                "(function(){try{return document.body?document.body.innerText.length:0}catch(e){return -1}})()"
                                            ) { raw ->
                                                val len = raw?.trim()?.toIntOrNull() ?: -1
                                                if (len >= 0 && len < 30 && pageError == null) {
                                                    pageLoading = false
                                                    pageError = "صفحه پروتون خالی ماند و فرم ورود نیامد؛ " +
                                                        "با یک VPN دیگر وصل شو و دوباره تلاش کن."
                                                }
                                            }
                                        }
                                    }, 5000)
                                    // If the user visibly left the login
                                    // page (Proton redirects after a
                                    // successful login) but no session was
                                    // captured, the capture itself must
                                    // have failed — offer a manual re-check.
                                    // 1.0.11: only for the proton.me flow —
                                    // the fallback page never contains
                                    // /login, and its post-login state is
                                    // owned by the cookie poll instead.
                                    val leftLogin = url != null &&
                                        !url.contains("/login") &&
                                        currentLoginUrl.contains("/login")
                                    if (leftLogin) {
                                        view.postDelayed({
                                            if (!captured.value && pageError == null) {
                                                showCaptureHelp = true
                                            }
                                        }, 10_000)
                                    }
                                }

                                override fun onReceivedError(
                                    view: WebView,
                                    request: WebResourceRequest,
                                    error: WebResourceError
                                ) {
                                    if (request.isForMainFrame) {
                                        pageLoading = false
                                        pageError =
                                            "صفحه پروتون باز نشد؛ اگر با VPN وصل نیستی، " +
                                                "اول با یک VPN دیگر وصل شو و دوباره تلاش کن."
                                    }
                                }

                                override fun onReceivedHttpError(
                                    view: WebView,
                                    request: WebResourceRequest,
                                    errorResponse: WebResourceResponse
                                ) {
                                    if (request.isForMainFrame) {
                                        pageLoading = false
                                        val code = errorResponse.statusCode
                                        pageError = when (code) {
                                            403 -> "پروتون صفحه ورود را رد کرد (خطای ۴۰۳)؛ شاید موقتاً مسدود شده‌ای. با یک VPN دیگر وصل شو و دوباره تلاش کن."
                                            429 -> "تلاش‌های ورود زیاد شده (خطای ۴۲۹)؛ چند دقیقه صبر کن و دوباره تلاش کن."
                                            in 500..599 -> "سرور پروتون فعلاً خطا می‌دهد (خطای $code)؛ کمی بعد دوباره تلاش کن."
                                            else -> "صفحه پروتون با خطای $code باز نشد؛ دوباره تلاش کن."
                                        }
                                    }
                                }

                                override fun onReceivedSslError(
                                    view: WebView,
                                    handler: SslErrorHandler,
                                    error: SslError
                                ) {
                                    pageLoading = false
                                    pageError =
                                        "اتصال امن به پروتون تایید نشد؛ شبکه گواهی را قبول نمی‌کند. " +
                                            "با یک VPN دیگر وصل شو و دوباره تلاش کن."
                                    // Never ignore a certificate error on a
                                    // login page: the load is cancelled.
                                    handler.cancel()
                                }
                            }
                            webChromeClient = object : WebChromeClient() {
                                override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean {
                                    if (consoleMessage.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                                        consoleErrors = (consoleErrors + consoleMessage.message()).takeLast(10)
                                    }
                                    return super.onConsoleMessage(consoleMessage)
                                }

                                override fun onCreateWindow(
                                    view: WebView,
                                    isDialog: Boolean,
                                    isUserGesture: Boolean,
                                    resultMsg: Message
                                ): Boolean {
                                    // hCaptcha (and other Proton flows) can
                                    // open a popup window; without this the
                                    // window.open() call is silently dropped
                                    // and the flow stalls. The popup is shown
                                    // as a full-screen dialog over this screen
                                    // and talks back to the main page through
                                    // window.opener, exactly like in a browser.
                                    return try {
                                        val popup = WebView(view.context).apply {
                                            setBackgroundColor(Color.parseColor("#0C0913"))
                                            settings.apply {
                                                javaScriptEnabled = true
                                                domStorageEnabled = true
                                                databaseEnabled = true
                                                javaScriptCanOpenWindowsAutomatically = true
                                                setSupportMultipleWindows(true)
                                                mixedContentMode =
                                                    WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                                userAgentString = chromeLikeUa(view.context)
                                                // Same fit-to-screen as the main view,
                                                // so popups (hCaptcha) are visible too.
                                                useWideViewPort = true
                                                loadWithOverviewMode = true
                                            }
                                            CookieManager.getInstance()
                                                .setAcceptThirdPartyCookies(this, true)
                                            webViewClient = WebViewClient()
                                            webChromeClient = object : WebChromeClient() {
                                                override fun onCloseWindow(window: WebView) {
                                                    closePopup()
                                                }
                                            }
                                        }
                                        popupWebView = popup
                                        val transport =
                                            resultMsg.obj as WebView.WebViewTransport
                                        transport.webView = popup
                                        resultMsg.sendToTarget()
                                        true
                                    } catch (_: Exception) {
                                        false
                                    }
                                }
                            }
                            // 1.0.11: NO wipe here anymore. Wiping on
                            // every open destroyed the previous web
                            // session each time (a second account could
                            // never reuse it, and the async wipe could
                            // land after the fresh login). Wiping now
                            // only happens on the explicit "other
                            // account" action, sequenced through its
                            // callback.
                            // Load exactly once: the factory must never run
                            // a second load (e.g. if the view is ever
                            // recreated), or the SPA would restart its
                            // boot from scratch each time.
                            if (url == null) loadUrl(WEB_LOGIN_URL)
                            // Load timeout: a hung page used to spin
                            // forever. After ~30 s with no finish, say
                            // so plainly instead of spinning endlessly.
                            postDelayed({
                                if (pageLoading) {
                                    pageLoading = false
                                    pageError = "صفحه پروتون خیلی طول کشید و باز نشد؛ اینترنت یا VPN را چک کن و دوباره تلاش کن."
                                }
                            }, 30_000)
                            // Periodic capture loop (bounded).
                            val self = this
                            var attempts = 0
                            val check = object : Runnable {
                                override fun run() {
                                    if (captured.value) return
                                    if (attempts >= 40) {
                                        showCaptureHelp = true
                                        return
                                    }
                                    attempts++
                                    tryCapture(self)
                                    // 1.0.11: cookie poll — a new AUTH-<uid>
                                    // cookie means the user logged in on
                                    // this page even if the storage scrape
                                    // cannot read the tokens yet. Try the
                                    // capture right now; if the tokens
                                    // still do not come out, offer the
                                    // manual re-check instead of sitting
                                    // silent.
                                    if (!cookieLoginSeen) {
                                        val uids = readWebAuthUids()
                                        if (uids.any { it !in initialAuthUids }) {
                                            cookieLoginSeen = true
                                            tryCapture(self)
                                            self.postDelayed({
                                                if (!captured.value) showCaptureHelp = true
                                            }, 5000)
                                        }
                                    }
                                    self.postDelayed(this, 2500)
                                }
                            }
                            postDelayed(check, 2500)
                            captureCheckRunnable = check
                            // Watchdog: Proton's SPA sometimes never
                            // finishes booting inside a WebView — it sits
                            // on "Loading Proton Account..." and then the
                            // body goes white. The one-shot blank check
                            // above already passed by then (the loading
                            // shell itself is >30 chars), and the 30 s
                            // timeout above is dead once onPageFinished
                            // cleared pageLoading — so a page that goes
                            // white afterwards was never reported. Check
                            // the page state every 5 s; if the login form
                            // never appears within ~25 s, say so plainly
                            // instead of sitting white forever.
                            val watchdogStateJs =
                                "(function(){try{" +
                                    "var b=document.body;if(!b)return 'empty';" +
                                    "var vis=false;" +
                                    "var ins=document.querySelectorAll('input');" +
                                    "for(var i=0;i<ins.length;i++){" +
                                    "var el=ins[i];var cs=getComputedStyle(el);" +
                                    "if(el.type!=='hidden'&&cs.display!=='none'&&cs.visibility!=='hidden'&&el.offsetWidth>0){vis=true;break;}" +
                                    "};" +
                                    "if(vis)return 'form';" +
                                    "var t=b.innerText||'';" +
                                    "if(t.indexOf('Loading Proton Account')>=0)return 'loading';" +
                                    "if(t.replace(/\\s/g,'').length<30)return 'empty';" +
                                    "return 'other';" +
                                    "}catch(e){return 'error'}})()"
                            val watchdog = object : Runnable {
                                override fun run() {
                                    // 1.0.11: a logged-in page has no login
                                    // form either — never report it blank.
                                    if (captured.value || pageError != null || cookieLoginSeen) return
                                    self.evaluateJavascript(watchdogStateJs) { raw ->
                                        if (captured.value || pageError != null) return@evaluateJavascript
                                        val state = raw?.trim()?.trim('"').orEmpty()
                                        if (state == "form") {
                                            watchdogBad = 0
                                            return@evaluateJavascript
                                        }
                                        // The user already left /login (a
                                        // post-login page has no login form
                                        // either) — the capture-help card
                                        // owns that state, not this watchdog.
                                        val urlNow = currentUrl
                                        if (urlNow != null && !urlNow.contains("/login")) {
                                            watchdogBad = 0
                                            return@evaluateJavascript
                                        }
                                        watchdogBad++
                                        if (watchdogBad >= 5) {
                                            pageLoading = false
                                            pageError = if (state == "loading") {
                                                "صفحه پروتون روی «در حال بارگذاری» گیر کرد و فرم ورود نیامد؛ " +
                                                    "مرورگر داخلی برنامه نتوانست وب‌اپ پروتون را کامل لود کند " +
                                                    "(در کروم گوشی باز می‌شود). دوباره تلاش کن؛ اگر باز هم نشد " +
                                                    "از «لاگین کردن معمولی» استفاده کن."
                                            } else {
                                                "صفحه پروتون خالی ماند و فرم ورود نیامد؛ مرورگر داخلی " +
                                                    "برنامه نتوانست وب‌اپ پروتون را کامل لود کند. دوباره " +
                                                    "تلاش کن؛ اگر باز هم نشد از «لاگین کردن معمولی» " +
                                                    "استفاده کن."
                                            }
                                        }
                                    }
                                    if (!captured.value && pageError == null) {
                                        self.postDelayed(this, 5000)
                                    }
                                }
                            }
                            postDelayed(watchdog, 5000)
                            watchdogRunnable = watchdog
                            webViewVersion = WebView.getCurrentWebViewPackage()?.versionName
                            webViewRef = this
                        }
                    },
                    onRelease = { view ->
                        watchdogRunnable?.let { view.removeCallbacks(it) }
                        captureCheckRunnable?.let { view.removeCallbacks(it) }
                        view.stopLoading()
                        popupWebView?.destroy()
                        view.destroy()
                    },
                    modifier = Modifier.fillMaxSize()
                )
                if (pageError != null) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(24.dp)
                            .verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Spacer(modifier = Modifier.height(48.dp))
                        Text(
                            pageError ?: "",
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center
                        )
                        if (consoleErrors.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                "خطاهای صفحه: " + consoleErrors.joinToString("\n\n"),
                                style = MaterialTheme.typography.bodySmall,
                                textAlign = TextAlign.Center
                            )
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(onClick = { webViewRef?.reload() }) {
                            Text("تلاش دوباره")
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedButton(onClick = { loadLoginPage(WEB_LOGIN_URL_VPN) }) {
                            Text("تلاش با صفحه دیگر پروتون")
                        }
                    }
                }
                if (consoleErrors.isNotEmpty() && pageError == null && !showCaptureHelp) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp)
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    "خطای صفحه وب:",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Text(
                                    consoleErrors.joinToString("\n\n"),
                                    style = MaterialTheme.typography.bodySmall
                                )
                                // 1.0.12: the fallback button must live here too. A white
                                // page shows console errors with pageError == null, so the
                                // button in the pageError branch above never appears in
                                // exactly the state it is needed for.
                                Spacer(modifier = Modifier.height(8.dp))
                                OutlinedButton(onClick = { loadLoginPage(WEB_LOGIN_URL_VPN) }) {
                                    Text("تلاش با صفحه دیگر پروتون")
                                }
                            }
                        }
                    }
                }
                if (showCaptureHelp && pageError == null) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp)
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text(
                                    "به نظر می‌رسد در مرورگر وارد شدی ولی نشست به برنامه نرسید؛ " +
                                        "شاید پروتون روش ذخیره نشست را عوض کرده باشد.",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Row {
                                    Button(onClick = recheckCapture) {
                                        Text("بررسی دوباره نشست")
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    OutlinedButton(onClick = { showCaptureHelp = false }) {
                                        Text("بستن")
                                    }
                                }
                            }
                        }
                    }
                }
                if (pageLoading) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }
            }
        }
        // Popup window (hCaptcha etc.) opened by the page: a
        // full-screen dialog over this screen.
        val popup = popupWebView
        if (popup != null) {
            Dialog(
                onDismissRequest = closePopup,
                properties = DialogProperties(usePlatformDefaultWidth = false)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surface)
                ) {
                    AndroidView(
                        factory = { popup },
                        modifier = Modifier.fillMaxSize()
                    )
                    IconButton(
                        onClick = closePopup,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "بستن پنجره")
                    }
                }
            }
        }
    }
}

/**
 * The default WebView user agent carries the "wv" / "Version/4.0"
 * markers, which mark the request as coming from an embedded view.
 * Proton's web app boots as in Chrome when those markers are gone.
 * Same engine, Chrome's identity.
 */
private fun chromeLikeUa(context: Context): String {
    val def = WebSettings.getDefaultUserAgent(context)
    return def
        .replace("Version/4.0 ", "")
        .replace("; wv", "")
        .replace(" wv", "")
}
