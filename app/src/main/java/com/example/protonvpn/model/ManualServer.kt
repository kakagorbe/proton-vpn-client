package com.example.protonvpn.model

import org.json.JSONObject
import java.util.UUID

/**
 * A manual WireGuard server the user adds himself (not from Proton).
 *
 * The client private key is generated once (32 random bytes, clamped,
 * base64) when the server is added and stored encrypted with the
 * record in SecureStore — it never leaves the device and is never
 * shown. The .conf is built from these fields at connect time and
 * fed to the same WireGuard tunnel as every other config.
 */
data class ManualServer(
    val id: String,
    val name: String,
    val endpointHost: String,
    val endpointPort: Int,
    val publicKey: String,
    val presharedKey: String = "",
    val clientPrivateKey: String
) {
    val endpoint: String get() = "$endpointHost:$endpointPort"

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("endpointHost", endpointHost)
        put("endpointPort", endpointPort)
        put("publicKey", publicKey)
        put("presharedKey", presharedKey)
        put("clientPrivateKey", clientPrivateKey)
    }

    companion object {
        fun fromJson(o: JSONObject): ManualServer? {
            val id = o.optString("id").takeIf { it.isNotBlank() } ?: return null
            val name = o.optString("name").takeIf { it.isNotBlank() } ?: return null
            val host = o.optString("endpointHost").takeIf { it.isNotBlank() } ?: return null
            val port = o.optInt("endpointPort", -1).takeIf { it in 1..65535 } ?: return null
            val publicKey = o.optString("publicKey").takeIf { it.isNotBlank() } ?: return null
            val clientPrivateKey =
                o.optString("clientPrivateKey").takeIf { it.isNotBlank() } ?: return null
            return ManualServer(
                id = id,
                name = name,
                endpointHost = host,
                endpointPort = port,
                publicKey = publicKey,
                presharedKey = o.optString("presharedKey"),
                clientPrivateKey = clientPrivateKey
            )
        }

        fun newId(): String = UUID.randomUUID().toString()
    }
}
