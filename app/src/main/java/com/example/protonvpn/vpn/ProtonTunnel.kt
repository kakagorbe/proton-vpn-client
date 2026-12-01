package com.example.protonvpn.vpn

import android.content.Context
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import java.io.ByteArrayInputStream

/**
 * Real WireGuard tunnel, using the official wireguard-android tunnel
 * library (com.wireguard.android:tunnel:1.0.20230706) — the same Go
 * backend the official WireGuard app uses, and the same approach MLM
 * VPN uses for its Proton/WireGuard engines.
 *
 * Verified against the published AAR (2026-12-01):
 *   GoBackend(Context), Backend.setState(Tunnel, Tunnel.State, Config),
 *   Config.parse(InputStream), Tunnel.getName()/onStateChange().
 * The TUN interface is established by GoBackend's own inner VpnService
 * (merged from the AAR manifest); this manager only drives it.
 *
 * Everything here runs off the main thread: setState() blocks while it
 * waits for the VpnService to start and for DNS resolution.
 */
class ProtonTunnel(private val label: String) : Tunnel {
    override fun getName(): String = label

    override fun onStateChange(state: Tunnel.State) {
        when (state) {
            Tunnel.State.UP -> VpnStateHolder.update(
                VpnState.Connected(label, System.currentTimeMillis())
            )
            Tunnel.State.DOWN -> VpnStateHolder.update(VpnState.Disconnected)
            Tunnel.State.TOGGLE -> Unit
        }
    }
}

object WireGuardTunnelManager {

    @Volatile
    private var backend: GoBackend? = null

    @Volatile
    private var currentTunnel: ProtonTunnel? = null

    @Volatile
    private var currentLabel: String? = null

    fun isUp(): Boolean {
        val tunnel = currentTunnel ?: return false
        return try {
            backend?.getState(tunnel) == Tunnel.State.UP
        } catch (_: Exception) {
            false
        }
    }

    fun currentLabel(): String? = currentLabel

    /**
     * Live transfer totals of the running tunnel (received, sent), or
     * null when there is no tunnel or the backend cannot report them.
     * Read-only: used only for the ↓/↑ speed chips on the main screen.
     */
    fun currentStats(): Pair<Long, Long>? {
        val tunnel = currentTunnel ?: return null
        return try {
            val stats = backend?.getStatistics(tunnel) ?: return null
            stats.totalRx() to stats.totalTx()
        } catch (_: Exception) {
            null
        }
    }

    /** Bring the tunnel up. Returns failure with the real error — never fakes success. */
    fun connect(context: Context, configText: String, label: String): Result<Unit> {
        return try {
            VpnStateHolder.update(VpnState.Connecting)
            val config = Config.parse(
                ByteArrayInputStream(configText.toByteArray(Charsets.UTF_8))
            )
            val tunnel = ProtonTunnel(label)
            val be = backend ?: GoBackend(context.applicationContext).also { backend = it }
            currentTunnel = tunnel
            currentLabel = label
            val newState = be.setState(tunnel, Tunnel.State.UP, config)
            if (newState == Tunnel.State.UP) {
                VpnStateHolder.update(VpnState.Connected(label, System.currentTimeMillis()))
                Result.success(Unit)
            } else {
                val msg = "تونل بالا نیامد (وضعیت: $newState)"
                VpnStateHolder.update(VpnState.Failed(msg))
                Result.failure(IllegalStateException(msg))
            }
        } catch (e: Exception) {
            val msg = "خطا در برقراری تونل: ${e.message ?: e.javaClass.simpleName}"
            VpnStateHolder.update(VpnState.Failed(msg))
            Result.failure(e)
        }
    }

    fun disconnect(): Result<Unit> {
        return try {
            val tunnel = currentTunnel
            val be = backend
            if (tunnel != null && be != null) {
                be.setState(tunnel, Tunnel.State.DOWN, null)
            }
            currentTunnel = null
            currentLabel = null
            VpnStateHolder.update(VpnState.Disconnected)
            Result.success(Unit)
        } catch (e: Exception) {
            VpnStateHolder.update(
                VpnState.Failed("خطا در قطع تونل: ${e.message ?: e.javaClass.simpleName}")
            )
            Result.failure(e)
        }
    }
}
