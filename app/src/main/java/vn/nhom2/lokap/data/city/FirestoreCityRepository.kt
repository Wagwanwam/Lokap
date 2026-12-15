package vn.nhom2.lokap.data.city

import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import java.time.Year
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.tasks.await
import java.io.File
import vn.nhom2.lokap.data.remote.CloudinaryUploader
import vn.nhom2.lokap.data.remote.toAppException
import vn.nhom2.lokap.data.remote.toAuthorMap
import vn.nhom2.lokap.data.remote.toUser
import vn.nhom2.lokap.data.repository.deleteMatching
import vn.nhom2.lokap.data.repository.retryListen
import vn.nhom2.lokap.data.repository.watch
import vn.nhom2.lokap.domain.city.ApprovedHistory
import vn.nhom2.lokap.domain.city.CityRepository
import vn.nhom2.lokap.domain.city.Edition
import vn.nhom2.lokap.domain.city.HistoryAuthor
import vn.nhom2.lokap.domain.city.HistoryContent
import vn.nhom2.lokap.domain.city.HistoryDraft
import vn.nhom2.lokap.domain.city.HistoryItem
import vn.nhom2.lokap.domain.city.HistoryLoad
import vn.nhom2.lokap.domain.city.HistoryReport
import vn.nhom2.lokap.domain.city.HistoryStatus
import vn.nhom2.lokap.domain.city.YearKind
import vn.nhom2.lokap.domain.city.Reshoot
import vn.nhom2.lokap.domain.city.ReshootAngle
import vn.nhom2.lokap.domain.city.ReshootLoad
import vn.nhom2.lokap.domain.city.ReshootReply
import vn.nhom2.lokap.domain.city.ReshootRequest
import vn.nhom2.lokap.domain.city.ReshootStatus
import vn.nhom2.lokap.domain.model.FriendStatus
import vn.nhom2.lokap.domain.city.YearSpan
import vn.nhom2.lokap.domain.repository.AppException
import vn.nhom2.lokap.domain.repository.SocialRepository
import com.google.firebase.firestore.WriteBatch
import vn.nhom2.lokap.domain.city.GhostSearch
import vn.nhom2.lokap.domain.city.PlaceName
import vn.nhom2.lokap.domain.city.PlaceProfile
import vn.nhom2.lokap.domain.city.PlaceStatus
import vn.nhom2.lokap.domain.model.Landmark
import vn.nhom2.lokap.domain.model.Place
import vn.nhom2.lokap.domain.repository.LandmarkDraft
import vn.nhom2.lokap.domain.repository.LandmarkRepository
import vn.nhom2.lokap.domain.repository.ResolvedRegion

/**
 * Tư liệu địa danh trên Firestore (`landmarks/{id}/history`). Truy vấn khớp rules khu THÀNH PHỐ:
 * danh sách công khai luôn lọc `status == approved`, hàng chờ dùng truy vấn nhóm `status == pending`
 * (chỉ người duyệt), "Tư liệu của tôi" dùng truy vấn nhóm theo `authorId`.
 */
@Singleton
class FirestoreCityRepository @Inject constructor(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth,
    private val social: SocialRepository,
    private val drafts: CityDraftDao,
    private val images: CityImageStore,
    private val cloud: CloudinaryUploader,
    private val landmarks: LandmarkRepository
) : CityRepository {

    private val reviewerCache = ConcurrentHashMap<String, Boolean>()

    private fun uidOrNull(): String? = auth.currentUser?.uid
    private fun uid(): String = uidOrNull() ?: throw AppException("Hãy đăng nhập lại", AppException.Reason.NOT_SIGNED_IN)
    private fun historyRef(landmarkId: String, id: String) =
        db.collection(LANDMARKS).document(landmarkId).collection(HISTORY).document(id)

    override fun observeApproved(landmarkId: String): Flow<ApprovedHistory> {
        val query = db.collection(LANDMARKS).document(landmarkId).collection(HISTORY)
            .whereEqualTo(STATUS, HistoryStatus.APPROVED.wire)
            .limit(ApprovedHistory.LIMIT + 1L)
        return query.watch().map { docs -> docs.mapNotNull { it.toHistory() } }
            .combine(social.graph) { items, graph ->
                // Rules không lọc được chặn trong truy vấn danh sách: app lọc lại
                ApprovedHistory(
                    items = items.take(ApprovedHistory.LIMIT).filterNot { it.author.id in graph.excludedUserIds },
                    truncated = items.size > ApprovedHistory.LIMIT
                )
            }
            .retryListen(ApprovedHistory.Empty)
    }

    override fun observeItem(landmarkId: String, historyId: String): Flow<HistoryLoad> =
        historyRef(landmarkId, historyId).watch()
            .map { snap -> snap.toHistory()?.let { HistoryLoad.Loaded(it) } ?: HistoryLoad.Gone }
            .map { load ->
                // Tư liệu đã rút chỉ tác giả còn mở được (để xem lý do); rules đã chặn người khác
                if (load is HistoryLoad.Loaded && load.item.status == HistoryStatus.WITHDRAWN &&
                    load.item.author.id != uidOrNull()) HistoryLoad.Gone else load
            }
            .onStart { emit(HistoryLoad.Loading) }
            .catch { error ->
                if (error is FirebaseFirestoreException && error.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                    emit(HistoryLoad.Gone)
                } else throw error
            }

    override fun observeMine(): Flow<List<HistoryItem>> {
        val uid = uidOrNull() ?: return flowOf(emptyList())
        return db.collectionGroup(HISTORY).whereEqualTo(AUTHOR_ID, uid).limit(MINE_LIMIT)
            .watch().map { docs -> docs.mapNotNull { it.toHistory() }.sortedByDescending { it.submittedAt } }
            .retryListen(emptyList())
    }

    override fun observeDrafts(): Flow<List<HistoryDraft>> {
        val uid = uidOrNull() ?: return flowOf(emptyList())
        return drafts.observe(uid).map { list -> list.map { it.toDraft() } }
    }

    override fun observeQueue(): Flow<List<HistoryItem>> =
        db.collectionGroup(HISTORY).whereEqualTo(STATUS, HistoryStatus.PENDING.wire)
            .orderBy(SUBMITTED_AT, Query.Direction.ASCENDING).limit(QUEUE_LIMIT)
            .watch().map { docs -> docs.mapNotNull { it.toHistory() } }

    override fun observeReports(): Flow<List<HistoryReport>> =
        db.collectionGroup(REPORTS).limit(QUEUE_LIMIT).watch()
            .map { docs -> docs.mapNotNull { it.toReport() }.sortedBy { it.createdAt } }

    override suspend fun isReviewer(): Boolean {
        val uid = uidOrNull() ?: return false
        reviewerCache[uid]?.let { return it }
        val value = runCatching { db.collection(REVIEWERS).document(uid).get(Source.SERVER).await().exists() }
            .getOrElse { if (it is CancellationException) throw it else return false }
        reviewerCache[uid] = value
        return value
    }

    override suspend fun createDraft(landmarkId: String, landmarkName: String, imageUri: String): Result<HistoryDraft> =
        attempt("Không đọc được ảnh này") {
            val uid = uid()
            val id = newId()
            val file = images.importDraft(uid, id, imageUri)
            val draft = HistoryDraft(id, uid, landmarkId, landmarkName, file.absolutePath, HistoryContent(),
                System.currentTimeMillis())
            drafts.upsert(draft.toEntity())
            draft
        }

    override suspend fun draft(id: String): HistoryDraft? = uidOrNull()?.let { drafts.get(id, it)?.toDraft() }

    override suspend fun saveDraft(id: String, content: HistoryContent) {
        val uid = uidOrNull() ?: return
        val current = drafts.get(id, uid) ?: return
        drafts.upsert(current.toDraft().copy(content = content, updatedAt = System.currentTimeMillis()).toEntity())
    }

    override suspend fun deleteDraft(id: String) {
        val uid = uidOrNull() ?: return
        drafts.get(id, uid)?.let { images.delete(it.imagePath) }
        drafts.delete(id, uid)
    }

    override suspend fun submit(draftId: String): Result<String> = attempt("Chưa gửi được tư liệu, thử lại sau") {
        val uid = uid()
        val draft = drafts.get(draftId, uid)?.toDraft() ?: throw AppException("Nháp không còn trên máy")
        draft.content.problem(Year.now().value)?.let { throw AppException(it) }
        val file = File(draft.imagePath)
        if (!file.exists()) throw AppException("Ảnh của nháp không còn trên máy, hãy chọn lại ảnh")
        val quotaRef = db.collection(QUOTA).document(uid)
        val quota = quotaRef.get(Source.SERVER).await()
        val now = Timestamp.now()
        if (quota.liveWindow(now) && (quota.getLong(COUNT) ?: 0) >= DAILY_LIMIT) {
            throw AppException("Hôm nay bạn đã gửi đủ $DAILY_LIMIT tư liệu, mai gửi tiếp nhé")
        }
        val author = db.collection(USERS).document(uid).get(Source.SERVER).await().toUser()?.toAuthorMap()
            ?: throw AppException("Chưa tải được hồ sơ của bạn")
        // id tư liệu = id nháp: gửi lại sau lỗi mạng dùng lại đúng ảnh đã tải (Cloudinary không ghi đè)
        val id = draft.id
        val uploaded = cloud.uploadHistoryImage(file, uid, id)
        val expected = "lokap/history/$uid/$id"
        if (uploaded.publicId != expected || !uploaded.url.endsWith("/$expected.jpg")) {
            throw AppException("Ảnh tải lên không đúng thư mục, thử lại sau")
        }
        val ref = historyRef(draft.landmarkId, id)
        db.runTransaction { tx ->
            check(auth.currentUser?.uid == uid) { "Phiên đăng nhập đã thay đổi" }
            // Lần trước đã ghi xong nhưng mất phản hồi: không ghi lại, không tính hạn mức lần nữa
            val exists = tx.get(ref).exists()
            val q = tx.get(quotaRef)
            if (!exists) {
                val live = q.liveWindow(Timestamp.now())
                tx.set(ref, newHistory(draft, uid, author, uploaded.url, expected))
                tx.set(quotaRef, mapOf(
                    "windowStart" to if (live) q.getTimestamp("windowStart") else FieldValue.serverTimestamp(),
                    COUNT to if (live) (q.getLong(COUNT) ?: 0) + 1 else 1L,
                    "lastLandmarkId" to draft.landmarkId,
                    "lastHistoryId" to id,
                    UPDATED_AT to FieldValue.serverTimestamp()
                ))
            }
            null
        }.await()
        drafts.delete(draft.id, uid)
        images.delete(draft.imagePath)
        id
    }

    override suspend fun resubmit(item: HistoryItem, content: HistoryContent): Result<Unit> =
        attempt("Chưa gửi lại được, thử lại sau") {
            content.problem(Year.now().value)?.let { throw AppException(it) }
            historyRef(item.landmarkId, item.id).update(
                contentFields(content) + mapOf(
                    STATUS to HistoryStatus.PENDING.wire,
                    VERSION to item.version + 1L,
                    SUBMITTED_AT to FieldValue.serverTimestamp(),
                    UPDATED_AT to FieldValue.serverTimestamp()
                )
            ).await()
        }

    override suspend fun review(item: HistoryItem, approve: Boolean, note: String?): Result<Unit> =
        attempt("Tư liệu vừa được tác giả cập nhật hoặc đã có người duyệt, mở lại để xem bản mới") {
            val uid = uid()
            val text = note?.trim()?.takeIf { it.isNotEmpty() }
            if (!approve && text == null) throw AppException("Ghi rõ cần bổ sung gì")
            historyRef(item.landmarkId, item.id).update(mapOf(
                STATUS to if (approve) HistoryStatus.APPROVED.wire else HistoryStatus.NEEDS_INFO.wire,
                "reviewedVersion" to item.version.toLong(),
                "reviewNote" to text,
                "reviewedBy" to uid,
                "reviewedAt" to FieldValue.serverTimestamp(),
                UPDATED_AT to FieldValue.serverTimestamp()
            )).await()
        }

    override suspend fun withdraw(item: HistoryItem, reason: String?): Result<Unit> = attempt("Chưa rút được, thử lại sau") {
        val uid = uid()
        val text = reason?.trim()?.takeIf { it.isNotEmpty() }
        if (item.author.id != uid && text == null) throw AppException("Ghi lý do ẩn tư liệu")
        historyRef(item.landmarkId, item.id).update(mapOf(
            STATUS to HistoryStatus.WITHDRAWN.wire,
            "withdrawnBy" to uid,
            "withdrawReason" to text,
            UPDATED_AT to FieldValue.serverTimestamp()
        )).await()
    }

    override suspend fun report(item: HistoryItem, reason: String): Result<Unit> = attempt("Bạn đã báo tư liệu này rồi") {
        val uid = uid()
        val text = reason.trim()
        if (text.isEmpty()) throw AppException("Ghi lý do báo sai")
        historyRef(item.landmarkId, item.id).collection(REPORTS).document(uid).set(mapOf(
            "landmarkId" to item.landmarkId,
            "historyId" to item.id,
            // Rules bắt đúng người gửi; xoá tài khoản tìm lại phiếu của mình bằng trường này
            "reporterId" to uid,
            "reason" to text.take(HistoryContent.NOTE_MAX),
            "createdAt" to FieldValue.serverTimestamp()
        )).await()
    }

    override suspend fun dismissReport(report: HistoryReport): Result<Unit> = attempt("Chưa xoá được phiếu") {
        historyRef(report.landmarkId, report.historyId).collection(REPORTS).document(report.reporterId).delete().await()
    }

    // ---------- Đợt 4b · hồ sơ nơi ----------

    override fun observeProfiles(): Flow<Map<String, PlaceProfile>> =
        db.collection(PROFILES).limit(PROFILE_LIMIT).watch()
            .map { docs -> docs.mapNotNull { it.toProfile() }.associateBy { it.landmarkId } }
            .retryListen(emptyMap())

    override fun observeProfile(landmarkId: String): Flow<PlaceProfile?> =
        db.collection(PROFILES).document(landmarkId).watch()
            .map { it.toProfile() }
            .catch { error -> if (error is CancellationException) throw error else emit(null) }

    override suspend fun saveProfile(profile: PlaceProfile, note: String?): Result<Unit> =
        attempt("Chỉ người duyệt mới sửa được hồ sơ nơi") {
            val uid = uid()
            val batch = db.batch()
            writeProfile(batch, uid, profile, note)
            batch.commit().await()
        }

    override suspend fun createSuccessor(old: Landmark, oldProfile: PlaceProfile, newName: String): Result<String> =
        attempt("Chỉ người duyệt mới tạo được hồ sơ nơi kế tiếp") {
            val uid = uid()
            if (!oldProfile.status.isGone) throw AppException("Đánh dấu nơi cũ đã đóng cửa trước")
            val name = newName.trim()
            val snap = db.collection(LANDMARKS).document(old.id).get(Source.SERVER).await()
            val ref = snap.getString("vietmapRef")?.takeIf { it.isNotBlank() } ?: "${old.name}@${old.lat},${old.lng}"
            val created = landmarks.createLandmark(
                LandmarkDraft(
                    place = Place(id = "$ref#2", name = name, address = old.address, lat = old.lat, lng = old.lng),
                    name = name,
                    description = null,
                    region = ResolvedRegion(old.provinceCode, old.provinceName, old.wardCode, old.wardName)
                )
            ).getOrThrow()
            if (created.id == old.id) throw AppException("Tên nơi mới trùng tên nơi cũ")
            val batch = db.batch()
            writeProfile(batch, uid, oldProfile.copy(successorId = created.id), "Nơi kế tiếp: $name")
            writeProfile(batch, uid, PlaceProfile(landmarkId = created.id, predecessorId = old.id,
                source = oldProfile.source, radiusM = oldProfile.radiusM), "Kế tiếp ${old.name}")
            batch.commit().await()
            created.id
        }

    private fun writeProfile(batch: WriteBatch, uid: String, profile: PlaceProfile, note: String?) {
        val changeId = newId()
        val ref = db.collection(PROFILES).document(profile.landmarkId)
        val open = profile.status == PlaceStatus.OPEN
        batch.set(ref, mapOf(
            "names" to profile.names.take(PlaceProfile.MAX_NAMES).map {
                mapOf("name" to it.name.trim(), "searchName" to GhostSearch.normalize(it.name),
                    "fromYear" to it.fromYear?.toLong(), "toYear" to it.toYear?.toLong())
            },
            STATUS to profile.status.wire,
            "closedFrom" to profile.closedFrom?.takeIf { !open }?.toLong(),
            "closedTo" to profile.closedTo?.takeIf { !open && profile.closedFrom != null }?.toLong(),
            "successorId" to profile.successorId,
            "predecessorId" to profile.predecessorId,
            "source" to profile.source.trim().take(200),
            "radiusM" to profile.radiusM.coerceIn(PlaceProfile.MIN_RADIUS_M, PlaceProfile.MAX_RADIUS_M).toLong(),
            "lastChangeId" to changeId,
            "updatedBy" to uid,
            UPDATED_AT to FieldValue.serverTimestamp()
        ))
        batch.set(ref.collection("changes").document(changeId), mapOf(
            "by" to uid,
            "at" to FieldValue.serverTimestamp(),
            STATUS to profile.status.wire,
            "note" to note?.trim()?.take(300)?.takeIf { it.isNotEmpty() }
        ))
    }

    // ---------- Đợt 4c · chụp tiếp góc này ----------

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeReshootInbox(): Flow<List<ReshootRequest>> {
        val uid = uidOrNull() ?: return flowOf(emptyList())
        // Rules chỉ cho liệt kê theo cặp bạn đang còn (pairId in [...], tối đa 10 cặp mỗi truy vấn)
        return social.graph
            .map { graph ->
                graph.statuses.filter { (id, status) -> status == FriendStatus.FRIENDS && id !in graph.excludedUserIds }
                    .keys.map { Reshoot.pairId(uid, it) }.sorted()
            }
            .distinctUntilChanged()
            .flatMapLatest { pairs ->
                if (pairs.isEmpty()) flowOf(emptyList())
                else combine(pairs.chunked(Reshoot.PAIRS_PER_QUERY).map { chunk ->
                    db.collection(RESHOOTS).whereIn(PAIR_ID, chunk).limit(RESHOOT_LIMIT).watch()
                        .map { docs -> docs.mapNotNull { it.toReshoot() } }
                        .retryListen(emptyList())
                }) { lists -> lists.flatMap { it }.sortedByDescending { it.createdAt } }
            }
    }

    override fun observeReshoot(requestId: String): Flow<ReshootLoad> =
        db.collection(RESHOOTS).document(requestId).watch()
            .map { snap -> snap.toReshoot()?.let { ReshootLoad.Loaded(it) } ?: ReshootLoad.Gone }
            .onStart { emit(ReshootLoad.Loading) }
            .catch { error ->
                if (error is FirebaseFirestoreException && error.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                    emit(ReshootLoad.Gone)
                } else throw error
            }

    override fun observeReplies(requestId: String): Flow<List<ReshootReply>> =
        db.collection(RESHOOTS).document(requestId).collection(REPLIES).watch()
            .map { docs -> docs.mapNotNull { it.toReply() }.sortedBy { it.createdAt } }
            .catch { error -> if (error is CancellationException) throw error else emit(emptyList()) }

    override suspend fun sendReshoot(item: HistoryItem, landmarkName: String, toId: String, message: String): Result<String> =
        attempt("Chỉ nhờ được bạn bè, với ảnh cho phép chụp tiếp") {
            val uid = uid()
            if (item.status != HistoryStatus.APPROVED || !item.content.allowReshoot) throw AppException("Ảnh này không cho chụp tiếp")
            if (toId == uid) throw AppException("Hãy chọn một người bạn")
            val text = message.trim()
            if (text.length > Reshoot.MESSAGE_MAX) throw AppException("Lời nhờ tối đa ${Reshoot.MESSAGE_MAX} ký tự")
            val me = db.collection(USERS).document(uid).get(Source.SERVER).await().toUser()
                ?: throw AppException("Chưa tải được hồ sơ của bạn")
            val id = newId()
            db.collection(RESHOOTS).document(id).set(mapOf(
                "fromId" to uid,
                "toId" to toId,
                PAIR_ID to Reshoot.pairId(uid, toId),
                "fromName" to me.displayName,
                "landmarkId" to item.landmarkId,
                "landmarkName" to landmarkName.trim().take(60),
                "historyId" to item.id,
                "message" to text,
                STATUS to ReshootStatus.PENDING.wire,
                "createdAt" to FieldValue.serverTimestamp(),
                "respondedAt" to null
            )).await()
            id
        }

    override suspend fun respondReshoot(request: ReshootRequest, status: ReshootStatus): Result<Unit> =
        attempt("Lời nhờ đã hết hạn hoặc không còn") {
            db.collection(RESHOOTS).document(request.id)
                .update(mapOf(STATUS to status.wire, "respondedAt" to FieldValue.serverTimestamp())).await()
        }

    override suspend fun replyReshoot(request: ReshootRequest, capturePath: String, angle: ReshootAngle, note: String): Result<Unit> =
        attempt("Lời nhờ đã hết hạn hoặc hai bạn không còn là bạn") {
            val uid = uid()
            if (uid != request.toId && uid != request.fromId) throw AppException("Lời nhờ này không dành cho bạn")
            // Gửi lại sau lỗi mạng: file tạm đã được vẽ lại vào thư mục tư liệu thì dùng tiếp
            val name = "reshoot-${request.id}"
            val file = if (File(capturePath).exists()) images.importCapture(uid, name, capturePath)
                else File(images.dir(uid), "$name.jpg").takeIf { it.exists() }
                    ?: throw AppException("Ảnh vừa chụp không còn, hãy chụp lại")
            val uploaded = cloud.uploadReshootImage(file, uid, request.id)
            val expected = "lokap/reshoot/$uid/${request.id}"
            if (uploaded.publicId != expected || !uploaded.url.endsWith("/$expected.jpg")) {
                throw AppException("Ảnh tải lên không đúng thư mục, thử lại sau")
            }
            val ref = db.collection(RESHOOTS).document(request.id)
            val current = ref.get(Source.SERVER).await().toReshoot() ?: throw AppException("Lời nhờ không còn")
            val batch = db.batch()
            if (uid == current.toId && current.status != ReshootStatus.ACCEPTED) {
                batch.update(ref, mapOf(STATUS to ReshootStatus.ACCEPTED.wire, "respondedAt" to FieldValue.serverTimestamp()))
            }
            batch.set(ref.collection(REPLIES).document(uid), mapOf(
                "authorId" to uid,
                "imageUrl" to uploaded.url,
                "imagePublicId" to expected,
                "angle" to angle.wire,
                "note" to note.trim().take(Reshoot.NOTE_MAX),
                "createdAt" to FieldValue.serverTimestamp()
            ))
            batch.commit().await()
            images.delete(file.absolutePath)
        }

    override suspend fun cancelReshoot(request: ReshootRequest): Result<Unit> =
        attempt("Chỉ người nhờ mới rút được lời nhờ") {
            db.collection(RESHOOTS).document(request.id).delete().await()
        }

    private suspend fun <T> attempt(denied: String, block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: FirebaseFirestoreException) {
        Result.failure(
            if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) AppException(denied, cause = e)
            else e.toAppException()
        )
    } catch (e: Exception) {
        Result.failure(e.toAppException())
    }

    private fun DocumentSnapshot.liveWindow(now: Timestamp): Boolean {
        val start = getTimestamp("windowStart") ?: return false
        return start.seconds > now.seconds - DAY_SECONDS
    }

    companion object {
        const val DAILY_LIMIT = 10
        private const val DAY_SECONDS = 24 * 60 * 60L
        private const val MINE_LIMIT = 200L
        private const val QUEUE_LIMIT = 100L
        private const val LANDMARKS = "landmarks"
        private const val HISTORY = "history"
        private const val REPORTS = "historyReports"
        private const val REVIEWERS = "reviewers"
        private const val QUOTA = "cityQuota"
        private const val PROFILES = "placeProfiles"
        private const val RESHOOTS = "reshootRequests"
        private const val REPLIES = "replies"
        private const val PAIR_ID = "pairId"
        private const val RESHOOT_LIMIT = 50L
        private const val PROFILE_LIMIT = 500L
        private const val USERS = "users"
        private const val STATUS = "status"
        private const val AUTHOR_ID = "authorId"
        private const val VERSION = "version"
        private const val COUNT = "count"
        private const val SUBMITTED_AT = "submittedAt"
        private const val UPDATED_AT = "updatedAt"

        private const val RESHOOT_BATCH = 200

        /**
         * Xoá tài khoản khi relay không trả lời: phần dữ liệu Thành phố rules cho chính chủ xoá.
         * Gọi TRƯỚC khi xoá quan hệ bạn: lời nhờ "Chụp tiếp" chỉ liệt kê được theo cặp bạn còn (pairId in […]).
         * Ảnh trả lời của bạn dưới lời nhờ của mình, phiếu người khác báo về tư liệu của mình và ảnh Cloudinary
         * chỉ relay xoá được; mất lời nhờ / tư liệu cha thì không còn ai mở được chúng.
         */
        internal suspend fun deleteAccountData(db: FirebaseFirestore, uid: String, friendIds: Collection<String>) {
            friendIds.filter { it != uid }.map { Reshoot.pairId(uid, it) }.distinct().sorted()
                .chunked(Reshoot.PAIRS_PER_QUERY).forEach { pairs ->
                    val requests = db.collection(RESHOOTS).whereIn(PAIR_ID, pairs).get(Source.SERVER).await().documents
                    requests.chunked(RESHOOT_BATCH).forEach { page ->
                        db.batch().apply {
                            page.forEach { request ->
                                delete(request.reference.collection(REPLIES).document(uid))
                                if (request.getString("fromId") == uid) delete(request.reference)
                            }
                        }.commit().await()
                    }
                }
            db.deleteMatching(db.collectionGroup(REPORTS).whereEqualTo("reporterId", uid))
            db.deleteMatching(db.collectionGroup(HISTORY).whereEqualTo(AUTHOR_ID, uid))
        }

        /** UUID bỏ gạch, chữ thường: khớp `^[0-9a-f]{32}$` trong rules và relay. */
        fun newId(): String = UUID.randomUUID().toString().replace("-", "")

        internal fun contentFields(c: HistoryContent): Map<String, Any?> {
            val years = c.years.normalized()
            return mapOf(
                "yearKind" to years.kind.wire,
                "yearFrom" to years.from?.toLong(),
                "yearTo" to years.to?.toLong(),
                "angle" to c.angle.trim(),
                "story" to c.story.trim(),
                "originalAuthor" to c.originalAuthor.trim().takeIf { it.isNotEmpty() },
                "source" to c.source.trim(),
                "edition" to c.edition.wire,
                "allowReshoot" to c.allowReshoot,
                "placeNote" to c.placeNote.trim().takeIf { it.isNotEmpty() }
            )
        }

        /** Đủ mọi khoá rules yêu cầu (hasAll), kể cả các trường null; không có trường vị trí nào. */
        internal fun newHistory(
            draft: HistoryDraft, uid: String, author: Map<String, Any?>, imageUrl: String, publicId: String
        ): Map<String, Any?> = contentFields(draft.content) + mapOf(
            "landmarkId" to draft.landmarkId,
            AUTHOR_ID to uid,
            "author" to author,
            "imageUrl" to imageUrl,
            "imagePublicId" to publicId,
            STATUS to HistoryStatus.PENDING.wire,
            VERSION to 1L,
            "reviewedVersion" to null,
            "reviewNote" to null,
            "reviewedBy" to null,
            "reviewedAt" to null,
            "withdrawnBy" to null,
            "withdrawReason" to null,
            SUBMITTED_AT to FieldValue.serverTimestamp(),
            UPDATED_AT to FieldValue.serverTimestamp()
        )

        internal fun DocumentSnapshot.toHistory(): HistoryItem? {
            if (!exists()) return null
            val landmarkId = getString("landmarkId") ?: reference.parent.parent?.id ?: return null
            @Suppress("UNCHECKED_CAST")
            val author = get("author") as? Map<String, Any?> ?: emptyMap()
            val authorId = getString(AUTHOR_ID) ?: return null
            return HistoryItem(
                id = id,
                landmarkId = landmarkId,
                author = HistoryAuthor(authorId, author["username"] as? String ?: "",
                    author["displayName"] as? String ?: "", author["avatarUrl"] as? String),
                imageUrl = getString("imageUrl") ?: return null,
                content = HistoryContent(
                    years = YearSpan(YearKind.of(getString("yearKind")), getLong("yearFrom")?.toInt(), getLong("yearTo")?.toInt()),
                    angle = getString("angle").orEmpty(),
                    story = getString("story").orEmpty(),
                    originalAuthor = getString("originalAuthor").orEmpty(),
                    source = getString("source").orEmpty(),
                    edition = Edition.of(getString("edition")),
                    allowReshoot = getBoolean("allowReshoot") ?: false,
                    placeNote = getString("placeNote").orEmpty()
                ),
                status = HistoryStatus.of(getString(STATUS)),
                version = getLong(VERSION)?.toInt() ?: 1,
                reviewNote = getString("reviewNote"),
                withdrawReason = getString("withdrawReason"),
                submittedAt = getTimestamp(SUBMITTED_AT)?.toInstant()
            )
        }

        internal fun DocumentSnapshot.toProfile(): PlaceProfile? {
            if (!exists()) return null
            @Suppress("UNCHECKED_CAST")
            val names = (get("names") as? List<Map<String, Any?>>).orEmpty().mapNotNull { m ->
                val name = (m["name"] as? String)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                PlaceName(name, (m["fromYear"] as? Number)?.toInt(), (m["toYear"] as? Number)?.toInt())
            }
            return PlaceProfile(
                landmarkId = id,
                names = names,
                status = PlaceStatus.of(getString(STATUS)),
                closedFrom = getLong("closedFrom")?.toInt(),
                closedTo = getLong("closedTo")?.toInt(),
                successorId = getString("successorId"),
                predecessorId = getString("predecessorId"),
                source = getString("source").orEmpty(),
                radiusM = getLong("radiusM")?.toInt() ?: PlaceProfile.DEFAULT_RADIUS_M
            )
        }

        private fun DocumentSnapshot.instant(field: String) =
            getTimestamp(field, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.toInstant()

        internal fun DocumentSnapshot.toReshoot(): ReshootRequest? {
            if (!exists()) return null
            return ReshootRequest(
                id = id,
                fromId = getString("fromId") ?: return null,
                toId = getString("toId") ?: return null,
                fromName = getString("fromName").orEmpty(),
                landmarkId = getString("landmarkId") ?: return null,
                landmarkName = getString("landmarkName").orEmpty(),
                historyId = getString("historyId") ?: return null,
                message = getString("message").orEmpty(),
                status = ReshootStatus.of(getString(STATUS)),
                createdAt = instant("createdAt"),
                respondedAt = instant("respondedAt")
            )
        }

        private fun DocumentSnapshot.toReply(): ReshootReply? {
            if (!exists()) return null
            return ReshootReply(
                authorId = getString("authorId") ?: return null,
                imageUrl = getString("imageUrl") ?: return null,
                angle = ReshootAngle.of(getString("angle")),
                note = getString("note").orEmpty(),
                createdAt = instant("createdAt")
            )
        }

        private fun DocumentSnapshot.toReport(): HistoryReport? {
            val landmarkId = getString("landmarkId") ?: return null
            val historyId = getString("historyId") ?: return null
            return HistoryReport(landmarkId, historyId, id, getString("reason").orEmpty(),
                getTimestamp("createdAt")?.toInstant())
        }
    }
}
