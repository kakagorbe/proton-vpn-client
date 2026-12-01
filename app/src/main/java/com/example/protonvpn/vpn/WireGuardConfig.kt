package com.example.protonvpn.vpn

/**
 * Parses and validates a WireGuard .conf file the user imported.
 *
 * Only *presence* of keys is recorded (PrivateKey/PublicKey are never
 * copied into any other object, never logged, never displayed). The
 * original text is passed untouched to WireGuard's own Config.parse,
 * so the tunnel uses exactly what Proton generated.
 */
data class WgConfigInfo(
    val endpointHost: String,
    val endpointPort: Int,
    val address: String,
    val allowedIps: String,
    val dns: String,
    val originalText: String
)

sealed interface WgParseResult {
    data class Ok(val info: WgConfigInfo) : WgParseResult
    data class Error(val message: String) : WgParseResult
}

fun parseWireGuardConfig(text: String): WgParseResult {
    val clean = text.trim()
    if (clean.isEmpty()) return WgParseResult.Error("متن کانفیگ خالی است")
    if (!clean.contains("[Interface]", ignoreCase = true)) {
        return WgParseResult.Error("این فایل بخش [Interface] ندارد؛ فایل .conf پروتون را وارد کن")
    }
    if (!clean.contains("[Peer]", ignoreCase = true)) {
        return WgParseResult.Error("این فایل بخش [Peer] ندارد؛ فایل .conf پروتون را وارد کن")
    }

    fun valueOf(key: String): String? {
        // key = value, ignoring case and surrounding spaces
        val regex = Regex("(?im)^\\s*${Regex.escape(key)}\\s*=\\s*(.+?)\\s*$")
        return regex.find(clean)?.groupValues?.getOrNull(1)?.trim()
    }

    val privateKey = valueOf("PrivateKey").orEmpty()
    if (privateKey.length < 40) {
        return WgParseResult.Error("کلید خصوصی (PrivateKey) در کانفیگ پیدا نشد")
    }
    val publicKey = valueOf("PublicKey").orEmpty()
    if (publicKey.length < 40) {
        return WgParseResult.Error("کلید عمومی سرور (PublicKey) در کانفیگ پیدا نشد")
    }
    val endpoint = valueOf("Endpoint").orEmpty()
    val host = endpoint.substringBefore(":").trim()
    val port = endpoint.substringAfter(":", "").trim().toIntOrNull()
    if (host.isBlank() || port == null || port !in 1..65535) {
        return WgParseResult.Error("آدرس سرور (Endpoint) در کانفیگ درست نیست")
    }
    val address = valueOf("Address").orEmpty()
    if (address.isBlank()) {
        return WgParseResult.Error("آدرس تونل (Address) در کانفیگ پیدا نشد")
    }
    val allowedIps = valueOf("AllowedIPs").orEmpty().ifBlank { "0.0.0.0/0" }
    val dns = valueOf("DNS").orEmpty()
    return WgParseResult.Ok(
        WgConfigInfo(
            endpointHost = host,
            endpointPort = port,
            address = address,
            allowedIps = allowedIps,
            dns = dns,
            originalText = clean
        )
    )
}
