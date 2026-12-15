package vn.nhom2.lokap.domain.twinshot

import java.time.Instant

/** Nhắc hẹn cục bộ qua WorkManager (CONTRACT §5.3, §5.5). */
interface TwinReminderScheduler {
    /** Unique `twin_<sessionId>`, REPLACE; tag `twin_<pairId>`, `twin_user_<uid>`. */
    fun schedule(uid: String, pairId: String, generation: Long, sessionId: String, at: Instant)
    fun cancel(uid: String, sessionId: String)
    /** cancelAllWorkByTag("twin_<pairId>") + gỡ thông báo đang hiện. */
    fun cancelPair(uid: String, pairId: String)
    /** cancelAllWorkByTag("twin_user_<uid>"). */
    fun cancelUser(uid: String)
    /** Định kỳ `twin_sync_<uid>`, 15 phút, CONNECTED, KEEP. */
    fun startSync(uid: String)
    fun stopSync(uid: String)

    object None : TwinReminderScheduler {
        override fun schedule(uid: String, pairId: String, generation: Long, sessionId: String, at: Instant) = Unit
        override fun cancel(uid: String, sessionId: String) = Unit
        override fun cancelPair(uid: String, pairId: String) = Unit
        override fun cancelUser(uid: String) = Unit
        override fun startSync(uid: String) = Unit
        override fun stopSync(uid: String) = Unit
    }
}
