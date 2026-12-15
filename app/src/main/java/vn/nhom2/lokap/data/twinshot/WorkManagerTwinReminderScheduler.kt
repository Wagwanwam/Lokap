package vn.nhom2.lokap.data.twinshot

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import vn.nhom2.lokap.di.ApplicationScope
import vn.nhom2.lokap.domain.twinshot.TwinReminderScheduler

/** Tên việc / tag / khoá dữ liệu WorkManager của TwinShot (CONTRACT §5.5). */
internal object TwinWork {
    const val KEY_UID = "uid"
    const val KEY_PAIR = "pairId"
    const val KEY_GENERATION = "generation"
    const val KEY_SESSION = "sessionId"
    const val KEY_REQUEST = "requestId"
    /** Giờ nhắc đã lập (epoch ms): worker so lại với giờ tính từ lịch hiện tại, lệch thì bỏ qua + đồng bộ lại. */
    const val KEY_FIRE_AT = "fireAt"

    fun reminder(sessionId: String) = "twin_$sessionId"
    fun pairTag(pairId: String) = "twin_$pairId"
    fun userTag(uid: String) = "twin_user_$uid"
    fun sync(uid: String) = "twin_sync_$uid"
    fun upload(requestId: String) = "twin_up_$requestId"
    fun uploadPairTag(pairId: String) = "twin_up_$pairId"
    /** Tag của thông báo nhắc đang hiện trên máy. */
    fun shownTag(sessionId: String) = "twin:$sessionId"
}

/**
 * Dọn nhắc + việc chờ của một cặp trên máy, dùng chung cho scheduler và [FirestoreTwinPairCloser]
 * (closer không được phụ thuộc repository, tránh vòng phụ thuộc).
 */
internal object TwinDeviceCleanup {
    suspend fun cancelPair(context: Context, workManager: WorkManager, reminders: TwinReminderDao, uid: String, pairId: String) {
        workManager.cancelAllWorkByTag(TwinWork.pairTag(pairId))
        val rows = reminders.forPair(uid, pairId)
        rows.forEach { cancelShown(context, it.sessionId) }
        reminders.deletePair(uid, pairId)
    }

    /** Ngừng liên kết: thêm việc gửi ảnh của cặp → BLOCKED (file giữ làm nháp). */
    suspend fun closePair(
        context: Context, workManager: WorkManager, db: TwinShotDatabase, uid: String, pairId: String, now: Long
    ) {
        cancelPair(context, workManager, db.reminderDao(), uid, pairId)
        workManager.cancelUniqueWork(TwinWork.sync(uid))
        workManager.cancelAllWorkByTag(TwinWork.uploadPairTag(pairId))
        db.pendingDao().blockPair(uid, pairId, "BLOCKED", now)
    }

    fun cancelShown(context: Context, sessionId: String) {
        try { NotificationManagerCompat.from(context).cancel(TwinWork.shownTag(sessionId), 0) } catch (_: Exception) {}
    }
}

@Singleton
class WorkManagerTwinReminderScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val workManager: Provider<WorkManager>,
    private val reminders: TwinReminderDao,
    @ApplicationScope private val scope: CoroutineScope
) : TwinReminderScheduler {

    override fun schedule(uid: String, pairId: String, generation: Long, sessionId: String, at: Instant) {
        val wait = Duration.between(Instant.now(), at).let { if (it.isNegative) Duration.ZERO else it }
        val request = OneTimeWorkRequestBuilder<TwinReminderWorker>()
            .setInitialDelay(wait.toMillis(), TimeUnit.MILLISECONDS)
            .addTag(TwinWork.pairTag(pairId))
            .addTag(TwinWork.userTag(uid))
            .setInputData(workDataOf(TwinWork.KEY_UID to uid, TwinWork.KEY_PAIR to pairId,
                TwinWork.KEY_GENERATION to generation, TwinWork.KEY_SESSION to sessionId, TwinWork.KEY_FIRE_AT to at.toEpochMilli()))
            .build()
        workManager.get().enqueueUniqueWork(TwinWork.reminder(sessionId), ExistingWorkPolicy.REPLACE, request)
    }

    override fun cancel(uid: String, sessionId: String) {
        workManager.get().cancelUniqueWork(TwinWork.reminder(sessionId))
        TwinDeviceCleanup.cancelShown(context, sessionId)
    }

    override fun cancelPair(uid: String, pairId: String) {
        workManager.get().cancelAllWorkByTag(TwinWork.pairTag(pairId))
        scope.launch {
            try { TwinDeviceCleanup.cancelPair(context, workManager.get(), reminders, uid, pairId) }
            catch (e: CancellationException) { throw e } catch (_: Exception) {}
        }
    }

    override fun cancelUser(uid: String) {
        workManager.get().cancelAllWorkByTag(TwinWork.userTag(uid))
    }

    override fun startSync(uid: String) {
        val request = PeriodicWorkRequestBuilder<TwinSyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .addTag(TwinWork.userTag(uid))
            .setInputData(workDataOf(TwinWork.KEY_UID to uid))
            .build()
        workManager.get().enqueueUniquePeriodicWork(TwinWork.sync(uid), ExistingPeriodicWorkPolicy.KEEP, request)
    }

    override fun stopSync(uid: String) {
        workManager.get().cancelUniqueWork(TwinWork.sync(uid))
    }
}
