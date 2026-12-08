package com.kerenpandi.desktop

import android.app.Notification
import android.content.Context
import android.media.session.MediaSession
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat

class NotifService : NotificationListenerService() {
    companion object {
        var instance: NotifService? = null
        /** any change (posted / removed / connected) */
        var listener: (() -> Unit)? = null
        /** a brand new, alerting notification was posted (for the heads-up banner) */
        var onPosted: ((StatusBarNotification) -> Unit)? = null
        private val main = Handler(Looper.getMainLooper())

        fun enabled(ctx: Context) = NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)

        /** true once the system has bound this listener (re-bound needed after update / reboot / process death) */
        fun connected() = instance != null

        fun isMedia(n: Notification) = n.extras.containsKey(Notification.EXTRA_MEDIA_SESSION)

        fun visible(sbn: StatusBarNotification): Boolean {
            val n = sbn.notification
            if ((n.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return false
            if (isMedia(n)) return false
            val e = n.extras
            return e.getCharSequence(Notification.EXTRA_TITLE) != null || e.getCharSequence(Notification.EXTRA_TEXT) != null
        }

        fun all(): List<StatusBarNotification> = runCatching { instance?.activeNotifications?.toList() }.getOrNull() ?: emptyList()

        fun items(): List<StatusBarNotification> = all().filter { visible(it) }.sortedByDescending { it.postTime }

        /** media session tokens published through MediaStyle notifications (fallback when getActiveSessions fails) */
        fun mediaTokens(): List<MediaSession.Token> = all().sortedByDescending { it.postTime }.mapNotNull {
            @Suppress("DEPRECATION")
            if (Build.VERSION.SDK_INT >= 33) it.notification.extras.getParcelable(Notification.EXTRA_MEDIA_SESSION, MediaSession.Token::class.java)
            else it.notification.extras.getParcelable(Notification.EXTRA_MEDIA_SESSION) as? MediaSession.Token
        }

        fun dismiss(key: String) { runCatching { instance?.cancelNotification(key) } }
        fun dismissAll() { runCatching { instance?.cancelAllNotifications() } }
        private fun notifyChanged() { main.removeCallbacks(fire); main.postDelayed(fire, 60) }
        private val fire = Runnable { listener?.invoke() }
    }

    private val seen = HashMap<String, Long>()

    override fun onListenerConnected() { instance = this; notifyChanged() }
    override fun onListenerDisconnected() { if (instance === this) instance = null; notifyChanged() }
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        notifyChanged()
        sbn ?: return
        val n = sbn.notification
        val update = seen.containsKey(sbn.key)
        seen[sbn.key] = sbn.postTime
        if (seen.size > 300) seen.clear()
        if (!visible(sbn) || sbn.isOngoing) return
        if (update && (n.flags and Notification.FLAG_ONLY_ALERT_ONCE) != 0) return
        if (sbn.packageName == packageName) return
        main.post { onPosted?.invoke(sbn) }
    }
    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        sbn?.let { seen.remove(it.key) }
        notifyChanged()
    }
}
