package com.example.protonvpn.api

import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.dnsoverhttps.DnsOverHttps
import java.net.InetAddress

/**
 * DNS-over-HTTPS for all Proton API traffic.
 *
 * Iranian ISPs block Proton domains at the DNS level: their resolver
 * answers "no such host" for api.protonvpn.ch, so a plain lookup fails
 * before any connection is even attempted. DoH resolves the names over
 * HTTPS instead, using IP-literal bootstrap hosts so the DoH endpoints
 * themselves never need a DNS lookup.
 *
 * NOTE: api.proton.me is NOT fixed by DoH — it has no public DNS record
 * at all (NXDOMAIN on Cloudflare + Google DoH), so the auth client does
 * not use it anymore (it uses mail-api.proton.me, which resolves fine).
 * DoH here is for api.protonvpn.ch and any other Proton host.
 *
 * Lookup order: Cloudflare DoH, then Google DoH, then the system
 * resolver. It never throws while a fallback could still work.
 *
 * Honest limit: DoH only fixes DNS-level blocking. If the network
 * also blocks the TLS connection itself (SNI / IP filtering), the
 * request still fails — then the user has to connect through another
 * VPN first and try again.
 */
object ProtonDns {

    private fun doh(url: String, vararg bootstrapIps: String): DnsOverHttps {
        // Plain client with system DNS — never this DoH itself, or
        // resolving the DoH endpoint would recurse forever.
        val bootstrapClient = OkHttpClient.Builder().build()
        return DnsOverHttps.Builder()
            .client(bootstrapClient)
            .url(url.toHttpUrl())
            .bootstrapDnsHosts(bootstrapIps.map { InetAddress.getByName(it) })
            .build()
    }

    private val cloudflareDoh: DnsOverHttps by lazy {
        doh("https://cloudflare-dns.com/dns-query", "1.1.1.1", "1.0.0.1")
    }

    private val googleDoh: DnsOverHttps by lazy {
        doh("https://dns.google/dns-query", "8.8.8.8", "8.8.4.4")
    }

    val dns: Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            try {
                return cloudflareDoh.lookup(hostname)
            } catch (_: Exception) {
                // Fall through to the next resolver.
            }
            try {
                return googleDoh.lookup(hostname)
            } catch (_: Exception) {
                // Fall through to the system resolver.
            }
            return Dns.SYSTEM.lookup(hostname)
        }
    }
}
