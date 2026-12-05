package org.aegisshield.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import androidx.datastore.core.DataStore
import dagger.hilt.android.AndroidEntryPoint
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import org.aegisshield.MainActivity
import org.aegisshield.R
import org.aegisshield.core.DomainFilter
import org.aegisshield.data.ShieldDao
import org.aegisshield.data.ShieldEvent
import org.aegisshield.data.ShieldSettings

@AndroidEntryPoint
class AegisVpnService : VpnService() {
    @Inject lateinit var dao: ShieldDao
    @Inject lateinit var settings: DataStore<ShieldSettings>
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tunnel: ParcelFileDescriptor? = null
    private var started = false
    @Volatile private var rules: DomainFilter? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            getSharedPreferences("protection", MODE_PRIVATE).edit().putBoolean("enabled", false).apply()
            stopSelf()
            return START_NOT_STICKY
        }
        if (started) return START_NOT_STICKY
        started = true
        try {
            startForeground(1, notification())
        } catch (_: RuntimeException) {
            if (getSharedPreferences("protection", MODE_PRIVATE).getBoolean("enabled", false)) showRestartReminder(this)
            stopSelf()
            return START_NOT_STICKY
        }
        scope.launch {
            try { runTunnel() } catch (_: Exception) {
                if (getSharedPreferences("protection", MODE_PRIVATE).getBoolean("enabled", false)) showRestartReminder(this@AegisVpnService)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private suspend fun runTunnel() {
        val connectivity = getSystemService(ConnectivityManager::class.java)
        val network = connectivity.allNetworks.firstOrNull { network ->
            val caps = connectivity.getNetworkCapabilities(network)
            caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                connectivity.getLinkProperties(network)?.dnsServers?.any(DnsPackets::ipv4) == true
        } ?: throw IllegalStateException("No IPv4 DNS server")
        val upstream = connectivity.getLinkProperties(network)?.dnsServers?.firstOrNull(DnsPackets::ipv4)
            ?: throw IllegalStateException("No IPv4 DNS server")
        val starter = assets.open("default_blocklist.txt").bufferedReader().useLines { lines ->
            lines.map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.toList()
        }
        val filterUpdates = combine(dao.rules(), dao.filters()) { blocked, custom ->
            DomainFilter(starter, blocked, custom.filter { it.kind == "allow" }.map { it.value },
                custom.filter { it.kind == "regex" }.map { it.value })
        }
        rules = filterUpdates.first()
        scope.launch { filterUpdates.collect { rules = it } }
        val builder = Builder().setSession(getString(R.string.app_name))
            .addAddress("10.111.222.1", 32).addDnsServer("10.111.222.2")
            .addRoute("10.111.222.2", 32).setMtu(1500).setBlocking(true)
        for (packageName in settings.data.first().excludedAppsList) {
            try { builder.addDisallowedApplication(packageName) } catch (_: PackageManager.NameNotFoundException) { }
        }
        val descriptor = builder.establish() ?: throw IllegalStateException("VPN permission not granted")
        tunnel = descriptor
        active.value = true
        getSharedPreferences("protection", MODE_PRIVATE).edit().putBoolean("enabled", true).apply()
        val input = FileInputStream(descriptor.fileDescriptor)
        val output = FileOutputStream(descriptor.fileDescriptor)
        val buffer = ByteArray(32767)
        val inFlight = Semaphore(64)
        while (true) {
            val length = input.read(buffer)
            if (length <= 0) break
            val query = DnsPackets.parse(buffer.copyOf(length)) ?: continue
            if (!inFlight.tryAcquire()) continue
            scope.launch {
                try {
                    val response = if (rules?.blocks(query.domain) == true) {
                        dao.addEvent(ShieldEvent(kind = "blocked", detail = query.domain))
                        DnsPackets.blocked(query)
                    } else {
                        try {
                            DatagramSocket().use { socket ->
                                check(protect(socket))
                                network.bindSocket(socket)
                                socket.soTimeout = 2500
                                socket.connect(upstream, 53)
                                socket.send(DatagramPacket(query.dns, query.dns.size))
                                val bytes = ByteArray(4096)
                                val packet = DatagramPacket(bytes, bytes.size)
                                socket.receive(packet)
                                bytes.copyOf(packet.length).takeIf {
                                    it.size >= 12 && it[0] == query.dns[0] && it[1] == query.dns[1]
                                }
                            }
                        } catch (_: Exception) { null }
                    }
                    if (response != null) DnsPackets.response(query, response)?.let { packet ->
                        synchronized(output) { output.write(packet) }
                    }
                } catch (_: Exception) {
                    // The tunnel may close while a DNS request is in flight.
                } finally {
                    inFlight.release()
                }
            }
        }
        stopSelf()
    }

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.protection_channel), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return NotificationCompat.Builder(this, CHANNEL).setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle(getString(R.string.protection_running)).setContentText(getString(R.string.protection_notification))
            .setContentIntent(open).setOngoing(true).build()
    }

    override fun onDestroy() {
        active.value = false
        tunnel?.close()
        tunnel = null
        scope.cancel()
        super.onDestroy()
    }
    override fun onRevoke() {
        getSharedPreferences("protection", MODE_PRIVATE).edit().putBoolean("enabled", false).apply()
        stopSelf()
        super.onRevoke()
    }
    companion object {
        const val ACTION_STOP = "org.aegisshield.STOP"
        const val CHANNEL = "protection"
        val active = MutableStateFlow(false)
    }
}
