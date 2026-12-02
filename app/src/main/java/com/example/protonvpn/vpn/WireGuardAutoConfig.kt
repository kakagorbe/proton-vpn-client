package com.example.protonvpn.vpn

import com.example.protonvpn.model.ProtonServer
import java.security.MessageDigest
import java.util.Base64

/**
 * Automatic WireGuard config from the Proton API — no manual .conf.
 *
 * Flow (same as Proton's official python-proton-vpn-api-core tooling):
 *   1. GET /vpn/v1/certificate/key/EC -> EC (Ed25519) keypair as PEMs.
 *   2. Convert the Ed25519 private key to an X25519 private key:
 *      SHA-512 of the 32-byte seed (the last 32 bytes of the PKCS#8
 *      DER), take the first 32 bytes and clamp them
 *      (byte0 &= 0xf8, byte31 &= 0x7f, byte31 |= 0x40) — the standard
 *      Ed25519 -> X25519 conversion (go-vpn-lib does the same).
 *   3. POST /vpn/v1/certificate with the public key -> the server
 *      registers this public key for the account (session certificate).
 *   4. Build a standard .conf: our X25519 private key + the server's
 *      WireGuard public key from the logicals list + its entry IP.
 *
 * The generated config is exactly what the dashboard .conf looks like
 * (Address 10.2.0.2/32, DNS 10.2.0.1, port 51820) and is fed to the
 * same WireGuard tunnel as a manual import.
 */
object WireGuardAutoConfig {

    /** Strip PEM header/footer lines and join the base64 body. */
    fun pemBody(pem: String): String =
        pem.lines()
            .filter { it.isNotBlank() && !it.trim().startsWith("-----") }
            .joinToString("")
            .trim()

    /**
     * Ed25519 private key (PKCS#8 PEM body, base64) -> X25519 private
     * key (base64, WireGuard format). The seed is the last 32 bytes of
     * the DER; SHA-512 it, clamp the first 32 bytes.
     */
    fun x25519PrivateKeyFromEcPemBody(pemBodyB64: String): String {
        val der = Base64.getDecoder().decode(pemBodyB64)
        require(der.size >= 32) { "کلید خصوصی EC کوتاه‌تر از حد انتظار است" }
        val seed = der.copyOfRange(der.size - 32, der.size)
        val hash = MessageDigest.getInstance("SHA-512").digest(seed)
        val clamped = hash.copyOfRange(0, 32)
        clamped[0] = (clamped[0].toInt() and 0xf8).toByte()
        clamped[31] = ((clamped[31].toInt() and 0x7f) or 0x40).toByte()
        return Base64.getEncoder().encodeToString(clamped)
    }

    /** Build the .conf text for [server] with our X25519 private key. */
    fun buildConfig(x25519PrivateB64: String, server: ProtonServer): String {
        require(server.wgPublicKey.isNotBlank()) {
            "کلید عمومی WireGuard سرور در لیست پروتون نیست"
        }
        return "[Interface]\n" +
            "PrivateKey = $x25519PrivateB64\n" +
            "Address = 10.2.0.2/32\n" +
            "DNS = 10.2.0.1\n" +
            "[Peer]\n" +
            "PublicKey = ${server.wgPublicKey}\n" +
            // Proton's own configs route IPv6 too; without ::/0 all IPv6
            // traffic would leak outside the tunnel.
            "AllowedIPs = 0.0.0.0/0, ::/0\n" +
            "Endpoint = ${server.ip}:51820\n" +
            // 1.0.11: keep the tunnel alive through NATs that drop idle
            // UDP — their client sets 25 s, same as Proton's own configs.
            "PersistentKeepalive = 25\n"
    }
}
