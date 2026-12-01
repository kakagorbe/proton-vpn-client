package com.example.protonvpn.vpn

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import androidx.core.app.NotificationCompat
import com.example.protonvpn.MainActivity
import com.example.protonvpn.R
import com.example.protonvpn.data.SecureStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * App-owned VPN service: owns the connection lifecycle and the
 * persistent status notification.
 *
 * It does NOT fake anything: it starts the real WireGuard tunnel through
 * [WireGuardTunnelManager] and only reports what the tunnel reports.
 * If the .conf is missing or the tunnel fails, the state becomes Failed
 * with the real reason and the service stops itself.
 */
class ProtonVpnService : VpnService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        startAsForeground("آماده")
        scope.launch {
            VpnStateHolder.state.collect { state ->
                val text = when (state) {
                    is VpnState.Connected -> "متصل به ${state.label}"
                    VpnState.Connecting -> "در حال اتصال…"
                    is VpnState.Failed -> "خطا: ${state.message}"
                    VpnState.Disconnected -> "قطع است"
                }
                updateNotification(text)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CONNECT -> {
                val label = intent.getStringExtra(EXTRA_LABEL) ?: "پروتون"
                scope.launch {
                    val conf = SecureStore(this@ProtonVpnService).getWgConfig()
                    if (conf == null) {
                        VpnStateHolder.update(
                            VpnState.Failed("کانفیگ WireGuard وارد نشده است")
                        )
                        stopSelf()
                        return@launch
                    }
                    WireGuardTunnelManager.connect(
                        applicationContext,
                        conf.second,
                        label
                    )
                }
            }
            ACTION_DISCONNECT -> {
                scope.launch {
                    WireGuardTunnelManager.disconnect()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onRevoke() {
        scope.launch { WireGuardTunnelManager.disconnect() }
        VpnStateHolder.update(VpnState.Disconnected)
        stopSelf()
        super.onRevoke()
    }

    override fun onDestroy() {
        scope.cancel()
        VpnStateHolder.update(VpnState.Disconnected)
        super.onDestroy()
    }

    private fun startAsForeground(text: String) {
        val notification = buildNotification(text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIF_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            @Suppress("DEPRECATION")
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun updateNotification(text: String) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIF_ID, buildNotification(text))
    }

    private fun buildNotification(text: String): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_vpn_key)
            .setContentTitle("پروتون VPN")
            .setContentText(text)
            .setContentIntent(openApp)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    companion object {
        const val ACTION_CONNECT = "com.example.protonvpn.CONNECT"
        const val ACTION_DISCONNECT = "com.example.protonvpn.DISCONNECT"
        const val EXTRA_LABEL = "label"
        const val CHANNEL_ID = "proton_vpn_status"
        private const val NOTIF_ID = 1001

        fun connectIntent(context: Context, label: String): Intent =
            Intent(context, ProtonVpnService::class.java).apply {
                action = ACTION_CONNECT
                putExtra(EXTRA_LABEL, label)
            }

        fun disconnectIntent(context: Context): Intent =
            Intent(context, ProtonVpnService::class.java).apply {
                action = ACTION_DISCONNECT
            }
    }
}
