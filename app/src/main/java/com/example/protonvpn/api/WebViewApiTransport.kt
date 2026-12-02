package com.example.protonvpn.api

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import com.example.protonvpn.auth.WEB_LOGIN_URL_VPN
import com.example.protonvpn.auth.readWebAuthUids
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference

/**
 * Last-resort Proton API transport through a hidden 1x1 WebView.
 *
 * When OkHttp cannot reach Proton at all (DNS blocked, TLS/SNI
 * filtered, IP filtered), the phone's own WebView often still can:
 * it uses the system network stack, and — once the user logged in
 * through the visible login WebView — it carries the same AUTH
 * cookies, so its fetch() calls are authenticated without any
 * Bearer token. The technique is the one their free client uses,
 * re-implemented here in our own Kotlin (not copied):
 *   - one invisible 1x1 WebView attached to the activity's content
 *     view, loading the Proton VPN downloads page;
 *   - a JavascriptInterface bridge ("ProtonApiBridge") returns the
 *     fetch() result to the app;
 *   - fetch() runs with credentials:include so the web session
 *     cookies go along, plus x-pm-uid / x-pm-appversion headers.
 *
 * Calls are serialized (one at a time) and bounded: the page must
 * load within 20 s, each fetch within 30 s. This transport returns
 * the RAW (HTTP status, body) — the caller parses the JSON and
 * checks Proton's Code itself, so a 401 stays distinguishable from
 * a network failure. It throws IOException when there is no web
 * session, the page never loads, or the fetch times out.
 *
 * The password is never involved here: only the web session cookies
 * the user already established by logging in are used.
 */
object WebViewApiTransport {

    /** App version the Proton web client reports for its API calls. */
    const val WEB_API_APP_VERSION = "web-vpn-settings@5.0.421.0"

    private const val FETCH_TIMEOUT_MS = 30_000L
    private const val PAGE_TIMEOUT_MS = 20_000L

    /** Raw HTTP answer from the transport: status + body text. */
    data class TransportResult(val status: Int, val body: String)

    private val mainHandler = Handler(Looper.getMainLooper())
    private val callMutex = Mutex()
    private var appCtx: Context? = null
    private var webView: WebView? = null

    @Volatile
    private var pageReady = false
    @Volatile
    private var loading = false
    private var pageDeferred: CompletableDeferred<Boolean>? = null
    private val fetchResult = AtomicReference<String?>(null)
    private var fetchDeferred: CompletableDeferred<String?>? = null
    /**
     * Per-call token echoed back by the JS bridge: a fetch that
     * resolves after its 30 s timeout must never complete the NEXT
     * call's deferred with stale data.
     */
    @Volatile
    private var fetchToken: String? = null

    /**
     * The JS bridge. The token is echoed back by the page so a late
     * result from a timed-out call can never complete a newer call:
     * only the result whose token still matches the current call is
     * accepted.
     */
    private class Bridge(private val onResult: (String, String) -> Unit) {
        @JavascriptInterface
        fun onResult(token: String, json: String) {
            onResult(token, json)
        }
    }

    /**
     * Attach the hidden 1x1 WebView to [activity]'s content view.
     * Idempotent: a WebView that already has a parent (e.g. after a
     * rotation) is not re-added. Called from MainActivity.onCreate
     * on the main thread. The WebView is created with the application
     * context so it never leaks the activity.
     */
    fun attach(activity: Activity) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { attach(activity) }
            return
        }
        if (appCtx == null) appCtx = activity.applicationContext
        ensureWebViewLocked()
        val view = webView ?: return
        val content = activity.findViewById<ViewGroup>(android.R.id.content)
        // Rotation: the view may still be attached to the destroyed
        // activity's content view — detach it first, then re-attach
        // to this activity. (A WebView keeps its parent reference
        // until removeView is called, so a plain parent==null check
        // would leave it orphaned on the dead hierarchy.)
        if (view.parent != null && view.parent !== content) {
            (view.parent as? ViewGroup)?.removeView(view)
        }
        if (view.parent == null) {
            view.layoutParams = ViewGroup.LayoutParams(1, 1)
            view.visibility = View.INVISIBLE
            content?.addView(view)
        }
    }

    /** Tear the hidden WebView down. Not called in normal use — the
     * transport lives for the app's lifetime. */
    fun release() {
        runOnMain {
            val view = webView
            webView = null
            pageReady = false
            loading = false
            pageDeferred = null
            try {
                (view?.parent as? ViewGroup)?.removeView(view)
            } catch (_: Exception) {
            }
            try {
                view?.stopLoading()
            } catch (_: Exception) {
            }
            try {
                view?.destroy()
            } catch (_: Exception) {
            }
        }
    }

    private fun runOnMain(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) action()
        else mainHandler.post(action)
    }

    /** Create the WebView if needed (main thread) and start its page. */
    private fun ensureWebViewLocked() {
        val existing = webView
        if (existing != null) {
            if (!pageReady && !loading) startLoadLocked()
            return
        }
        val ctx = appCtx ?: return
        val view = WebView(ctx)
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
        }
        view.addJavascriptInterface(
            Bridge { token, json ->
                if (token == fetchToken) {
                    fetchResult.set(json)
                    fetchDeferred?.complete(json)
                }
            },
            "ProtonApiBridge"
        )
        view.webViewClient = object : WebViewClient() {
            override fun onPageFinished(v: WebView, url: String?) {
                pageReady = true
                loading = false
                pageDeferred?.complete(true)
            }

            override fun onReceivedError(
                v: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                if (request.isForMainFrame) {
                    loading = false
                    pageDeferred?.complete(false)
                }
            }
        }
        webView = view
        startLoadLocked()
    }

    private fun startLoadLocked() {
        loading = true
        pageReady = false
        pageDeferred = CompletableDeferred()
        webView?.loadUrl(WEB_LOGIN_URL_VPN)
    }

    /** Wait until the hidden page has loaded (20 s max). */
    private suspend fun ensurePageReady() {
        if (pageReady) return
        val ready = CompletableDeferred<Boolean>()
        runOnMain {
            ensureWebViewLocked()
            if (pageReady) {
                ready.complete(true)
                return@runOnMain
            }
            val waiting = pageDeferred
            if (waiting == null) {
                ready.complete(false)
                return@runOnMain
            }
            waiting.invokeOnCompletion {
                val done = try {
                    waiting.getCompleted()
                } catch (_: Exception) {
                    false
                }
                ready.complete(done)
            }
        }
        val ok = withTimeoutOrNull(PAGE_TIMEOUT_MS) { ready.await() } ?: false
        if (!ok) throw IOException("webview api: proton page did not load")
    }

    /**
     * One API call through the hidden WebView. [urlPath] is the path
     * after the host (e.g. "/api/vpn/logicals?Tier=0" or
     * "/core/v4/auth/info"); [baseUrl] is the host to call (null =
     * same-origin on the loaded Proton page). [uid] is the account
     * UID for x-pm-uid — when null, the UID of the live web session
     * is used. Throws IOException when there is no web session, the
     * page never loads, or the fetch times out.
     */
    suspend fun call(
        method: String,
        urlPath: String,
        uid: String?,
        body: JSONObject?,
        baseUrl: String? = null,
        appVersion: String = WEB_API_APP_VERSION
    ): TransportResult = callMutex.withLock {
        val effectiveUid = uid ?: readWebAuthUids().firstOrNull()
            ?: throw IOException("webview api: not signed in")
        ensurePageReady()
        val token = java.util.UUID.randomUUID().toString()
        val js = buildFetchJs(method, urlPath, effectiveUid, body, baseUrl, appVersion, token)
        val resultDeferred = CompletableDeferred<String?>()
        fetchToken = token
        fetchDeferred = resultDeferred
        fetchResult.set(null)
        runOnMain {
            try {
                webView?.evaluateJavascript(js, null)
            } catch (_: Exception) {
                resultDeferred.complete(null)
            }
        }
        val raw = withTimeoutOrNull(FETCH_TIMEOUT_MS) { resultDeferred.await() }
        if (fetchToken == token) fetchToken = null
        fetchDeferred = null
        val text = raw ?: throw IOException("webview api timed out ($urlPath)")
        parseTransportResult(text)
    }

    private fun parseTransportResult(raw: String): TransportResult {
        val parsed = try {
            JSONObject(raw)
        } catch (_: Exception) {
            throw IOException("webview api: bad result")
        }
        if (parsed.has("error")) {
            throw IOException("webview: ${parsed.optString("error")}")
        }
        return TransportResult(
            status = parsed.optInt("status", 0),
            body = parsed.optString("text", "")
        )
    }

    /**
     * fetch() with the web session cookies (credentials:include when
     * calling another Proton host, same-origin otherwise) and the
     * Proton web client's headers. The result comes back through the
     * ProtonApiBridge as {status, text} or {error}.
     */
    private fun buildFetchJs(
        method: String,
        urlPath: String,
        uid: String,
        body: JSONObject?,
        baseUrl: String?,
        appVersion: String,
        token: String
    ): String {
        val bodyLit = if (body == null) "null" else JSONObject.quote(body.toString())
        val sb = StringBuilder()
        sb.append("(function(){")
        sb.append("var tok=").append(JSONObject.quote(token)).append(";")
        sb.append("var body=").append(bodyLit).append(";")
        sb.append("var base=").append(JSONObject.quote(baseUrl ?: "")).append(";")
        sb.append("var opts={method:").append(JSONObject.quote(method)).append(",")
        sb.append("headers:{'x-pm-uid':").append(JSONObject.quote(uid)).append(",")
        sb.append("'x-pm-appversion':").append(JSONObject.quote(appVersion)).append(",")
        sb.append("'Accept':'application/vnd.protonmail.v1+json'")
        if (body != null) {
            sb.append(",'Content-Type':'application/json;charset=utf-8'")
        }
        sb.append("},credentials:base?'include':'same-origin'};")
        sb.append("if(body!==null)opts.body=body;")
        sb.append("fetch(base+").append(JSONObject.quote(urlPath)).append(",opts)")
        sb.append(".then(function(r){return r.text().then(function(t){")
        sb.append("window.ProtonApiBridge.onResult(tok,JSON.stringify({status:r.status,text:t}));});})")
        sb.append(".catch(function(e){")
        sb.append("window.ProtonApiBridge.onResult(tok,JSON.stringify({error:String(e&&e.message||e)}));});")
        sb.append("})();")
        return sb.toString()
    }
}
