package vn.nhom2.lokap.domain.twinshot

import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.flow.Flow
import vn.nhom2.lokap.domain.model.UsagePurpose

/**
 * TwinShot trên Firestore (CONTRACT §2, §5.3). Mọi thao tác ghi trả [Result]; lỗi là `AppException(message)` tiếng Việt.
 * Listener gặp PERMISSION_DENIED → [TwinLoad.Gone] / danh sách rỗng, không bao giờ crash.
 */
interface TwinShotRepository {
    // observe
    fun observeLock(uid: String): Flow<TwinLoad<TwinLock?>>
    fun observePair(pairId: String): Flow<TwinLoad<TwinPair>>
    /** `members array-contains uid`, lọc trên máy (D13). */
    fun observeIncoming(uid: String): Flow<List<TwinPair>>
    /** null = không còn quan hệ bạn bè. */
    fun observeFriendSince(pairId: String): Flow<FriendLink?>
    fun observeSchedules(pairId: String, generation: Long): Flow<List<TwinSchedule>>
    fun observeOverrides(pairId: String, scheduleId: String): Flow<List<TwinOverride>>
    fun observeSessions(pairId: String, generation: Long): Flow<List<TwinSession>>
    fun observeSession(pairId: String, sessionId: String): Flow<TwinLoad<TwinSession>>
    fun observeJournal(pairId: String, generation: Long): Flow<List<TwinJournalDoc>>
    suspend fun shot(pairId: String, sessionId: String, uid: String): Result<TwinShot?>

    // pair (§2.1)
    suspend fun invite(friendId: String): Result<InviteOutcome>
    suspend fun accept(pairId: String, seenGeneration: Long): Result<Unit>
    suspend fun decline(pairId: String, seenGeneration: Long): Result<Unit>
    suspend fun revoke(pairId: String, seenGeneration: Long): Result<Unit>
    suspend fun stop(pairId: String, seenGeneration: Long): Result<Unit>
    suspend fun closeIfUnfriended(pairId: String): Result<Boolean>
    suspend fun healLock(): Result<Unit>

    // schedules, overrides (§2.2, §2.3)
    suspend fun propose(pairId: String, requestId: String, terms: TwinTerms, replace: TwinReplace? = null): Result<Unit>
    suspend fun repropose(pairId: String, scheduleId: String, seenVersion: Int, terms: TwinTerms): Result<Unit>
    suspend fun answer(pairId: String, scheduleId: String, seenVersion: Int, agree: Boolean): Result<Unit>
    suspend fun cancelSchedule(pairId: String, scheduleId: String): Result<Unit>
    suspend fun proposeOverride(pairId: String, scheduleId: String, day: LocalDate, startLocal: LocalDateTime): Result<Unit>
    suspend fun answerOverride(pairId: String, scheduleId: String, day: LocalDate, seenVersion: Int, agree: Boolean): Result<Unit>
    suspend fun cancelOccurrence(pairId: String, scheduleId: String, day: LocalDate): Result<Unit>

    // room (§2.4, §2.5)
    suspend fun openSession(pairId: String, sessionId: String): Result<TwinSession>
    suspend fun probeClock(): Result<ClockEstimate>
    /** Cũng gửi notify.ready một lần. */
    suspend fun readyBeat(pairId: String, sessionId: String): Result<Unit>
    /** Fire-and-forget trên @ApplicationScope. */
    fun leave(pairId: String, sessionId: String)
    /** true = máy này đã arm. */
    suspend fun arm(pairId: String, sessionId: String): Result<Boolean>
    /** Trả requestId. */
    suspend fun queueShot(draft: TwinShotDraft): Result<String>
    fun observePending(uid: String, sessionId: String): Flow<List<TwinPendingShot>>
    suspend fun discardPending(uid: String, requestId: String): Result<Unit>
    /** Áp dụng ngay nếu bạn kia đã chọn cùng kiểu. null = rút phiếu. */
    suspend fun vote(pairId: String, sessionId: String, mode: TwinMode?): Result<Unit>
    suspend fun withdraw(pairId: String, sessionId: String): Result<Unit>

    // journal + local
    suspend fun setConsent(pairId: String, sessionId: String, purpose: UsagePurpose, granted: Boolean): Result<Unit>
    fun observeSent(uid: String): Flow<List<TwinSentShot>>
    suspend fun reminderLead(uid: String): Int
    suspend fun setReminderLead(uid: String, minutes: Int)
}
