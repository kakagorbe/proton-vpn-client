package com.example.protonvpn.ui

import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import com.example.protonvpn.auth.WEB_LOGIN_URL
import com.example.protonvpn.auth.WEB_SESSION_JS
import com.example.protonvpn.auth.parseWebSessionResult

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
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WebLoginScreen(vm: ProtonViewModel, onClose: () -> Unit) {
    var pageLoading by remember { mutableStateOf(true) }
    var pageError by remember { mutableStateOf<String?>(null) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    val captured = remember { mutableStateOf(false) }
    val vmRef = rememberUpdatedState(vm)
    val onCloseRef = rememberUpdatedState(onClose)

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

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("ورود از طریق مرورگر") },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.Default.Close, contentDescription = "بستن")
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
            if (pageLoading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            Box(modifier = Modifier.fillMaxSize()) {
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                databaseEnabled = true
                                javaScriptCanOpenWindowsAutomatically = true
                            }
                            CookieManager.getInstance().apply {
                                setAcceptCookie(true)
                                setAcceptThirdPartyCookies(this@apply, true)
                            }
                            webViewClient = object : WebViewClient() {
                                override fun onPageStarted(
                                    view: WebView,
                                    url: String?,
                                    favicon: Bitmap?
                                ) {
                                    pageLoading = true
                                    pageError = null
                                }

                                override fun onPageFinished(view: WebView, url: String?) {
                                    pageLoading = false
                                    view.postDelayed({ tryCapture(view) }, 1200)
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
                            }
                            // Fresh browser login every time: drop any
                            // previous web session so a second account
                            // really gets its own login page.
                            CookieManager.getInstance().removeAllCookies(null)
                            WebStorage.getInstance().deleteAllData()
                            clearCache(true)
                            loadUrl(WEB_LOGIN_URL)
                            // Periodic capture loop (bounded).
                            val self = this
                            var attempts = 0
                            val check = object : Runnable {
                                override fun run() {
                                    if (captured.value || attempts >= 40) return
                                    attempts++
                                    tryCapture(self)
                                    self.postDelayed(this, 2500)
                                }
                            }
                            postDelayed(check, 2500)
                            webViewRef = this
                        }
                    },
                    onRelease = { view ->
                        view.stopLoading()
                        view.destroy()
                    },
                    modifier = Modifier.fillMaxSize()
                )
                if (pageError != null) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Spacer(modifier = Modifier.height(48.dp))
                        Text(
                            pageError ?: "",
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(onClick = { webViewRef?.reload() }) {
                            Text("تلاش دوباره")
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
    }
}
