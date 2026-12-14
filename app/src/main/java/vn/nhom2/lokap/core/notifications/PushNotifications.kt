package vn.nhom2.lokap.core.notifications

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.security.MessageDigest
import vn.nhom2.lokap.R
import vn.nhom2.lokap.domain.model.NotificationType

object PushNotifications {
    const val CHANNEL_MESSAGES = "lokap_messages"
    const val CHANNEL_SOCIAL = "lokap_social"
    const val CHANNEL_ACTIVITY = "lokap_activity"
    const val DELIVERY_PREFS = "lokap_push_delivery"
    private val deliveryLock = Any()

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannels(listOf(
            NotificationChannel(CHANNEL_MESSAGES, "Tin nhắn", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Tin nhắn mới từ bạn bè"
                enableVibration(true)
                lockscreenVisibility = NotificationCompat.VISIBILITY_PRIVATE
            },
            NotificationChannel(CHANNEL_SOCIAL, "Kết bạn", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Lời mời kết bạn và lời mời được chấp nhận"
                enableVibration(true)
                lockscreenVisibility = NotificationCompat.VISIBILITY_PRIVATE
            },
            NotificationChannel(CHANNEL_ACTIVITY, "Ảnh và tương tác", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Ảnh mới, cảm xúc và bình luận"
                lockscreenVisibility = NotificationCompat.VISIBILITY_PRIVATE
            }
        ))
    }

    /** The account guard is evaluated inside the same lock used by logout's clearAll(). */
    @SuppressLint("MissingPermission") // Checked above notify; a concurrent permission revocation is caught.
    fun show(context: Context, payload: PushNotificationPayload, isRecipientActive: () -> Boolean): Boolean =
        synchronized(deliveryLock) {
            if (!isRecipientActive() || !permissionGranted(context)) return@synchronized false
            createChannels(context)
            val channel = channelFor(payload.type)
            val systemManager = context.getSystemService(NotificationManager::class.java)
            if (systemManager.getNotificationChannel(channel)?.importance == NotificationManager.IMPORTANCE_NONE) {
                return@synchronized false
            }
            val prefs = context.getSharedPreferences(DELIVERY_PREFS, Context.MODE_PRIVATE)
            val now = System.currentTimeMillis()
            val entries = prefs.all.mapNotNull { (key, value) -> (value as? Long)?.let { key to it } }.toMap()
            val recent = PushDeliveryHistory.recent(entries, now)
            val deliveryId = deliveryId(payload)
            if (deliveryId in recent) return@synchronized false

            val open = PendingIntent.getActivity(context, 0, PushNotificationIntents.create(context, payload),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val publicVersion = NotificationCompat.Builder(context, channel)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Lokap")
                .setContentText("Bạn có thông báo mới")
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
            val notification = NotificationCompat.Builder(context, channel)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(payload.title)
                .setContentText(payload.body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(payload.body))
                .setContentIntent(open)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(publicVersion)
                .setCategory(if (payload.type == NotificationType.NEW_MESSAGE) NotificationCompat.CATEGORY_MESSAGE else NotificationCompat.CATEGORY_SOCIAL)
                .setPriority(if (channel == CHANNEL_ACTIVITY) NotificationCompat.PRIORITY_DEFAULT else NotificationCompat.PRIORITY_HIGH)
                .build()

            // Logout can clear its local binding while this notification is being built.
            if (!isRecipientActive()) return@synchronized false
            try {
                systemManager.notify(deliveryId, 0, notification)
            } catch (_: SecurityException) {
                // Permission can be revoked between the check and the notify call.
                return@synchronized false
            }
            val saved = PushDeliveryHistory.record(recent, deliveryId, now)
            prefs.edit().clear().also { editor -> saved.forEach { (key, time) -> editor.putLong(key, time) } }.commit()
            true
        }

    fun clearAll(context: Context) = synchronized(deliveryLock) {
        context.getSystemService(NotificationManager::class.java).activeNotifications
            .filter { it.notification.channelId in setOf(CHANNEL_MESSAGES, CHANNEL_SOCIAL, CHANNEL_ACTIVITY) }
            .forEach { context.getSystemService(NotificationManager::class.java).cancel(it.tag, it.id) }
    }

    private fun permissionGranted(context: Context): Boolean =
        (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

    private fun channelFor(type: NotificationType): String = when (type) {
        NotificationType.NEW_MESSAGE -> CHANNEL_MESSAGES
        NotificationType.FRIEND_REQUEST, NotificationType.FRIEND_ACCEPTED -> CHANNEL_SOCIAL
        else -> CHANNEL_ACTIVITY
    }

    private fun deliveryId(payload: PushNotificationPayload): String = MessageDigest.getInstance("SHA-256")
        .digest("${payload.recipientId}\u0000${payload.notificationId}".toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
}
