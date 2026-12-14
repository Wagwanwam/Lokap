package vn.nhom2.lokap.core.notifications

import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import dagger.Lazy
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import vn.nhom2.lokap.BuildConfig

/**
 * Gói Spark không có trigger Firestore, nên sau khi ghi xong thông báo, app nhờ relay push miễn phí
 * (Vercel, `firebase/functions/api/push.js`) gửi đi. Relay tự đọc lại thông báo và chỉ nhận đúng tài khoản
 * đã ghi nó, nên request chỉ mang ID, không mang nội dung.
 */
@Singleton
class PushTrigger @Inject constructor(private val workManagerLazy: Lazy<WorkManager>) {

    /** [items] = (recipientId, notificationId) của các thông báo [actorId] vừa ghi thành công. */
    fun notify(actorId: String, items: List<Pair<String, String>>) {
        if (!enabled) return
        // Push chỉ là phần thêm: lỗi xếp việc không được làm hỏng thao tác đã ghi xong (tin nhắn, lời mời…).
        runCatching {
            batches(items).forEach { (name, body) ->
                val request = OneTimeWorkRequestBuilder<PushTriggerWorker>()
                    .setInputData(workDataOf(PushTriggerWorker.KEY_ACTOR to actorId, PushTriggerWorker.KEY_BODY to body))
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
                    .build()
                // KEEP: việc cũ cho cùng thông báo còn chờ thì không tạo thêm. Relay cũng chống gửi trùng.
                workManagerLazy.get().enqueueUniqueWork(name, ExistingWorkPolicy.KEEP, request)
            }
        }.onFailure { Log.w("PushTrigger", "Could not schedule the push relay call", it) }
    }

    fun notify(actorId: String, recipientId: String, notificationId: String) =
        notify(actorId, listOf(recipientId to notificationId))

    companion object {
        /** Bằng MAX_RELAY_ITEMS trong firebase/functions/src/relay.js. */
        const val MAX_ITEMS = 50

        // Emulator: relay nói chuyện với Firebase thật nên không gọi. Chưa deploy relay (URL trống): không gọi.
        private val enabled get() = BuildConfig.PUSH_RELAY_URL.isNotBlank() && BuildConfig.FIREBASE_EMULATOR_HOST.isBlank()

        /** Tên việc WorkManager → JSON gửi relay, mỗi lô tối đa [MAX_ITEMS] thông báo. */
        internal fun batches(items: List<Pair<String, String>>): List<Pair<String, String>> =
            items.distinct().chunked(MAX_ITEMS).map { chunk ->
                val (recipient, notice) = chunk.first()
                "push_${recipient}_$notice" to buildJsonObject {
                    putJsonArray("items") {
                        chunk.forEach { (recipientId, notificationId) ->
                            addJsonObject {
                                put("recipientId", recipientId)
                                put("notificationId", notificationId)
                            }
                        }
                    }
                }.toString()
            }
    }
}
