package vn.nhom2.lokap.city

import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import vn.nhom2.lokap.domain.city.ApprovedHistory
import vn.nhom2.lokap.domain.city.CityRepository
import vn.nhom2.lokap.domain.city.HistoryAuthor
import vn.nhom2.lokap.domain.city.HistoryContent
import vn.nhom2.lokap.domain.city.HistoryDraft
import vn.nhom2.lokap.domain.city.HistoryItem
import vn.nhom2.lokap.domain.city.HistoryLoad
import vn.nhom2.lokap.domain.city.HistoryReport
import vn.nhom2.lokap.domain.city.HistoryStatus
import vn.nhom2.lokap.domain.city.PlaceProfile
import vn.nhom2.lokap.domain.city.ReshootAngle
import vn.nhom2.lokap.domain.city.ReshootLoad
import vn.nhom2.lokap.domain.city.ReshootReply
import vn.nhom2.lokap.domain.city.ReshootRequest
import vn.nhom2.lokap.domain.city.ReshootStatus
import vn.nhom2.lokap.domain.model.Landmark
import vn.nhom2.lokap.domain.city.YearKind
import vn.nhom2.lokap.domain.city.YearSpan

/**
 * Giả lập Firestore + rules khu THÀNH PHỐ ở mức cần cho ViewModel: danh sách công khai chỉ có tư liệu đã duyệt,
 * tư liệu đã rút chỉ tác giả mở được, duyệt bằng phiên bản cũ bị từ chối.
 */
class FakeCityRepository(
    var me: String = "u_me",
    var reviewer: Boolean = false
) : CityRepository {

    val items = MutableStateFlow<List<HistoryItem>>(emptyList())
    val drafts = MutableStateFlow<List<HistoryDraft>>(emptyList())
    val reports = MutableStateFlow<List<HistoryReport>>(emptyList())
    val calls = mutableListOf<String>()
    var nextError: String? = null

    override fun observeApproved(landmarkId: String): Flow<ApprovedHistory> = items.map { all ->
        val approved = all.filter { it.landmarkId == landmarkId && it.status == HistoryStatus.APPROVED }
        ApprovedHistory(approved.take(ApprovedHistory.LIMIT), approved.size > ApprovedHistory.LIMIT)
    }

    override fun observeItem(landmarkId: String, historyId: String): Flow<HistoryLoad> = items.map { all ->
        val item = all.firstOrNull { it.landmarkId == landmarkId && it.id == historyId }
        when {
            item == null -> HistoryLoad.Gone
            item.author.id == me -> HistoryLoad.Loaded(item)
            reviewer && item.status != HistoryStatus.WITHDRAWN -> HistoryLoad.Loaded(item)
            item.status == HistoryStatus.APPROVED -> HistoryLoad.Loaded(item)
            else -> HistoryLoad.Gone
        }
    }

    override fun observeMine(): Flow<List<HistoryItem>> = items.map { all -> all.filter { it.author.id == me } }
    override fun observeDrafts(): Flow<List<HistoryDraft>> = drafts.map { list -> list.filter { it.ownerUid == me } }
    override fun observeQueue(): Flow<List<HistoryItem>> = items.map { all ->
        check(reviewer) { "PERMISSION_DENIED" }
        all.filter { it.status == HistoryStatus.PENDING }
    }
    override fun observeReports(): Flow<List<HistoryReport>> = reports
    override suspend fun isReviewer(): Boolean = reviewer

    override suspend fun createDraft(landmarkId: String, landmarkName: String, imageUri: String): Result<HistoryDraft> {
        calls += "createDraft:$imageUri"
        val draft = HistoryDraft("d${drafts.value.size + 1}", me, landmarkId, landmarkName, "/files/city/$me/d.jpg",
            HistoryContent(), 0L)
        drafts.value = drafts.value + draft
        return Result.success(draft)
    }

    override suspend fun draft(id: String): HistoryDraft? = drafts.value.firstOrNull { it.id == id && it.ownerUid == me }

    override suspend fun saveDraft(id: String, content: HistoryContent) {
        drafts.value = drafts.value.map { if (it.id == id) it.copy(content = content) else it }
    }

    override suspend fun deleteDraft(id: String) {
        calls += "deleteDraft:$id"
        drafts.value = drafts.value.filterNot { it.id == id }
    }

    override suspend fun submit(draftId: String): Result<String> {
        calls += "submit:$draftId"
        nextError?.let { nextError = null; return Result.failure(IllegalStateException(it)) }
        val draft = draft(draftId) ?: return Result.failure(IllegalStateException("Nháp không còn trên máy"))
        items.value = items.value + item(draftId, draft.landmarkId, me, HistoryStatus.PENDING, draft.content.years)
            .copy(content = draft.content)
        drafts.value = drafts.value.filterNot { it.id == draftId }
        return Result.success(draftId)
    }

    override suspend fun resubmit(item: HistoryItem, content: HistoryContent): Result<Unit> {
        calls += "resubmit:${item.id}:v${item.version + 1}"
        val current = items.value.first { it.id == item.id }
        if (current.status != HistoryStatus.NEEDS_INFO || current.version != item.version) return denied()
        replace(item.id) { it.copy(content = content, status = HistoryStatus.PENDING, version = it.version + 1) }
        return Result.success(Unit)
    }

    override suspend fun review(item: HistoryItem, approve: Boolean, note: String?): Result<Unit> {
        calls += "review:${item.id}:v${item.version}:${if (approve) "approve" else "needs_info"}"
        val current = items.value.first { it.id == item.id }
        // Như rules: reviewedVersion phải bằng version hiện tại, không tự duyệt
        if (!reviewer || current.author.id == me || current.status != HistoryStatus.PENDING || current.version != item.version) {
            return denied()
        }
        replace(item.id) { it.copy(status = if (approve) HistoryStatus.APPROVED else HistoryStatus.NEEDS_INFO, reviewNote = note) }
        return Result.success(Unit)
    }

    override suspend fun withdraw(item: HistoryItem, reason: String?): Result<Unit> {
        calls += "withdraw:${item.id}"
        replace(item.id) { it.copy(status = HistoryStatus.WITHDRAWN, withdrawReason = reason) }
        return Result.success(Unit)
    }

    override suspend fun report(item: HistoryItem, reason: String): Result<Unit> {
        calls += "report:${item.id}:$reason"
        if (reports.value.any { it.historyId == item.id && it.reporterId == me }) return Result.failure(IllegalStateException("Bạn đã báo tư liệu này rồi"))
        reports.value = reports.value + HistoryReport(item.landmarkId, item.id, me, reason, null)
        return Result.success(Unit)
    }

    override suspend fun dismissReport(report: HistoryReport): Result<Unit> {
        reports.value = reports.value - report
        return Result.success(Unit)
    }

    // ---------- Đợt 4b ----------
    val profiles = MutableStateFlow<Map<String, PlaceProfile>>(emptyMap())
    val createdSuccessors = mutableListOf<Pair<String, String>>()

    override fun observeProfiles(): Flow<Map<String, PlaceProfile>> = profiles
    override fun observeProfile(landmarkId: String): Flow<PlaceProfile?> = profiles.map { it[landmarkId] }

    override suspend fun saveProfile(profile: PlaceProfile, note: String?): Result<Unit> {
        if (!reviewer) return Result.failure(IllegalStateException("Chỉ người duyệt mới sửa được hồ sơ nơi"))
        profiles.value = profiles.value + (profile.landmarkId to profile)
        return Result.success(Unit)
    }

    override suspend fun createSuccessor(old: Landmark, oldProfile: PlaceProfile, newName: String): Result<String> {
        if (!reviewer) return Result.failure(IllegalStateException("Chỉ người duyệt mới tạo được hồ sơ nơi kế tiếp"))
        if (!oldProfile.status.isGone) return Result.failure(IllegalStateException("Đánh dấu nơi cũ đã đóng cửa trước"))
        val id = old.id + "_2"
        createdSuccessors += old.id to newName
        profiles.value = profiles.value + (old.id to oldProfile.copy(successorId = id)) +
            (id to PlaceProfile(id, predecessorId = old.id))
        return Result.success(id)
    }

    // ---------- Đợt 4c ----------
    /** Bạn bè hiện tại của [me] (rules: chỉ hai người còn là bạn mới đọc, gửi, trả lời). */
    val friends = MutableStateFlow<Set<String>>(emptySet())
    val reshoots = MutableStateFlow<List<ReshootRequest>>(emptyList())
    val replies = MutableStateFlow<Map<String, List<ReshootReply>>>(emptyMap())
    var now: Instant = Instant.parse("2026-12-15T03:00:00Z")
    /** Ảnh đã chuyển cho người kia: (id lời nhờ, người gửi, đường dẫn file tạm). Không có gì vào [items]. */
    val sentImages = mutableListOf<Triple<String, String, String>>()

    private fun visible(r: ReshootRequest) = (r.fromId == me || r.toId == me) && r.otherId(me) in friends.value

    override fun observeReshootInbox(): Flow<List<ReshootRequest>> =
        combine(reshoots, friends) { all, _ -> all.filter(::visible).sortedByDescending { it.createdAt } }

    override fun observeReshoot(requestId: String): Flow<ReshootLoad> = combine(reshoots, friends) { all, _ ->
        all.firstOrNull { it.id == requestId }?.takeIf(::visible)?.let { ReshootLoad.Loaded(it) } ?: ReshootLoad.Gone
    }

    override fun observeReplies(requestId: String): Flow<List<ReshootReply>> = combine(replies, reshoots, friends) { map, all, _ ->
        if (all.any { it.id == requestId && visible(it) }) map[requestId].orEmpty() else emptyList()
    }

    override suspend fun sendReshoot(item: HistoryItem, landmarkName: String, toId: String, message: String): Result<String> {
        calls += "sendReshoot:$toId"
        if (item.status != HistoryStatus.APPROVED || !item.content.allowReshoot) return Result.failure(IllegalStateException("Ảnh này không cho chụp tiếp"))
        if (toId !in friends.value) return Result.failure(IllegalStateException("Chỉ nhờ được bạn bè, với ảnh cho phép chụp tiếp"))
        val id = "r" + (reshoots.value.size + 1)
        reshoots.value = reshoots.value + ReshootRequest(id, me, toId, me.uppercase(), item.landmarkId, landmarkName,
            item.id, message.trim(), ReshootStatus.PENDING, now)
        return Result.success(id)
    }

    override suspend fun respondReshoot(request: ReshootRequest, status: ReshootStatus): Result<Unit> {
        val current = reshoots.value.firstOrNull { it.id == request.id }
        if (current == null || !visible(current) || !current.canRespond(me, now)) {
            return Result.failure(IllegalStateException("Lời nhờ đã hết hạn hoặc không còn"))
        }
        reshoots.value = reshoots.value.map { if (it.id == request.id) it.copy(status = status, respondedAt = now) else it }
        return Result.success(Unit)
    }

    override suspend fun replyReshoot(request: ReshootRequest, capturePath: String, angle: ReshootAngle, note: String): Result<Unit> {
        val current = reshoots.value.firstOrNull { it.id == request.id }
        val replied = replies.value[request.id].orEmpty().map { it.authorId }.toSet()
        if (current == null || !visible(current) || !current.canReply(me, now, replied)) {
            return Result.failure(IllegalStateException("Lời nhờ đã hết hạn hoặc hai bạn không còn là bạn"))
        }
        if (me == current.toId) {
            reshoots.value = reshoots.value.map { if (it.id == request.id) it.copy(status = ReshootStatus.ACCEPTED, respondedAt = now) else it }
        }
        sentImages += Triple(request.id, me, capturePath)
        replies.value = replies.value + (request.id to replies.value[request.id].orEmpty() +
            ReshootReply(me, "https://res.cloudinary.com/demo/image/upload/lokap/reshoot/$me/${request.id}.jpg", angle, note.trim(), now))
        return Result.success(Unit)
    }

    override suspend fun cancelReshoot(request: ReshootRequest): Result<Unit> {
        if (request.fromId != me) return Result.failure(IllegalStateException("Chỉ người nhờ mới rút được lời nhờ"))
        reshoots.value = reshoots.value.filterNot { it.id == request.id }
        return Result.success(Unit)
    }

    private fun replace(id: String, block: (HistoryItem) -> HistoryItem) {
        items.value = items.value.map { if (it.id == id) block(it) else it }
    }

    private fun denied(): Result<Unit> =
        Result.failure(IllegalStateException("Tư liệu vừa được tác giả cập nhật hoặc đã có người duyệt, mở lại để xem bản mới"))

    companion object {
        const val LANDMARK = "vm_cau_rong"

        fun item(
            id: String,
            landmarkId: String = LANDMARK,
            authorId: String = "u_an",
            status: HistoryStatus = HistoryStatus.APPROVED,
            years: YearSpan = YearSpan(YearKind.EXACT, 2000, 2000),
            angle: String = "",
            version: Int = 1,
            submittedAt: Long = 0L
        ) = HistoryItem(
            id = id,
            landmarkId = landmarkId,
            author = HistoryAuthor(authorId, authorId, authorId.uppercase(), null),
            imageUrl = "https://res.cloudinary.com/demo/image/upload/lokap/history/$authorId/$id.jpg",
            content = HistoryContent(years = years, angle = angle, source = "Album"),
            status = status,
            version = version,
            reviewNote = null,
            withdrawReason = null,
            submittedAt = Instant.ofEpochSecond(submittedAt)
        )

        fun exact(y: Int) = YearSpan(YearKind.EXACT, y, y)
        fun approx(y: Int) = YearSpan(YearKind.APPROX, y, y)
        fun range(a: Int, b: Int) = YearSpan(YearKind.RANGE, a, b)
    }
}
