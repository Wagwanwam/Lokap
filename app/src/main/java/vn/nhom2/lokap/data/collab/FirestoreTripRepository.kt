package vn.nhom2.lokap.data.collab

import android.content.Context
import android.net.Uri
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.*
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.time.Instant
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import vn.nhom2.lokap.core.image.ImageProcessor
import vn.nhom2.lokap.data.local.newImageDraft
import vn.nhom2.lokap.data.remote.CloudinaryUploader
import vn.nhom2.lokap.domain.collab.*
import vn.nhom2.lokap.domain.repository.SocialRepository

internal fun DocumentSnapshot.text(field: String) = getString(field).orEmpty()
// ESTIMATE: bản đệm có thể chứa giờ máy chủ chưa về (15/12 hiện bộ đệm trước), không để null làm sập màn.
internal fun DocumentSnapshot.instant(field: String) =
    (getTimestamp(field, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: Timestamp.now()).let {
        Instant.ofEpochSecond(it.seconds, it.nanoseconds.toLong())
    }
internal fun DocumentSnapshot.info() = TripInfo(id, text("title"), text("startDate"), text("endDate"),
    text("zoneId"), text("intakeId"))
internal fun DocumentSnapshot.ticket() = TripInvite(id, text("tripId"), text("targetUid"), instant("createdAt"),
    getBoolean("revoked") == true)

internal suspend fun <T> ifAllowed(block: suspend () -> T): T? = try {
    block()
} catch (e: FirebaseFirestoreException) {
    if (e.code != FirebaseFirestoreException.Code.PERMISSION_DENIED) throw e
    null
}

class FirestoreTripRepository @Inject constructor(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth,
    private val social: SocialRepository,
    private val processor: ImageProcessor,
    private val cloud: CloudinaryUploader,
    @ApplicationContext private val context: Context
) : TripRepository {
    private fun trip(id: String) = db.collection("trips").document(id)
    private fun index(uid: String) = db.collection("tripUsers").document(uid).collection("trips")
    private val invites get() = db.collection("tripInvites")
    private val now get() = FieldValue.serverTimestamp()
    private fun requireSession(uid: String) {
        check(auth.currentUser?.uid == uid) { "Phiên đăng nhập đã thay đổi" }
    }

    // Không ghi ngoại tuyến ở 2a. Chỉ coi giao dịch thành công sau phản hồi máy chủ.
    private suspend fun commit(uid: String, block: Transaction.() -> Unit) {
        requireSession(uid)
        db.runTransaction { tx ->
            requireSession(uid)
            tx.block()
            requireSession(uid)
        }.await()
    }

    // 15/12: mọi album hỏi song song (trước đây lần lượt từng album, mỗi album 2 vòng mạng).
    override suspend fun home(uid: String): TripHome = coroutineScope {
        requireSession(uid)
        val targeted = async { invites.whereEqualTo("targetUid",uid).get().await().documents }
        val rows = index(uid).get().await().documents.map { entry ->
            async {
                val ref = trip(entry.id)
                val doc = async { ifAllowed { ref.get().await() } }
                val ask = ifAllowed { ref.collection("joinRequests").document(uid).get().await() }
                Triple(entry.id, doc.await()?.takeIf { it.exists() }, ask?.takeIf { it.exists() })
            }
        }.awaitAll()
        val notices = rows.filter { it.second == null && it.third != null }.map { (id, _, ask) ->
            when (ask!!.text("status")) {
                "rejected" -> "Yêu cầu đã bị từ chối"
                "pending" -> "Đang chờ chủ album duyệt"
                else -> "Bạn không còn trong chuyến đi này."
            } + " · " + id.take(6)
        }
        val albums = rows.mapNotNull { it.second?.info() }
        val known = rows.mapNotNull { it.third?.text("inviteId") }.toSet()
        val incoming = targeted.await()
            .filterNot { it.id in known || it.text("tripId") in albums.map { a -> a.id } }.map { it.ticket() }
        requireSession(uid)
        TripHome(albums, incoming, notices)
    }

    /**
     * 15/12 ảnh bìa: mỗi album đọc thành viên còn trong nhóm, rồi ảnh mới nhất của từng người (khớp rules:
     * lần vào nhóm còn hiệu lực + state active). Khoảng 2 × số người lượt đọc mỗi album; bị chặn hoặc lỗi thì bỏ qua.
     */
    override suspend fun covers(uid: String, trips: List<String>): Map<String, String> = coroutineScope {
        requireSession(uid)
        trips.map { t ->
            async {
                try {
                    val joins = trip(t).collection("members").whereEqualTo("active", true).get().await()
                        .documents.map { it.text("joinId") }.filter { it.isNotBlank() }
                    val newest = joins.map { join ->
                        async {
                            ifAllowed {
                                trip(t).collection("tenures").document(join).collection("photos")
                                    .whereEqualTo("state", "active").orderBy("submittedAt", Query.Direction.DESCENDING)
                                    .limit(1).get().await().documents.firstOrNull()
                            }
                        }
                    }.awaitAll().filterNotNull().maxByOrNull { it.instant("submittedAt") }
                    newest?.text("previewUrl")?.takeIf { it.isNotBlank() }?.let { t to it }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
            }
        }.awaitAll().filterNotNull().toMap()
    }

    override fun observe(uid: String, tripId: String, pages: StateFlow<Int>) =
        TripReader(db, trip(tripId), uid).observe(pages)

    override suspend fun save(uid: String, trip: TripInfo, create: Boolean) {
        trip.validate()
        val ref = trip(trip.id)
        val data = mapOf("title" to trip.title, "startDate" to trip.start, "endDate" to trip.end,"zoneId" to trip.zone)
        commit(uid) {
            if (create) {
                set(ref, data + mapOf("ownerId" to uid,"state" to "OPEN","createdAt" to now,"intakeId" to trip.id))
                seat(ref,uid,trip.id,"owner")
                set(index(uid).document(trip.id), mapOf("tripId" to trip.id))
            } else update(ref, data)
        }
    }

    private fun Transaction.seat(ref: DocumentReference, user: String, join: String, role: String) {
        set(ref.collection("members").document(user), mapOf("active" to true, "joinId" to join,
            "role" to role, "approvedAt" to now))
        set(ref.collection("tenures").document(join), mapOf("uid" to user, "approvedAt" to now))
    }

    override suspend fun saveStage(uid: String, t: String, stage: TripStage, create: Boolean) {
        LocalDate.parse(stage.day)
        val ref = trip(t).collection("stages").document(stage.id)
        val data = mapOf("name" to stage.name,"day" to stage.day,"position" to stage.position)
        commit(uid) {
            if (create) {
                set(ref, data + mapOf("authorId" to uid,"createdAt" to now))
                if (stage.place.isNotBlank()) set(ref.collection("details").document("place"),
                    mapOf("place" to stage.place,"createdAt" to now))
            } else update(ref,data)
        }
    }

    override suspend fun invite(uid: String, t: String, key: String, username: String) {
        val target = if (username.isBlank()) "" else
            checkNotNull(social.findByUsername(username.trim().removePrefix("@")).getOrThrow()) { "Không tìm thấy tài khoản" }.id
        commit(uid) {
            set(invites.document(key),mapOf("ownerId" to uid,"targetUid" to target,"tripId" to t,
                "createdAt" to now,"revoked" to false))
        }
    }

    override suspend fun invitation(uid: String, key: String): TripInvite {
        requireSession(uid)
        require(key.matches(Regex("[0-9a-f]{64}")))
        return invites.document(key).get(Source.SERVER).await().ticket()
    }

    // 15/12: vào thẳng, không chờ duyệt. Rules (hàm enter) kiểm lời mời trong cùng lần ghi.
    override suspend fun join(uid: String, invite: TripInvite) {
        requireSession(uid)
        val album = trip(invite.tripId)
        // Đang ở trong nhóm thì đọc được album: không ghi gì, chỉ mở.
        if (ifAllowed { album.get(Source.SERVER).await() }?.exists() == true) return
        val joinId = tripId()
        commit(uid) {
            set(album.collection("joinRequests").document(uid),mapOf("inviteId" to invite.key,"joinId" to joinId,
                "status" to "approved","requestedAt" to now,"decidedAt" to now))
            seat(album,uid,joinId,"contributor")
            set(index(uid).document(invite.tripId),mapOf("tripId" to invite.tripId))
        }
    }

    override suspend fun ensureDefaultStage(uid: String, album: TripAlbum) {
        val leg = album.info.defaultStage
        val ref = trip(album.info.id).collection("stages").document(leg.id)
        commit(uid) {
            if (!get(ref).exists()) set(ref,mapOf("name" to leg.name,"day" to leg.day,"position" to leg.position,
                "authorId" to uid,"createdAt" to now))
        }
    }

    override suspend fun decide(uid: String, t: String, applicant: Application, approve: Boolean) {
        val ref = trip(t)
        val request = ref.collection("joinRequests").document(applicant.uid)
        commit(uid) {
            val old = get(request)
            check(old.text("joinId") == applicant.joinId && old.text("status") == "pending")
            update(request, "status", if (approve) "approved" else "rejected", "decidedAt", now)
            if (approve) seat(ref,applicant.uid,applicant.joinId,"contributor")
        }
    }

    override suspend fun change(uid: String, t: String, member: TripMember, role: String?) = commit(uid) {
        val ref = trip(t).collection("members").document(member.uid)
        check(get(ref).text("joinId") == member.joinId)
        if (role == null) update(ref,"active",false,"endedAt",now)
        else update(ref,"role",role)
    }

    override suspend fun updatePhoto(uid: String, t: String, photo: TripPhoto, keep: Boolean?) = commit(uid) {
        val ref = trip(t).collection("tenures").document(photo.authorJoin).collection("photos").document(photo.id)
        if (keep == null) update(ref,"state","withdrawn","previewUrl","")
        else update(ref,"keepOnLeave",keep)
    }

    private fun photo(t: String, joinId: String, media: String) =
        trip(t).collection("tenures").document(joinId).collection("photos").document(media)

    // Rules từ chối đọc ảnh chưa tồn tại, nên bị từ chối cũng có nghĩa là chưa nhận.
    override suspend fun contributed(uid: String, album: TripAlbum, media: String): Boolean {
        requireSession(uid)
        val doc = ifAllowed { photo(album.info.id,album.me.joinId,media).get(Source.SERVER).await() }
        requireSession(uid)
        return doc?.exists() == true && doc.text("authorId") == uid
    }

    override suspend fun contribute(uid: String, album: TripAlbum, stage: String, path: String, media: String, taken: Instant?) =
        withContext(Dispatchers.IO) {
            val slot = OnlineTripUpload(uid,album.me.joinId,album.info.intake)
            val t = album.info.id
            fun valid() = slot.permitted(auth.currentUser?.uid,album.me,album.info.intake)
            check(valid() && album.stages.any { it.id == stage })
            val ref = photo(t,slot.joinId,media)
            // Mất phản hồi lần trước. Chỉ nhận lại đúng ảnh, chặng và phiên đã gửi.
            val prior = ifAllowed { ref.get(Source.SERVER).await() }
            if (prior?.exists() == true) {
                check(valid() && prior.text("authorId") == uid && prior.text("intakeId") == slot.intake &&
                    prior.text("stageId") == stage && prior.text("mediaId") == media && prior.text("state") == "active")
                return@withContext
            }
            val temp = newImageDraft(context.cacheDir)
            val imported = path.startsWith("content://")
            val source = if (imported) newImageDraft(context.cacheDir) else File(path).canonicalFile
            try {
                if (imported) {
                    checkNotNull(context.contentResolver.openInputStream(Uri.parse(path))).use { input ->
                        source.outputStream().use { input.copyTo(it) }
                    }
                } else {
                    val cache = context.cacheDir.canonicalFile
                    require((source.parentFile == cache && source.name.startsWith("lokap_")) ||
                        source.parentFile == File(cache,"gallery"))
                }
                check(valid())
                val shot = taken ?: processor.capturedAt(source)?.let(Instant::ofEpochMilli)
                processor.prepareForUpload(source,temp)
                val image = cloud.uploadTripImage(temp,uid,t,slot.joinId,slot.intake,stage,media,::valid)
                commit(uid) {
                    set(ref,mapOf("authorId" to uid,"stageId" to stage,"mediaId" to media,"intakeId" to slot.intake,
                        "submittedAt" to now,"takenAt" to shot?.let { Timestamp(it.epochSecond,it.nano) },
                        "state" to "active","keepOnLeave" to false,"mediaVersion" to 1,
                        "publicId" to image.publicId,"previewUrl" to image.url))
                    // 15/12 (gộp main #12): rules bắt ghi biên nhận cùng lần với ảnh để đối soát khi mất phản hồi.
                    set(db.collection("tripUsers").document(uid).collection("receipts").document(media),
                        mapOf("tripId" to t,"joinId" to slot.joinId,"stageId" to stage,"intakeId" to slot.intake,
                            "submittedAt" to now))
                }
            } finally {
                temp.delete()
                if (imported) source.delete()
            }
        }
}
