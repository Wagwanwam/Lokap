package vn.nhom2.lokap.data.collab

import android.content.Context
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.*
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.tasks.await
import vn.nhom2.lokap.data.remote.CloudinaryUploader
import vn.nhom2.lokap.domain.collab.*
import vn.nhom2.lokap.domain.model.ConsentState
import vn.nhom2.lokap.domain.repository.SocialRepository

internal fun DocumentSnapshot.text(field: String) = getString(field).orEmpty()
internal fun DocumentSnapshot.instant(field: String) = getTimestamp(field)!!.let {
    Instant.ofEpochSecond(it.seconds, it.nanoseconds.toLong())
}
internal fun DocumentSnapshot.info() = TripInfo(id, text("title"), text("startDate"), text("endDate"),
    text("zoneId"), text("intakeId"), text("state") != "OPEN",getLong("revision") ?: 1L,text("state") == "CLOSED",
    getLong("cover")?.toInt() ?: 0, getBoolean("openHistory") == true)
internal fun DocumentSnapshot.ticket(): TripInvite {
    val invite = TripInvite(id, text("tripId"), text("targetUid"), instant("createdAt"), getBoolean("revoked") == true)
    return if (getTimestamp("expiresAt") == null) invite else invite.copy(expires = instant("expiresAt"))
}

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
    private val cloud: CloudinaryUploader,
    @param:ApplicationContext private val context: Context
) : TripRepository, TripTransfer {
    private fun trip(id: String) = db.collection("trips").document(id)
    private fun index(uid: String) = db.collection("tripUsers").document(uid).collection("trips")
    private val invites get() = db.collection("tripInvites")
    private val now get() = FieldValue.serverTimestamp()
    private fun requireSession(uid: String) {
        check(auth.currentUser?.uid == uid) { "Phiên đăng nhập đã thay đổi" }
    }

    // Hàng đợi lưu trong Room. Chỉ đánh dấu đã gửi sau khi máy chủ xác nhận.
    private suspend fun commit(uid: String, block: Transaction.() -> Unit) {
        requireSession(uid)
        db.runTransaction { tx ->
            requireSession(uid)
            tx.block()
            requireSession(uid)
        }.await()
    }

    private suspend fun DocumentSnapshot.namedInvite() =
        ticket().copy(ownerName=db.tripName(text("ownerId")))

    override suspend fun home(uid: String): TripHome = coroutineScope {
        requireSession(uid)
        val targeted = async { invites.whereEqualTo("targetUid",uid).get(Source.SERVER).await().documents }
        val saved = async { kept(uid) }
        val rows = index(uid).get(Source.SERVER).await().documents.map { entry ->
            async {
                val ref = trip(entry.id)
                val doc = async { ifAllowed { ref.get(Source.SERVER).await() } }
                val ask = ifAllowed { ref.collection("joinRequests").document(uid).get(Source.SERVER).await() }
                Triple(entry.id,doc.await(),ask?.takeIf { it.exists() })
            }
        }.awaitAll()
        val notices = rows.filter { it.second == null }.mapNotNull { (id, _, ask) ->
            if (ask == null) return@mapNotNull null
            when (ask.text("status")) {
                "rejected" -> "Yêu cầu đã bị từ chối"
                "pending" -> {
                    val link = ifAllowed { invitation(uid, ask.text("inviteId")) }
                    if (link?.validAt(Instant.now()) == true) "Đang chờ chủ album duyệt" else "Lời mời hết hiệu lực"
                }
                else -> "Bạn không còn trong chuyến đi này."
            } + " · " + id.take(6)
        }
        val albums = rows.mapNotNull { row -> row.second?.takeIf { it.exists() }?.info() }
        val known = rows.mapNotNull { it.third?.text("inviteId") }.toSet()
        val incoming = targeted.await()
            .filterNot { it.id in known || it.text("tripId") in albums.map { a -> a.id } }.map { it.namedInvite() }
        val photos = saved.await()
        requireSession(uid)
        TripHome(albums, incoming, notices, photos)
    }

    override suspend fun covers(uid: String, albums: List<TripInfo>): Map<String, String> = coroutineScope {
        requireSession(uid)
        val found = albums.map { info ->
            async {
                try {
                    (chosenCover(info) ?: newestPhoto(uid,info))?.text("previewUrl")?.takeIf { it.isNotBlank() }
                        ?.let { info.id to it }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Thiếu bìa một album không được làm hỏng cả danh sách.
                    null
                }
            }
        }.awaitAll().filterNotNull().toMap()
        requireSession(uid)
        found
    }

    private suspend fun chosenCover(info: TripInfo): DocumentSnapshot? {
        if (info.cover == 0) return null
        val page = ifAllowed { cover(info.id,info.cover).get(Source.SERVER).await() }?.takeIf { it.exists() } ?: return null
        return ifAllowed { photo(info.id,page.text("authorJoin"),page.text("mediaId")).get(Source.SERVER).await() }
            ?.takeIf { it.text("state") == "active" }
    }

    private suspend fun newestPhoto(uid: String, info: TripInfo): DocumentSnapshot? = coroutineScope {
        val members = trip(info.id).collection("members").whereEqualTo("active",true).get(Source.SERVER).await().documents
        val approved = members.find { it.id == uid }?.getTimestamp("approvedAt") ?: return@coroutineScope null
        members.map { member ->
            async {
                ifAllowed {
                    val active = trip(info.id).collection("tenures").document(member.text("joinId")).collection("photos")
                        .whereEqualTo("state","active")
                    val allowed = if (info.openHistory) active else active.whereGreaterThanOrEqualTo("submittedAt",approved)
                    allowed.orderBy("submittedAt",Query.Direction.DESCENDING).limit(1).get(Source.SERVER).await()
                        .documents.firstOrNull()
                }
            }
        }.awaitAll().filterNotNull().maxByOrNull { it.instant("submittedAt") }
    }

    override fun observe(uid: String, tripId: String, pages: StateFlow<Int>) =
        TripReader(db, trip(tripId), uid).observe(pages)

    override suspend fun save(uid: String, trip: TripInfo, create: Boolean) {
        trip.validate()
        val ref = trip(trip.id)
        val data = mapOf("title" to trip.title, "startDate" to trip.start, "endDate" to trip.end,"zoneId" to trip.zone)
        commit(uid) {
            if (create) {
                set(ref, data + mapOf("ownerId" to uid,"state" to "OPEN","createdAt" to now,"intakeId" to trip.id,
                    "openHistory" to trip.openHistory))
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

    override suspend fun ensureDefaultStage(uid: String, info: TripInfo) {
        val leg = info.defaultStage
        val ref = trip(info.id).collection("stages").document(leg.id)
        commit(uid) {
            if (!get(ref).exists()) set(ref,mapOf("name" to leg.name,"day" to leg.day,"position" to leg.position,
                "authorId" to uid,"createdAt" to now))
        }
    }

    override suspend fun invite(uid: String, t: String, key: String, username: String, expires: Instant) {
        val target = if (username.isBlank()) "" else
            checkNotNull(social.findByUsername(username.trim().removePrefix("@")).getOrThrow()) { "Không tìm thấy tài khoản" }.id
        commit(uid) {
            set(invites.document(key),mapOf("ownerId" to uid,"targetUid" to target,"tripId" to t,
                "createdAt" to now,"revoked" to false,"expiresAt" to Timestamp(expires.epochSecond,expires.nano)))
        }
    }

    override suspend fun invitation(uid: String, key: String): TripInvite {
        requireSession(uid)
        require(key.matches(Regex("[0-9a-f]{64}")))
        return invites.document(key).get(Source.SERVER).await().namedInvite()
    }

    override suspend fun revoke(uid: String, key: String) = commit(uid) {
        update(invites.document(key),"revoked",true)
    }

    // Rules (hàm enter) kiểm lời mời trong cùng lần ghi.
    override suspend fun join(uid: String, invite: TripInvite) {
        requireSession(uid)
        val album = trip(invite.tripId)
        // Chỉ người đang ở trong nhóm mới đọc được album.
        if (ifAllowed { album.get(Source.SERVER).await() }?.exists() == true) return
        val joinId = tripId()
        commit(uid) {
            set(album.collection("joinRequests").document(uid),mapOf("inviteId" to invite.key,"joinId" to joinId,
                "status" to "approved","requestedAt" to now,"decidedAt" to now))
            seat(album,uid,joinId,"contributor")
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
            else if (!get(ref).exists()) set(ref,mapOf("recipient" to recipient,"recipientJoin" to request.recipientJoin,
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
        val link = db.collection("tripUsers").document(uid).collection("kept").document(photo.id)
        if (keep == true) set(link,mapOf("tripId" to t,"joinId" to photo.authorJoin)) else delete(link)
        if (keep == null) update(ref,"state","withdrawn","previewUrl","")
        else update(ref,"keepOnLeave",keep)
    }

    private fun photo(t: String, joinId: String, media: String) =
        trip(t).collection("tenures").document(joinId).collection("photos").document(media)

    override suspend fun toggle(uid: String, info: TripInfo) {
        val ref = trip(info.id)
        val next = tripId()
        commit(uid) {
            val current = get(ref).info()
            check(!current.closed && current.locked == info.locked && current.intake == info.intake) { "Trạng thái album đã thay đổi" }
            if (current.locked) {
                update(ref,mapOf("state" to "OPEN","intakeId" to next,"revision" to current.revision+1,"lockedAt" to null))
            } else {
                set(ref.collection("revisions").document(current.intake),
                    mapOf("revision" to current.revision,"lockedAt" to now))
                update(ref,"state","LOCKED","lockedAt",now)
            }
        }
    }

    override suspend fun offer(uid: String, t: String, to: TripMember?) = commit(uid) {
        val ref = trip(t).collection("transfers").document(uid)
        if (to == null) update(ref,"status","cancelled","decidedAt",now)
        else set(ref,mapOf("toUid" to to.uid,"toJoin" to to.joinId,"status" to "pending","createdAt" to now))
    }

    // Đổi chủ, hai vai trò và đề nghị trong một giao dịch. Hai máy cùng nhận thì chỉ một máy xong.
    override suspend fun answer(uid: String, t: String, accept: Boolean) = commit(uid) {
        val ref = trip(t)
        val from = get(ref).text("ownerId")
        val offer = ref.collection("transfers").document(from)
        val current = if (from == uid) null else get(offer)
        check(current?.text("status") == "pending" && current.text("toUid") == uid) { "Đề nghị không còn hiệu lực" }
        update(offer,"status",if (accept) "accepted" else "declined","decidedAt",now)
        if (accept) {
            update(ref,"ownerId",uid)
            update(ref.collection("members").document(from),"role","editor")
            update(ref.collection("members").document(uid),"role","owner")
        }
    }

    override suspend fun close(uid: String, t: String) = commit(uid) {
        update(trip(t),"state","CLOSED","closedAt",now)
    }

    private fun cover(t: String, version: Int) = trip(t).collection("covers").document(version.toString())
    private fun print(t: String, version: Int) = cover(t,version).collection("consents").document("PRINT")

    // So với bản người chọn đã mở, kể cả khi Firestore tự chạy lại giao dịch. Mất phản hồi mà ảnh đã là bìa thì coi như xong.
    override suspend fun saveCover(uid: String, draft: CoverDraft): CoverState {
        var current = draft.base
        commit(uid) {
            current = get(trip(draft.trip)).info().cover
            if (current != draft.base) return@commit
            update(trip(draft.trip),"cover",draft.base+1)
            set(cover(draft.trip,draft.base+1),mapOf("mediaId" to draft.photo,"authorJoin" to draft.authorJoin,
                "authorId" to draft.author,"by" to uid,"createdAt" to now))
        }
        if (current == draft.base) return CoverState.SAVED
        val shown = ifAllowed { cover(draft.trip,current).get(Source.SERVER).await().text("mediaId") }
        return if (shown == draft.photo) CoverState.SAVED else CoverState.CONFLICT
    }

    private fun ballot(album: TripAlbum, join: String) =
        trip(album.info.id).collection("ballots").document(join)

    // Đọc từng phiếu: liệt kê cả nhóm sẽ lộ phiếu trên ảnh người này không được xem.
    override suspend fun votes(uid: String, album: TripAlbum): Map<String, String> {
        requireSession(uid)
        return coroutineScope {
            album.members.filter { it.active }.map { member ->
                async {
                    val doc = ifAllowed { ballot(album,member.joinId).get(Source.SERVER).await() }
                    doc?.takeIf { it.exists() }?.let { member.joinId to it.text("mediaId") }
                }
            }.awaitAll().filterNotNull().toMap()
        }
    }

    override suspend fun vote(uid: String, album: TripAlbum, photo: TripPhoto?) = commit(uid) {
        val ref = ballot(album,album.me.joinId)
        if (photo == null) delete(ref)
        else set(ref,mapOf("mediaId" to photo.id,"authorJoin" to photo.authorJoin,"createdAt" to now))
    }

    override suspend fun askPrint(uid: String, t: String, cover: TripCover) = commit(uid) {
        set(print(t,cover.version),mapOf("ownerId" to cover.photo.author,"mediaId" to cover.photo.id,
            "state" to ConsentState.PENDING.name,"updatedAt" to now))
    }

    override suspend fun answerPrint(uid: String, t: String, version: Int, state: ConsentState) = commit(uid) {
        update(print(t,version),"state",state.name,"updatedAt",now)
    }

    private suspend fun kept(uid: String): List<KeptPhoto> =
        db.collection("tripUsers").document(uid).collection("kept").get(Source.SERVER).await()
            .documents.mapNotNull { link ->
                val t = link.text("tripId")
                val join = link.text("joinId")
                val snapshot = ifAllowed { photo(t,join,link.id).get(Source.SERVER).await() }
                snapshot?.takeIf { it.exists() && it.text("authorId") == uid && it.getBoolean("keepOnLeave") == true }
                    ?.let { KeptPhoto(t,it.photo(join)) }
            }

    private suspend fun <T> transfer(d: TripDraft, action: suspend () -> T): T = try {
        requireSession(d.uid)
        action().also { requireSession(d.uid) }
    } catch (e: FirebaseFirestoreException) {
        when (e.code) {
            FirebaseFirestoreException.Code.PERMISSION_DENIED,
            FirebaseFirestoreException.Code.UNAUTHENTICATED -> throw TripDenied(TripGate.REMOVED)
            FirebaseFirestoreException.Code.UNAVAILABLE, FirebaseFirestoreException.Code.ABORTED,
            FirebaseFirestoreException.Code.DEADLINE_EXCEEDED -> throw java.io.IOException(e)
            else -> throw e
        }
    }

    private fun permission(d: TripDraft, album: DocumentSnapshot, member: DocumentSnapshot) =
        d.permission(member.getBoolean("active") == true,member.text("joinId"),
            album.text("state"),album.text("intakeId"))

    override suspend fun gate(d: TripDraft) = transfer(d) {
        val ref = trip(d.trip)
        permission(d,ref.get(Source.SERVER).await(),
            ref.collection("members").document(d.uid).get(Source.SERVER).await())
    }

    private fun receipt(d: TripDraft) =
        db.collection("tripUsers").document(d.uid).collection("receipts").document(d.media)

    // Chỉ đổi mã sau khi máy chủ xác nhận không có biên nhận.
    override suspend fun contributed(d: TripDraft) = transfer(d) {
        val doc = receipt(d).get(Source.SERVER).await()
        if (doc.exists()) {
            check(doc.text("tripId") == d.trip && doc.text("joinId") == (d.boundJoin ?: d.joinId) &&
                doc.text("intakeId") == d.boundIntake && doc.text("stageId") == d.boundStage)
        }
        doc.exists()
    }

    override suspend fun upload(d: TripDraft, valid: () -> Boolean): String = transfer(d) {
        val file = draftFile(context,d.uid,d.key)
        check(valid() && file.absolutePath == d.path && file.isFile) { "Không tìm thấy bản ảnh riêng" }
        try {
            cloud.uploadTripImage(file,d.uid,d.trip,d.joinId,d.intake,d.stage,d.media) {
                valid() && auth.currentUser?.uid == d.uid
            }.url
        } catch (e: vn.nhom2.lokap.data.remote.CloudinaryException) {
            if (e.retryable) throw java.io.IOException(e)
            throw e
        } catch (e: IllegalStateException) {
            val current = gate(d)
            if (current != TripGate.OPEN) throw TripDenied(current)
            throw e
        }
    }

    override suspend fun publish(d: TripDraft) = transfer(d) {
        val album = trip(d.trip)
        val location = photo(d.trip,d.joinId,d.media)
        val job = kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]
        val publicId = "lokap/trips/${d.trip}/${d.media}"
        val preview = checkNotNull(d.url)
        require(preview.endsWith("/$publicId.jpg"))
        commit(d.uid) {
            val current = permission(d,get(album),get(album.collection("members").document(d.uid)))
            if (current != TripGate.OPEN) throw TripDenied(current)
            requireSession(d.uid)
            check(job?.isActive == true)
            set(receipt(d),mapOf("tripId" to d.trip,"joinId" to d.joinId,"intakeId" to d.intake,
                "stageId" to d.stage,"submittedAt" to now))
            set(location,mapOf("authorId" to d.uid,"stageId" to d.stage,"mediaId" to d.media,
                "intakeId" to d.intake,"submittedAt" to now,"takenAt" to d.taken?.let { Timestamp(java.util.Date(it)) },
                "state" to "active","keepOnLeave" to false,"mediaVersion" to 1,"publicId" to publicId,
                "previewUrl" to preview,"batchId" to d.batch,"position" to d.position))
        }
    }
}
