package vn.nhom2.lokap.widget

import android.content.Context
import android.util.Log
import androidx.glance.appwidget.updateAll
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import vn.nhom2.lokap.di.ApplicationScope
import vn.nhom2.lokap.domain.repository.AuthRepository
import vn.nhom2.lokap.domain.repository.SocialRepository

/**
 * Gỡ ảnh khỏi widget ngay khi mất quyền xem (đăng xuất, đổi tài khoản, huỷ kết bạn, chặn; kể cả khi
 * bên kia huỷ), không chờ lượt làm mới định kỳ. Sau đó mới nhờ worker tìm ảnh thay thế.
 */
@Singleton
class FriendPhotoWidgetSync @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val auth: AuthRepository,
    private val social: SocialRepository,
    @param:ApplicationScope private val scope: CoroutineScope
) {
    private val started = AtomicBoolean()

    /** Gọi khi mở giao diện. Không gọi lúc khởi động tiến trình: theo dõi bạn bè tốn lượt đọc Firestore. */
    fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch(Dispatchers.IO) {
            combine(auth.session, social.graph, ::Pair).collect { (session, graph) ->
                val shown = WidgetSnapshotStore.read(context)?.shown ?: return@collect
                if (!photoRevoked(shown, session, graph)) return@collect
                WidgetSnapshotStore.clear(context)
                try {
                    FriendPhotoWidget().updateAll(context)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Chưa vẽ lại được widget", e)
                }
                FriendPhotoWidgetWorker.enqueueNow(context)
            }
        }
    }

    private companion object {
        const val TAG = "FriendPhotoWidgetSync"
    }
}
