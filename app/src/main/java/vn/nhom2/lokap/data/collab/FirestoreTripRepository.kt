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
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import vn.nhom2.lokap.core.image.ImageProcessor
import vn.nhom2.lokap.data.local.newImageDraft
import vn.nhom2.lokap.data.remote.CloudinaryUploader
import vn.nhom2.lokap.domain.collab.*
import vn.nhom2.lokap.domain.repository.SocialRepository

internal fun DocumentSnapshot.text(field: String) = getString(field).orEmpty()
internal fun DocumentSnapshot.instant(field: String) = getTimestamp(field)!!.let {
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

    override suspend fun home(uid: String): TripHome {
        requireSession(uid)
        val notices = mutableListOf<String>()
        val known = mutableSetOf<String>()
        val albums = index(uid).get(Source.SERVER).await().documents.mapNotNull { entry ->
            val ref = trip(entry.id)
            val doc = ifAllowed { ref.get(Source.SERVER).await() }
            val ask = ifAllowed { ref.collection("joinRequests").document(uid).get(Source.SERVER).await() }
            if (ask?.exists() == true) {
                known.add(ask.text("inviteId"))
                if (doc == null) notices += when (ask.text("status")) {
                    "rejected" -> "Yêu cầu đã bị từ chối"
                    "pending" -> {
                        val link = ifAllowed { invitation(uid, ask.text("inviteId")) }
                        if (link?.validAt(Instant.now()) == true) "Đang chờ chủ album duyệt" else "Lời mời hết hiệu lực"
                    }
                    else -> "Bạn không còn trong chuyến đi này."
                } + " · " + entry.id.take(6)
            }
            doc?.takeIf { it.exists() }?.info()
        }
        val incoming = invites.whereEqualTo("targetUid",uid).get(Source.SERVER).await().documents
            .filterNot { it.id in known || it.text("tripId") in albums.map { a -> a.id } }.map { it.ticket() }
        requireSession(uid)
        return TripHome(albums, incoming, notices)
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

    override suspend fun revoke(uid: String, key: String) = commit(uid) {
        update(invites.document(key),"revoked",true)
    }

    override suspend fun apply(uid: String, invite: TripInvite) {
        val joinId = tripId()
        val ref = trip(invite.tripId).collection("joinRequests").document(uid)
        commit(uid) {
            val old = get(ref)
            if (old.text("inviteId") == invite.key) {
                check(old.text("status") == "pending") { "Lời mời đã được xử lý" }
                return@commit
            }
            set(ref,mapOf("inviteId" to invite.key,"joinId" to joinId,"status" to "pending","requestedAt" to now))
            set(index(uid).document(invite.tripId),mapOf("tripId" to invite.tripId))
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

    override suspend fun history(uid: String, t: String, request: HistoryRequest, recipient: String, dismiss: Boolean) =
        commit(uid) {
            val ref = trip(t).collection("tenures").document(request.authorJoin)
                .collection("historyRequests").document(request.key)
            if (dismiss) delete(ref)
            else set(ref,mapOf("recipient" to recipient,"recipientJoin" to request.recipientJoin,
                "stageId" to request.stageId,"createdAt" to now))
        }

    override suspend fun grant(uid: String, t: String, photo: TripPhoto, recipient: TripMember, allow: Boolean) =
        commit(uid) {
            val ref = trip(t).collection("tenures").document(recipient.joinId).collection("grants").document(photo.id)
            if (allow) set(ref,mapOf("authorJoin" to photo.authorJoin,"recipientId" to recipient.uid,
                "purpose" to "VIEW_GROUP","mediaVersion" to 1,"updatedAt" to now))
            else delete(ref)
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
