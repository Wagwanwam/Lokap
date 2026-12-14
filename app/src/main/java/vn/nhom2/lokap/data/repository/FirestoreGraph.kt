package vn.nhom2.lokap.data.repository

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.*
import vn.nhom2.lokap.di.ApplicationScope
import vn.nhom2.lokap.domain.repository.AuthRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.tasks.await
import vn.nhom2.lokap.data.local.SessionPrefs
import vn.nhom2.lokap.data.remote.Fs
import vn.nhom2.lokap.data.remote.isPermissionDenied
import vn.nhom2.lokap.data.remote.toAuthorMap
import vn.nhom2.lokap.data.remote.toUser
import vn.nhom2.lokap.domain.model.Audience
import vn.nhom2.lokap.domain.model.User

/**
 * Quan hệ bạn bè / chặn trên Firestore và danh sách người xem của bài (viewerIds).
 *
 * Firestore không join được như Postgres, và Security Rules không lọc được danh sách theo bảng khác,
 * nên mỗi bài lưu sẵn `viewerIds` = tác giả + bạn bè (hoặc + người nhận với bài gửi riêng).
 * Rules chỉ cho đọc khi `uid in viewerIds` → feed Bạn bè là 1 truy vấn `array-contains`.
 * Khi đổi danh sách bạn, chỉ thu hồi quyền cũ, không chia sẻ ngược cho bạn mới.
 */
@Singleton
class FirestoreGraph @Inject constructor(
    private val dbLazy: dagger.Lazy<FirebaseFirestore>,
    private val prefs: SessionPrefs,
    private val auth: AuthRepository,
    @ApplicationScope scope: CoroutineScope
) {
    private val db: FirebaseFirestore get() = dbLazy.get()

    private fun friendships(uid: String) =
        db.collection(Fs.FRIENDSHIPS).whereArrayContains(Fs.PAIR_USERS, uid)

    private fun outgoing(uid: String) = db.collection(Fs.BLOCKS).whereEqualTo(Fs.BLOCKER, uid)
    private fun exclusions(uid: String) = db.collection(Fs.FEED_EXCLUSIONS).whereArrayContains(Fs.PAIR_USERS, uid)

    internal data class Relations(
        val uid: String,
        val links: List<DocumentSnapshot>,
        val blockedByMe: Set<String>,
        val excluded: Set<String>,
        val friends: Friends
    )

    private fun relations(
        uid: String, links: List<DocumentSnapshot>, mine: List<DocumentSnapshot>, pairs: List<DocumentSnapshot>
    ): Relations {
        val blocked = mine.mapNotNull { it.getString(Fs.BLOCKED) }.toSet()
        val hidden = blocked + pairs.mapNotNull { otherUser(it, uid) }
        val active = links.filter { otherUser(it, uid) !in hidden }
        return Relations(uid, active, blocked, hidden, Friends(acceptedSince(uid, active), true))
    }

    // Mỗi phiên dùng chung ba listener. Cache thiếu quan hệ chặn không được làm hiện lại bài cũ.
    // Khi mất kết nối tạm thời, giữ bản đã xác nhận gần nhất trong bộ nhớ của phiên.
    @OptIn(ExperimentalCoroutinesApi::class)
    internal val live = auth.currentUser.map { it?.id }.distinctUntilChanged()
        .flatMapLatest { uid ->
            if (uid == null) flowOf(null) else combine(
                friendships(uid).confirmedDocuments(), outgoing(uid).confirmedDocuments(),
                exclusions(uid).confirmedDocuments()
            ) { links, mine, pairs -> relations(uid, links, mine, pairs) }
                .onStart<Relations?> { emit(null) }.retryListen(fallback = null)
        }.stateIn(scope, SharingStarted.Eagerly, null)

    internal suspend fun currentRelations(uid: String): Relations = relations(
        uid, friendships(uid).get(Source.SERVER).await().documents,
        outgoing(uid).get(Source.SERVER).await().documents, exclusions(uid).get(Source.SERVER).await().documents
    )

    private fun Query.confirmedDocuments(): Flow<List<DocumentSnapshot>> = callbackFlow {
        val listener = addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
            if (error != null) close(error)
            else if (snapshot != null && !snapshot.metadata.isFromCache && !snapshot.metadata.hasPendingWrites()) {
                trySend(snapshot.documents)
            }
        }
        awaitClose { listener.remove() }
    }.conflate()

    private fun acceptedSince(uid: String, docs: List<DocumentSnapshot>) =
        docs.filter { it.getString(Fs.STATUS) == Fs.ACCEPTED }
            .mapNotNull { doc -> otherUser(doc, uid)?.let { it to doc.getTimestamp(Fs.ACCEPTED_AT) } }
            .toMap()

    internal data class Friends(val since: Map<String, Timestamp?>, val confirmed: Boolean) {
        val ids get() = since.keys.toList()
    }

    internal suspend fun friends(uid: String, source: Source = Source.DEFAULT): Friends {
        val snapshot = friendships(uid).get(source).await()
        val since = acceptedSince(uid, snapshot.documents)
        return Friends(since, !snapshot.metadata.isFromCache && !snapshot.metadata.hasPendingWrites())
    }

    suspend fun friendIds(uid: String): List<String> = friends(uid).ids

    suspend fun blockedIds(uid: String): Set<String> =
        outgoing(uid).get(Source.SERVER).await().documents.mapNotNull { it.getString(Fs.BLOCKED) }.toSet() +
            exclusions(uid).get(Source.SERVER).await().documents.mapNotNull { otherUser(it, uid) }

    fun otherUser(friendship: DocumentSnapshot, me: String): String? =
        (friendship.get(Fs.PAIR_USERS) as? List<*>)?.filterIsInstance<String>()?.firstOrNull { it != me }

    /** Huỷ kết bạn / chặn: bỏ [other] khỏi bài của mình và bỏ mình khỏi bài của [other]. */
    suspend fun detachViewers(me: String, other: String) {
        val mine = db.collection(Fs.POSTS)
            .whereEqualTo(Fs.AUTHOR_ID, me)
            .whereArrayContains(Fs.VIEWER_IDS, other)
            .get().await().documents
        // Rules chỉ cho đọc bài đang active của người khác → truy vấn phải có điều kiện status
        val theirs = db.collection(Fs.POSTS)
            .whereEqualTo(Fs.AUTHOR_ID, other)
            .whereArrayContains(Fs.VIEWER_IDS, me)
            .whereEqualTo(Fs.STATUS, Fs.ACTIVE)
            .get().await().documents
        commitUpdates(
            mine.map { it.reference to mapOf(Fs.VIEWER_IDS to FieldValue.arrayRemove(other)) } +
                theirs.map { it.reference to mapOf(Fs.VIEWER_IDS to FieldValue.arrayRemove(me)) }
        )
        prefs.reconciledFingerprint = null
    }

    internal suspend fun reconcileMyPosts(me: User, friends: Friends) {
        if (!friends.confirmed) return
        // Rules so bản chụp tác giả với hồ sơ trên server; hồ sơ trong máy có thể cũ (đổi tên ở máy khác)
        val author = (serverProfile(me.id) ?: return).toAuthorMap()
        // Tính cả thời điểm kết bạn lại. Đổi phiên bản để rà soát bài đã được mở rộng bởi app cũ.
        val fingerprint = "v2|" + listOf(me.id, friends.since.toSortedMap(), author).hashCode()
        if (prefs.reconciledFingerprint == fingerprint) return

        val query = db.collection(Fs.POSTS).whereEqualTo(Fs.AUTHOR_ID, me.id).limit(BATCH_LIMIT.toLong())
        var page = query.get(Source.SERVER).await()
        while (true) {
            if (page.metadata.hasPendingWrites()) return
            val updates = page.documents.mapNotNull { doc ->
                if (doc.getString(Fs.STATUS) == "deleting") return@mapNotNull null
                val change = mutableMapOf<String, Any>()
                val current = (doc.get(Fs.VIEWER_IDS) as? List<*>)?.filterIsInstance<String>().orEmpty()
                val direct = doc.getString(Fs.AUDIENCE) == Audience.DIRECT.name.lowercase()
                val revoke = viewersToRevoke(
                    current, me.id, friends.since, doc.getTimestamp(Fs.CREATED_AT),
                    if (direct) doc.getString(Fs.RECIPIENT_ID).orEmpty() else null
                )
                // arrayRemove không thể thêm lại người vừa tự rút khỏi bài ở máy khác.
                if (revoke.isNotEmpty()) change[Fs.VIEWER_IDS] = FieldValue.arrayRemove(*revoke.toTypedArray())
                if (doc.get(Fs.AUTHOR) != author) change[Fs.AUTHOR] = author
                change.takeIf { it.isNotEmpty() }?.let { doc.reference to it }
            }
            commitUpdates(updates)
            if (page.size() < BATCH_LIMIT) break
            page = query.startAfter(page.documents.last()).get(Source.SERVER).await()
        }
        prefs.reconciledFingerprint = fingerprint
    }

    /** Hồ sơ công khai đọc thẳng từ server: nguồn của bản chụp `author` trên bài (rules so khớp). */
    suspend fun serverProfile(uid: String): User? =
        db.collection(Fs.USERS).document(uid).get(Source.SERVER).await().toUser()

    /** Ghi nhiều update, mỗi batch tối đa 500 thao tác (giới hạn của Firestore). */
    suspend fun commitUpdates(updates: List<Pair<DocumentReference, Map<String, Any>>>) {
        updates.chunked(BATCH_LIMIT).forEach { chunk ->
            val batch = db.batch()
            chunk.forEach { (ref, data) -> batch.update(ref, data) }
            batch.commit().await()
        }
    }

    private companion object {
        const val BATCH_LIMIT = 450
    }
}

/** Bài cũ chỉ còn người được chọn lúc gửi và đã là bạn tại thời điểm đăng. */
internal fun viewersToRevoke(
    current: List<String>,
    authorId: String,
    friendsSince: Map<String, Timestamp?>,
    postedAt: Timestamp?,
    directRecipient: String?
): List<String> = current.filter { id ->
    val acceptedAt = friendsSince[id]
    id != authorId && (id !in friendsSince ||
        (directRecipient != null && id != directRecipient) ||
        (postedAt != null && acceptedAt != null && acceptedAt > postedAt))
}


/** Chỉ xóa cặp ẩn nếu không còn chặn chiều ngược. Rules kiểm tra trạng thái sau cùng của cả lô. */
internal suspend fun FirebaseFirestore.removeBlock(me: String, other: String) {
    val mine = collection(Fs.BLOCKS).document(Fs.blockId(me, other))
    val exclusion = collection(Fs.FEED_EXCLUSIONS).document(Fs.pairId(me, other))
    try {
        batch().delete(mine).delete(exclusion).commit().await()
    } catch (e: Exception) {
        if (!e.isPermissionDenied) throw e
        // Khi người kia vẫn chặn, chỉ được gỡ chiều của mình. Không đọc danh sách chặn của họ.
        mine.delete().await()
    }
}
