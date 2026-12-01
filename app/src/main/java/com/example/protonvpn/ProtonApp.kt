package com.example.protonvpn

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.example.protonvpn.vpn.ProtonVpnService
import java.security.Security
import org.bouncycastle.jce.provider.BouncyCastleProvider

/** Creates the VPN status notification channel once at app start. */
class ProtonApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // BouncyCastle is used for SRP (bcrypt) and for verifying Proton's
        // signed SRP modulus (OpenPGP). Register it once here.
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(BouncyCastleProvider())
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                ProtonVpnService.CHANNEL_ID,
                "وضعیت VPN",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "نمایش وضعیت اتصال VPN"
            }
            getSystemService(NotificationManager::class.java)
                ?.createNotificationChannel(channel)
        }
    }
}
