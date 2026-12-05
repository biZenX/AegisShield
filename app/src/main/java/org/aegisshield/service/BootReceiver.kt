package org.aegisshield.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import org.aegisshield.MainActivity
import org.aegisshield.R

object BootPolicy {
    fun shouldRestart(action: String?, enabled: Boolean, permissionGranted: Boolean): Boolean =
        action == Intent.ACTION_BOOT_COMPLETED && enabled && permissionGranted
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val enabled = context.getSharedPreferences("protection", Context.MODE_PRIVATE).getBoolean("enabled", false)
        if (intent.action != Intent.ACTION_BOOT_COMPLETED || !enabled) return
        val permissionGranted = try { VpnService.prepare(context) == null } catch (_: SecurityException) { false }
        if (BootPolicy.shouldRestart(intent.action, enabled, permissionGranted)) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, AegisVpnService::class.java))
                return
            } catch (_: IllegalStateException) {
                showRestartReminder(context)
                return
            } catch (_: SecurityException) {
                showRestartReminder(context)
                return
            }
        }
        showRestartReminder(context)
    }
}

fun showRestartReminder(context: Context) {
    val manager = context.getSystemService(NotificationManager::class.java)
    manager.createNotificationChannel(NotificationChannel("restart", context.getString(R.string.protection_channel), NotificationManager.IMPORTANCE_DEFAULT))
    val open = PendingIntent.getActivity(context, 2, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    val notification = NotificationCompat.Builder(context, "restart")
        .setSmallIcon(android.R.drawable.ic_lock_lock)
        .setContentTitle(context.getString(R.string.restart_title))
        .setContentText(context.getString(R.string.restart_description))
        .setContentIntent(open).setAutoCancel(true).build()
    manager.notify(2, notification)
}
