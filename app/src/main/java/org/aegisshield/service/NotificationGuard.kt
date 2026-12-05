package org.aegisshield.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.aegisshield.MainActivity
import org.aegisshield.R
import org.aegisshield.core.ScamScorer
import org.aegisshield.core.UrlAnalyzer
import org.aegisshield.data.ShieldDao
import org.aegisshield.data.ShieldEvent

@AndroidEntryPoint
class NotificationGuard : NotificationListenerService() {
    @Inject lateinit var dao: ShieldDao
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName) return
        val extras = sbn.notification.extras ?: return
        val text = listOfNotNull(extras.getCharSequence(Notification.EXTRA_TITLE), extras.getCharSequence(Notification.EXTRA_TEXT), extras.getCharSequence(Notification.EXTRA_BIG_TEXT)).joinToString(" ")
        if (text.isBlank()) return
        val result = ScamScorer.assess(text.take(10000))
        if (!result.highRisk) return
        scope.launch {
            dao.addEvent(ShieldEvent(kind = "flagged", detail = result.urls.firstOrNull()?.let { UrlAnalyzer.analyze(it).host } ?: ""))
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel("alerts", getString(R.string.alert_channel), NotificationManager.IMPORTANCE_DEFAULT))
            val open = PendingIntent.getActivity(this@NotificationGuard, 1, Intent(this@NotificationGuard, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val notification = NotificationCompat.Builder(this@NotificationGuard, "alerts")
                .setSmallIcon(android.R.drawable.ic_dialog_alert).setContentTitle(getString(R.string.alert_title))
                .setContentText(getString(R.string.alert_description)).setContentIntent(open).setAutoCancel(true).build()
            manager.notify(sbn.key.hashCode(), notification)
        }
    }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}
