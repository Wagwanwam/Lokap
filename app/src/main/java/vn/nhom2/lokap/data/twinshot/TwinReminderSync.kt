package vn.nhom2.lokap.data.twinshot

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import vn.nhom2.lokap.domain.twinshot.TwinConst
import vn.nhom2.lokap.domain.twinshot.TwinGuards
import vn.nhom2.lokap.domain.twinshot.TwinReminderPlan
import vn.nhom2.lokap.domain.twinshot.TwinReminderScheduler
import vn.nhom2.lokap.domain.twinshot.TwinScheduleStatus

/**
 * Đồng bộ nhắc hẹn cục bộ với lịch trên server (CONTRACT §5.5). Idempotent: đọc lock → pair → friendship →
 * schedules(gen) → overrides từ SERVER, lập kế hoạch thuần, so với `twin_reminders`, rồi xếp/huỷ việc.
 * Đọc server cũng nạp cache cho [TwinReminderWorker] (worker chỉ đọc cache).
 */
@Singleton
class TwinReminderSync @Inject constructor(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth,
    private val scheduler: TwinReminderScheduler,
    private val rows: TwinReminderDao,
    private val prefs: TwinPrefDao
) {
    private val lock = Mutex()

    suspend fun sync(uid: String) = lock.withLock {
        if (auth.currentUser?.uid != uid) return@withLock
        val myLock = db.twinLock(uid).get(Source.SERVER).await().toTwinLock()
        val pair = myLock?.let { db.twinPair(it.pairId).get(Source.SERVER).await().toTwinPair() }
        val friend = pair?.let { db.friendship(it.id).get(Source.SERVER).await().toFriendLink() }
        val existing = rows.all(uid)
        if (myLock == null || pair == null || pair.generation != myLock.generation || !TwinGuards.pairOpen(pair, friend)) {
            existing.map { it.pairId }.distinct().forEach { scheduler.cancelPair(uid, it) }
            pair?.let { scheduler.cancelPair(uid, it.id) }
            existing.forEach { scheduler.cancel(uid, it.sessionId) }
            rows.wipe(uid)
            scheduler.stopSync(uid)
            return@withLock
        }
        val schedules = db.twinPair(pair.id).collection(Tw.SCHEDULES).whereEqualTo(Tw.GENERATION, pair.generation)
            .get(Source.SERVER).await().documents.mapNotNull { it.toTwinSchedule(pair.id) }
        val overrides = schedules.filter { it.status == TwinScheduleStatus.AGREED }.associate { s ->
            s.id to db.twinSchedule(pair.id, s.id).collection(Tw.OVERRIDES).get(Source.SERVER).await().documents
                .mapNotNull { it.toTwinOverride(s.id) }.associateBy { it.day }
        }
        val lead = prefs.get(uid)?.reminderLeadMin ?: TwinConst.DEFAULT_LEAD_MIN
        val planned = TwinReminderPlan.plan(Instant.now(), schedules, overrides, lead, generation = pair.generation)
        // Nhắc của cặp/generation khác (cặp cũ) không còn hợp lệ.
        val (current, stale) = existing.partition { it.pairId == pair.id && it.generation == pair.generation }
        stale.forEach { scheduler.cancel(uid, it.sessionId) }
        val diff = TwinReminderPlan.diff(current.associate { it.sessionId to Instant.ofEpochMilli(it.fireAt) }, planned)
        diff.cancel.forEach { scheduler.cancel(uid, it) }
        diff.schedule.forEach { scheduler.schedule(uid, it.pairId, it.generation, it.sessionId, it.fireAt) }
        rows.replaceAll(uid, planned.map {
            ReminderEntity(uid, it.sessionId, it.pairId, it.generation, it.fireAt.toEpochMilli())
        })
    }

    /** Sau khi rời liên kết / đổi tài khoản: gỡ mọi nhắc của [uid] trên máy. */
    suspend fun clear(uid: String) = lock.withLock {
        rows.all(uid).forEach { scheduler.cancel(uid, it.sessionId) }
        rows.wipe(uid)
        scheduler.cancelUser(uid)
        scheduler.stopSync(uid)
    }

}
