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
import vn.nhom2.lokap.domain.model.Post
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
        val done = refreshWidget(
            session = session,
            surface = GlanceSurface(context),
            loadFeed = ::loadFeed,
            allowed = { post ->
                (auth.session.value as? AuthSession.SignedIn)?.user?.id == (session as? AuthSession.SignedIn)?.user?.id &&
                    social.graph.value.statusOf(post.author.id) == FriendStatus.FRIENDS
            }
        )
        return if (done) Result.success() else retryOrStop()
    }

    /**
     * Feed trong máy chỉ mở ra khi server đã xác nhận danh sách bạn, nên phải chờ danh sách trước rồi mới đọc.
     * Chưa có (mất mạng) thì trả null: giữ ảnh đang hiện thay vì coi như hết bài.
     */
    private suspend fun loadFeed(): WidgetFeed? {
        val graph = withTimeoutOrNull(GRAPH_WAIT_MS) { social.graph.first { it.isLoaded } } ?: return null
        val friends = graph.statuses.filterValues { it == FriendStatus.FRIENDS }.keys
        val pushedPostId = inputData.getString(KEY_POST_ID)
        // Lỗi mạng thì vẫn dùng dữ liệu đã có trong máy
        if (pushedPostId != null) posts.refreshPost(pushedPostId)
        return WidgetFeed(
            friendIds = friends,
            posts = posts.friendFeed.first() + listOfNotNull(pushedPostId?.let { posts.observePost(it).first() })
        )
    }

    private class LoadedPhoto(val photo: Bitmap, val avatar: Bitmap?)

    private inner class GlanceSurface(private val context: Context) : WidgetSurface<LoadedPhoto> {
        override fun shown(): ShownPhoto? = WidgetSnapshotStore.read(context)?.shown

        override suspend fun clear() {
            WidgetSnapshotStore.clear(context)
            redraw()
        }

        override suspend fun load(post: Post): LoadedPhoto? {
            val photo = loadBitmap(post.imageUrl, PHOTO_PX, circle = false) ?: return null
            return LoadedPhoto(photo, post.author.avatarUrl?.let { loadBitmap(it, AVATAR_PX, circle = true) })
        }

        override suspend fun show(ownerId: String, post: Post, photo: LoadedPhoto, allowed: () -> Boolean): Boolean =
            WidgetSnapshotStore.write(context, ownerId, post, photo.photo, photo.avatar, allowed)

        override suspend fun redraw() = FriendPhotoWidget().updateAll(context)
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
        private const val GRAPH_WAIT_MS = 10_000L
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
