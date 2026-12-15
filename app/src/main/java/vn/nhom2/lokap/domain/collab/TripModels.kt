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

/** 15/12: lời mời không hết hạn và không thu hồi trong app; [revoked] chỉ còn ở lời mời cũ. */
data class TripInvite(val key: String, val tripId: String, val target: String, val created: Instant, val revoked: Boolean) {
    val usable get() = !revoked
}

data class TripInfo(
    val id: String, val title: String, val start: String, val end: String, val zone: String, val intake: String = id
) {
    /** Chặng "Chung" (mã = mã album): ai trong nhóm cũng tạo được để góp ảnh khi album chưa có chặng. */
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
    /** 15/12: bỏ vai trò Người xem, ai còn trong nhóm cũng góp ảnh (vai trò viewer cũ cũng vậy). */
    val canSend get() = active
}
const val DEFAULT_STAGE = "Chung"
data class TripStage(val id: String, val name: String, val day: String, val position: Int, val place: String = "")
/** Yêu cầu xin vào kiểu cũ (trước 15/12) còn chờ duyệt. Lời mời mới cho vào thẳng. */
data class Application(val uid: String, val joinId: String, val name: String)
data class TripPhoto(
    val id: String, val author: String, val authorJoin: String, val stage: String, val submittedAt: Instant,
    val url: String, val keep: Boolean = false, val takenAt: Instant? = null
)
data class OnlineTripUpload(val uid: String, val joinId: String, val intake: String) {
    fun permitted(current: String?, member: TripMember, round: String) =
        uid == current && uid == member.uid && joinId == member.joinId && member.canSend && intake == round
}

/** 15/12: người vào sau thấy cả ảnh cũ. Ảnh của người đã rời chỉ còn khi tác giả chọn giữ lại. */
fun visibleTripPhotos(me: TripMember, members: List<TripMember>, photos: List<TripPhoto>): List<TripPhoto> {
    if (!me.active) return emptyList()
    val current = members.filter { it.active }.map { it.joinId }.toSet()
    return photos.filter { it.keep || it.authorJoin in current }.distinctBy { it.id }.sortedByDescending { it.submittedAt }
}

/** [covers]: mã album → previewUrl ảnh mới nhất (15/12, ảnh bìa). Về sau danh sách, thiếu thì vẽ nền chuyển màu. */
data class TripHome(
    val albums: List<TripInfo> = emptyList(), val invites: List<TripInvite> = emptyList(),
    val notices: List<String> = emptyList(), val covers: Map<String, String> = emptyMap()
)
data class TripAlbum(
    val info: TripInfo, val me: TripMember, val members: List<TripMember>, val stages: List<TripStage>,
    val photos: List<TripPhoto>, val requests: List<Application> = emptyList(), val more: Boolean = false
)

/**
 * Ghép album từ các luồng đọc song song. null khi người xem không còn trong nhóm hoặc chưa có thông tin album.
 * [names]: tên hiển thị đã biết; chưa có thì tạm ghi "Thành viên".
 */
fun assembleTripAlbum(
    uid: String, info: TripInfo?, members: List<TripMember>, stages: List<TripStage>, photos: List<TripPhoto>,
    requests: List<Application>, names: Map<String, String>, more: Boolean
): TripAlbum? {
    val named = members.map { it.copy(name = names[it.uid] ?: "Thành viên") }
    val me = named.firstOrNull { it.uid == uid && it.active } ?: return null
    if (info == null) return null
    val active = named.filter { it.active }
    return TripAlbum(info, me, active, stages, visibleTripPhotos(me, named, photos),
        if (me.canApprove) requests.map { it.copy(name = names[it.uid] ?: it.name) } else emptyList(), more)
}

interface TripRepository {
    suspend fun home(uid: String): TripHome
    /** Ảnh bìa cho danh sách: ảnh mới nhất của thành viên còn trong nhóm. Album không đọc được thì vắng mặt. */
    suspend fun covers(uid: String, trips: List<String>): Map<String, String> = emptyMap()
    fun observe(uid: String, tripId: String, pages: StateFlow<Int>): Flow<TripAlbum?>
    suspend fun save(uid: String, trip: TripInfo, create: Boolean)
    suspend fun saveStage(uid: String, t: String, stage: TripStage, create: Boolean)
    suspend fun invite(uid: String, t: String, key: String, username: String)
    suspend fun invitation(uid: String, key: String): TripInvite
    /** Có lời mời hợp lệ thì vào thẳng làm Người góp. Đã ở trong nhóm thì không ghi gì. */
    suspend fun join(uid: String, invite: TripInvite)
    suspend fun decide(uid: String, t: String, applicant: Application, approve: Boolean)
    suspend fun change(uid: String, t: String, member: TripMember, role: String?)
    /** Tạo chặng "Chung" nếu album chưa có. */
    suspend fun ensureDefaultStage(uid: String, album: TripAlbum)
    suspend fun updatePhoto(uid: String, t: String, photo: TripPhoto, keep: Boolean?)
    suspend fun contribute(uid: String, album: TripAlbum, stage: String, path: String, media: String, taken: Instant?)
    /** Máy chủ đã nhận ảnh này chưa, dù ở chặng nào. Dùng khi lần gửi trước mất phản hồi. */
    suspend fun contributed(uid: String, album: TripAlbum, media: String): Boolean
}
