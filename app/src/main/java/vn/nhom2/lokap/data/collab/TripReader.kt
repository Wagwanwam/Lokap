package vn.nhom2.lokap.data.collab

import com.google.firebase.Timestamp
import com.google.firebase.firestore.*
import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.tasks.await
import vn.nhom2.lokap.domain.collab.*
import vn.nhom2.lokap.domain.model.ConsentState
import vn.nhom2.lokap.domain.model.UsageConsent
import vn.nhom2.lokap.domain.model.UsagePurpose

/**
 * Chỉ nhận dữ liệu nhóm đã xác minh trên máy chủ, không bao giờ phát dữ liệu từ bộ nhớ đệm.
 * null = chưa xác minh được (mới mở hoặc mất mạng), khác với danh sách rỗng.
 */
private fun Query.live() = callbackFlow<List<DocumentSnapshot>?> {
    val listener = addSnapshotListener(MetadataChanges.INCLUDE) { snap, error ->
        when {
            error != null -> close(error)
            snap == null || snap.metadata.isFromCache -> trySend(null)
            !snap.metadata.hasPendingWrites() -> trySend(snap.documents)
        }
    }
    awaitClose { listener.remove() }
}.conflate()

internal fun Query.verified() = live().filterNotNull()

/** null = tài liệu không tồn tại. */
private fun DocumentReference.verified() = callbackFlow<DocumentSnapshot?> {
    val listener = addSnapshotListener(MetadataChanges.INCLUDE) { snap, error ->
        when {
            error != null -> close(error)
            snap != null && !snap.metadata.isFromCache && !snap.metadata.hasPendingWrites() ->
                trySend(snap.takeIf { it.exists() })
        }
    }
    awaitClose { listener.remove() }
}.conflate()

private fun <T> Flow<T>.orDenied(empty: T) = catch { e ->
    if (e is FirebaseFirestoreException && e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) emit(empty)
    else throw e
}

private fun <T> mergeLists(sources: List<Flow<List<T>>>): Flow<List<T>> =
    if (sources.isEmpty()) flowOf(emptyList()) else combine(sources) { it.toList().flatten() }

internal suspend fun FirebaseFirestore.tripName(id: String): String = ifAllowed {
    val profile = collection("users").document(id).get(Source.SERVER).await()
    val username = profile.text("username").removePrefix("@")
    listOfNotNull(profile.text("displayName").takeIf { it.isNotBlank() },
        username.takeIf { it.isNotBlank() }?.let { "@$it" }).joinToString(" ").ifBlank { "Thành viên" }
} ?: "Thành viên"

internal fun DocumentSnapshot.photo(join: String) = TripPhoto(id,text("authorId"),join,text("stageId"),
    instant("submittedAt"),text("previewUrl"),getBoolean("keepOnLeave") == true,
    getTimestamp("takenAt")?.let { Instant.ofEpochSecond(it.seconds,it.nanoseconds.toLong()) },
    text("batchId").ifBlank { id },getLong("position")?.toInt() ?: 0)

/**
 * Thành viên đổi thì phải hỏi lại máy chủ theo quyền mới. Trong lúc chờ vẫn giữ album trên màn, đã bỏ phần
 * không còn được xem, để người dùng không mất chỗ đang xem hay chữ đang gõ.
 * [members] là null (chưa xác minh) hoặc không còn người xem thì phát null.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun albumFlow(
    uid: String, members: Flow<List<TripMember>?>, content: (TripMember, List<TripMember>) -> Flow<TripAlbum?>
): Flow<TripAlbum?> = flow {
    var shown: TripAlbum? = null
    emitAll(members.flatMapLatest { list ->
        val me = list?.firstOrNull { it.uid == uid && it.active }
        if (me == null) {
            shown = null
            flowOf(null)
        } else content(me,list).onEach { shown = it }.onStart { emit(shown?.withMembers(me,list)) }
    })
}

private class PhotoPage(val photos: List<TripPhoto>, val more: Boolean)

@OptIn(ExperimentalCoroutinesApi::class)
internal class TripReader(
    private val db: FirebaseFirestore, private val ref: DocumentReference, private val uid: String
) {
    private val tenures = ref.collection("tenures")
    private val names = mutableMapOf<String,String>()
    private suspend fun name(id: String): String =
        names[id] ?: db.tripName(id).also { names[id] = it }

    private fun stages(me: TripMember, open: Boolean) = ref.collection("stages").verified().mapLatest { docs ->
        docs.map { doc ->
            val place = if (!open && doc.instant("createdAt") < me.approved) "" else ifAllowed {
                doc.reference.collection("details").document("place").get(Source.SERVER).await().text("place")
            }.orEmpty()
            TripStage(doc.id,doc.text("name"),doc.text("day"),doc.getLong("position")!!.toInt(),place)
        }.sortedWith(compareBy<TripStage> { it.day }.thenBy { it.position })
    }

    private fun photos(me: TripMember, members: List<TripMember>, pages: Flow<Int>, open: Boolean) =
        combine(tenures.verified(),pages,::Pair).flatMapLatest { (joins, page) ->
            val size = 60L * page
            mergeLists(joins.map { join ->
                val author = join.text("uid")
                val live = members.any { it.uid == author && it.active && it.joinId == join.id }
                val active = join.reference.collection("photos").whereEqualTo("state","active")
                val all = if (open) active else
                    active.whereGreaterThanOrEqualTo("submittedAt",Timestamp(me.approved.epochSecond,me.approved.nano))
                val allowed = if (live) all else all.whereEqualTo("keepOnLeave",true)
                allowed.orderBy("submittedAt",Query.Direction.DESCENDING).limit(size+1).verified()
                    .orDenied(emptyList()).map { docs -> docs.map { it.photo(join.id) } }
            }).map { list -> PhotoPage(list,list.groupingBy { it.authorJoin }.eachCount().values.any { it > size }) }
        }

    private fun history(me: TripMember) = tenures.document(me.joinId).collection("grants").verified()
        .flatMapLatest { docs ->
            mergeLists(docs.map { grant ->
                val author = grant.text("authorJoin")
                tenures.document(author).collection("photos").document(grant.id).verified()
                    .orDenied(null).map { snap -> listOfNotNull(snap?.photo(author)) }
            })
        }

    private fun approvals(me: TripMember): Flow<Pair<List<TripInvite>,List<Application>>> {
        if (!me.canApprove) return flowOf(emptyList<TripInvite>() to emptyList())
        return combine(db.collection("tripInvites").whereEqualTo("ownerId",uid).verified(),
            ref.collection("joinRequests").whereEqualTo("status","pending").verified()) { tickets, pending ->
            val links = tickets.filter { it.text("tripId") == ref.id }.map {
                val invite = it.ticket()
                if (invite.target.isEmpty()) invite else invite.copy(targetName=name(invite.target))
            }
            links to pending.map { req ->
                Application(req.id,req.text("joinId"),name(req.id),links.find { it.key == req.text("inviteId") })
            }
        }
    }

    private fun requests(join: String) =
        tenures.document(join).collection("historyRequests").verified().map { docs ->
            docs.map { HistoryRequest(join,it.text("recipientJoin"),it.text("stageId")) }
        }

    private fun shared(me: TripMember, all: List<TripMember>) =
        mergeLists(all.filter { it.active && it.approved > me.approved }.map { to ->
            tenures.document(to.joinId).collection("grants").whereEqualTo("authorJoin",me.joinId)
                .verified().map { list -> list.map { TripGrant(to.joinId,me.joinId,it.id) } }
        })

    /** Chủ thấy đề nghị mình đã gửi, người khác chỉ thấy đề nghị gửi đúng lần vào hiện tại của mình. */
    private fun offer(me: TripMember, all: List<TripMember>): Flow<TripOffer?> {
        val sent = ref.collection("transfers")
        val docs = if (me.canApprove) sent.document(uid).verified().map { listOfNotNull(it) }
            else sent.whereEqualTo("toUid",uid).whereEqualTo("status","pending").verified()
        val owner = all.find { it.canApprove }?.uid
        return docs.map { list ->
            list.filter { it.id == owner && it.text("status") == "pending" }
                .map { TripOffer(it.text("toUid"),it.text("toJoin")) }
                .find { to -> all.any { it.active && it.uid == to.to && it.joinId == to.toJoin } }
        }
    }

    /** Ảnh bìa có thể chưa nằm trong phần album đã tải, nên nghe riêng đúng tài liệu ảnh đó. */
    private fun cover(me: TripMember): Flow<Pair<TripCover?,UsageConsent?>> =
        ref.verified().map { it?.info()?.cover ?: 0 }.distinctUntilChanged().flatMapLatest { version ->
            if (version == 0) return@flatMapLatest flowOf(null to null)
            val page = ref.collection("covers").document(version.toString())
            page.verified().orDenied(null).flatMapLatest { doc ->
                if (doc == null) return@flatMapLatest flowOf(null to null)
                val join = doc.text("authorJoin")
                val image = tenures.document(join).collection("photos").document(doc.text("mediaId"))
                    .verified().orDenied(null).map { snap ->
                        // Tác giả vẫn đọc được ảnh mình đã rút, nhưng nó không còn là bìa.
                        snap?.takeIf { it.text("state") == "active" }?.let { TripCover(version,it.photo(join),doc.text("by")) }
                    }
                val permit = if (me.canEdit || doc.text("authorId") == uid) consent(page,version) else flowOf(null)
                combine(image,permit) { cover, print -> cover to print.takeIf { cover != null } }
            }
        }

    private fun consent(page: DocumentReference, version: Int) =
        page.collection("consents").document("PRINT").verified().orDenied(null).map { doc ->
            val state = ConsentState.entries.find { it.name == doc?.text("state") }
            if (doc == null || state == null) null else UsageConsent(doc.text("mediaId"),doc.text("ownerId"),
                UsagePurpose.PRINT,state,version,doc.instant("updatedAt"))
        }

    fun observe(pages: Flow<Int>): Flow<TripAlbum?> {
        val members = ref.collection("members").live().mapLatest { docs ->
            docs?.map {
                TripMember(it.id,it.text("joinId"),it.text("role"),it.instant("approvedAt"),
                    it.getBoolean("active") == true, name(it.id))
            }
        }
        val history = ref.verified().map { it?.info()?.openHistory == true }.distinctUntilChanged()
        return albumFlow(uid,members) { me, all -> history.flatMapLatest { album(me,all,pages,it) } }
    }

    private fun album(me: TripMember, all: List<TripMember>, pages: Flow<Int>, open: Boolean): Flow<TripAlbum?> {
        val asked = if (!me.canApprove) flowOf(emptyList()) else
            mergeLists(all.filter { it.active && it.joinId != me.joinId }.map { requests(it.joinId) })
        return combine(ref.verified(),stages(me,open),photos(me,all,pages,open),history(me),approvals(me)) {
            info, legs, current, older, admin ->
            val grants = older.map { TripGrant(me.joinId,it.authorJoin,it.id) }.toSet()
            info?.let {
                TripAlbum(it.info(),me,all.filter { m -> m.active },legs,
                    visibleTripPhotos(me,current.photos+older,grants,open),admin.first,admin.second,current.more)
            }
        }.combine(requests(me.joinId)) { album, mine -> album?.copy(history=mine) }
            .combine(asked) { album, other ->
                album?.copy(asked=(other + album.history).toSet())
            }.combine(shared(me,all)) { album, grants -> album?.copy(shared=grants.toSet()) }
            .combine(offer(me,all)) { album, pending -> album?.copy(offer=pending) }
            .combine(cover(me)) { album, (cover, print) -> album?.copy(cover=cover,consent=print) }
    }
}
