package vn.nhom2.lokap.twinshot.ui

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import vn.nhom2.lokap.domain.model.ConsentState
import vn.nhom2.lokap.domain.model.FriendStatus
import vn.nhom2.lokap.domain.repository.AppException
import vn.nhom2.lokap.domain.model.UsagePurpose
import vn.nhom2.lokap.domain.model.User
import vn.nhom2.lokap.domain.repository.SocialGraph
import vn.nhom2.lokap.domain.repository.SocialRepository
import vn.nhom2.lokap.domain.twinshot.ClockEstimate
import vn.nhom2.lokap.domain.twinshot.FriendLink
import vn.nhom2.lokap.domain.twinshot.InviteOutcome
import vn.nhom2.lokap.domain.twinshot.TwinConsent
import vn.nhom2.lokap.domain.twinshot.TwinEndReason
import vn.nhom2.lokap.domain.twinshot.TwinJournalDoc
import vn.nhom2.lokap.domain.twinshot.TwinLoad
import vn.nhom2.lokap.domain.twinshot.TwinLock
import vn.nhom2.lokap.domain.twinshot.TwinMode
import vn.nhom2.lokap.domain.twinshot.TwinOverride
import vn.nhom2.lokap.domain.twinshot.TwinOverrideStatus
import vn.nhom2.lokap.domain.twinshot.TwinPair
import vn.nhom2.lokap.domain.twinshot.TwinPairStatus
import vn.nhom2.lokap.domain.twinshot.TwinPendingShot
import vn.nhom2.lokap.domain.twinshot.TwinPendingState
import vn.nhom2.lokap.domain.twinshot.TwinSessionStatus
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
import vn.nhom2.lokap.domain.twinshot.twinPairId

/**
 * TwinShot giả trong bộ nhớ cho test ViewModel (5a). Chuyển trạng thái gần giống giao dịch thật ở mức cần cho màn:
 * mời → invited + khoá, nhận → active, từ chối / thu hồi / ngừng → ended; phòng chụp (5b): mở phòng, nhịp sẵn sàng, arm,
 * hàng chờ ảnh, bỏ phiếu đổi kiểu, rút ảnh.
 */
class FakeTwinShotRepository(private val me: String) : TwinShotRepository {
    val lock = MutableStateFlow<TwinLoad<TwinLock?>>(TwinLoad.Loaded(null))
    val pairs = MutableStateFlow<Map<String, TwinPair>>(emptyMap())
    val incoming = MutableStateFlow<List<TwinPair>>(emptyList())
    /** Không có khoá = chưa phát gì (đang tải); giá trị null = mất quan hệ bạn bè. */
    val friendLinks = MutableStateFlow<Map<String, FriendLink?>>(emptyMap())
    val schedules = MutableStateFlow<List<TwinSchedule>>(emptyList())
    val overrides = MutableStateFlow<Map<String, List<TwinOverride>>>(emptyMap())

    val calls = mutableListOf<String>()
    var lastTerms: TwinTerms? = null
    var lastReplace: TwinReplace? = null
    var lastOverrideLocal: LocalDateTime? = null
    var lastRequestId: String? = null
    /** Lỗi trả cho lần ghi kế tiếp. */
    var failNext: Throwable? = null
    /** Ghi đè kết quả mời (mặc định: tạo cặp invited). */
    var inviteOutcome: ((String) -> InviteOutcome)? = null
    var lead = 15

    // ------------------------------------------------------------- dựng dữ liệu cho test

    fun pair(other: String, status: TwinPairStatus, inviter: String = me, generation: Long = 1): TwinPair {
        val id = twinPairId(me, other)
        return TwinPair(
            id, listOf(me, other).sorted(), inviter, status, generation, null, Instant.EPOCH, null, null, null, null
        )
    }

    fun putPair(pair: TwinPair, withLock: Boolean = true) {
        pairs.update { it + (pair.id to pair) }
        if (withLock) lock.value = TwinLoad.Loaded(TwinLock(pair.id, pair.generation))
    }

    fun schedule(
        id: String,
        pairId: String,
        terms: TwinTerms,
        proposedBy: String,
        awaiting: String,
        status: TwinScheduleStatus,
        version: Int = 1,
        startAt: Instant = TwinTime.startAt(terms)
    ) = TwinSchedule(
        id = id, pairId = pairId, generation = 1, terms = terms, startAt = startAt, version = version, proposedBy = proposedBy,
        awaiting = awaiting, acceptedVersion = if (status == TwinScheduleStatus.AGREED) version else null, status = status,
        replaces = null, fromDay = null, endDay = null, replacedBy = null, updatedBy = proposedBy
    )

    // ------------------------------------------------------------- observe

    override fun observeLock(uid: String): Flow<TwinLoad<TwinLock?>> = lock
    override fun observePair(pairId: String): Flow<TwinLoad<TwinPair>> =
        pairs.map { all -> all[pairId]?.let { TwinLoad.Loaded(it) } ?: TwinLoad.Gone }
    override fun observeIncoming(uid: String): Flow<List<TwinPair>> = incoming
    override fun observeFriendSince(pairId: String): Flow<FriendLink?> = friendLinks.flowFor(pairId)
    override fun observeSchedules(pairId: String, generation: Long): Flow<List<TwinSchedule>> =
        schedules.map { list -> list.filter { it.pairId == pairId && it.generation == generation } }
    override fun observeOverrides(pairId: String, scheduleId: String): Flow<List<TwinOverride>> =
        overrides.map { it[scheduleId].orEmpty() }
    override fun observeSessions(pairId: String, generation: Long): Flow<List<TwinSession>> =
        sessions.map { all -> all.values.filter { it.pairId == pairId && it.generation == generation } }
    override fun observeSession(pairId: String, sessionId: String): Flow<TwinLoad<TwinSession>> =
        sessions.map { all -> all[sessionId]?.let { TwinLoad.Loaded(it) } ?: TwinLoad.Gone }
    override fun observeJournal(pairId: String, generation: Long): Flow<List<TwinJournalDoc>> =
        journal.map { all -> all.values.filter { it.pairId == pairId && it.generation == generation }.sortedByDescending { it.day } }
    override suspend fun shot(pairId: String, sessionId: String, uid: String): Result<TwinShot?> {
        calls += "shot:$uid"
        return Result.success(shots[sessionId to uid])
    }

    private fun <T> StateFlow<Map<String, T>>.flowFor(key: String): Flow<T> =
        kotlinx.coroutines.flow.flow { collect { map -> if (map.containsKey(key)) emit(map.getValue(key)) } }

    // ------------------------------------------------------------- pair

    override suspend fun invite(friendId: String): Result<InviteOutcome> = write("invite:$friendId") {
        inviteOutcome?.invoke(friendId) ?: run {
            val p = pair(friendId, TwinPairStatus.INVITED)
            putPair(p)
            InviteOutcome.Sent(p.id, p.generation)
        }
    }

    override suspend fun accept(pairId: String, seenGeneration: Long): Result<Unit> = write("accept:$pairId:$seenGeneration") {
        val p = (incoming.value.firstOrNull { it.id == pairId } ?: pairs.value.getValue(pairId)).copy(status = TwinPairStatus.ACTIVE)
        incoming.update { list -> list.filterNot { it.id == pairId } }
        putPair(p)
    }

    override suspend fun decline(pairId: String, seenGeneration: Long): Result<Unit> = write("decline:$pairId:$seenGeneration") {
        val p = incoming.value.first { it.id == pairId }
        incoming.update { list -> list.filterNot { it.id == pairId } }
        pairs.update { it + (pairId to p.copy(status = TwinPairStatus.ENDED, endReason = TwinEndReason.DECLINED)) }
    }

    override suspend fun revoke(pairId: String, seenGeneration: Long): Result<Unit> =
        end("revoke:$pairId:$seenGeneration", pairId, TwinEndReason.REVOKED)

    override suspend fun stop(pairId: String, seenGeneration: Long): Result<Unit> =
        end("stop:$pairId:$seenGeneration", pairId, TwinEndReason.STOPPED)

    override suspend fun closeIfUnfriended(pairId: String): Result<Boolean> = write("close:$pairId") { true }

    override suspend fun healLock(): Result<Unit> = Result.success(Unit).also { calls += "heal" }

    private fun end(call: String, pairId: String, reason: TwinEndReason): Result<Unit> = write(call) {
        pairs.update { it + (pairId to it.getValue(pairId).copy(status = TwinPairStatus.ENDED, endedBy = me, endReason = reason)) }
        lock.value = TwinLoad.Loaded(null)
    }

    // ------------------------------------------------------------- schedules

    override suspend fun propose(pairId: String, requestId: String, terms: TwinTerms, replace: TwinReplace?): Result<Unit> =
        write("propose:$pairId") {
            lastTerms = terms
            lastReplace = replace
            lastRequestId = requestId
            val other = pairs.value.getValue(pairId).other(me)
            schedules.update { it + schedule(requestId, pairId, terms, me, other, TwinScheduleStatus.PROPOSED) }
        }

    override suspend fun repropose(pairId: String, scheduleId: String, seenVersion: Int, terms: TwinTerms): Result<Unit> =
        write("repropose:$scheduleId:$seenVersion") {
            lastTerms = terms
            val other = pairs.value.getValue(pairId).other(me)
            updateSchedule(scheduleId) {
                it.copy(terms = terms, startAt = TwinTime.startAt(terms), version = seenVersion + 1, proposedBy = me, awaiting = other)
            }
        }

    override suspend fun answer(pairId: String, scheduleId: String, seenVersion: Int, agree: Boolean): Result<Unit> =
        write("answer:$scheduleId:$seenVersion:$agree") {
            updateSchedule(scheduleId) {
                if (agree) it.copy(status = TwinScheduleStatus.AGREED, acceptedVersion = seenVersion)
                else it.copy(status = TwinScheduleStatus.DECLINED)
            }
        }

    override suspend fun cancelSchedule(pairId: String, scheduleId: String): Result<Unit> = write("cancel:$scheduleId") {
        updateSchedule(scheduleId) { it.copy(status = TwinScheduleStatus.CANCELLED) }
    }

    override suspend fun proposeOverride(pairId: String, scheduleId: String, day: LocalDate, startLocal: LocalDateTime): Result<Unit> =
        write("override:$scheduleId:$day") {
            lastOverrideLocal = startLocal
            val s = schedules.value.first { it.id == scheduleId }
            val other = pairs.value.getValue(pairId).other(me)
            putOverride(
                TwinOverride(
                    scheduleId, day, startLocal, TwinTime.startAt(startLocal, s.terms.zoneId), false, 1, me, other, null,
                    TwinOverrideStatus.PROPOSED
                )
            )
        }

    override suspend fun answerOverride(
        pairId: String, scheduleId: String, day: LocalDate, seenVersion: Int, agree: Boolean
    ): Result<Unit> = write("answerOverride:$scheduleId:$day:$seenVersion:$agree") {
        val o = overrides.value[scheduleId].orEmpty().first { it.day == day }
        putOverride(
            if (agree) o.copy(status = TwinOverrideStatus.AGREED, acceptedVersion = seenVersion)
            else o.copy(status = TwinOverrideStatus.DECLINED)
        )
    }

    override suspend fun cancelOccurrence(pairId: String, scheduleId: String, day: LocalDate): Result<Unit> =
        write("cancelOccurrence:$scheduleId:$day") {
            val other = pairs.value.getValue(pairId).other(me)
            putOverride(TwinOverride(scheduleId, day, null, null, true, 1, me, other, 1, TwinOverrideStatus.AGREED))
        }

    fun putOverride(o: TwinOverride) = overrides.update { all ->
        all + (o.scheduleId to (all[o.scheduleId].orEmpty().filterNot { it.day == o.day } + o))
    }

    private fun updateSchedule(id: String, block: (TwinSchedule) -> TwinSchedule) =
        schedules.update { list -> list.map { if (it.id == id) block(it) else it } }

    // ------------------------------------------------------------- 5b: phòng chụp (gần giống giao dịch thật)

    val sessions = MutableStateFlow<Map<String, TwinSession>>(emptyMap())
    val pending = MutableStateFlow<List<TwinPendingShot>>(emptyList())
    val shots = mutableMapOf<Pair<String, String>, TwinShot>()
    /** null = không đo được giờ (mất mạng / mạng chậm). */
    var clockEstimate: ClockEstimate? = ClockEstimate(0, 50)
    /** Giờ server giả (nhịp sẵn sàng, mốc arm). */
    var serverNow: () -> Instant = { Instant.EPOCH }
    /** Lỗi khi mở phòng nếu buổi chưa có trong [sessions]. */
    var openError: String = "Chưa tới giờ mở phòng"
    var armDenied = false
    var lastDraft: TwinShotDraft? = null

    fun putSession(s: TwinSession) = sessions.update { it + (s.id to s) }
    fun updateSession(id: String, block: (TwinSession) -> TwinSession) = sessions.update { all ->
        all[id]?.let { all + (id to block(it)) } ?: all
    }

    override suspend fun openSession(pairId: String, sessionId: String): Result<TwinSession> {
        calls += "open:$sessionId"
        return sessions.value[sessionId]?.let { Result.success(it) } ?: Result.failure(AppException(openError))
    }

    override suspend fun probeClock(): Result<ClockEstimate> {
        calls += "probe"
        return clockEstimate?.let { Result.success(it) } ?: Result.failure(AppException("Mạng chậm, chưa đo được giờ"))
    }

    override suspend fun readyBeat(pairId: String, sessionId: String): Result<Unit> = write("beat") {
        updateSession(sessionId) { it.copy(ready = it.ready + (me to serverNow())) }
    }

    override fun leave(pairId: String, sessionId: String) {
        calls += "leave"
        updateSession(sessionId) { it.copy(ready = it.ready - me) }
    }

    override suspend fun arm(pairId: String, sessionId: String): Result<Boolean> {
        calls += "arm"
        if (armDenied) return Result.failure(AppException("PERMISSION_DENIED"))
        val s = sessions.value.getValue(sessionId)
        if (s.armedAt != null) return Result.success(false)
        val now = serverNow()
        updateSession(sessionId) { it.copy(ready = it.ready + (me to now), armedAt = now, status = TwinSessionStatus.ARMED) }
        return Result.success(true)
    }

    override suspend fun queueShot(draft: TwinShotDraft): Result<String> = write("queue") {
        lastDraft = draft
        val id = "req${pending.value.size + 1}"
        pending.update {
            it + TwinPendingShot(
                id, draft.ownerUid, draft.pairId, draft.generation, draft.sessionId, draft.capturePath, draft.capturedAtDeviceMs,
                draft.clockOffsetMs, draft.utcOffsetMin, draft.message, draft.cityLabel, TwinPendingState.QUEUED, null, 0,
                Instant.ofEpochMilli(draft.capturedAtDeviceMs), Instant.ofEpochMilli(draft.capturedAtDeviceMs)
            )
        }
        id
    }

    override fun observePending(uid: String, sessionId: String): Flow<List<TwinPendingShot>> =
        pending.map { rows -> rows.filter { it.ownerUid == uid && it.sessionId == sessionId } }

    override suspend fun discardPending(uid: String, requestId: String): Result<Unit> = write("discard:$requestId") {
        pending.update { rows -> rows.filterNot { it.requestId == requestId } }
    }

    override suspend fun vote(pairId: String, sessionId: String, mode: TwinMode?): Result<Unit> = write("vote:${mode?.wire}") {
        val other = pairs.value.getValue(pairId).other(me)
        updateSession(sessionId) { s ->
            val open = s.status == TwinSessionStatus.WAITING || s.status == TwinSessionStatus.ARMED
            when {
                mode == null -> s.copy(switchVotes = s.switchVotes - me)
                open && s.switchVotes[other] == mode -> s.copy(
                    mode = mode, deadline = TwinTime.deadline(s.startAt, mode, s.durationMin, s.relayHours), switchVotes = emptyMap()
                )
                else -> s.copy(switchVotes = s.switchVotes + (me to mode))
            }
        }
    }

    override suspend fun withdraw(pairId: String, sessionId: String): Result<Unit> = write("withdraw") {
        shots.remove(sessionId to me)
        journal.update { it - sessionId }
        sent.update { rows -> rows.map { if (it.sessionId == sessionId && it.ownerUid == me) it.copy(withdrawn = true) else it } }
        updateSession(sessionId) { it.copy(withdrawn = it.withdrawn + me, status = TwinSessionStatus.WITHDRAWN) }
    }

    // ------------------------------------------------------------- 5c: nhật ký đôi, đồng ý xuất, ảnh đã gửi

    val journal = MutableStateFlow<Map<String, TwinJournalDoc>>(emptyMap())
    val sent = MutableStateFlow<List<TwinSentShot>>(emptyList())

    fun putJournal(doc: TwinJournalDoc) = journal.update { it + (doc.sessionId to doc) }

    /** Như giao dịch thật (§2.6): chỉ ghi nhánh `exportConsent.<me>.<PURPOSE>`, một mục đích mỗi lần. */
    override suspend fun setConsent(pairId: String, sessionId: String, purpose: UsagePurpose, granted: Boolean): Result<Unit> =
        write("consent:$sessionId:${purpose.name}:$granted") {
            val doc = journal.value[sessionId] ?: throw AppException("Không còn buổi này")
            val state = if (granted) ConsentState.GRANTED else ConsentState.DECLINED
            val mine = doc.consent[me].orEmpty() + (purpose to TwinConsent(state, 1, serverNow()))
            putJournal(doc.copy(consent = doc.consent + (me to mine)))
        }

    override fun observeSent(uid: String): Flow<List<TwinSentShot>> = sent.map { rows -> rows.filter { it.ownerUid == uid } }

    override suspend fun reminderLead(uid: String): Int = lead
    override suspend fun setReminderLead(uid: String, minutes: Int) {
        calls += "lead:$minutes"
        lead = minutes
    }

    private fun <T> write(call: String, block: () -> T): Result<T> {
        calls += call
        failNext?.let { failNext = null; return Result.failure(it) }
        return Result.success(block())
    }
}

/** Đồ thị bạn bè cố định cho test (không dùng dữ liệu mẫu toàn cục). */
class TestSocialRepository(initial: SocialGraph) : SocialRepository {
    override val maxFriends: Int = 500
    override val graph = MutableStateFlow(initial)
    override suspend fun refresh(): Result<Unit> = Result.success(Unit)
    override suspend fun search(query: String): Result<List<User>> = Result.success(emptyList())
    override suspend fun suggestions(): Result<List<User>> = Result.success(emptyList())
    override suspend fun getUser(userId: String): Result<User?> = Result.success(extraUsers[userId])
    override suspend fun getFriendCount(userId: String): Result<Int> = Result.success(0)
    override suspend fun sendFriendRequest(userId: String): Result<FriendStatus> = Result.success(FriendStatus.REQUEST_SENT)
    override suspend fun cancelFriendRequest(userId: String): Result<Unit> = Result.success(Unit)
    override suspend fun acceptFriendRequest(userId: String): Result<Unit> = Result.success(Unit)
    override suspend fun declineFriendRequest(userId: String): Result<Unit> = Result.success(Unit)
    override suspend fun unfriend(userId: String): Result<Unit> = Result.success(Unit)
    override suspend fun block(userId: String): Result<Unit> = Result.success(Unit)
    override suspend fun unblock(userId: String): Result<Unit> = Result.success(Unit)

    /** Người không nằm trong đồ thị (ví dụ đã huỷ bạn) nhưng vẫn tra được hồ sơ. */
    val extraUsers = mutableMapOf<String, User>()
}
