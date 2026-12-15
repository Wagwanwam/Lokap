package vn.nhom2.lokap.data.collab

import com.google.firebase.Timestamp
import com.google.firebase.firestore.*
import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.tasks.await
import vn.nhom2.lokap.domain.collab.*

/** Chỉ nhận dữ liệu nhóm đã xác minh trên máy chủ. Bỏ dữ liệu từ bộ nhớ đệm. */
private fun Query.live() = callbackFlow<List<DocumentSnapshot>> {
    val listener = addSnapshotListener(MetadataChanges.INCLUDE) { snap, error ->
        when {
            error != null -> close(error)
            snap == null || snap.metadata.isFromCache -> trySend(emptyList())
            !snap.metadata.hasPendingWrites() -> trySend(snap.documents)
        }
    }
    awaitClose { listener.remove() }
}.conflate()

private fun DocumentReference.liveDoc() = callbackFlow<DocumentSnapshot?> {
    val listener = addSnapshotListener(MetadataChanges.INCLUDE) { snap, error ->
        when {
            error != null -> close(error)
            snap == null || snap.metadata.isFromCache -> trySend(null)
            !snap.metadata.hasPendingWrites() -> trySend(snap.takeIf { it.exists() })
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

private fun DocumentSnapshot.photo(join: String) = TripPhoto(id,text("authorId"),join,text("stageId"),
    instant("submittedAt"),text("previewUrl"),getBoolean("keepOnLeave") == true,
    getTimestamp("takenAt")?.let { Instant.ofEpochSecond(it.seconds,it.nanoseconds.toLong()) })

@OptIn(ExperimentalCoroutinesApi::class)
internal class TripReader(
    private val db: FirebaseFirestore, private val ref: DocumentReference, private val uid: String
) {
    private val tenures = ref.collection("tenures")
    private val names = mutableMapOf<String,String>()
    private suspend fun name(id: String): String = names[id] ?: ifAllowed {
        db.collection("users").document(id).get(Source.SERVER).await().text("displayName").ifBlank { id }
    }?.also { names[id] = it } ?: id

    private fun stages(me: TripMember) = ref.collection("stages").live().mapLatest { docs ->
        docs.map { doc ->
            val place = if (doc.instant("createdAt") < me.approved) "" else ifAllowed {
                doc.reference.collection("details").document("place").get(Source.SERVER).await().text("place")
            }.orEmpty()
            TripStage(doc.id,doc.text("name"),doc.text("day"),doc.getLong("position")!!.toInt(),place)
        }.sortedWith(compareBy<TripStage> { it.day }.thenBy { it.position })
    }

    private fun photos(me: TripMember, members: List<TripMember>, limit: Long) =
        tenures.live().flatMapLatest { joins ->
            mergeLists(joins.map { join ->
                val author = join.text("uid")
                val live = members.any { it.uid == author && it.active && it.joinId == join.id }
                val all = join.reference.collection("photos").whereEqualTo("state","active")
                    .whereGreaterThanOrEqualTo("submittedAt",Timestamp(me.approved.epochSecond,me.approved.nano))
                val allowed = if (live) all else all.whereEqualTo("keepOnLeave",true)
                allowed.orderBy("submittedAt",Query.Direction.DESCENDING).limit(limit).live()
                    .orDenied(emptyList()).map { docs -> docs.map { it.photo(join.id) } }
            })
        }

    private fun history(me: TripMember) = tenures.document(me.joinId).collection("grants").live()
        .flatMapLatest { docs ->
            mergeLists(docs.map { grant ->
                val author = grant.text("authorJoin")
                tenures.document(author).collection("photos").document(grant.id).liveDoc()
                    .orDenied(null).map { snap -> listOfNotNull(snap?.photo(author)) }
            }).onStart { emit(emptyList()) }
        }

    private fun approvals(me: TripMember): Flow<Pair<List<TripInvite>,List<Application>>> {
        if (!me.canApprove) return flowOf(emptyList<TripInvite>() to emptyList())
        return combine(db.collection("tripInvites").whereEqualTo("ownerId",uid).live(),
            ref.collection("joinRequests").whereEqualTo("status","pending").live()) { tickets, pending ->
            val links = tickets.filter { it.text("tripId") == ref.id }.map { it.ticket() }
            links to pending.map { req ->
                Application(req.id,req.text("joinId"),name(req.id),links.find { it.key == req.text("inviteId") })
            }
        }
    }

    fun observe(page: Int): Flow<TripAlbum?> {
        val size = 60L * page
        return ref.collection("members").live().flatMapLatest { docs ->
            val members = docs.map {
                TripMember(it.id,it.text("joinId"),it.text("role"),it.instant("approvedAt"),
                    it.getBoolean("active") == true, name(it.id))
            }
            val me = members.firstOrNull { it.uid == uid && it.active }
            if (me == null) return@flatMapLatest flowOf(null)
            combine(ref.liveDoc(),stages(me),photos(me,members,size+1),history(me),approvals(me)) {
                info, legs, current, older, admin ->
                val overflow = current.groupingBy { it.authorJoin }.eachCount().values.any { it > size }
                val grants = older.map { TripGrant(me.joinId,it.authorJoin,it.id) }.toSet()
                info?.let {
                    TripAlbum(it.info(),me,members.filter { m -> m.active },legs,
                        visibleTripPhotos(me,current+older,grants),admin.first,admin.second,overflow)
                }
            }.combine(tenures.document(me.joinId).collection("historyRequests").live()) { album, requests ->
                album?.copy(history=requests.map {
                    HistoryRequest(me.joinId,it.text("recipientJoin"),it.text("stageId"))
                })
            }.onStart { emit(null) }
        }
    }
}
