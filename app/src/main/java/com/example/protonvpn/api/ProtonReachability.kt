package com.example.protonvpn.api

import kotlinx.coroutines.delay
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.Buffer
import org.json.JSONObject
import java.io.IOException
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLParameters
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Reachability ladder for Proton API calls — the technique their free
 * client uses, re-implemented here in our own code (not copied):
 *   (a) direct OkHttp (with DoH) — the normal path, unchanged;
 *   (b) on IOException: DoH-resolve the host, TCP-probe :443, connect
 *       directly to the first reachable IP with a custom SNI factory
 *       (SNI = the real host, never faked) + a hostname verifier
 *       pinned to the real host + a Host header (2 tries);
 *   (c) hidden-WebView transport ([WebViewApiTransport]) — last resort,
 *       talks to Proton through the web session's cookies.
 *
 * The certificate is ALWAYS validated against the REAL host: the
 * system default trust manager is used, never trust-all. A fake or
 * random SNI is never used — the SNI is exactly the host the API
 * call was meant for.
 */
object ProtonReachability {

    /** System default trust manager — validates certificates normally. */
    fun defaultTrustManager(): X509TrustManager {
        val factory = TrustManagerFactory.getInstance(
            TrustManagerFactory.getDefaultAlgorithm()
        )
        factory.init(null as KeyStore?)
        return factory.trustManagers
            .filterIsInstance<X509TrustManager>()
            .first()
    }

    /**
     * SSLSocketFactory that sets the TLS SNI to [host] on every socket
     * it creates, delegating everything else to the default factory.
     * Needed when connecting to an IP literal: without it the SNI
     * would be the IP (or missing) and the handshake would fail.
     */
    fun sniSocketFactory(host: String): SSLSocketFactory {
        val delegate = SSLSocketFactory.getDefault() as SSLSocketFactory
        return object : SSLSocketFactory() {
            private fun withSni(socket: Socket): Socket {
                if (socket is SSLSocket) {
                    try {
                        val params: SSLParameters = socket.sslParameters
                        params.serverNames = listOf(
                            javax.net.ssl.SNIHostName(host)
                        )
                        socket.sslParameters = params
                    } catch (_: Exception) {
                    }
                }
                return socket
            }

            override fun createSocket(host: String, port: Int): Socket =
                withSni(delegate.createSocket(host, port))

            override fun createSocket(
                host: String,
                port: Int,
                localHost: InetAddress,
                localPort: Int
            ): Socket = withSni(delegate.createSocket(host, port, localHost, localPort))

            override fun createSocket(host: InetAddress, port: Int): Socket =
                withSni(delegate.createSocket(host, port))

            override fun createSocket(
                address: InetAddress,
                port: Int,
                localAddress: InetAddress,
                localPort: Int
            ): Socket = withSni(
                delegate.createSocket(address, port, localAddress, localPort)
            )

            override fun createSocket(
                socket: Socket,
                host: String,
                port: Int,
                autoClose: Boolean
            ): Socket = withSni(delegate.createSocket(socket, host, port, autoClose))

            override fun getDefaultCipherSuites(): Array<String> =
                delegate.defaultCipherSuites

            override fun getSupportedCipherSuites(): Array<String> =
                delegate.supportedCipherSuites
        }
    }

    /**
     * Hostname verifier that checks the certificate against the REAL
     * host, even though the socket went to an IP literal. Delegates
     * to the platform's default verifier — nothing is blindly trusted.
     */
    fun pinnedHostnameVerifier(host: String): HostnameVerifier =
        HostnameVerifier { _, session ->
            HttpsURLConnection.getDefaultHostnameVerifier().verify(host, session)
        }

    /**
     * Resolve [host] (DoH first, system DNS as fallback — same
     * [ProtonDns] the clients already use) and return the first IP
     * that answers a TCP connect on :443 within 3 s, or null when
     * none does. IPv4 is preferred (simpler IP-literal URL).
     * Blocking — call from Dispatchers.IO.
     */
    fun resolveReachableIp(host: String): String? {
        val addresses = try {
            ProtonDns.dns.lookup(host)
        } catch (_: Exception) {
            emptyList()
        }
        val ordered = addresses.sortedBy { it is Inet6Address }
        for (address in ordered) {
            val ip = address.hostAddress ?: continue
            try {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(address, 443), 3000)
                }
                return ip
            } catch (_: Exception) {
                // This IP does not answer — try the next one.
            }
        }
        return null
    }

    /**
     * Rung (b): rebuild [request] against a reachable IP literal of
     * its own host (SNI + hostname check + Host header all pinned to
     * the real host) and execute it, up to 2 tries with a 2 s pause
     * between them. Throws IOException when no IP answers or both
     * tries fail. The caller must close the returned [Response].
     */
    suspend fun executeDirectIp(
        baseClient: OkHttpClient,
        request: Request
    ): Response {
        val realHost = request.url.host
        val ip = resolveReachableIp(realHost)
            ?: throw IOException("no reachable IP for $realHost")
        val ipClient = baseClient.newBuilder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .sslSocketFactory(sniSocketFactory(realHost), defaultTrustManager())
            .hostnameVerifier(pinnedHostnameVerifier(realHost))
            .build()
        val ipUrl = request.url.newBuilder().host(ip).build()
        val ipRequest = request.newBuilder()
            .url(ipUrl)
            .header("Host", realHost)
            .build()
        var lastError: IOException? = null
        repeat(2) { attempt ->
            if (attempt > 0) delay(2000)
            try {
                return ipClient.newCall(ipRequest).execute()
            } catch (e: IOException) {
                lastError = e
            }
        }
        throw lastError ?: IOException("direct-IP connect failed")
    }

    /** Read a request's JSON body back out (for the WebView rung). */
    private fun requestBodyJson(request: Request): JSONObject? {
        val body = request.body ?: return null
        return try {
            val buffer = Buffer()
            body.writeTo(buffer)
            val text = buffer.readUtf8()
            if (text.isBlank()) null else JSONObject(text)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Run [request] through the whole ladder and return
     * (HTTP status, body text). Throws IOException only when all
     * three rungs fail. [webBaseUrl]/[webPathPrefix]/[webAppVersion]
     * describe the WebView rung: the VPN API talks to
     * https://account.protonvpn.com + "/api" + path with the web
     * client's app version; the core auth API talks to
     * https://mail-api.proton.me with its own path and app version.
     */
    suspend fun executeLadder(
        baseClient: OkHttpClient,
        request: Request,
        uid: String?,
        webBaseUrl: String,
        webPathPrefix: String,
        webAppVersion: String
    ): Pair<Int, String> {
        // (a) direct OkHttp (DoH) — the normal path.
        try {
            baseClient.newCall(request).execute().use { response ->
                return response.code to (response.body?.string().orEmpty())
            }
        } catch (_: IOException) {
            // Fall through to (b).
        }
        // (b) direct IP + pinned SNI (2 tries).
        try {
            executeDirectIp(baseClient, request).use { response ->
                return response.code to (response.body?.string().orEmpty())
            }
        } catch (_: IOException) {
            // Fall through to (c).
        }
        // (c) hidden-WebView transport (web session cookies).
        val path = request.url.encodedPath +
            (request.url.encodedQuery?.let { "?$it" } ?: "")
        val result = WebViewApiTransport.call(
            method = request.method,
            urlPath = webPathPrefix + path,
            uid = uid,
            body = requestBodyJson(request),
            baseUrl = webBaseUrl,
            appVersion = webAppVersion
        )
        return result.status to result.body
    }
}
