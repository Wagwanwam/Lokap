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

data class TripInvite(val key: String, val tripId: String, val target: String, val created: Instant, val revoked: Boolean,
    val ownerName: String = "", val targetName: String = "") {
    fun validAt(now: Instant) = !revoked && now < created.plusSeconds(86400)
}

data class TripInfo(
    val id: String, val title: String, val start: String, val end: String, val zone: String, val intake: String = id,
    val locked: Boolean = false, val revision: Long = 1
) {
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
    val canSend get() = canEdit || (active && role == "contributor")
}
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

fun visibleTripPhotos(me: TripMember, photos: List<TripPhoto>, grants: Set<TripGrant>): List<TripPhoto> =
    photos.filter { me.active && (it.submittedAt >= me.approved ||
        TripGrant(me.joinId, it.authorJoin, it.id) in grants) }
        .distinctBy { it.id }.sortedByDescending { it.submittedAt }
        .groupBy { it.authorJoin to it.batch }.values.flatMap { batch -> batch.sortedBy { it.position } }

data class KeptPhoto(val trip: String, val photo: TripPhoto)
data class TripHome(
    val albums: List<TripInfo> = emptyList(), val invites: List<TripInvite> = emptyList(),
    val notices: List<String> = emptyList(), val kept: List<KeptPhoto> = emptyList()
)
data class HistoryRequest(val authorJoin: String, val recipientJoin: String, val stageId: String) {
    val key get() = "${recipientJoin}_$stageId"
}
data class TripAlbum(
    val info: TripInfo, val me: TripMember, val members: List<TripMember>, val stages: List<TripStage>,
    val photos: List<TripPhoto>, val invites: List<TripInvite>, val requests: List<Application>,
    val more: Boolean = false, val history: List<HistoryRequest> = emptyList(),
    val asked: Set<HistoryRequest> = emptySet(), val shared: Set<TripGrant> = emptySet()
)

/** Thành viên vừa đổi mà ảnh chưa tải lại: bỏ ngay ảnh của người đã rời. null khi người xem đã sang lần vào khác. */
fun TripAlbum.withMembers(viewer: TripMember, all: List<TripMember>): TripAlbum? {
    if (viewer.joinId != me.joinId) return null
    val active = all.filter { it.active }
    val joins = active.map { it.joinId }.toSet()
    return copy(me = viewer, members = active, photos = photos.filter { it.keep || it.authorJoin in joins },
        shared = shared.filterTo(mutableSetOf()) { it.recipientJoin in joins },
        asked = asked.filterTo(mutableSetOf()) { it.authorJoin in joins && it.recipientJoin in joins })
}

interface TripRepository {
    suspend fun home(uid: String): TripHome
    fun observe(uid: String, tripId: String, pages: StateFlow<Int>): Flow<TripAlbum?>
    suspend fun save(uid: String, trip: TripInfo, create: Boolean)
    suspend fun saveStage(uid: String, t: String, stage: TripStage, create: Boolean)
    suspend fun invite(uid: String, t: String, key: String, username: String)
    suspend fun invitation(uid: String, key: String): TripInvite
    suspend fun revoke(uid: String, key: String)
    suspend fun apply(uid: String, invite: TripInvite)
    suspend fun decide(uid: String, t: String, applicant: Application, approve: Boolean)
    suspend fun change(uid: String, t: String, member: TripMember, role: String?)
    suspend fun history(uid: String, t: String, request: HistoryRequest, recipient: String, dismiss: Boolean)
    suspend fun grant(uid: String, t: String, photo: TripPhoto, recipient: TripMember, allow: Boolean)
    suspend fun updatePhoto(uid: String, t: String, photo: TripPhoto, keep: Boolean?)
    suspend fun toggle(uid: String, info: TripInfo)
}
