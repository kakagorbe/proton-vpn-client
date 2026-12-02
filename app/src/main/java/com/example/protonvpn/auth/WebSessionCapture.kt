package com.example.protonvpn.auth

import android.webkit.CookieManager
import org.json.JSONObject
import org.json.JSONTokener

/**
 * WebView login — how the session is captured from Proton's own web
 * client, without ever seeing the user's password.
 *
 * What Proton's web client actually stores (verified live 2026-12-01
 * from the real bundle at https://account.proton.me/assets/static/
 * public-index.*.js):
 *   - The session is kept in `sessionStorage` (and, when the web
 *     client persists it, in `localStorage`) under the key
 *     `proton:storage`.
 *   - The value is NOT plain JSON: it is the session JSON
 *     ({UID, AccessToken, RefreshToken, ...}) XOR-obfuscated with a
 *     random key. The key (base64) is kept in `window.name`, the
 *     ciphertext (base64) in the storage value. Both parts come
 *     straight from the bundle's own code:
 *         key   = base64(random bytes, padded to a 256 multiple)
 *         value = base64(json bytes XOR key bytes)
 *   - So decoding is: base64-decode both, XOR, UTF-8 decode, and
 *     cut the trailing random padding at the last '}'.
 *   - `proton:localID` in localStorage only holds the active
 *     session's numeric id — the tokens are NOT there.
 *
 * The extraction below mirrors that algorithm exactly. It also has a
 * fallback: any storage value that is already plain JSON containing
 * an AccessToken is accepted as-is. If Proton changes its storage
 * format, capture simply returns null and the user sees an honest
 * message — nothing is ever faked.
 *
 * The password is never read, never stored and never leaves the
 * WebView: the user types it into Proton's own page and solves any
 * CAPTCHA there. Only the three session tokens are taken over, and
 * they are stored exactly like the native SRP login stores them
 * (SecureStore).
 */
const val WEB_LOGIN_URL = "https://account.proton.me/login"

/**
 * Second login page: Proton VPN's own downloads page (WireGuard
 * section). Their free client logs in here, not on the proton.me
 * SPA — this page is much lighter and boots in a WebView where the
 * SPA shell can stay white. Used as the fallback when the proton.me
 * page never shows the form, and as the page the hidden API
 * transport loads.
 */
const val WEB_LOGIN_URL_VPN = "https://account.protonvpn.com/downloads#wireguard-configuration"

/** Cookie URLs the web session lives under (their client reads these). */
const val WEB_COOKIE_URL_VPN = "https://account.protonvpn.com/api/"
const val WEB_COOKIE_URL_ME = "https://account.proton.me/api/"

/**
 * The web session's identity is the AUTH-<uid> cookie (one per
 * logged-in account) on the two cookie URLs above. Their client
 * polls exactly this: a UID that was not there before the page
 * loaded means the user just logged in. The cookie carries no
 * tokens — it is only a detector; the tokens still come from the
 * storage scraping ([WEB_SESSION_JS]).
 */
fun parseAuthCookieUids(cookieHeader: String?): Set<String> {
    if (cookieHeader.isNullOrBlank()) return emptySet()
    return cookieHeader.split(";")
        .map { it.trim().substringBefore("=", "") }
        .filter { it.startsWith("AUTH-") && it.length > 5 }
        .map { it.removePrefix("AUTH-") }
        .toSet()
}

/** UIDs with a live web session right now (both cookie URLs). Never throws. */
fun readWebAuthUids(): Set<String> {
    return try {
        val cm = CookieManager.getInstance()
        parseAuthCookieUids(cm.getCookie(WEB_COOKIE_URL_VPN)) +
            parseAuthCookieUids(cm.getCookie(WEB_COOKIE_URL_ME))
    } catch (_: Exception) {
        emptySet()
    }
}

data class WebSession(
    val uid: String,
    val accessToken: String,
    val refreshToken: String,
    /** Best-effort display name (an email found on the page), may be null. */
    val usernameHint: String?
)

/**
 * Runs inside the WebView. Returns a JSON string
 * {"uid","accessToken","refreshToken","usernameHint"} or the string
 * "null" when no session is stored yet.
 */
const val WEB_SESSION_JS = """(function(){
  function b64ToBytes(s){
    try {
      var bin = atob(s);
      var b = new Uint8Array(bin.length);
      for (var i = 0; i < bin.length; i++) b[i] = bin.charCodeAt(i);
      return b;
    } catch (e) { return null; }
  }
  function tryDecode(cipherB64, keyB64){
    try {
      var key = b64ToBytes(keyB64);
      var data = b64ToBytes(cipherB64);
      if (!key || !data || key.length < data.length) return null;
      var out = new Uint8Array(data.length);
      for (var i = 0; i < data.length; i++) out[i] = data[i] ^ key[i];
      var text = new TextDecoder('utf-8').decode(out);
      var end = text.lastIndexOf('}');
      if (end < 0) return null;
      return JSON.parse(text.slice(0, end + 1));
    } catch (e) { return null; }
  }
  function findSession(){
    var keyB64 = null;
    try { keyB64 = JSON.parse(window.name); } catch (e) {}
    var stores = [sessionStorage, localStorage];
    for (var s = 0; s < stores.length; s++) {
      try {
        var v = stores[s].getItem('proton:storage');
        if (v && keyB64) {
          var o = tryDecode(v, keyB64);
          if (o && o.AccessToken && o.UID) return o;
        }
      } catch (e) {}
    }
    for (var s2 = 0; s2 < stores.length; s2++) {
      try {
        for (var i = 0; i < stores[s2].length; i++) {
          var k = stores[s2].key(i);
          var val = stores[s2].getItem(k);
          if (!val || val.indexOf('AccessToken') < 0) continue;
          try {
            var o2 = JSON.parse(val);
            if (o2 && o2.AccessToken && o2.UID) return o2;
          } catch (e) {}
        }
      } catch (e) {}
    }
    return null;
  }
  var session = findSession();
  if (!session) return 'null';
  var hint = '';
  try {
    var m = document.body ? document.body.innerText.match(/[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}/) : null;
    if (m) hint = m[0];
  } catch (e) {}
  return JSON.stringify({
    uid: session.UID || '',
    accessToken: session.AccessToken || '',
    refreshToken: session.RefreshToken || '',
    usernameHint: hint
  });
})()"""

/**
 * Parses what [WEB_SESSION_JS] returned through evaluateJavascript.
 * The callback value is itself a JSON-encoded string (or "null").
 * Returns null when there is no usable session.
 */
fun parseWebSessionResult(raw: String?): WebSession? {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty() || trimmed == "null") return null
    val inner = try {
        JSONTokener(trimmed).nextValue() as? String ?: return null
    } catch (_: Exception) {
        return null
    }
    if (inner == "null" || inner.isBlank()) return null
    return try {
        val o = JSONObject(inner)
        val uid = o.optString("uid")
        val access = o.optString("accessToken")
        val refresh = o.optString("refreshToken")
        if (uid.isBlank() || access.isBlank() || refresh.isBlank()) null
        else WebSession(
            uid = uid,
            accessToken = access,
            refreshToken = refresh,
            usernameHint = o.optString("usernameHint").ifBlank { null }
        )
    } catch (_: Exception) {
        null
    }
}
