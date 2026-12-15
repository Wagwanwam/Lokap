package vn.nhom2.lokap.data.studio

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.hilt.work.HiltWorker
import androidx.work.*
import com.google.firebase.auth.FirebaseAuth
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import vn.nhom2.lokap.R
import vn.nhom2.lokap.core.notifications.PushNotifications
import vn.nhom2.lokap.core.permissions.NotificationPermission
import vn.nhom2.lokap.domain.studio.Every
import vn.nhom2.lokap.domain.studio.nextDue

/** Nhắc chụp lại của mẫu 06. Đặt luôn kỳ sau, kỳ đã lỡ thì bỏ qua. */
@HiltWorker
class StudioReminderWorker @AssistedInject constructor(
    @Assisted private val context: Context, @Assisted params: WorkerParameters,
    private val auth: FirebaseAuth, private val dao: StudioDao
) : CoroutineWorker(context,params) {
    override suspend fun doWork(): Result {
        val uid = inputData.getString("uid") ?: return Result.failure()
        val book = inputData.getString("book") ?: return Result.failure()
        val row = dao.book(uid,book) ?: return Result.success()
        val every = row.every?.let(Every::valueOf) ?: return Result.success()
        schedule(WorkManager.getInstance(context),uid,book,LocalDate.parse(row.start),every,replace=false)
        // Người khác đang dùng máy thì im lặng, lịch của chủ sách vẫn còn.
        if (auth.currentUser?.uid == uid) notify(book)
        return Result.success()
    }

    @SuppressLint("MissingPermission")
    private fun notify(book: String) {
        if (!NotificationPermission.isGranted(context)) return
        PushNotifications.createChannels(context)
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP) ?: return
        val open = PendingIntent.getActivity(context,0,launch,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        // Không ghi tên sách: thông báo có thể hiện trên màn hình khoá.
        val notification = NotificationCompat.Builder(context,PushNotifications.CHANNEL_ACTIVITY)
            .setSmallIcon(R.drawable.ic_notification).setContentTitle("Đến lúc chụp lại")
            .setContentText("Mở Studio để chụp tấm tiếp theo").setContentIntent(open).setAutoCancel(true).build()
        try {
            NotificationManagerCompat.from(context).notify("studio:$book",0,notification)
        } catch (_: SecurityException) {
            // Quyền vừa bị tắt.
        }
    }

    companion object {
        fun tag(uid: String) = "studio:$uid"
        private fun name(uid: String, book: String) = "studio:$uid:$book"

        fun schedule(manager: WorkManager, uid: String, book: String, start: LocalDate, every: Every, replace: Boolean) {
            val now = Instant.now()
            val wait = Duration.between(now,nextDue(start,every,now,ZoneId.systemDefault()))
            val request = OneTimeWorkRequestBuilder<StudioReminderWorker>().setInitialDelay(wait).addTag(tag(uid))
                .setInputData(workDataOf("uid" to uid,"book" to book)).build()
            // Worker tự đặt kỳ sau: REPLACE sẽ huỷ chính nó, nên nối vào sau.
            manager.enqueueUniqueWork(name(uid,book),
                if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.APPEND_OR_REPLACE,request)
        }

        fun cancel(manager: WorkManager, uid: String, book: String) { manager.cancelUniqueWork(name(uid,book)) }
    }
}
