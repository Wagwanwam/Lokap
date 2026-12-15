package vn.nhom2.lokap.data.twinshot

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import java.time.Duration
import java.time.Instant
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import vn.nhom2.lokap.di.ApplicationScope
import vn.nhom2.lokap.domain.twinshot.TwinConst
import vn.nhom2.lokap.domain.twinshot.TwinReminderPlan
import vn.nhom2.lokap.R
import vn.nhom2.lokap.core.notifications.PushNotificationIntents
import vn.nhom2.lokap.core.notifications.PushNotificationPayload
import vn.nhom2.lokap.core.notifications.PushNotifications
import vn.nhom2.lokap.core.permissions.NotificationPermission
import vn.nhom2.lokap.domain.model.NotificationType
import vn.nhom2.lokap.domain.twinshot.TwinGuards
import vn.nhom2.lokap.domain.twinshot.TwinIds
import vn.nhom2.lokap.domain.twinshot.TwinNoticeIds
import vn.nhom2.lokap.domain.twinshot.TwinOverride
import vn.nhom2.lokap.domain.twinshot.TwinScheduleStatus
import vn.nhom2.lokap.domain.twinshot.TwinTime

/**
 * Nhắc "Sắp tới giờ chụp chung" (CONTRACT §5.5). Đọc server tối đa 3 s rồi mới tới cache: cặp còn active cùng
 * generation, còn là bạn như lúc mời, lịch agreed, lần lặp ngày đó chưa huỷ và giờ nhắc tính lại khớp giờ đã lập
 * (lệch / đã huỷ → không nhắc, đồng bộ lại). Thiếu dữ liệu cặp/bạn/lịch → bỏ qua.
 * Màn hình khoá không hiện tên hoạt động hay kiểu chụp.
 */
@HiltWorker
class TwinReminderWorker @AssistedInject constructor(
    @Assisted private val context: Context,
    @Assisted params: WorkerParameters,
    private val auth: FirebaseAuth,
    private val db: FirebaseFirestore,
    private val prefs: TwinPrefDao,
    private val sync: TwinReminderSync,
    @ApplicationScope private val scope: CoroutineScope
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val uid = inputData.getString(TwinWork.KEY_UID) ?: return Result.success()
        if (auth.currentUser?.uid != uid) return Result.success()
        val pairId = inputData.getString(TwinWork.KEY_PAIR) ?: return Result.success()
        val generation = inputData.getLong(TwinWork.KEY_GENERATION, -1L)
        val sessionId = inputData.getString(TwinWork.KEY_SESSION) ?: return Result.success()
        val plannedFire = inputData.getLong(TwinWork.KEY_FIRE_AT, -1L).takeIf { it >= 0 }?.let(Instant::ofEpochMilli)
        val (scheduleId, day) = TwinIds.parseSessionId(sessionId) ?: return Result.success()
        val decision = try {
            val pair = read(db.twinPair(pairId))?.toTwinPair()
            val friend = read(db.friendship(pairId))?.toFriendLink()
            val schedule = read(db.twinSchedule(pairId, scheduleId))?.toTwinSchedule(pairId)
            // không có ngoại lệ (cả server lẫn cache) = lần lặp bình thường
            val override: TwinOverride? = read(db.twinOverride(pairId, scheduleId, TwinIds.dayKey(day)))?.toTwinOverride(scheduleId)
            val valid = pair != null && pair.generation == generation && uid in pair.members && TwinGuards.pairOpen(pair, friend) &&
                schedule != null && schedule.status == TwinScheduleStatus.AGREED && schedule.generation == generation
            val start = if (valid) TwinTime.occurrenceStart(schedule!!, day, override) else null
            val lead = prefs.get(uid)?.reminderLeadMin ?: TwinConst.DEFAULT_LEAD_MIN
            TwinReminderCheck.decide(valid, start, plannedFire, lead)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            TwinReminderCheck.Decision.SKIP   // không đọc được: bỏ qua lần nhắc này
        }
        when (decision) {
            TwinReminderCheck.Decision.NOTIFY -> notify(uid, sessionId)
            TwinReminderCheck.Decision.SKIP -> Unit
            // Giờ đã đổi / đã huỷ mà máy chưa đồng bộ: không nhắc, đồng bộ lại ngoài worker (REPLACE sẽ huỷ worker này)
            TwinReminderCheck.Decision.RESYNC -> scope.launch {
                try { sync.sync(uid) } catch (e: CancellationException) { throw e } catch (_: Exception) {}
            }
        }
        return Result.success()
    }

    /** Đọc server trong [SERVER_WAIT_MS] (để "Huỷ lần này" vừa ghi lúc app đóng vẫn kịp thấy), không được thì cache. */
    private suspend fun read(ref: DocumentReference): DocumentSnapshot? {
        val server = try {
            withTimeoutOrNull(SERVER_WAIT_MS) { ref.get(Source.SERVER).await() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (server != null) return server.takeIf { it.exists() }
        return try { ref.get(Source.CACHE).await().takeIf { it.exists() } } catch (_: FirebaseFirestoreException) { null }
    }

    @SuppressLint("MissingPermission")
    private fun notify(uid: String, sessionId: String) {
        if (!NotificationPermission.isGranted(context)) return
        PushNotifications.createChannels(context)
        val payload = PushNotificationPayload(
            recipientId = uid, notificationId = TwinNoticeIds.remind(sessionId), type = NotificationType.TWINSHOT_READY,
            title = TITLE, body = BODY
        )
        val open = PendingIntent.getActivity(context, 0, PushNotificationIntents.create(context, payload),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(context, PushNotifications.CHANNEL_ACTIVITY)
            .setSmallIcon(R.drawable.ic_notification).setContentTitle(TITLE).setContentText(BODY)
            .setContentIntent(open).setAutoCancel(true).build()
        try { NotificationManagerCompat.from(context).notify(TwinWork.shownTag(sessionId), 0, n) } catch (_: SecurityException) {}
    }

    private companion object {
        const val TITLE = "TwinShot"
        const val BODY = "Sắp tới giờ chụp chung"
        const val SERVER_WAIT_MS = 3_000L
    }
}

/** Quyết định thuần của nhắc hẹn (review F3): chỉ nhắc khi giờ nhắc tính lại từ lịch hiện tại đúng giờ đã lập. */
internal object TwinReminderCheck {
    enum class Decision { NOTIFY, SKIP, RESYNC }
    private const val TOLERANCE_MS = 1_000L

    fun decide(valid: Boolean, start: Instant?, plannedFire: Instant?, leadMin: Int): Decision = when {
        !valid -> Decision.SKIP
        start == null -> Decision.RESYNC                         // lần này đã bị huỷ
        plannedFire == null -> Decision.NOTIFY                    // việc cũ không mang giờ đã lập
        abs(Duration.between(TwinReminderPlan.fireAt(start, leadMin), plannedFire).toMillis()) <= TOLERANCE_MS -> Decision.NOTIFY
        else -> Decision.RESYNC
    }
}
