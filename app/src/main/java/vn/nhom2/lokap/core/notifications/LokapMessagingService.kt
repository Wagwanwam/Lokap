package vn.nhom2.lokap.core.notifications

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import vn.nhom2.lokap.core.notifications.registration.PushRegistrationManager
import vn.nhom2.lokap.domain.model.NotificationType
import vn.nhom2.lokap.widget.FriendPhotoWidgetWorker

/** Receives high-priority data pushes even when no Activity is open. */
@AndroidEntryPoint
class LokapMessagingService : FirebaseMessagingService() {
    @Inject lateinit var registration: PushRegistrationManager

    override fun onNewToken(token: String) {
        // The worker retrieves the latest token itself and checks the signed-in account again.
        registration.refreshRegistration()
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val payload = PushNotificationPayload.fromData(message.data) ?: return
        // Settings are filtered by the server. No network work is done in this short callback.
        PushNotifications.show(this, payload) { registration.canReceiveForUser(payload.recipientId) }
        // Bạn bè vừa gửi ảnh: widget lấy đúng bài đó (1 lượt đọc), không chờ chu kỳ 30 phút
        if (payload.type == NotificationType.NEW_POST) FriendPhotoWidgetWorker.enqueueNow(this, payload.postId)
    }
}
