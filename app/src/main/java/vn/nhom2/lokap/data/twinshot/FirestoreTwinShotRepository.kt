package vn.nhom2.lokap.data.twinshot

import android.content.Context
import androidx.work.WorkManager
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import vn.nhom2.lokap.core.notifications.PushTrigger
import vn.nhom2.lokap.data.remote.toAppException
import vn.nhom2.lokap.data.repository.notificationData
import vn.nhom2.lokap.data.repository.retryListen
import vn.nhom2.lokap.data.repository.watch
import vn.nhom2.lokap.di.ApplicationScope
import vn.nhom2.lokap.domain.model.NotificationType
import vn.nhom2.lokap.domain.model.UsagePurpose
import vn.nhom2.lokap.domain.repository.AppException
import vn.nhom2.lokap.domain.twinshot.ClockEstimate
import vn.nhom2.lokap.domain.twinshot.FriendLink
import vn.nhom2.lokap.domain.twinshot.InviteOutcome
import vn.nhom2.lokap.domain.twinshot.TWIN_EXPORT_PURPOSES
import vn.nhom2.lokap.domain.twinshot.TwinConst
import vn.nhom2.lokap.domain.twinshot.TwinEndReason
import vn.nhom2.lokap.domain.twinshot.TwinGuards
import vn.nhom2.lokap.domain.twinshot.TwinIds
import vn.nhom2.lokap.domain.twinshot.TwinJournalDoc
import vn.nhom2.lokap.domain.twinshot.TwinLoad
import vn.nhom2.lokap.domain.twinshot.TwinLock
import vn.nhom2.lokap.domain.twinshot.TwinMode
import vn.nhom2.lokap.domain.twinshot.TwinNoticeIds
import vn.nhom2.lokap.domain.twinshot.TwinOverride
import vn.nhom2.lokap.domain.twinshot.TwinOverrideStatus
import vn.nhom2.lokap.domain.twinshot.TwinPair
import vn.nhom2.lokap.domain.twinshot.TwinPairStatus
import vn.nhom2.lokap.domain.twinshot.TwinPendingShot
import vn.nhom2.lokap.domain.twinshot.TwinReminderScheduler
import vn.nhom2.lokap.domain.twinshot.TwinReplace
import vn.nhom2.lokap.domain.twinshot.TwinSchedule
import vn.nhom2.lokap.domain.twinshot.TwinScheduleStatus
import vn.nhom2.lokap.domain.twinshot.TwinSentShot
import vn.nhom2.lokap.domain.twinshot.TwinSession
import vn.nhom2.lokap.domain.twinshot.TwinShot
import vn.nhom2.lokap.domain.twinshot.TwinShotDraft
import vn.nhom2.lokap.domain.twinshot.TwinShotRepository
import vn.nhom2.lokap.domain.twinshot.TwinTerms
import vn.nhom2.lokap.domain.twinshot.TwinTime
import vn.nhom2.lokap.domain.twinshot.friendOk
import vn.nhom2.lokap.domain.twinshot.twinPairId
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import vn.nhom2.lokap.domain.city.ElapsedClock
import vn.nhom2.lokap.domain.city.WallClock
import vn.nhom2.lokap.domain.twinshot.ClockProbe
import vn.nhom2.lokap.domain.twinshot.TwinClock
import vn.nhom2.lokap.domain.twinshot.TwinPendingState
import vn.nhom2.lokap.domain.twinshot.TwinSessionStatus
import vn.nhom2.lokap.domain.twinshot.twinId

/**
 * TwinShot trên Firestore (CONTRACT §2). Mỗi thao tác ghi là MỘT giao dịch (D20), tập ghi khớp đúng rules §3.
 * Lỗi: PERMISSION_DENIED → đọc lại server, đã đúng trạng thái đích thì coi như thành công; mất mạng → "Mất mạng".
 * 5b: phòng chụp (§2.4), ảnh chờ gửi + worker (§2.5). 5c: nhật ký (lọc generation, xếp trên máy) + đồng ý xuất (§2.6).
 */
@Singleton
class FirestoreTwinShotRepository @Inject constructor(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth,
    private val reminders: TwinReminderScheduler,
    private val reminderSync: TwinReminderSync,
    private val push: PushTrigger,
    private val database: TwinShotDatabase,
    private val workManager: Provider<WorkManager>,
    @ApplicationContext private val context: Context,
    @ApplicationScope private val scope: CoroutineScope,
    private val imageStore: TwinImageStore,
    private val wall: WallClock,
    private val elapsed: ElapsedClock
) : TwinShotRepository {

    private fun uid(): String = auth.currentUser?.uid ?: throw AppException("Hãy đăng nhập lại", AppException.Reason.NOT_SIGNED_IN)

    // ================================================================ observe (§2.8)

    override fun observeLock(uid: String): Flow<TwinLoad<TwinLock?>> =
        db.twinLock(uid).watch().map<_, TwinLoad<TwinLock?>> { TwinLoad.Loaded(it.toTwinLock()) }.gone()

    override fun observePair(pairId: String): Flow<TwinLoad<TwinPair>> =
        db.twinPair(pairId).watch().map<_, TwinLoad<TwinPair>> { snap -> snap.toTwinPair()?.let { TwinLoad.Loaded(it) } ?: TwinLoad.Gone }.gone()
            .onEach { load -> (load as? TwinLoad.Loaded)?.value?.let(::onPairSeen) }

    /**
     * §5.5: máy nào thấy cặp `active` cũng xếp đồng bộ nhắc định kỳ (kể cả người mời, máy cài lại) — một lần mỗi
     * (cặp, generation) trong tiến trình — rồi đồng bộ ngay.
     */
    private fun onPairSeen(pair: TwinPair) {
        val me = auth.currentUser?.uid ?: return
        if (pair.status != TwinPairStatus.ACTIVE || me !in pair.members) return
        if (!syncStarted.add("$me/${pair.id}/${pair.generation}")) return
        reminders.startSync(me)
        requestSync(me)
    }

    /** Lịch/ngoại lệ đã chốt đổi (kể cả do bạn kia đổi) → đồng bộ lại nhắc trên máy (gộp các lần gọi sát nhau). */
    private fun onAgreedData(key: String, signature: Any) {
        val me = auth.currentUser?.uid ?: return
        if (syncSignatures.put("$me/$key", signature) == signature) return
        requestSync(me)
    }

    private fun requestSync(uid: String) {
        val job = scope.launch {
            delay(SYNC_DEBOUNCE_MS)
            try { reminderSync.sync(uid) } catch (e: CancellationException) { throw e } catch (_: Exception) {}
        }
        pendingSync.getAndSet(job)?.cancel()
    }

    override fun observeIncoming(uid: String): Flow<List<TwinPair>> =
        db.collection(Tw.PAIRS).whereArrayContains(Tw.MEMBERS, uid).watch()
            .map { docs -> docs.mapNotNull { it.toTwinPair() }.filter { it.status == TwinPairStatus.INVITED && it.inviterId != uid } }
            .retryListen(emptyList())

    override fun observeFriendSince(pairId: String): Flow<FriendLink?> =
        db.friendship(pairId).watch().map { it.toFriendLink() }.retryTransient().catch { emit(null) }.distinctUntilChanged()

    override fun observeSchedules(pairId: String, generation: Long): Flow<List<TwinSchedule>> =
        db.twinPair(pairId).collection(Tw.SCHEDULES).whereEqualTo(Tw.GENERATION, generation).watch()
            .map { docs -> docs.mapNotNull { it.toTwinSchedule(pairId) } }
            .onEach { list ->
                onAgreedData("sched/$pairId/$generation", list.filter { it.status != TwinScheduleStatus.PROPOSED }
                    .map { listOf(it.id, it.status, it.acceptedVersion, it.endDay) }.sortedBy { it.first().toString() })
            }
            .retryListen(emptyList())

    override fun observeOverrides(pairId: String, scheduleId: String): Flow<List<TwinOverride>> =
        db.twinSchedule(pairId, scheduleId).collection(Tw.OVERRIDES).watch()
            .map { docs -> docs.mapNotNull { it.toTwinOverride(scheduleId) } }
            .onEach { list ->
                onAgreedData("over/$pairId/$scheduleId", list.filter { it.status == TwinOverrideStatus.AGREED }
                    .map { listOf(it.day.toString(), it.version, it.cancelled, it.startAt) }.sortedBy { it.first().toString() })
            }
            .retryListen(emptyList())

    override fun observeSessions(pairId: String, generation: Long): Flow<List<TwinSession>> =
        db.twinPair(pairId).collection(Tw.SESSIONS).whereEqualTo(Tw.GENERATION, generation).watch()
            .map { docs -> docs.mapNotNull { it.toTwinSession(pairId) } }
            .retryListen(emptyList())

    override fun observeSession(pairId: String, sessionId: String): Flow<TwinLoad<TwinSession>> =
        db.twinSession(pairId, sessionId).watch()
            .map<_, TwinLoad<TwinSession>> { snap -> snap.toTwinSession(pairId)?.let { TwinLoad.Loaded(it) } ?: TwinLoad.Gone }.gone()

    override fun observeJournal(pairId: String, generation: Long): Flow<List<TwinJournalDoc>> =
        db.twinPair(pairId).collection(Tw.JOURNAL).whereEqualTo(Tw.GENERATION, generation).watch()
            // Chỉ lọc generation (không orderBy → không cần index ghép), xếp trên máy: mới nhất trước
            .map { docs -> docs.mapNotNull { it.toTwinJournal(pairId) }.sortedWith(compareByDescending<TwinJournalDoc> { it.day }.thenByDescending { it.sessionId }) }
            .retryListen(emptyList())

    override suspend fun shot(pairId: String, sessionId: String, uid: String): Result<TwinShot?> = op("Không xem được ảnh này") {
        db.twinShot(pairId, sessionId, uid).get(Source.SERVER).await().toTwinShot(sessionId)
    }

    /** Listener một doc: Loading trước; PERMISSION_DENIED → Gone; lỗi tạm thời → nghe lại. */
    private fun <T> Flow<TwinLoad<T>>.gone(): Flow<TwinLoad<T>> =
        onStart { emit(TwinLoad.Loading) }.retryTransient().catch { e -> if (TwinPairOps.denied(e)) emit(TwinLoad.Gone) else throw e }

    private fun <T> Flow<T>.retryTransient(): Flow<T> = retryWhen { cause, attempt ->
        if (cause is CancellationException || TwinPairOps.denied(cause) || cause !is FirebaseFirestoreException) return@retryWhen false
        delay((2_000L shl attempt.coerceAtMost(5L).toInt()).coerceAtMost(60_000L))
        true
    }

    // ================================================================ pair (§2.1)

    /** Cặp đang mở nhưng không còn là bạn như lúc mời: đóng trước rồi mời lại một lần. */
    private class NeedsClose : Exception(), TwinAbort

    override suspend fun invite(friendId: String): Result<InviteOutcome> {
        val result = op("Không mời được người này") {
            val me = uid()
            if (friendId.isBlank() || friendId == me) throw AppException("Không mời được người này")
            val p = twinPairId(me, friendId)
            if (TwinIds.members(p) == null) throw AppException("Không mời được người này")
            try {
                inviteOnce(me, friendId, p)
            } catch (_: NeedsClose) {
                TwinPairOps.closeOnUnfriend(db, auth, me, p)
                cleanupPair(me, p)
                try { inviteOnce(me, friendId, p) } catch (_: NeedsClose) { throw AppException("Không mời được người này") }
            }
        }
        result.getOrNull()?.let { outcome ->
            val me = auth.currentUser?.uid
            if (outcome is InviteOutcome.Sent && me != null) notifyPush(me, friendId, TwinNoticeIds.invite(outcome.pairId, outcome.generation))
        }
        return result
    }

    private suspend fun inviteOnce(me: String, friendId: String, p: String): InviteOutcome = try {
        TwinPairOps.tx(db, auth, me) { t ->
            val pairRef = db.twinPair(p)
            val lockRef = db.twinLock(me)
            val pair = t.get(pairRef).toTwinPair()
            val lock = t.get(lockRef).toTwinLock()
            val friendSnap = t.get(db.friendship(p))
            val friend = friendSnap.toFriendLink()
            val lockPair = when {
                lock == null -> null
                lock.pairId == p -> pair
                else -> t.get(db.twinPair(lock.pairId)).toTwinPair()
            }
            if (friend?.accepted != true) throw AppException("Hai bạn chưa là bạn bè")
            if (pair != null && pair.status != TwinPairStatus.ENDED) {
                if (!pair.friendOk(friend)) throw NeedsClose()
                return@tx when {
                    pair.status == TwinPairStatus.ACTIVE -> InviteOutcome.AlreadyActive(pair)
                    pair.inviterId == me -> InviteOutcome.AlreadyInvited(pair)
                    else -> InviteOutcome.Incoming(pair)
                }
            }
            if (lock != null && !TwinGuards.lockStale(lock, lockPair)) throw AppException("Bạn đang có một liên kết TwinShot")
            val g = (pair?.generation ?: 0L) + 1L
            val fresh = mapOf(
                Tw.INVITER_ID to me,
                Tw.STATUS to TwinPairStatus.INVITED.wire,
                Tw.GENERATION to g,
                Tw.FRIEND_SINCE to friendSnap.getTimestamp(Tw.F_ACCEPTED_AT),
                Tw.SCOPE_VERSION to TwinConst.SCOPE_VERSION.toLong(),
                Tw.INVITED_AT to Tw.S,
                Tw.ACCEPTED_AT to null,
                Tw.ENDED_AT to null,
                Tw.ENDED_BY to null,
                Tw.END_REASON to null
            )
            if (pair == null) t.set(pairRef, mapOf(Tw.MEMBERS to listOf(me, friendId).sorted()) + fresh)
            else t.update(pairRef, fresh)
            t.set(lockRef, mapOf(Tw.PAIR_ID to p, Tw.GENERATION to g))
            t.set(db.notice(friendId, TwinNoticeIds.invite(p, g)),
                notificationData(NotificationType.TWINSHOT_INVITE.name, me, sourceId = p))
            InviteOutcome.Sent(p, g)
        }
    } catch (e: Exception) {
        if (!TwinPairOps.denied(e)) throw e
        // Lần trước đã ghi xong nhưng mất phản hồi?
        val pair = db.twinPair(p).get(Source.SERVER).await().toTwinPair()
        if (pair?.status == TwinPairStatus.INVITED && pair.inviterId == me) InviteOutcome.Sent(p, pair.generation)
        else throw AppException("Không mời được người này", cause = e)
    }

    override suspend fun accept(pairId: String, seenGeneration: Long): Result<Unit> = op(
        denied = "Không nhận lời được",
        verify = {
            val me = uid()
            val pair = db.twinPair(pairId).get(Source.SERVER).await().toTwinPair()
            val lock = db.twinLock(me).get(Source.SERVER).await().toTwinLock()
            pair?.status == TwinPairStatus.ACTIVE && pair.generation == seenGeneration && pair.inviterId != me &&
                lock == TwinLock(pairId, seenGeneration)
        }
    ) {
        val me = uid()
        TwinPairOps.other(pairId, me)
        TwinPairOps.tx(db, auth, me) { t ->
            val pairRef = db.twinPair(pairId)
            val lockRef = db.twinLock(me)
            val pair = t.get(pairRef).toTwinPair()
            val lock = t.get(lockRef).toTwinLock()
            val friend = t.get(db.friendship(pairId)).toFriendLink()
            val lockPair = when {
                lock == null -> null
                lock.pairId == pairId -> pair
                else -> t.get(db.twinPair(lock.pairId)).toTwinPair()
            }
            // Đã nhận lời ở lần trước (mất phản hồi)
            if (pair?.status == TwinPairStatus.ACTIVE && pair.generation == seenGeneration && lock == TwinLock(pairId, seenGeneration))
                return@tx Unit
            if (pair == null || pair.status != TwinPairStatus.INVITED || pair.generation != seenGeneration || pair.inviterId == me)
                throw AppException("Lời mời đã thay đổi")
            if (!pair.friendOk(friend)) throw AppException("Liên kết đã kết thúc")
            if (lock != null && !TwinGuards.lockStale(lock, lockPair)) throw AppException("Bạn đang có một liên kết TwinShot")
            t.update(pairRef, mapOf(Tw.STATUS to TwinPairStatus.ACTIVE.wire, Tw.ACCEPTED_AT to Tw.S))
            t.set(lockRef, mapOf(Tw.PAIR_ID to pairId, Tw.GENERATION to pair.generation))
            Unit
        }
        reminders.startSync(me)
        syncLater(me)
    }

    override suspend fun decline(pairId: String, seenGeneration: Long): Result<Unit> = op(
        denied = "Không từ chối được lời mời",
        verify = { endedAs(pairId, seenGeneration, TwinEndReason.DECLINED) }
    ) {
        val me = uid()
        TwinPairOps.other(pairId, me)
        retryDenied {
            // Đọc trước khoá của người mời, ngoài giao dịch (§2.1)
            val current = db.twinPair(pairId).get(Source.SERVER).await().toTwinPair()
            val inviterLock = current != null && current.inviterId != me &&
                TwinPairOps.partnerLockMatches(db, current.inviterId, pairId, seenGeneration)
            TwinPairOps.tx(db, auth, me) { t ->
                val pairRef = db.twinPair(pairId)
                val pair = t.get(pairRef).toTwinPair()
                if (pair != null && pair.isEnded(me, seenGeneration, TwinEndReason.DECLINED)) return@tx Unit
                if (pair == null || pair.status != TwinPairStatus.INVITED || pair.generation != seenGeneration || pair.inviterId == me)
                    throw AppException("Lời mời đã thay đổi")
                t.update(pairRef, TwinPairOps.endData(me, TwinEndReason.DECLINED))
                if (inviterLock && current?.inviterId == pair.inviterId) t.delete(db.twinLock(pair.inviterId))
                Unit
            }
        }
    }

    override suspend fun revoke(pairId: String, seenGeneration: Long): Result<Unit> = op(
        denied = "Không thu hồi được lời mời",
        verify = { endedAs(pairId, seenGeneration, TwinEndReason.REVOKED) }
    ) {
        val me = uid()
        TwinPairOps.other(pairId, me)
        TwinPairOps.tx(db, auth, me) { t ->
            val pairRef = db.twinPair(pairId)
            val lockRef = db.twinLock(me)
            val pair = t.get(pairRef).toTwinPair()
            val lock = t.get(lockRef).toTwinLock()
            if (pair != null && pair.isEnded(me, seenGeneration, TwinEndReason.REVOKED)) return@tx Unit
            if (pair == null || pair.status != TwinPairStatus.INVITED || pair.inviterId != me || pair.generation != seenGeneration)
                throw AppException("Lời mời đã thay đổi")
            t.update(pairRef, TwinPairOps.endData(me, TwinEndReason.REVOKED))
            if (lock == TwinLock(pairId, pair.generation)) t.delete(lockRef)
            Unit
        }
        reminders.cancelPair(me, pairId)
    }

    override suspend fun stop(pairId: String, seenGeneration: Long): Result<Unit> = op(
        denied = "Không ngừng được liên kết",
        verify = { endedAs(pairId, seenGeneration, TwinEndReason.STOPPED) }
    ) {
        val me = uid()
        val other = TwinPairOps.other(pairId, me)
        retryDenied {
            val partnerLock = TwinPairOps.partnerLockMatches(db, other, pairId, seenGeneration)
            TwinPairOps.tx(db, auth, me) { t ->
                val pairRef = db.twinPair(pairId)
                val lockRef = db.twinLock(me)
                val pair = t.get(pairRef).toTwinPair()
                val lock = t.get(lockRef).toTwinLock()
                if (pair != null && pair.isEnded(me, seenGeneration, TwinEndReason.STOPPED)) return@tx Unit
                if (pair == null || pair.status != TwinPairStatus.ACTIVE || pair.generation != seenGeneration)
                    throw AppException("Liên kết đã thay đổi")
                t.update(pairRef, TwinPairOps.endData(me, TwinEndReason.STOPPED))
                if (lock == TwinLock(pairId, pair.generation)) t.delete(lockRef)
                if (partnerLock) t.delete(db.twinLock(other))
                Unit
            }
        }
        cleanupPair(me, pairId)
    }

    override suspend fun closeIfUnfriended(pairId: String): Result<Boolean> = op("Không đóng được liên kết") {
        val me = uid()
        TwinPairOps.closeOnUnfriend(db, auth, me, pairId).also { closed -> if (closed) cleanupPair(me, pairId) }
    }

    override suspend fun healLock(): Result<Unit> = op("Không dọn được liên kết cũ") {
        TwinPairOps.healLock(db, auth, uid())
    }

    private fun TwinPair.isEnded(me: String, generation: Long, reason: TwinEndReason) =
        status == TwinPairStatus.ENDED && this.generation == generation && endedBy == me && endReason == reason

    private suspend fun endedAs(pairId: String, generation: Long, reason: TwinEndReason): Boolean =
        db.twinPair(pairId).get(Source.SERVER).await().toTwinPair()?.isEnded(uid(), generation, reason) == true

    /** Dọn máy sau khi cặp đóng (§2.1 stop): nhắc, đồng bộ, việc gửi ảnh → BLOCKED (file giữ làm nháp). */
    private suspend fun cleanupPair(me: String, pairId: String) {
        try {
            TwinDeviceCleanup.closePair(context, workManager.get(), database, me, pairId, System.currentTimeMillis())
        } catch (e: CancellationException) { throw e } catch (_: Exception) {}
    }

    // ================================================================ schedules (§2.2)

    override suspend fun propose(pairId: String, requestId: String, terms: TwinTerms, replace: TwinReplace?): Result<Unit> {
        val me = runCatching { uid() }.getOrElse { return Result.failure(it) }
        val s = requestId
        var notice: Pair<String, String>? = null
        return op(
            denied = "Không gửi được lịch hẹn",
            verify = { db.twinSchedule(pairId, s).get(Source.SERVER).await().toTwinSchedule(pairId)?.proposedBy == me }
        ) {
            if (!TwinIds.isId(s)) throw AppException("Không gửi được lịch hẹn")
            val other = TwinPairOps.other(pairId, me)
            val clean = clean(terms, replace)
            val startAt = TwinTime.startAt(clean)
            TwinPairOps.tx(db, auth, me) { t ->
                val ref = db.twinSchedule(pairId, s)
                val existing = t.get(ref)
                if (existing.exists()) {
                    if (existing.getString(Tw.PROPOSED_BY) == me) return@tx Unit
                    throw AppException("Lịch đã có phiên bản mới")
                }
                val pair = t.get(db.twinPair(pairId)).toTwinPair()
                if (pair == null || pair.status != TwinPairStatus.ACTIVE) throw AppException("Liên kết đã kết thúc")
                if (replace != null) {
                    val old = t.get(db.twinSchedule(pairId, replace.scheduleId)).toTwinSchedule(pairId)
                    if (old == null || old.status != TwinScheduleStatus.AGREED || old.endDay != null || old.generation != pair.generation)
                        throw AppException("Lịch cũ đã thay đổi")
                }
                t.set(ref, mapOf(Tw.GENERATION to pair.generation) + termsData(clean, startAt) + mapOf(
                    Tw.VERSION to 1L,
                    Tw.PROPOSED_BY to me,
                    Tw.AWAITING to other,
                    Tw.ACCEPTED_VERSION to null,
                    Tw.STATUS to TwinScheduleStatus.PROPOSED.wire,
                    Tw.REPLACES to replace?.scheduleId,
                    Tw.FROM_DAY to replace?.fromDay?.let(TwinIds::dayKey),
                    Tw.END_DAY to null,
                    Tw.REPLACED_BY to null,
                    Tw.CREATED_AT to Tw.S,
                    Tw.UPDATED_AT to Tw.S,
                    Tw.UPDATED_BY to me
                ))
                val id = TwinNoticeIds.schedule(s, 1)
                t.set(db.notice(other, id), notificationData(NotificationType.TWINSHOT_SCHEDULE.name, me, sourceId = s))
                notice = other to id
                Unit
            }
        }.also { if (it.isSuccess) notice?.let { (to, id) -> notifyPush(me, to, id) } }
    }

    override suspend fun repropose(pairId: String, scheduleId: String, seenVersion: Int, terms: TwinTerms): Result<Unit> {
        val me = runCatching { uid() }.getOrElse { return Result.failure(it) }
        var notice: Pair<String, String>? = null
        return op(
            denied = "Không gửi được giờ mới",
            verify = {
                val s = db.twinSchedule(pairId, scheduleId).get(Source.SERVER).await().toTwinSchedule(pairId)
                s?.version == seenVersion + 1 && s.proposedBy == me && s.status == TwinScheduleStatus.PROPOSED
            }
        ) {
            val other = TwinPairOps.other(pairId, me)
            TwinPairOps.tx(db, auth, me) { t ->
                val ref = db.twinSchedule(pairId, scheduleId)
                val s = t.get(ref).toTwinSchedule(pairId)
                if (s == null || s.status != TwinScheduleStatus.PROPOSED || s.awaiting != me || s.version != seenVersion)
                    throw AppException("Lịch đã có phiên bản mới")
                val clean = clean(terms, s.fromDay?.let { TwinReplace(s.replaces.orEmpty(), it) })
                val v = s.version + 1
                t.update(ref, termsData(clean, TwinTime.startAt(clean)) + mapOf(
                    Tw.VERSION to v.toLong(),
                    Tw.PROPOSED_BY to me,
                    Tw.AWAITING to other,
                    Tw.UPDATED_AT to Tw.S,
                    Tw.UPDATED_BY to me
                ))
                val id = TwinNoticeIds.schedule(scheduleId, v)
                t.set(db.notice(other, id), notificationData(NotificationType.TWINSHOT_SCHEDULE.name, me, sourceId = scheduleId))
                notice = other to id
                Unit
            }
        }.also { if (it.isSuccess) notice?.let { (to, id) -> notifyPush(me, to, id) } }
    }

    override suspend fun answer(pairId: String, scheduleId: String, seenVersion: Int, agree: Boolean): Result<Unit> {
        val me = runCatching { uid() }.getOrElse { return Result.failure(it) }
        var notice: Pair<String, String>? = null
        val target = if (agree) TwinScheduleStatus.AGREED else TwinScheduleStatus.DECLINED
        return op(
            denied = if (agree) "Không đồng ý được lịch này" else "Không từ chối được lịch này",
            verify = {
                val s = db.twinSchedule(pairId, scheduleId).get(Source.SERVER).await().toTwinSchedule(pairId)
                s?.status == target && s.version == seenVersion && s.updatedBy == me
            }
        ) {
            TwinPairOps.other(pairId, me)
            TwinPairOps.tx(db, auth, me) { t ->
                val ref = db.twinSchedule(pairId, scheduleId)
                val s = t.get(ref).toTwinSchedule(pairId)
                // Đã trả lời ở lần trước (mất phản hồi)
                if (s != null && s.status == target && s.version == seenVersion && s.updatedBy == me) return@tx Unit
                if (s == null || s.status != TwinScheduleStatus.PROPOSED || s.awaiting != me || s.proposedBy == me || s.version != seenVersion)
                    throw AppException("Lịch đã có phiên bản mới")
                if (agree && !TwinTime.startMatches(s)) throw AppException("Giờ hẹn không khớp múi giờ, hãy đề xuất lại")
                val oldRef = s.replaces?.takeIf { agree }?.let { db.twinSchedule(pairId, it) }
                if (oldRef != null) {
                    val old = t.get(oldRef).toTwinSchedule(pairId)
                    if (old == null || old.status != TwinScheduleStatus.AGREED || old.endDay != null || s.fromDay == null)
                        throw AppException("Lịch cũ đã thay đổi")
                }
                if (agree) {
                    t.update(ref, mapOf(Tw.STATUS to target.wire, Tw.ACCEPTED_VERSION to seenVersion.toLong(),
                        Tw.UPDATED_AT to Tw.S, Tw.UPDATED_BY to me))
                    if (oldRef != null) t.update(oldRef, mapOf(Tw.END_DAY to TwinIds.dayKey(s.fromDay!!), Tw.REPLACED_BY to scheduleId,
                        Tw.UPDATED_AT to Tw.S, Tw.UPDATED_BY to me))
                } else {
                    t.update(ref, mapOf(Tw.STATUS to target.wire, Tw.UPDATED_AT to Tw.S, Tw.UPDATED_BY to me))
                }
                val id = TwinNoticeIds.schedule(scheduleId, seenVersion)
                t.set(db.notice(s.proposedBy, id), notificationData(NotificationType.TWINSHOT_SCHEDULE.name, me, sourceId = scheduleId))
                notice = s.proposedBy to id
                Unit
            }
            if (agree) syncLater(me)
        }.also { if (it.isSuccess) notice?.let { (to, id) -> notifyPush(me, to, id) } }
    }

    override suspend fun cancelSchedule(pairId: String, scheduleId: String): Result<Unit> = op(
        denied = "Không huỷ được lịch",
        verify = { db.twinSchedule(pairId, scheduleId).get(Source.SERVER).await().toTwinSchedule(pairId)?.status == TwinScheduleStatus.CANCELLED }
    ) {
        val me = uid()
        TwinPairOps.other(pairId, me)
        TwinPairOps.tx(db, auth, me) { t ->
            val ref = db.twinSchedule(pairId, scheduleId)
            val s = t.get(ref).toTwinSchedule(pairId) ?: throw AppException("Lịch đã thay đổi")
            if (s.status == TwinScheduleStatus.CANCELLED) return@tx Unit
            val allowed = s.status == TwinScheduleStatus.AGREED || (s.status == TwinScheduleStatus.PROPOSED && s.proposedBy == me)
            if (!allowed) throw AppException("Lịch đã thay đổi")
            t.update(ref, mapOf(Tw.STATUS to TwinScheduleStatus.CANCELLED.wire, Tw.UPDATED_AT to Tw.S, Tw.UPDATED_BY to me))
            Unit
        }
        syncLater(me)
    }

    /** Chuẩn hoá điều khoản trước khi ghi; "Từ hôm nay": lần đầu không sớm hơn fromDay (rules termsOk). */
    private fun clean(terms: TwinTerms, replace: TwinReplace?): TwinTerms {
        var t = terms.copy(title = terms.title.trim(), prompt = terms.prompt.trim(),
            startLocal = terms.startLocal.withSecond(0).withNano(0))
        if (replace != null && t.startLocal.toLocalDate() < replace.fromDay) t = t.copy(startLocal = TwinTime.startLocalFrom(t, replace.fromDay))
        if (!TwinGuards.termsValid(t)) throw AppException("Lịch hẹn chưa hợp lệ")
        return t
    }

    // ================================================================ overrides (§2.3)

    override suspend fun proposeOverride(pairId: String, scheduleId: String, day: LocalDate, startLocal: LocalDateTime): Result<Unit> {
        val me = runCatching { uid() }.getOrElse { return Result.failure(it) }
        var notice: Pair<String, String>? = null
        val local = startLocal.withSecond(0).withNano(0)
        return op(
            denied = "Không đổi được giờ lần này",
            verify = {
                val o = db.twinOverride(pairId, scheduleId, TwinIds.dayKey(day)).get(Source.SERVER).await().toTwinOverride(scheduleId)
                o?.status == TwinOverrideStatus.PROPOSED && o.proposedBy == me && o.startLocal == local
            }
        ) {
            val other = TwinPairOps.other(pairId, me)
            TwinPairOps.tx(db, auth, me) { t ->
                val s = t.get(db.twinSchedule(pairId, scheduleId)).toTwinSchedule(pairId)
                val pair = t.get(db.twinPair(pairId)).toTwinPair()
                val ovRef = db.twinOverride(pairId, scheduleId, TwinIds.dayKey(day))
                val ov = t.get(ovRef).toTwinOverride(scheduleId)
                val session = t.get(db.twinSession(pairId, TwinIds.sessionId(scheduleId, day)))
                if (s == null || pair == null || s.status != TwinScheduleStatus.AGREED || s.generation != pair.generation || !TwinTime.occurs(s, day))
                    throw AppException("Lịch đã thay đổi")
                if (session.exists()) throw AppException("Buổi này đã bắt đầu, không đổi được")
                val v = when {
                    ov == null -> 1
                    ov.status == TwinOverrideStatus.DECLINED -> ov.version + 1
                    ov.status == TwinOverrideStatus.PROPOSED && ov.awaiting == me -> ov.version + 1
                    ov.status == TwinOverrideStatus.PROPOSED -> throw AppException("Lần hẹn này đang chờ trả lời")
                    else -> throw AppException("Lần hẹn này đã chốt, chỉ huỷ được")
                }
                val startAt = TwinTime.startAt(local, s.terms.zoneId)
                if (!startAt.isAfter(Instant.now())) throw AppException("Giờ mới phải sau bây giờ")
                t.set(ovRef, mapOf(
                    Tw.START_LOCAL to Tw.local(local),
                    Tw.START_AT to Tw.ts(startAt),
                    Tw.CANCELLED to false,
                    Tw.VERSION to v.toLong(),
                    Tw.PROPOSED_BY to me,
                    Tw.AWAITING to other,
                    Tw.ACCEPTED_VERSION to null,
                    Tw.STATUS to TwinOverrideStatus.PROPOSED.wire,
                    Tw.UPDATED_AT to Tw.S,
                    Tw.UPDATED_BY to me
                ))
                val id = TwinNoticeIds.override(scheduleId, day, v)
                t.set(db.notice(other, id), notificationData(NotificationType.TWINSHOT_SCHEDULE.name, me,
                    sourceId = TwinNoticeIds.overrideSource(scheduleId, day)))
                notice = other to id
                Unit
            }
        }.also { if (it.isSuccess) notice?.let { (to, id) -> notifyPush(me, to, id) } }
    }

    override suspend fun answerOverride(pairId: String, scheduleId: String, day: LocalDate, seenVersion: Int, agree: Boolean): Result<Unit> {
        val me = runCatching { uid() }.getOrElse { return Result.failure(it) }
        var notice: Pair<String, String>? = null
        val target = if (agree) TwinOverrideStatus.AGREED else TwinOverrideStatus.DECLINED
        return op(
            denied = "Không trả lời được",
            verify = {
                val o = db.twinOverride(pairId, scheduleId, TwinIds.dayKey(day)).get(Source.SERVER).await().toTwinOverride(scheduleId)
                o?.status == target && o.version == seenVersion
            }
        ) {
            TwinPairOps.other(pairId, me)
            TwinPairOps.tx(db, auth, me) { t ->
                val ovRef = db.twinOverride(pairId, scheduleId, TwinIds.dayKey(day))
                val ov = t.get(ovRef).toTwinOverride(scheduleId)
                val session = t.get(db.twinSession(pairId, TwinIds.sessionId(scheduleId, day)))
                if (ov != null && ov.status == target && ov.version == seenVersion && ov.awaiting == me) return@tx Unit
                if (ov == null || ov.status != TwinOverrideStatus.PROPOSED || ov.awaiting != me || ov.version != seenVersion)
                    throw AppException("Lịch đã có phiên bản mới")
                if (session.exists()) throw AppException("Buổi này đã bắt đầu, không đổi được")
                t.update(ovRef, if (agree) mapOf(Tw.STATUS to target.wire, Tw.ACCEPTED_VERSION to seenVersion.toLong(),
                    Tw.UPDATED_AT to Tw.S, Tw.UPDATED_BY to me)
                else mapOf(Tw.STATUS to target.wire, Tw.UPDATED_AT to Tw.S, Tw.UPDATED_BY to me))
                val id = TwinNoticeIds.override(scheduleId, day, seenVersion)
                t.set(db.notice(ov.proposedBy, id), notificationData(NotificationType.TWINSHOT_SCHEDULE.name, me,
                    sourceId = TwinNoticeIds.overrideSource(scheduleId, day)))
                notice = ov.proposedBy to id
                Unit
            }
            syncLater(me)
        }.also { if (it.isSuccess) notice?.let { (to, id) -> notifyPush(me, to, id) } }
    }

    override suspend fun cancelOccurrence(pairId: String, scheduleId: String, day: LocalDate): Result<Unit> {
        val me = runCatching { uid() }.getOrElse { return Result.failure(it) }
        var notice: Pair<String, String>? = null
        return op(
            denied = "Không huỷ được lần này",
            verify = {
                db.twinOverride(pairId, scheduleId, TwinIds.dayKey(day)).get(Source.SERVER).await()
                    .toTwinOverride(scheduleId)?.let { it.cancelled && it.status == TwinOverrideStatus.AGREED } == true
            }
        ) {
            val other = TwinPairOps.other(pairId, me)
            TwinPairOps.tx(db, auth, me) { t ->
                val s = t.get(db.twinSchedule(pairId, scheduleId)).toTwinSchedule(pairId)
                val ovRef = db.twinOverride(pairId, scheduleId, TwinIds.dayKey(day))
                val ov = t.get(ovRef).toTwinOverride(scheduleId)
                val session = t.get(db.twinSession(pairId, TwinIds.sessionId(scheduleId, day)))
                if (ov != null && ov.cancelled && ov.status == TwinOverrideStatus.AGREED) return@tx Unit
                if (s == null || s.status != TwinScheduleStatus.AGREED || !TwinTime.occurs(s, day)) throw AppException("Lịch đã thay đổi")
                if (session.exists()) throw AppException("Buổi này đã bắt đầu, không đổi được")
                val v = (ov?.version ?: 0) + 1
                t.set(ovRef, mapOf(
                    Tw.START_LOCAL to null,
                    Tw.START_AT to null,
                    Tw.CANCELLED to true,
                    Tw.VERSION to v.toLong(),
                    Tw.PROPOSED_BY to me,
                    Tw.AWAITING to other,
                    Tw.ACCEPTED_VERSION to v.toLong(),
                    Tw.STATUS to TwinOverrideStatus.AGREED.wire,
                    Tw.UPDATED_AT to Tw.S,
                    Tw.UPDATED_BY to me
                ))
                val id = TwinNoticeIds.override(scheduleId, day, v)
                t.set(db.notice(other, id), notificationData(NotificationType.TWINSHOT_SCHEDULE.name, me,
                    sourceId = TwinNoticeIds.overrideSource(scheduleId, day)))
                notice = other to id
                Unit
            }
            syncLater(me)
        }.also { if (it.isSuccess) notice?.let { (to, id) -> notifyPush(me, to, id) } }
    }

    // ================================================================ room, shots, journal (5b/5c)

    /** Độ lệch giờ đo gần nhất (probeClock); dùng để kiểm cửa sổ giờ theo giờ server ước lượng. */
    private val syncStarted: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val syncSignatures = ConcurrentHashMap<String, Any>()
    private val pendingSync = AtomicReference<Job?>(null)

    @Volatile private var clockEstimate: ClockEstimate? = null
    private val readyNoticed: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val queueLock = Mutex()

    private fun serverNow(): Instant = wall.now().let { now -> clockEstimate?.let { now.plusMillis(it.offsetMs) } ?: now }

    override suspend fun openSession(pairId: String, sessionId: String): Result<TwinSession> {
        val me = runCatching { uid() }.getOrElse { return Result.failure(it) }
        var planned: TwinRoomPlan.NewSession? = null
        return roomOp(denied = { e ->
            // Hai máy cùng mở: máy kia đã tạo xong thì dùng luôn; không thì đoán lý do theo giờ
            readSession(pairId, sessionId)?.let { Result.success(it) }
                ?: Result.failure(AppException(TwinRoomPlan.openDeniedMessage(serverNow(), planned?.startAt, planned?.deadline), cause = e))
        }) {
            val (scheduleId, day) = TwinIds.parseSessionId(sessionId) ?: throw AppException("Lịch đã thay đổi")
            TwinPairOps.other(pairId, me)
            TwinPairOps.tx(db, auth, me) { t ->
                val ref = db.twinSession(pairId, sessionId)
                val snap = t.get(ref)
                if (snap.exists()) return@tx snap.toTwinSession(pairId) ?: throw AppException("Lịch đã thay đổi")
                val pair = t.get(db.twinPair(pairId)).toTwinPair()
                val schedule = t.get(db.twinSchedule(pairId, scheduleId)).toTwinSchedule(pairId)
                val override = t.get(db.twinOverride(pairId, scheduleId, TwinIds.dayKey(day))).toTwinOverride(scheduleId)
                val n = TwinRoomPlan.newSession(pair, schedule, override, day)
                planned = n
                t.set(ref, sessionData(n))
                TwinRoomPlan.created(n, pairId, sessionId) ?: throw AppException("Lịch đã thay đổi")
            }
        }
    }

    override suspend fun probeClock(): Result<ClockEstimate> {
        val me = runCatching { uid() }.getOrElse { return Result.failure(it) }
        val ref = db.twinClock(me)
        val probes = mutableListOf<ClockProbe>()
        for (i in 0 until TwinClock.PROBES) {
            try {
                val sentWall = wall.now().toEpochMilli()
                val sentElapsed = elapsed.now()
                // Mất mạng: set() không bao giờ xong → hết giờ chờ thì thôi đo
                withTimeoutOrNull(TwinClock.PROBE_TIMEOUT_MS) { ref.set(mapOf(Tw.AT to Tw.S)).await(); true } ?: break
                val ackElapsed = elapsed.now()
                val at = withTimeoutOrNull(TwinClock.PROBE_TIMEOUT_MS) { ref.get(Source.SERVER).await() }
                    ?.getTimestamp(Tw.AT)?.toDate()?.time ?: break
                probes += ClockProbe(sentWall, sentElapsed, ackElapsed, at)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                break
            }
        }
        val estimate = TwinClock.estimate(probes)
            ?: return Result.failure(AppException("Mạng chậm, chưa đo được giờ", AppException.Reason.OFFLINE))
        clockEstimate = estimate
        return Result.success(estimate)
    }

    override suspend fun readyBeat(pairId: String, sessionId: String): Result<Unit> {
        val me = runCatching { uid() }.getOrElse { return Result.failure(it) }
        return roomOp(denied = { Result.failure(AppException("Phòng chưa mở hoặc đã đóng", cause = it)) }) {
            val other = TwinPairOps.other(pairId, me)
            TwinPairOps.tx(db, auth, me) { t ->
                val ref = db.twinSession(pairId, sessionId)
                val s = t.get(ref).toTwinSession(pairId) ?: throw AppException("Lịch đã thay đổi")
                TwinRoomPlan.readyProblem(s, serverNow())?.let { throw AppException(it) }
                // Chỉ ready.<me>, không gì khác (rules readyBeat)
                t.update(ref, FieldPath.of(Tw.READY, me), Tw.S)
                Unit
            }
            notifyReadyOnce(me, other, sessionId)
        }
    }

    /** notify.ready (§2.4): một lần cho mỗi (uid, buổi) trong tiến trình, lệnh ghi riêng sau nhịp đầu; lỗi bỏ qua. */
    private fun notifyReadyOnce(me: String, other: String, sessionId: String) {
        if (!readyNoticed.add("$me/$sessionId")) return
        val id = TwinNoticeIds.ready(sessionId)
        scope.launch {
            try {
                val ok = withTimeoutOrNull(READY_NOTICE_TIMEOUT_MS) {
                    db.notice(other, id).set(notificationData(NotificationType.TWINSHOT_READY.name, me, sourceId = sessionId)).await()
                    true
                } == true
                if (ok) notifyPush(me, other, id)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // id đã có (lần mở phòng trước) = rules từ chối update: bỏ qua
            }
        }
    }

    override fun leave(pairId: String, sessionId: String) {
        val me = auth.currentUser?.uid ?: return
        scope.launch {
            try { db.twinSession(pairId, sessionId).update(FieldPath.of(Tw.READY, me), FieldValue.delete()).await() }
            catch (e: CancellationException) { throw e } catch (_: Exception) {}
        }
    }

    override suspend fun arm(pairId: String, sessionId: String): Result<Boolean> {
        val me = runCatching { uid() }.getOrElse { return Result.failure(it) }
        // PERMISSION_DENIED = "chưa đủ hai người" (ready bên kia đã cũ theo giờ server): nhịp tiếp tục, không báo lỗi
        return roomOp(denied = { Result.success(false) }) {
            val other = TwinPairOps.other(pairId, me)
            TwinPairOps.tx(db, auth, me) { t ->
                val ref = db.twinSession(pairId, sessionId)
                val s = t.get(ref).toTwinSession(pairId) ?: throw AppException("Lịch đã thay đổi")
                when (TwinRoomPlan.armStep(s, other, serverNow())) {
                    TwinRoomPlan.ArmStep.ALREADY, TwinRoomPlan.ArmStep.NOT_YET -> false
                    TwinRoomPlan.ArmStep.ARM -> {
                        t.update(ref, mapOf("${Tw.READY}.$me" to Tw.S, Tw.ARMED_AT to Tw.S, Tw.STATUS to TwinSessionStatus.ARMED.wire))
                        true
                    }
                }
            }
        }
    }

    override suspend fun queueShot(draft: TwinShotDraft): Result<String> = roomOp(
        denied = { Result.failure(AppException("Không lưu được ảnh", cause = it)) }
    ) {
        val me = uid()
        queueLock.withLock {
            val pending = database.pendingDao().all(me)
            val live = pending.filter { it.state == TwinPendingState.QUEUED.name || it.state == TwinPendingState.UPLOADING.name }
                .map { it.sessionId }.toSet()
            val sent = database.sentDao().all(me).map { it.sessionId }.toSet()
            val clean = TwinRoomPlan.cleanDraft(draft, me, live, sent)
            val requestId = twinId()                     // = Cloudinary public id (D25), sinh một lần, giữ cho mọi lần thử
            val file = imageStore.import(me, requestId, clean.capturePath)
            val now = wall.now().toEpochMilli()
            try {
                database.pendingDao().upsert(PendingShotEntity(
                    requestId = requestId, ownerUid = me, pairId = clean.pairId, generation = clean.generation,
                    sessionId = clean.sessionId, filePath = file.absolutePath, capturedAtDeviceMs = clean.capturedAtDeviceMs,
                    clockOffsetMs = clean.clockOffsetMs, utcOffsetMin = clean.utcOffsetMin, message = clean.message,
                    cityLabel = clean.cityLabel, state = TwinPendingState.QUEUED.name, imageUrl = null, attempt = 0,
                    createdAt = now, updatedAt = now
                ))
            } catch (e: Exception) {
                imageStore.delete(file.absolutePath)
                throw e
            }
            TwinUploadWorker.enqueue(workManager.get(), me, clean.pairId, requestId)
            requestId
        }
    }

    override fun observePending(uid: String, sessionId: String): Flow<List<TwinPendingShot>> =
        database.pendingDao().observe(uid, sessionId).map { rows -> rows.mapNotNull { it.toPending() } }

    override suspend fun discardPending(uid: String, requestId: String): Result<Unit> = roomOp(
        denied = { Result.failure(AppException("Không huỷ được ảnh này", cause = it)) }
    ) {
        if (uid != uid()) throw AppException("Hãy đăng nhập lại", AppException.Reason.NOT_SIGNED_IN)
        val row = database.pendingDao().get(requestId, uid) ?: return@roomOp
        database.pendingDao().delete(requestId, uid)
        workManager.get().cancelUniqueWork(TwinWork.upload(requestId))
        imageStore.delete(row.filePath)
    }

    override suspend fun vote(pairId: String, sessionId: String, mode: TwinMode?): Result<Unit> {
        val me = runCatching { uid() }.getOrElse { return Result.failure(it) }
        return roomOp(denied = { e ->
            val s = readSession(pairId, sessionId)
            val done = s != null && if (mode == null) me !in s.switchVotes else (s.mode == mode || s.switchVotes[me] == mode)
            if (done) Result.success(Unit) else Result.failure(AppException("Không đổi được kiểu chụp", cause = e))
        }) {
            val other = TwinPairOps.other(pairId, me)
            TwinPairOps.tx(db, auth, me) { t ->
                val ref = db.twinSession(pairId, sessionId)
                val s = t.get(ref).toTwinSession(pairId) ?: throw AppException("Liên kết đã kết thúc")
                when (val step = TwinRoomPlan.voteStep(s, me, other, mode, serverNow())) {
                    // Phiếu của bạn kia + chính lệnh ghi này = đủ hai người (rules applyMode)
                    is TwinRoomPlan.VoteStep.Apply -> t.update(ref, mapOf(
                        Tw.MODE to step.mode.wire, Tw.DEADLINE to Tw.ts(step.deadline), Tw.SWITCH_VOTES to emptyMap<String, Any>()
                    ))
                    is TwinRoomPlan.VoteStep.Vote -> t.update(ref, FieldPath.of(Tw.SWITCH_VOTES, me), step.mode.wire)
                    TwinRoomPlan.VoteStep.Retract -> t.update(ref, FieldPath.of(Tw.SWITCH_VOTES, me), FieldValue.delete())
                    TwinRoomPlan.VoteStep.Noop -> Unit
                    is TwinRoomPlan.VoteStep.Reject -> throw AppException(step.message)
                }
                Unit
            }
        }
    }

    override suspend fun withdraw(pairId: String, sessionId: String): Result<Unit> {
        val me = runCatching { uid() }.getOrElse { return Result.failure(it) }
        return roomOp(denied = { e ->
            val pair = db.twinPair(pairId).get(Source.SERVER).await().toTwinPair()
            val friend = db.friendship(pairId).get(Source.SERVER).await().toFriendLink()
            if (!TwinGuards.pairOpen(pair, friend)) return@roomOp Result.failure(AppException("Liên kết đã kết thúc", cause = e))
            val s = readSession(pairId, sessionId)
            val mine = db.twinShot(pairId, sessionId, me).get(Source.SERVER).await().exists()
            if (s != null && me in s.withdrawn && !mine) {
                database.sentDao().markWithdrawn(me, sessionId)
                Result.success(Unit)
            } else {
                Result.failure(AppException("Không rút được ảnh", cause = e))
            }
        }) {
            TwinPairOps.other(pairId, me)
            TwinPairOps.tx(db, auth, me) { t ->
                val sessionRef = db.twinSession(pairId, sessionId)
                val shotRef = db.twinShot(pairId, sessionId, me)
                val journalRef = db.twinJournal(pairId, sessionId)
                val s = t.get(sessionRef).toTwinSession(pairId)
                val shot = t.get(shotRef)
                val journal = t.get(journalRef)
                if (TwinRoomPlan.withdrawStep(s, me, shot.exists()) == TwinRoomPlan.WithdrawStep.WITHDRAW) {
                    t.delete(shotRef)
                    t.update(sessionRef, mapOf("${Tw.WITHDRAWN}.$me" to true, Tw.STATUS to TwinSessionStatus.WITHDRAWN.wire))
                    // Đồng ý xuất đi cùng mục nhật ký; ảnh của bạn kia giữ nguyên
                    if (journal.exists()) t.delete(journalRef)
                }
                Unit
            }
            database.sentDao().markWithdrawn(me, sessionId)
        }
    }

    /** null khi không có hoặc rules không cho đọc (cặp đã đóng / khác generation). */
    private suspend fun readSession(pairId: String, sessionId: String): TwinSession? = try {
        db.twinSession(pairId, sessionId).get(Source.SERVER).await().toTwinSession(pairId)
    } catch (e: FirebaseFirestoreException) {
        if (TwinPairOps.denied(e)) null else throw e
    }

    /**
     * Chính sách lỗi của phòng chụp: PERMISSION_DENIED → [denied] (đọc lại / câu riêng của từng thao tác);
     * mất mạng → "Mất mạng" (giao dịch không bao giờ xếp hàng); lý do huỷ giữ nguyên câu tiếng Việt.
     */
    private suspend fun <T> roomOp(denied: suspend (FirebaseFirestoreException) -> Result<T>, block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: AppException) {
        Result.failure(e)
    } catch (e: FirebaseFirestoreException) {
        when (e.code) {
            FirebaseFirestoreException.Code.PERMISSION_DENIED -> try {
                denied(e)
            } catch (c: CancellationException) {
                throw c
            } catch (x: Exception) {
                Result.failure(x.toAppException())
            }
            FirebaseFirestoreException.Code.UNAVAILABLE -> Result.failure(AppException("Mất mạng", AppException.Reason.OFFLINE, e))
            else -> Result.failure(e.toAppException())
        }
    } catch (e: Exception) {
        Result.failure(e.toAppException())
    }

    /**
     * §2.6 journal.consent (D10′): một giao dịch, chỉ ghi `exportConsent.<me>.<PURPOSE>`, mỗi lần một mục đích.
     * Đã đúng lựa chọn (bấm lại / mất phản hồi) → thành công, không ghi. PERMISSION_DENIED → đọc lại nhật ký.
     */
    override suspend fun setConsent(pairId: String, sessionId: String, purpose: UsagePurpose, granted: Boolean): Result<Unit> {
        val me = runCatching { uid() }.getOrElse { return Result.failure(it) }
        if (purpose !in TWIN_EXPORT_PURPOSES) return Result.failure(AppException("Không lưu được lựa chọn"))
        return roomOp(denied = { e ->
            val journal = readJournal(pairId, sessionId)
            when {
                TwinJournalPlan.consentIs(journal, me, purpose, granted) -> Result.success(Unit)
                journal == null -> Result.failure(AppException("Liên kết đã kết thúc", cause = e))
                else -> Result.failure(AppException("Không lưu được lựa chọn", cause = e))
            }
        }) {
            TwinPairOps.other(pairId, me)
            TwinPairOps.tx(db, auth, me) { t ->
                val ref = db.twinJournal(pairId, sessionId)
                val journal = t.get(ref).toTwinJournal(pairId) ?: throw AppException("Buổi này không còn trong nhật ký")
                if (!TwinJournalPlan.consentIs(journal, me, purpose, granted)) {
                    t.update(ref, FieldPath.of(Tw.EXPORT_CONSENT, me, purpose.name), consentData(granted))
                }
                Unit
            }
        }
    }

    /** null khi không có hoặc rules không cho đọc (cặp đã đóng / khác generation). */
    private suspend fun readJournal(pairId: String, sessionId: String): TwinJournalDoc? = try {
        db.twinJournal(pairId, sessionId).get(Source.SERVER).await().toTwinJournal(pairId)
    } catch (e: FirebaseFirestoreException) {
        if (TwinPairOps.denied(e)) null else throw e
    }

    override fun observeSent(uid: String): Flow<List<TwinSentShot>> =
        database.sentDao().observe(uid).map { rows -> rows.map { it.toSent() } }

    override suspend fun reminderLead(uid: String): Int =
        database.prefDao().get(uid)?.reminderLeadMin ?: TwinConst.DEFAULT_LEAD_MIN

    override suspend fun setReminderLead(uid: String, minutes: Int) {
        database.prefDao().upsert(TwinPrefEntity(uid, minutes.coerceIn(1, 24 * 60)))
        syncLater(uid)
    }

    // ================================================================ hạ tầng

    private fun syncLater(uid: String) = requestSync(uid)

    private companion object {
        const val READY_NOTICE_TIMEOUT_MS = 10_000L
        const val SYNC_DEBOUNCE_MS = 1_500L
    }

    private fun notifyPush(me: String, recipient: String, noticeId: String) {
        @Suppress("KotlinConstantConditions")
        if (TwinFlags.PUSH_ENABLED) push.notify(me, recipient, noticeId)
    }

    /** PERMISSION_DENIED: đọc lại trạng thái và làm lại đúng một lần (§2.1 decline/stop). */
    private suspend fun <T> retryDenied(block: suspend () -> T): T = try {
        block()
    } catch (e: Exception) {
        if (!TwinPairOps.denied(e)) throw e
        block()
    }

    /**
     * Chính sách lỗi §2: PERMISSION_DENIED → [verify] trên server; đã đúng trạng thái đích → thành công,
     * không thì [denied]. Mất mạng → "Mất mạng". Lý do huỷ trong giao dịch giữ nguyên câu tiếng Việt.
     */
    private suspend fun <T> op(denied: String, verify: (suspend () -> Boolean)? = null, block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: AppException) {
        Result.failure(e)
    } catch (e: FirebaseFirestoreException) {
        when (e.code) {
            FirebaseFirestoreException.Code.PERMISSION_DENIED -> {
                val done = verify != null && try { verify() } catch (c: CancellationException) { throw c } catch (_: Exception) { false }
                @Suppress("UNCHECKED_CAST")
                if (done) Result.success(Unit as T) else Result.failure(AppException(denied, cause = e))
            }
            FirebaseFirestoreException.Code.UNAVAILABLE ->
                Result.failure(AppException("Mất mạng", AppException.Reason.OFFLINE, e))
            else -> Result.failure(e.toAppException())
        }
    } catch (e: Exception) {
        Result.failure(e.toAppException())
    }
}
