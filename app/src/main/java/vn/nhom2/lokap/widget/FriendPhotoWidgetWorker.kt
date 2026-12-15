package vn.nhom2.lokap.widget

import android.content.Context
import android.graphics.Bitmap
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.updateAll
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.request.transformations
import coil3.toBitmap
import coil3.transform.CircleCropTransformation
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import vn.nhom2.lokap.domain.model.FriendStatus
import vn.nhom2.lokap.domain.repository.AuthRepository
import vn.nhom2.lokap.domain.repository.AuthSession
import vn.nhom2.lokap.domain.repository.PostRepository
import vn.nhom2.lokap.domain.repository.SocialRepository

/**
 * Làm mới widget ảnh bạn bè. Chỉ đọc feed bạn bè đã có trong Room, không tải lại feed từ Firestore
 * (giữ hạn mức đọc của gói Spark); push NEW_POST thì đọc đúng 1 bài vừa gửi. Đăng xuất → xoá ảnh, widget trống.
 */
@HiltWorker
class FriendPhotoWidgetWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val auth: AuthRepository,
    private val posts: PostRepository,
    private val social: SocialRepository
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val context = applicationContext
        if (GlanceAppWidgetManager(context).getGlanceIds(FriendPhotoWidget::class.java).isEmpty()) {
            return Result.success()
        }
        // Khởi động nguội: chờ Firebase khôi phục phiên đã lưu
        val session = withTimeoutOrNull(SESSION_WAIT_MS) { auth.session.first { it !is AuthSession.Loading } }
            ?: return retryOrStop()
        val meId = when (session) {
            is AuthSession.SignedIn -> session.user.id
            // Đã đăng nhập nhưng chưa tải được hồ sơ (mất mạng): giữ ảnh đang hiện
            is AuthSession.ProfileUnavailable -> return Result.success()
            else -> null
        }
        if (meId == null) return showEmpty(context)

        val pushedPostId = inputData.getString(KEY_POST_ID)
        // Lỗi mạng thì vẫn dùng dữ liệu đã có trong máy
        if (pushedPostId != null) posts.refreshPost(pushedPostId)
        val candidates = posts.friendFeed.first() +
            listOfNotNull(pushedPostId?.let { posts.observePost(it).first() })
        val pick = pickWidgetPost(candidates, meId, friendIds()) ?: return showEmpty(context)

        val current = WidgetSnapshotStore.read(context)
        if (current?.ownerId != meId || current.postId != pick.id) {
            val photo = loadBitmap(pick.imageUrl, PHOTO_PX, circle = false) ?: return retryOrStop()
            val avatar = pick.author.avatarUrl?.let { loadBitmap(it, AVATAR_PX, circle = true) }
            WidgetSnapshotStore.write(context, meId, pick.id, pick.author.displayName, photo, avatar)
        }
        FriendPhotoWidget().updateAll(context)
        return Result.success()
    }

    private suspend fun showEmpty(context: Context): Result {
        WidgetSnapshotStore.clear(context)
        FriendPhotoWidget().updateAll(context)
        return Result.success()
    }

    /** Bạn bè hiện tại: chờ danh sách bạn trong máy; chưa có thì hỏi server một lần. */
    private suspend fun friendIds(): Set<String> {
        val cached = withTimeoutOrNull(GRAPH_WAIT_MS) { social.graph.first { it.statuses.isNotEmpty() } }
        if (cached == null) social.refresh()
        return social.graph.value.statuses.filterValues { it == FriendStatus.FRIENDS }.keys
    }

    private suspend fun loadBitmap(url: String, px: Int, circle: Boolean): Bitmap? {
        val request = ImageRequest.Builder(applicationContext)
            .data(url)
            .size(px)
            .allowHardware(false)
            .apply { if (circle) transformations(CircleCropTransformation()) }
            .build()
        val result = SingletonImageLoader.get(applicationContext).execute(request)
        return (result as? SuccessResult)?.image?.toBitmap()
    }

    private fun retryOrStop(): Result = if (runAttemptCount + 1 >= MAX_ATTEMPTS) Result.success() else Result.retry()

    companion object {
        private const val KEY_POST_ID = "post_id"
        private const val NOW_NAME = "friend_photo_widget_now"
        private const val PERIODIC_NAME = "friend_photo_widget_periodic"
        const val PERIOD_MINUTES = 30L
        private const val MAX_ATTEMPTS = 3
        private const val SESSION_WAIT_MS = 10_000L
        private const val GRAPH_WAIT_MS = 3_000L
        private const val PHOTO_PX = 512
        private const val AVATAR_PX = 96

        /** Làm mới ngay (mở app, đổi tài khoản, push bài mới [postId]). Lần sau thay lần trước. */
        fun enqueueNow(context: Context, postId: String? = null) {
            val request = OneTimeWorkRequestBuilder<FriendPhotoWidgetWorker>()
                .apply { if (postId != null) setInputData(workDataOf(KEY_POST_ID to postId)) }
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(NOW_NAME, ExistingWorkPolicy.REPLACE, request)
        }

        fun schedulePeriodic(context: Context) {
            val request = PeriodicWorkRequestBuilder<FriendPhotoWidgetWorker>(PERIOD_MINUTES, TimeUnit.MINUTES).build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(PERIODIC_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).run {
                cancelUniqueWork(PERIODIC_NAME)
                cancelUniqueWork(NOW_NAME)
            }
        }
    }
}
