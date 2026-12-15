package vn.nhom2.lokap.data.repository

import com.google.android.gms.tasks.Task
import com.google.firebase.Timestamp
import com.google.firebase.firestore.*
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import vn.nhom2.lokap.core.notifications.PushTrigger
import vn.nhom2.lokap.data.remote.*
import vn.nhom2.lokap.domain.model.*
import vn.nhom2.lokap.domain.repository.*
import vn.nhom2.lokap.feature.chat.ChatThemeConfig

/** All content comes from Firestore listeners. No seeded users, messages or simulated replies. */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class FirestoreContentRepository @Inject constructor(
    private val dbLazy: dagger.Lazy<FirebaseFirestore>, private val auth: AuthRepository,
    private val push: PushTrigger,
    private val graph: FirestoreGraph
) : MessagingRepository, CommentRepository, NotificationRepository {
    private val db get() = dbLazy.get()
    private fun me() = auth.currentUser.value?.id ?: error("Bạn cần đăng nhập lại")
    private fun sessions() = auth.currentUser.map { it?.id }.distinctUntilChanged()
    private fun conversations() = db.collection("conversations")
    private fun messages(id: String) = conversations().document(id).collection("messages")
    private fun comments(id: String) = db.collection("posts").document(id).collection("comments")
    private fun notices(uid: String) = db.collection("users").document(uid).collection("notifications")
    private suspend fun user(id: String) = db.collection("users").document(id).get().await().toUser()
        ?: User(id = id, username = "", displayName = "Tài khoản đã xoá", avatarUrl = null, bio = "")
    /** Chỉ tải hồ sơ của id chưa có trong bộ nhớ đệm của flow (mỗi lượt vote/đọc không đọc lại mọi tác giả). */
    private suspend fun MutableMap<String, User>.loadMissing(ids: Collection<String>) {
        ids.distinct().filterNot { it in this }.forEach { put(it, user(it)) }
    }

    override fun observeInbox(): Flow<Result<List<Conversation>>> = sessions().flatMapLatest { uid ->
        if (uid == null) flowOf(Result.success(emptyList())) else conversations().whereArrayContains("members", uid).watch()
            // Chỉ dựng lại chatFlow khi tập cuộc trò chuyện đổi; readAt, tin mới đã có listener riêng trong từng chatFlow
            .map { docs -> docs.map { it.id }.toSet() }.distinctUntilChanged()
            .flatMapLatest { ids ->
                // Các dòng hộp thư chạy song song: dùng map an toàn luồng
                val profiles = java.util.concurrent.ConcurrentHashMap<String, User>()
                if (ids.isEmpty()) flowOf(emptyList()) else combine(ids.map { conversationId ->
                    inboxFlow(conversationId, uid, profiles)
                }) { chats -> chats.filterNotNull().sortedByDescending { it.lastMessageAt } }
            }.flowOn(Dispatchers.Default).asResults()
    }
    override fun observeChat(id: String): Flow<Result<ChatData>> = sessions().flatMapLatest { uid ->
        if (uid == null) flowOf(Result.success(ChatData(null, emptyList()))) else chatFlow(id, uid).flowOn(Dispatchers.Default).asResults()
    }
    // Tránh mất độ chính xác giữa hai tin cách nhau dưới một mili giây.
    private fun Timestamp.asInstant() = Instant.ofEpochSecond(seconds, nanoseconds.toLong())

    // Không dùng ảnh hoặc chú thích nhúng trong tin cũ. Chỉ dựng ảnh từ bản gốc
    // đã được server xác nhận, bỏ ngay khi bài bị ẩn, bị xóa hoặc mất quyền đọc.
    private fun watchReply(postId: String): Flow<DocumentSnapshot?> =
        db.collection(Fs.POSTS).document(postId).watch(MetadataChanges.INCLUDE)
            .map { snapshot ->
                snapshot.takeIf { !it.metadata.isFromCache && it.getString(Fs.STATUS) == Fs.ACTIVE }
            }
            .onStart { emit(null) }
            .catch { emit(null) }

    private fun chatFlow(id: String, uid: String): Flow<ChatData> = channelFlow {
        val messages = messages(id).orderBy("createdAt").watch(MetadataChanges.INCLUDE)
            .shareIn(this, SharingStarted.Lazily, replay = 1)
        val photos = messages.map { docs ->
            docs.mapNotNull { it.getString("replyTo.postId") }.filter { it.isNotBlank() && '/' !in it }.toSet()
        }.distinctUntilChanged().flatMapLatest { keys ->
            if (keys.isEmpty()) flowOf(emptyMap())
            else combine(keys.map(::watchReply)) { posts -> posts.filterNotNull().associateBy { it.id } }
        }
        combine(conversations().document(id).watch(), messages, photos) { conv, docs, current ->
            buildChat(id, uid, conv, docs, current)
        }.collect { send(it) }
    }

    private suspend fun buildChat(
        id: String, uid: String, conv: DocumentSnapshot, docs: List<DocumentSnapshot>,
        photos: Map<String, DocumentSnapshot>
    ): ChatData {
        if (!conv.exists()) return ChatData(null, emptyList())
        val members = (conv.get("members") as? List<*>)?.filterIsInstance<String>().orEmpty()
        val otherId = members.firstOrNull { it != uid } ?: return ChatData(null, emptyList())
        val readAt = conv.get("readAt") as? Map<*, *> ?: emptyMap<Any, Any>()
        val myRead = (readAt[uid] as? Timestamp)?.asInstant() ?: Instant.EPOCH
        val theirRead = (readAt[otherId] as? Timestamp)?.asInstant() ?: Instant.EPOCH
        val friend = user(otherId)
        val me = auth.currentUser.value?.takeIf { it.id == uid }
        val list = docs.map { d ->
            val created = d.getTimestamp("createdAt")?.asInstant() ?: Instant.now()
            val sender = d.getString("senderId").orEmpty()
            val photo = d.getString("replyTo.postId")?.let { photos[it] }?.let { original ->
                val authorId = original.getString(Fs.AUTHOR_ID)
                val author = if (authorId == otherId) friend else me
                if (author == null || authorId != author.id || authorId != d.getString("replyTo.authorId")) null
                else chatPhoto(original, author)
            }
            // Bản thân ảnh và lời trả lời ảnh dùng chung tham chiếu nhưng hiện theo hai cách khác nhau.
            val direct = photo != null && photo.audience == Audience.DIRECT &&
                sender == photo.author.id && d.id == directMessageId(photo.id)
            val body = when {
                direct -> null
                d.id.startsWith(DIRECT_MESSAGE_PREFIX) && !d.contains("replyTo") -> "Ảnh không còn khả dụng"
                else -> d.getString("body")
            }
            Message(
                id = d.id, conversationId = id, senderId = sender, body = body,
                replyToPost = if (direct) null else photo, attachedPost = if (direct) photo else null,
                createdAt = created,
                sendState = if (d.metadata.hasPendingWrites()) PostSendState.PENDING else PostSendState.SENT,
                seen = !created.isAfter(theirRead)
            )
        }
        return ChatData(Conversation(id, friend, docs.lastOrNull()?.getString("body").orEmpty(),
            list.lastOrNull()?.createdAt ?: conv.getTimestamp("createdAt")?.toDate()?.toInstant() ?: Instant.EPOCH,
            list.count { it.senderId != uid && it.createdAt.isAfter(myRead) },
            lastIncomingAt = list.lastOrNull { it.senderId != uid }?.createdAt), list)
    }
    /**
     * Một dòng của hộp thư: chỉ nghe tin cuối + các tin sau mốc đã đọc (tối đa [UNREAD_CAP]), không tải cả lịch sử
     * của mọi cuộc trò chuyện mỗi lần mở app (gói Spark chỉ có 50k lượt đọc/ngày).
     */
    private fun inboxFlow(id: String, uid: String, profiles: MutableMap<String, User>): Flow<Conversation?> =
        conversations().document(id).watch().flatMapLatest { conv ->
            val members = (conv.get("members") as? List<*>)?.filterIsInstance<String>().orEmpty()
            val otherId = members.firstOrNull { it != uid }
            if (!conv.exists() || otherId == null) return@flatMapLatest flowOf(null)
            val myRead = (conv.get("readAt") as? Map<*, *>)?.get(uid) as? Timestamp ?: Timestamp(0, 0)
            combine(
                messages(id).orderBy("createdAt").limitToLast(1).watch(),
                messages(id).whereEqualTo("senderId", otherId).whereGreaterThan("createdAt", myRead)
                    .orderBy("createdAt", Query.Direction.DESCENDING).limit(UNREAD_CAP).watch()
            ) { last, incoming ->
                profiles.loadMissing(listOf(otherId))
                val lastDoc = last.lastOrNull()
                fun DocumentSnapshot.at() = getTimestamp("createdAt")?.asInstant()
                Conversation(
                    id, profiles.getValue(otherId), lastDoc?.getString("body").orEmpty(),
                    lastDoc?.at() ?: conv.getTimestamp("createdAt")?.asInstant() ?: Instant.EPOCH,
                    incoming.size,
                    lastIncomingAt = incoming.firstOrNull()?.at()
                        ?: lastDoc?.takeIf { it.getString("senderId") != uid }?.at()
                )
            }
        }

    // Hội thoại vẫn tồn tại sau khi huỷ kết bạn. Mã hội thoại và mã quan hệ là cùng một cặp.
    // Gửi/xoá tin không đọc quan hệ từ máy chủ (mất mạng vẫn xếp hàng được): rules kiểm tra bạn bè và chặn lúc commit.
    private fun friendship(id: String) = db.collection(Fs.FRIENDSHIPS).document(id)

    /** Người còn lại của hội thoại, suy từ mã cặp (uidNhỏ_uidLớn) nên không cần mạng. */
    private fun peerOf(id: String, uid: String): String {
        val other = when {
            id.startsWith(uid + "_") -> id.removePrefix(uid + "_")
            id.endsWith("_" + uid) -> id.removeSuffix("_" + uid)
            else -> null
        }
        if (other.isNullOrBlank() || other == uid || Fs.pairId(uid, other) != id) throw AppException("Không thể nhắn tin cho người này")
        return other
    }

    /**
     * Chờ máy chủ xác nhận tối đa [WRITE_ACK_TIMEOUT_MS]. Mất mạng thì lệnh ghi vẫn nằm trong hàng đợi của Firestore
     * (tin hiện "Đang gửi", tự gửi khi có mạng) nên không giữ nút gửi chờ mãi.
     */
    private suspend fun Task<Void>.awaitOrQueued() {
        withTimeoutOrNull(WRITE_ACK_TIMEOUT_MS) { this@awaitOrQueued.await() }
    }

    override suspend fun openConversation(userId: String): Result<String> = call {
        db.ensureConversation(me(), userId).id
    }
    override suspend fun send(id: String, body: String, replyTo: Post?): Result<Unit> = call {
        val uid = me(); val text = validText(body)
        val other = peerOf(id, uid)
        val reply = replyTo?.let { photoReplyData(it.id) }
        val ref = messages(id).document()
        val commit = db.batch().apply {
            set(ref, messageData(uid, text, reply))
            set(notices(other).document("message_" + ref.id), notificationData("NEW_MESSAGE", uid, conversationId = id, sourceId = ref.id))
        }.commit()
        // Push chỉ gọi khi máy chủ đã nhận tin, kể cả khi tin xếp hàng lúc mất mạng rồi mới gửi được
        commit.addOnSuccessListener { push.notify(uid, other, "message_" + ref.id) }
        try {
            commit.awaitOrQueued()
        } catch (e: FirebaseFirestoreException) {
            // Rules từ chối: không còn là bạn hoặc một bên đã chặn
            if (e.isPermissionDenied) throw AppException("Không thể nhắn tin cho người này", cause = e)
            throw e
        }
    }
    private suspend fun photoReplyData(postId: String): Map<String, String> {
        val post = db.collection(Fs.POSTS).document(postId).get(Source.SERVER).await()
        val authorId = post.getString(Fs.AUTHOR_ID)
        require(post.getString(Fs.STATUS) == Fs.ACTIVE && authorId != null) { "Ảnh không còn tồn tại" }
        return mapOf("postId" to postId, "authorId" to authorId)
    }

    private fun chatPhoto(original: DocumentSnapshot, author: User): Post? {
        val image = original.getString(Fs.IMAGE_URL) ?: return null
        return Post(id = original.id, author = author,
            imageUrl = image, caption = original.getString(Fs.CAPTION),
            audience = if (original.getString(Fs.AUDIENCE) == "direct") Audience.DIRECT else Audience.FRIENDS,
            location = PostLocation(LocationLevel.COUNTRY, null, null, null, null, null, null, null, null),
            takenAt = original.getTimestamp(Fs.TAKEN_AT)?.asInstant() ?: Instant.EPOCH, publicVisibleAt = null,
            reactions = emptyList(), myReaction = null, sendState = PostSendState.SENT)
    }
    override suspend fun edit(id: String, messageId: String, body: String): Result<Unit> = call {
        val uid = me()
        val text = validText(body)
        db.runTransaction { tx ->
            tx.get(friendship(id)).requireMessagingPeer(uid)
            tx.update(messages(id).document(messageId), mapOf("body" to text, "updatedAt" to FieldValue.serverTimestamp()))
            Unit
        }.await()
    }
    override suspend fun delete(id: String, messageId: String): Result<Unit> = call {
        val other = peerOf(id, me())
        // Xoá luôn thông báo "tin nhắn mới" của người nhận trong cùng batch (rules cho phép cả khi thông báo đã bị xoá)
        db.batch().apply {
            delete(messages(id).document(messageId))
            delete(notices(other).document("message_$messageId"))
        }.commit().awaitOrQueued()
    }
    override suspend fun markRead(id: String, through: Instant): Result<Unit> = call {
        val uid = me()
        val ref = conversations().document(id)
        val cursor = Timestamp(through.epochSecond, through.nano)
        try {
            ref.update(FieldPath.of("readAt", uid), cursor).await()
        } catch (e: FirebaseFirestoreException) {
            // Một máy khác có thể đã xác nhận tin mới hơn trong lúc máy này mất mạng.
            if (!e.isPermissionDenied) throw e
            val latest = ref.get(Source.SERVER).await().get("readAt") as? Map<*, *>
            if ((latest?.get(uid) as? Timestamp)?.let { it >= cursor } != true) throw e
        }
        Unit
    }
    private fun preference(uid: String, id: String) = db.collection("users").document(uid).collection("chatPreferences").document(id)
    override fun observeTheme(id: String): Flow<ChatThemeConfig> = sessions().flatMapLatest { uid ->
        if (uid == null) flowOf(ChatThemeConfig()) else preference(uid, id).watch().map { d ->
            ChatThemeConfig(d.getString("presetId") ?: "LOKAP_PINK", d.getString("customWallpaperUri"), d.getString("wallpaperAlignment") ?: "CENTER")
        }.catch { emit(ChatThemeConfig()) }
    }
    override suspend fun saveTheme(id: String, theme: ChatThemeConfig): Result<Unit> = call {
        // Mất mạng: nền mới áp dụng ngay từ cache, ghi lên máy chủ khi có mạng (không giữ isSaving)
        preference(me(), id).set(mapOf("presetId" to theme.presetId, "customWallpaperUri" to theme.customWallpaperUri, "wallpaperAlignment" to theme.wallpaperAlignment)).awaitOrQueued()
    }
    // Ẩn cả bình luận và thông báo liên quan khi một bên chặn, không xóa lịch sử của tài khoản.
    private fun Query.visibleBy(uid: String, field: String): Flow<List<DocumentSnapshot>> =
        combine(watch(), graph.live.map { it?.takeIf { state -> state.uid == uid }?.excluded }
            .distinctUntilChanged()) { docs, hidden ->
            if (hidden == null) emptyList() else docs.filterNot { it.getString(field) in hidden }
        }

    override fun observeComments(postId: String): Flow<Result<List<PostComment>>> = sessions().flatMapLatest { uid ->
        // Hồ sơ tác giả giữ trong phạm vi flow: snapshot mới (vote, sửa) chỉ tải tác giả chưa có
        val authors = mutableMapOf<String, User>()
        if (uid == null) flowOf(Result.success(emptyList())) else comments(postId).orderBy("createdAt").visibleBy(uid, "authorId").map { docs ->
            authors.loadMissing(docs.mapNotNull { it.getString("authorId") })
            docs.map { d ->
                val votes = d.get("votes") as? Map<*, *> ?: emptyMap<Any, Any>()
                PostComment(d.id, authors.getValue(d.getString("authorId")!!), d.getString("content").orEmpty(), d.getString("parentId"),
                    d.getTimestamp("createdAt")?.toDate()?.toInstant() ?: Instant.now(),
                    votes.values.sumOf { (it as? Number)?.toInt() ?: 0 }, (votes[uid] as? Number)?.toInt() ?: 0)
            }
        }.flowOn(Dispatchers.Default).asResults()
    }
    // Cùng truy vấn với observeComments (trả lời nằm chung collection) nhưng chỉ đếm: không dựng PostComment, không tải tác giả
    override fun observeCommentCount(postId: String): Flow<Int> = sessions().flatMapLatest { uid ->
        if (uid == null) flowOf(0) else comments(postId).orderBy("createdAt").visibleBy(uid, "authorId").map { it.size }.catch { emit(0) }
    }.distinctUntilChanged()
    override suspend fun add(postId: String, content: String, parentId: String?): Result<Unit> = call {
        val uid = me(); val text = validText(content)
        val post = db.collection("posts").document(postId).get(Source.SERVER).await()
        val owner = post.getString("authorId") ?: error("Bài viết không còn tồn tại")
        val ref = comments(postId).document()
        db.batch().apply {
            set(ref, mapOf("authorId" to uid, "content" to text, "parentId" to parentId,
                "createdAt" to FieldValue.serverTimestamp(), "updatedAt" to FieldValue.serverTimestamp(), "votes" to emptyMap<String, Int>()))
            if (owner != uid) set(notices(owner).document("comment_" + ref.id), notificationData("COMMENT", uid, postId = postId, sourceId = ref.id))
        }.commit().await()
        if (owner != uid) push.notify(uid, owner, "comment_" + ref.id)
    }
    override suspend fun editComment(postId: String, id: String, content: String): Result<Unit> = call {
        comments(postId).document(id).update(mapOf("content" to validText(content), "updatedAt" to FieldValue.serverTimestamp())).await(); Unit
    }
    override suspend fun deleteComment(postId: String, id: String): Result<Unit> = call { comments(postId).document(id).delete().await(); Unit }
    override suspend fun vote(postId: String, id: String, up: Boolean): Result<Unit> = call {
        val uid = me(); val ref = comments(postId).document(id)
        db.runTransaction { tx ->
            val current = ((tx.get(ref).get("votes") as? Map<*, *>)?.get(uid) as? Number)?.toInt() ?: 0
            val requested = if (up) 1 else -1
            tx.update(ref, FieldPath.of("votes", uid), if (current == requested) FieldValue.delete() else requested)
        }.await(); Unit
    }
    override fun observeNotifications(): Flow<Result<List<AppNotification>>> = sessions().flatMapLatest { uid ->
        // Như bình luận: hồ sơ người gửi giữ trong phạm vi flow, chỉ tải id mới
        val actors = mutableMapOf<String, User>()
        if (uid == null) flowOf(Result.success(emptyList())) else notices(uid).orderBy("createdAt", Query.Direction.DESCENDING).limit(100)
            .visibleBy(uid, "actorId").map { docs ->
            actors.loadMissing(docs.mapNotNull { it.getString("actorId") })
            docs.mapNotNull { d ->
                val rawType = d.getString("type").orEmpty()
                // Địa danh bị ẩn hiện giống bài bị ẩn (cảnh báo, không có người gửi), chỉ khác chữ
                val type = (if (rawType == LANDMARK_HIDDEN) NotificationType.POST_HIDDEN
                    else runCatching { NotificationType.valueOf(rawType) }.getOrNull()) ?: return@mapNotNull null
                val actor = actors[d.getString("actorId")]
                val text = when (type) {
                    NotificationType.NEW_MESSAGE -> "đã gửi bạn một tin nhắn"
                    NotificationType.COMMENT -> "đã bình luận về bài viết của bạn"
                    NotificationType.FRIEND_REQUEST -> "đã gửi lời mời kết bạn"
                    NotificationType.FRIEND_ACCEPTED -> "đã chấp nhận lời mời kết bạn"
                    NotificationType.REACTION -> "đã bày tỏ cảm xúc về bài viết của bạn"
                    NotificationType.NEW_POST -> "đã chia sẻ một khoảnh khắc mới"
                    NotificationType.POST_HIDDEN -> if (rawType == LANDMARK_HIDDEN) "Địa danh bạn tạo đã bị ẩn vì bị nhiều người báo cáo"
                        else "Bài viết của bạn đã bị ẩn vì bị nhiều người báo cáo"
                    NotificationType.TWINSHOT_INVITE -> "mời bạn chụp TwinShot"
                    NotificationType.TWINSHOT_SCHEDULE -> "vừa cập nhật lịch TwinShot"
                    NotificationType.TWINSHOT_READY -> "đã sẵn sàng chụp TwinShot"
                }
                AppNotification(d.id, type, actor, d.getString("postId"), listOfNotNull(actor?.displayName, text).joinToString(" "),
                    d.getTimestamp("createdAt")?.toDate()?.toInstant() ?: Instant.now(), d.getBoolean("isRead") ?: false, d.getString("conversationId"))
            }
        }.flowOn(Dispatchers.Default).asResults()
    }
    // Huy hiệu chuông chỉ cần số chưa đọc: tối đa 100 (BadgeDot hiện "99+"), không dựng AppNotification
    override fun observeUnreadCount(): Flow<Int> = sessions().flatMapLatest { uid ->
        if (uid == null) flowOf(0) else notices(uid).whereEqualTo("isRead", false).limit(100).visibleBy(uid, "actorId").map { it.size }.catch { emit(0) }
    }.distinctUntilChanged()
    override suspend fun markNotificationRead(id: String, read: Boolean): Result<Unit> = call { notices(me()).document(id).update("isRead", read).await(); Unit }
    override suspend fun markAllRead(): Result<Unit> = call {
        notices(me()).whereEqualTo("isRead", false).get(Source.SERVER).await().documents.chunked(400).forEach { docs ->
            db.batch().apply { docs.forEach { update(it.reference, "isRead", true) } }.commit().await()
        }
    }
    override suspend fun deleteNotification(id: String): Result<Unit> = call { notices(me()).document(id).delete().await(); Unit }
    private fun validText(value: String): String = value.trim().also { require(it.isNotEmpty() && it.length <= 1000) { "Nội dung phải có từ 1 đến 1000 ký tự" } }
    private suspend fun <T> call(block: suspend () -> T): Result<T> = try { Result.success(block()) }
        catch (e: CancellationException) { throw e } catch (e: Exception) { Result.failure(e.toAppException()) }

    private companion object {
        /** Có mạng thì máy chủ trả lời (kể cả rules từ chối) trong khoảng này; quá hạn coi như đang xếp hàng. */
        const val WRITE_ACK_TIMEOUT_MS = 4_000L
        /** Hộp thư đếm tối đa chừng này tin chưa đọc mỗi cuộc trò chuyện (đủ để hiện "99+"). */
        const val UNREAD_CAP = 100L
    }
}

private fun DocumentSnapshot.requireMessagingPeer(uid: String): String {
    val members = (get(Fs.PAIR_USERS) as? List<*>)?.filterIsInstance<String>().orEmpty()
    val other = members.singleOrNull { it != uid }
    if (getString(Fs.STATUS) != Fs.ACCEPTED || other == null || uid !in members ||
        Fs.pairId(uid, other) != id
    ) throw AppException("Không thể nhắn tin cho người này")
    return other
}

private suspend fun FirebaseFirestore.ensureConversation(
    uid: String, userId: String, directPostId: String? = null
): DocumentReference {
    require(userId != uid) { "Hãy chọn một người bạn để nhắn tin" }
    val id = Fs.pairId(uid, userId)
    val ref = collection("conversations").document(id)
    runTransaction { tx ->
        val link = tx.get(collection(Fs.FRIENDSHIPS).document(id))
        require(link.requireMessagingPeer(uid) == userId)
        if (directPostId != null) {
            // Khi thử lại sau khi huỷ và kết bạn lại, không gửi ảnh thuộc lần kết bạn cũ.
            val post = tx.get(collection(Fs.POSTS).document(directPostId))
            val since = link.getTimestamp(Fs.ACCEPTED_AT)
            require(post.getString(Fs.AUTHOR_ID) == uid && post.getString(Fs.AUDIENCE) == "direct" &&
                post.getString(Fs.RECIPIENT_ID) == userId && post.getString(Fs.STATUS) == Fs.ACTIVE &&
                userId in (post.get(Fs.VIEWER_IDS) as? List<*>).orEmpty() &&
                (since == null || requireNotNull(post.getTimestamp(Fs.CREATED_AT)) >= since))
        }
        if (!tx.get(ref).exists()) tx.set(ref, mapOf("members" to listOf(uid, userId).sorted(),
            "createdAt" to FieldValue.serverTimestamp(), "readAt" to emptyMap<String, Any>()))
    }.await()
    return ref
}

private fun messageData(uid: String, body: String, reply: Map<String, String>?) = buildMap<String, Any> {
    put("senderId", uid)
    put("body", body)
    put("createdAt", FieldValue.serverTimestamp())
    put("updatedAt", FieldValue.serverTimestamp())
    if (reply != null) put("replyTo", reply)
}

private const val DIRECT_MESSAGE_PREFIX = "direct_"
private fun directMessageId(postId: String) = DIRECT_MESSAGE_PREFIX + postId

/** Rules yêu cầu cả bài và hội thoại đã tồn tại trước khi tạo tin. Worker có thể chạy lại sau mỗi bước. */
internal suspend fun FirebaseFirestore.sendDirectPhoto(
    uid: String, recipientId: String, postId: String, push: PushTrigger
) {
    val chat = ensureConversation(uid, recipientId, postId)
    val message = chat.collection("messages").document(directMessageId(postId))
    val notice = collection(Fs.USERS).document(recipientId).collection("notifications").document("message_${message.id}")
    val sent = runTransaction { tx ->
        if (tx.get(message).exists()) return@runTransaction false
        val reply = mapOf("postId" to postId, "authorId" to uid)
        tx.set(message, messageData(uid, "Đã gửi một ảnh", reply))
        tx.set(notice, notificationData("NEW_MESSAGE", uid, conversationId = chat.id, sourceId = message.id))
        true
    }.await()
    if (sent) push.notify(uid, recipientId, notice.id)
}

internal fun notificationData(type: String, actorId: String, postId: String? = null, conversationId: String? = null, sourceId: String): Map<String, Any?> =
    mapOf("type" to type, "actorId" to actorId, "postId" to postId, "conversationId" to conversationId,
        "sourceId" to sourceId, "createdAt" to FieldValue.serverTimestamp(), "isRead" to false)
// Mặc định bỏ sự kiện chỉ đổi metadata; ai đọc metadata (hasPendingWrites, isFromCache) thì truyền INCLUDE.
// conflate: người nhận chỉ cần snapshot mới nhất, trySend không bao giờ rơi khi người nhận chậm
internal fun Query.watch(meta: MetadataChanges = MetadataChanges.EXCLUDE): Flow<List<DocumentSnapshot>> = callbackFlow {
    val listener = addSnapshotListener(meta) { snap, error ->
        if (error != null) close(error) else if (snap != null) trySend(snap.documents)
    }
    awaitClose { listener.remove() }
}.conflate()
internal fun DocumentReference.watch(meta: MetadataChanges = MetadataChanges.EXCLUDE): Flow<DocumentSnapshot> = callbackFlow {
    val listener = addSnapshotListener(meta) { snap, error ->
        if (error != null) close(error) else if (snap != null) trySend(snap)
    }
    awaitClose { listener.remove() }
}.conflate()
private const val LANDMARK_HIDDEN = "LANDMARK_HIDDEN"

private fun <T> Flow<T>.asResults(): Flow<Result<T>> = map { Result.success(it) }.catch { emit(Result.failure(it.toAppException())) }
