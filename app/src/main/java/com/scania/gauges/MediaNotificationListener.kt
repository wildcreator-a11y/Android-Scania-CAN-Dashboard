package com.scania.gauges

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class MediaNotificationListener : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notif = sbn?.notification ?: return
        val extras = notif.extras ?: return

        val template = extras.getString(Notification.EXTRA_TEMPLATE) ?: ""
        val isMedia = template.contains("MediaStyle") ||
                notif.category == Notification.CATEGORY_TRANSPORT ||
                extras.containsKey(Notification.EXTRA_MEDIA_SESSION)

        if (!isMedia) return

        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val artist = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()

        if (!title.isNullOrBlank()) {
            (application as? App)?.mediaTracker?.onNotificationMedia(artist, title, sbn.packageName)
        }
    }
}

