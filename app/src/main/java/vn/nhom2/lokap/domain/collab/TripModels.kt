package vn.nhom2.lokap.domain.collab

import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import vn.nhom2.lokap.domain.model.ConsentState
import vn.nhom2.lokap.domain.model.UsageConsent

fun tripId() = UUID.randomUUID().toString()

object TripQr {
    private const val prefix = "lokap:trip:"
    fun create(): String = prefix + Base64.getUrlEncoder().withoutPadding()
        .encodeToString(ByteArray(32).also { SecureRandom().nextBytes(it) })

    fun digest(raw: String): String? {
        if (!raw.matches(Regex("lokap:trip:[A-Za-z0-9_-]{43}"))) return null
        return MessageDigest.getInstance("SHA-256").digest(raw.removePrefix(prefix).toByteArray())
            .joinToString("") { "%02x".format(it) }
    }
}

data class TripInvite(val key: String, val tripId: String, val target: String, val created: Instant, val revoked: Boolean,
    val ownerName: String = "", val targetName: String = "",
    /** Lời mời tạo trước 16/12 không ghi hạn, tính 24 giờ. */
    val expires: Instant = created.plusSeconds(86400)) {
    fun validAt(now: Instant) = !revoked && now < expires
}

enum class InviteTerm { DAY, WEEK, TRIP }

/** null khi chuyến đã kết thúc. Rules chỉ nhận tối đa 30 ngày theo giờ máy chủ, nên chừa 1 giờ cho đồng hồ máy lệch. */
fun TripInfo.inviteUntil(term: InviteTerm, now: Instant): Instant? {
    val until = when (term) {
        InviteTerm.DAY -> now.plusSeconds(86400)
        InviteTerm.WEEK -> now.plusSeconds(7 * 86400)
        InviteTerm.TRIP -> runCatching { LocalDate.parse(end).plusDays(1).atStartOfDay(ZoneId.of(zone)).toInstant() }.getOrNull()
    }
    return until?.takeIf { it > now }?.coerceAtMost(now.plusSeconds(30 * 86400L - 3600))
}

data class TripInfo(
    val id: String, val title: String, val start: String, val end: String, val zone: String, val intake: String = id,
    val locked: Boolean = false, val revision: Long = 1,
    /** Đã đóng vĩnh viễn. Khi đó [locked] cũng là true, nên mọi chỗ chặn góp ảnh vẫn đúng. */
    val closed: Boolean = false,
    /** Số bản bìa hiện tại, 0 là chưa chọn. Có số mà [TripAlbum.cover] null nghĩa là không được xem ảnh đó. */
    val cover: Int = 0,
    /** Người vào sau xem được ảnh gửi trước đó. Chọn lúc tạo, không đổi được. */
    val openHistory: Boolean = false
) {
    /** Mã trùng mã album nên cả nhóm chỉ có một. Ai cũng tạo được để góp ảnh khi album chưa có chặng. */
    val defaultStage get() = TripStage(id, DEFAULT_STAGE, start, 0)

    fun validate() {
        require(title.isNotBlank() && title.length <= 80 && ZoneId.of(zone).id == zone &&
            LocalDate.parse(start) <= LocalDate.parse(end)) { "Kiểm tra tên, ngày và múi giờ" }
    }
}

data class TripMember(
    val uid: String, val joinId: String, val role: String, val approved: Instant,
    val active: Boolean = true, val name: String = uid
) {
    val canApprove get() = active && role == "owner"
    val canEdit get() = canApprove || (active && role == "editor")
    /** Không còn vai trò Người xem: thành viên viewer cũ cũng góp được. */
    val canSend get() = active
}
const val DEFAULT_STAGE = "Chung"
data class TripStage(val id: String, val name: String, val day: String, val position: Int, val place: String = "")
data class Application(val uid: String, val joinId: String, val name: String, val invite: TripInvite?)
data class TripPhoto(
    val id: String, val author: String, val authorJoin: String, val stage: String, val submittedAt: Instant,
    val url: String, val keep: Boolean = false, val takenAt: Instant? = null,
    val batch: String = id, val position: Int = 0
)
data class TripGrant(val recipientJoin: String, val authorJoin: String, val mediaId: String)
data class OnlineTripUpload(val uid: String, val joinId: String, val intake: String) {
    fun permitted(current: String?, member: TripMember, round: String) =
        uid == current && uid == member.uid && joinId == member.joinId && member.canSend && intake == round
}

fun visibleTripPhotos(
    me: TripMember, photos: List<TripPhoto>, grants: Set<TripGrant>, openHistory: Boolean = false
): List<TripPhoto> =
    photos.filter { me.active && (openHistory || it.submittedAt >= me.approved ||
        TripGrant(me.joinId, it.authorJoin, it.id) in grants) }
        .distinctBy { it.id }.sortedByDescending { it.submittedAt }
        .groupBy { it.authorJoin to it.batch }.values.flatMap { batch -> batch.sortedBy { it.position } }

data class KeptPhoto(val trip: String, val photo: TripPhoto)
data class TripHome(
    val albums: List<TripInfo> = emptyList(), val invites: List<TripInvite> = emptyList(),
    val notices: List<String> = emptyList(), val kept: List<KeptPhoto> = emptyList(),
    /** Mã album → URL ảnh. Tải sau danh sách, album không có thì dùng logo Lokap. */
    val covers: Map<String, String> = emptyMap()
)
data class HistoryRequest(val authorJoin: String, val recipientJoin: String, val stageId: String) {
    val key get() = "${recipientJoin}_$stageId"
}
/** Đề nghị chuyển chủ còn chờ. Chỉ chủ album và người được đề nghị thấy. */
data class TripOffer(val to: String, val toJoin: String)
data class TripAlbum(
    val info: TripInfo, val me: TripMember, val members: List<TripMember>, val stages: List<TripStage>,
    val photos: List<TripPhoto>, val invites: List<TripInvite>, val requests: List<Application>,
    val more: Boolean = false, val history: List<HistoryRequest> = emptyList(),
    val asked: Set<HistoryRequest> = emptySet(), val shared: Set<TripGrant> = emptySet(),
    val offer: TripOffer? = null, val cover: TripCover? = null, val consent: UsageConsent? = null
)

/**
 * Lời mời còn mở để chủ thu hồi: còn hạn, chưa thu hồi và người được mời đích danh chưa ở trong nhóm.
 * Mã QR không gắn người nên giữ tới khi hết hạn. Mới nhất trước.
 */
fun TripAlbum.openInvites(now: Instant): List<TripInvite> {
    val inside = members.filter { it.active }.map { it.uid }.toSet()
    return invites.filter { it.validAt(now) && (it.target.isEmpty() || it.target !in inside) }
        .sortedByDescending { it.created }
}

/** Làm sách nhóm: chủ album và chủ biên, khi album chưa đóng. Người góp chỉ xem sách và viết câu kể. */
val TripAlbum.canMakeBook get() = me.canEdit && !info.closed

/** Thành viên vừa đổi mà ảnh chưa tải lại: bỏ ngay ảnh của người đã rời. null khi người xem đã sang lần vào khác. */
fun TripAlbum.withMembers(viewer: TripMember, all: List<TripMember>): TripAlbum? {
    if (viewer.joinId != me.joinId) return null
    val active = all.filter { it.active }
    val joins = active.map { it.joinId }.toSet()
    val shownCover = cover?.takeIf { it.photo.keep || it.photo.authorJoin in joins }
    return copy(me = viewer, members = active, photos = photos.filter { it.keep || it.authorJoin in joins },
        cover = shownCover, consent = consent?.takeIf { shownCover != null },
        shared = shared.filterTo(mutableSetOf()) { it.recipientJoin in joins },
        asked = asked.filterTo(mutableSetOf()) { it.authorJoin in joins && it.recipientJoin in joins },
        // Đổi chủ thì đề nghị cũ không còn nghĩa. Người được đề nghị rời rồi vào lại cũng vậy.
        offer = offer?.takeIf { viewer.role == me.role && it.toJoin in joins })
}

interface TripRepository {
    suspend fun home(uid: String): TripHome
    /** Bìa đã chọn, chưa chọn thì ảnh mới nhất người này được xem. */
    suspend fun covers(uid: String, albums: List<TripInfo>): Map<String, String>
    fun observe(uid: String, tripId: String, pages: StateFlow<Int>): Flow<TripAlbum?>
    suspend fun save(uid: String, trip: TripInfo, create: Boolean)
    suspend fun saveStage(uid: String, t: String, stage: TripStage, create: Boolean)
    /** Tạo chặng "Chung" nếu album chưa có. */
    suspend fun ensureDefaultStage(uid: String, info: TripInfo)
    suspend fun invite(uid: String, t: String, key: String, username: String, expires: Instant)
    suspend fun invitation(uid: String, key: String): TripInvite
    suspend fun revoke(uid: String, key: String)
    /** Lời mời còn hạn là vào thẳng làm Người góp. Đang ở trong nhóm thì không ghi gì. */
    suspend fun join(uid: String, invite: TripInvite)
    suspend fun decide(uid: String, t: String, applicant: Application, approve: Boolean)
    suspend fun change(uid: String, t: String, member: TripMember, role: String?)
    suspend fun history(uid: String, t: String, request: HistoryRequest, recipient: String, dismiss: Boolean)
    suspend fun grant(uid: String, t: String, photo: TripPhoto, recipient: TripMember, allow: Boolean)
    suspend fun updatePhoto(uid: String, t: String, photo: TripPhoto, keep: Boolean?)
    suspend fun toggle(uid: String, info: TripInfo)
    /** Đề nghị [to] làm chủ, thay đề nghị đang chờ nếu có. null là rút đề nghị. */
    suspend fun offer(uid: String, t: String, to: TripMember?)
    suspend fun answer(uid: String, t: String, accept: Boolean)
    suspend fun close(uid: String, t: String)

    /** SAVED hoặc CONFLICT. Không bao giờ ghi đè bản mới hơn [CoverDraft.base]. */
    suspend fun saveCover(uid: String, draft: CoverDraft): CoverState
    /** Lần vào → mã ảnh. Chỉ gồm phiếu trên ảnh người này được xem. */
    suspend fun votes(uid: String, album: TripAlbum): Map<String, String>
    /** null là bỏ phiếu đã bầu. */
    suspend fun vote(uid: String, album: TripAlbum, photo: TripPhoto?)
    suspend fun askPrint(uid: String, t: String, cover: TripCover)
    /** Chỉ chủ ảnh. [state] là GRANTED, DECLINED hoặc REVOKED. */
    suspend fun answerPrint(uid: String, t: String, version: Int, state: ConsentState)
}

/** Phần Chuyến đi của việc xoá tài khoản. */
interface TripAccount {
    /** Album chưa đóng mà người này còn làm chủ. */
    suspend fun owned(uid: String): List<TripInfo>
    /** Còn dữ liệu chuyến đi mà chỉ relay dọn được. */
    suspend fun joined(uid: String): Boolean
    /** Xoá nháp và tệp ảnh trên máy. Chỉ gọi sau khi máy chủ đã xoá xong tài khoản. */
    suspend fun forget(uid: String)

    object None : TripAccount {
        override suspend fun owned(uid: String) = emptyList<TripInfo>()
        override suspend fun joined(uid: String) = false
        override suspend fun forget(uid: String) = Unit
    }
}
