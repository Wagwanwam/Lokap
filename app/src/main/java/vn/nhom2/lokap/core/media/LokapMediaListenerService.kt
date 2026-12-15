package vn.nhom2.lokap.core.media

import android.service.notification.NotificationListenerService

/**
 * Dịch vụ rỗng dùng làm ComponentName hợp lệ cho MediaSessionManager.getActiveSessions(),
 * giúp đọc tên bài hát & ca sĩ đang phát từ Spotify, YouTube Music... mà không đọc nội dung thông báo khác.
 */
class LokapMediaListenerService : NotificationListenerService()
