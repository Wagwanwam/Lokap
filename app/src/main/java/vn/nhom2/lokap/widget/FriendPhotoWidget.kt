package vn.nhom2.lokap.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.Action
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import vn.nhom2.lokap.MainActivity
import vn.nhom2.lokap.R
import vn.nhom2.lokap.core.notifications.PushNotificationIntents
import vn.nhom2.lokap.core.notifications.PushNotificationPayload
import vn.nhom2.lokap.domain.model.NotificationType

/**
 * Widget màn hình chính (mục 1): ảnh mới nhất bạn bè gửi, tên bạn trên nền mờ tối ở dưới.
 * Chỉ đọc ảnh đã lưu sẵn trong cacheDir/widget ([WidgetSnapshotStore]); tải ảnh do [FriendPhotoWidgetWorker] làm.
 * Bấm vào ảnh mở chi tiết bài; ô trống thì mở app.
 */
class FriendPhotoWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val content = withContext(Dispatchers.IO) {
            WidgetSnapshotStore.read(context)?.let { snapshot ->
                BitmapFactory.decodeFile(snapshot.photo.path)?.let { photo ->
                    Loaded(snapshot, photo, snapshot.avatar?.let { BitmapFactory.decodeFile(it.path) })
                }
            }
        }
        provideContent {
            if (content == null) {
                EmptyWidget()
            } else {
                PhotoWidget(content, openPost(context, content.snapshot))
            }
        }
    }

    private class Loaded(val snapshot: WidgetSnapshot, val photo: Bitmap, val avatar: Bitmap?)

    /** Dùng lại intent của thông báo (có khoá chống app khác giả mạo) để mở đúng chi tiết bài. */
    private fun openPost(context: Context, snapshot: WidgetSnapshot): Action = actionStartActivity(
        PushNotificationIntents.create(
            context,
            PushNotificationPayload(
                recipientId = snapshot.ownerId,
                notificationId = WIDGET_NOTIFICATION_PREFIX + snapshot.postId,
                type = NotificationType.NEW_POST,
                title = "Lokap",
                body = snapshot.authorName,
                postId = snapshot.postId
            )
        )
    )

    @Composable
    private fun PhotoWidget(content: Loaded, onOpen: Action) {
        val name = content.snapshot.authorName
        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(Color.Black)
                .clickable(onOpen)
                .semantics { contentDescription = "Mở ảnh mới của $name" },
            contentAlignment = Alignment.BottomCenter
        ) {
            Image(
                provider = ImageProvider(content.photo),
                contentDescription = "Ảnh mới của $name",
                contentScale = ContentScale.Crop,
                modifier = GlanceModifier.fillMaxSize()
            )
            Row(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .background(Color(0x99000000))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalAlignment = Alignment.CenterVertically
            ) {
                content.avatar?.let { avatar ->
                    Image(
                        provider = ImageProvider(avatar),
                        contentDescription = "Ảnh đại diện của $name",
                        modifier = GlanceModifier.size(24.dp)
                    )
                    Spacer(modifier = GlanceModifier.width(6.dp))
                }
                Text(
                    text = name,
                    maxLines = 1,
                    style = TextStyle(color = ColorProvider(Color.White), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                )
            }
        }
    }

    @Composable
    private fun EmptyWidget() {
        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(Color(0xFF1C1B1F))
                .clickable(actionStartActivity<MainActivity>())
                .semantics { contentDescription = "Mở Lokap" },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Image(
                provider = ImageProvider(R.drawable.ic_widget_camera),
                contentDescription = "Chưa có ảnh",
                modifier = GlanceModifier.size(32.dp)
            )
            Spacer(modifier = GlanceModifier.height(6.dp))
            Text(
                text = "Chưa có ảnh",
                style = TextStyle(color = ColorProvider(Color.White), fontSize = 13.sp)
            )
        }
    }

    companion object {
        /** notificationId giả cho intent mở từ widget: MainActivity không đánh dấu "đã đọc" cho các id này. */
        const val WIDGET_NOTIFICATION_PREFIX = "widget_"
    }
}
