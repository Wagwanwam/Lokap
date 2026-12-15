package vn.nhom2.lokap.data.collab

import com.google.firebase.firestore.*
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.tasks.await
import vn.nhom2.lokap.domain.collab.*

/**
 * 15/12: hiện bộ đệm trước rồi cập nhật khi máy chủ trả lời (người dùng chọn đổi lấy tốc độ: người vừa bị xoá
 * khỏi nhóm có thể thấy bản cũ vài giây, tới khi máy chủ từ chối thì màn tự đóng).
 */
private fun Query.snapshots() = callbackFlow<List<DocumentSnapshot>> {
    val listener = addSnapshotListener { snap, error ->
        when {
            error != null -> close(error)
            snap != null -> trySend(snap.documents)
        }
    }
    awaitClose { listener.remove() }
}.conflate()

/** null = tài liệu không tồn tại. */
private fun DocumentReference.snapshots() = callbackFlow<DocumentSnapshot?> {
    val listener = addSnapshotListener { snap, error ->
        when {
            error != null -> close(error)
            snap != null -> trySend(snap.takeIf { it.exists() })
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

private fun DocumentSnapshot.member() = TripMember(id,text("joinId"),text("role"),instant("approvedAt"),
    getBoolean("active") == true)

/** Tên hiển thị và địa điểm chặng ít đổi: nhớ suốt phiên chạy app để lần mở sau không hỏi lại. */
private val knownNames = ConcurrentHashMap<String,String>()
private val knownPlaces = ConcurrentHashMap<String,String>()

private class PhotoPage(val photos: List<TripPhoto>, val more: Boolean)

@OptIn(ExperimentalCoroutinesApi::class)
internal class TripReader(
    private val db: FirebaseFirestore, private val ref: DocumentReference, private val uid: String
) {
    private val tenures = ref.collection("tenures")

    /** Phát ngay tên đã biết, rồi hỏi song song những tên còn thiếu và phát lại. */
    private fun names(ids: Flow<Set<String>>): Flow<Map<String,String>> = ids.distinctUntilChanged().transformLatest { set ->
        emit(knownNames.filterKeys { it in set })
        val missing = set.filterNot { knownNames.containsKey(it) }
        if (missing.isEmpty()) return@transformLatest
        coroutineScope {
            missing.map { id ->
                async {
                    ifAllowed { db.collection("users").document(id).get().await() }
                        ?.text("displayName")?.takeIf { it.isNotBlank() }?.let { knownNames[id] = it }
                }
            }.awaitAll()
        }
        emit(knownNames.filterKeys { it in set })
    }

    private fun stages() = ref.collection("stages").snapshots().transformLatest { docs ->
        fun build() = docs.map { doc ->
            TripStage(doc.id,doc.text("name"),doc.text("day"),(doc.getLong("position") ?: 0L).toInt(),
                knownPlaces[doc.reference.path].orEmpty())
        }.sortedWith(compareBy<TripStage> { it.day }.thenBy { it.position })
        emit(build())
        val missing = docs.filterNot { knownPlaces.containsKey(it.reference.path) }
        if (missing.isEmpty()) return@transformLatest
        coroutineScope {
            missing.map { doc ->
                async {
                    val place = ifAllowed {
                        doc.reference.collection("details").document("place").get().await().text("place")
                    }
                    if (place != null) knownPlaces[doc.reference.path] = place
                }
            }.awaitAll()
        }
        emit(build())
    }

    /** Mỗi lần vào nhóm (tenure) một truy vấn. Người đã rời chỉ còn ảnh tự chọn giữ lại (rules ép keepOnLeave). */
    private fun photos(members: Flow<List<TripMember>>, pages: Flow<Int>) =
        combine(tenures.snapshots(),members,pages) { joins, list, page ->
            val current = list.filter { it.active }.map { it.joinId }.toSet()
            joins.map { it.id to (it.id in current) } to page
        }.distinctUntilChanged().flatMapLatest { (joins, page) ->
            val size = 60L * page
            mergeLists(joins.map { (join, live) ->
                val all = tenures.document(join).collection("photos").whereEqualTo("state","active")
                val allowed = if (live) all else all.whereEqualTo("keepOnLeave",true)
                allowed.orderBy("submittedAt",Query.Direction.DESCENDING).limit(size+1).snapshots()
                    .orDenied(emptyList()).map { docs -> docs.map { it.photo(join) } }
            }).map { list -> PhotoPage(list,list.groupingBy { it.authorJoin }.eachCount().values.any { it > size }) }
        }

    /** Yêu cầu kiểu cũ còn chờ duyệt, chỉ chủ album thấy. */
    private fun requests(members: Flow<List<TripMember>>) =
        members.map { list -> list.any { it.uid == uid && it.canApprove } }.distinctUntilChanged().flatMapLatest { owner ->
            if (!owner) flowOf(emptyList())
            else ref.collection("joinRequests").whereEqualTo("status","pending").snapshots().map { docs ->
                docs.map { Application(it.id,it.text("joinId"),"Thành viên") }
            }
        }

    /**
     * Mở mọi luồng cùng lúc thay vì chờ danh sách thành viên rồi mới mở album, chặng, ảnh (trước 15/12 là
     * 4–8 vòng mạng nối nhau, kèm hỏi tên từng người một).
     */
    fun observe(pages: Flow<Int>): Flow<TripAlbum?> {
        // Cùng một truy vấn nghe nhiều lần thì SDK gộp về một target, không tốn thêm vòng mạng.
        val members = ref.collection("members").snapshots().map { docs -> docs.map { it.member() } }
        val asks = requests(members)
        val names = names(members.combine(asks) { list, pending -> (list.map { it.uid } + pending.map { it.uid }).toSet() })
        return combine(listOf(ref.snapshots(),members,stages(),photos(members,pages),asks,names)) { parts ->
            @Suppress("UNCHECKED_CAST")
            val page = parts[3] as PhotoPage
            @Suppress("UNCHECKED_CAST")
            assembleTripAlbum(uid,(parts[0] as DocumentSnapshot?)?.info(),parts[1] as List<TripMember>,
                parts[2] as List<TripStage>,page.photos,parts[4] as List<Application>,
                parts[5] as Map<String,String>,page.more)
        }
    }
}
