package com.kerenpandi.desktop

import android.app.Notification
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat

class NotifService : NotificationListenerService() {
    companion object {
        var instance: NotifService? = null
        var listener: (() -> Unit)? = null
        private val main = Handler(Looper.getMainLooper())

        fun enabled(ctx: Context) = NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)

        fun items(): List<StatusBarNotification> = runCatching {
            instance?.activeNotifications?.filter {
                (it.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0 &&
                    (it.notification.extras.getCharSequence(Notification.EXTRA_TITLE) != null ||
                        it.notification.extras.getCharSequence(Notification.EXTRA_TEXT) != null)
            }?.sortedByDescending { it.postTime }
        }.getOrNull() ?: emptyList()

        fun dismiss(key: String) { runCatching { instance?.cancelNotification(key) } }
        fun dismissAll() { runCatching { instance?.cancelAllNotifications() } }
        private fun notifyChanged() { main.post { listener?.invoke() } }
    }

    override fun onListenerConnected() { instance = this; notifyChanged() }
    override fun onListenerDisconnected() { instance = null; notifyChanged() }
    override fun onNotificationPosted(sbn: StatusBarNotification?) = notifyChanged()
    override fun onNotificationRemoved(sbn: StatusBarNotification?) = notifyChanged()
}
