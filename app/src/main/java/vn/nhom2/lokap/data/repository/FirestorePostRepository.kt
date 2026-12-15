package vn.nhom2.lokap.data.repository

import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.Date
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import vn.nhom2.lokap.data.worker.canUploadAs
import vn.nhom2.lokap.domain.model.POST_CAPTION_MAX_LENGTH
import vn.nhom2.lokap.domain.model.POST_VOICE_MAX_MS
import vn.nhom2.lokap.domain.model.POST_VOICE_MIN_MS
import vn.nhom2.lokap.domain.model.limitPostCaption
import vn.nhom2.lokap.data.local.ReportedPostStore
import vn.nhom2.lokap.data.location.ProvinceCatalog
import javax.inject.Provider
import javax.inject.Singleton
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import vn.nhom2.lokap.data.remote.RelayClient
import vn.nhom2.lokap.core.image.ImageProcessor
import vn.nhom2.lokap.core.image.StampRenderer
import vn.nhom2.lokap.core.notifications.PushTrigger
import vn.nhom2.lokap.data.local.LocalCache
import vn.nhom2.lokap.data.local.PostDao
import vn.nhom2.lokap.data.local.PostEntity
import vn.nhom2.lokap.data.local.RefreshThrottles
import vn.nhom2.lokap.data.remote.CloudinaryUploader
import vn.nhom2.lokap.data.remote.Fs
import vn.nhom2.lokap.data.remote.UploadedImage
import vn.nhom2.lokap.data.remote.isPermissionDenied
import vn.nhom2.lokap.data.remote.isRetryable
import vn.nhom2.lokap.data.remote.toAppException
import vn.nhom2.lokap.data.remote.toAuthorMap
import vn.nhom2.lokap.data.remote.toUser
import vn.nhom2.lokap.data.worker.UploadPostWorker
import vn.nhom2.lokap.domain.model.Audience
import vn.nhom2.lokap.domain.model.Landmark
import vn.nhom2.lokap.domain.model.LocationLevel
import vn.nhom2.lokap.domain.model.Post
import vn.nhom2.lokap.domain.model.PostLocation
import vn.nhom2.lokap.domain.model.PostSendState
import vn.nhom2.lokap.domain.model.Reaction
import vn.nhom2.lokap.domain.model.RepostState
import vn.nhom2.lokap.domain.model.User
import vn.nhom2.lokap.domain.repository.AppException
import vn.nhom2.lokap.domain.repository.AuthRepository
import vn.nhom2.lokap.domain.repository.PostDraft
import vn.nhom2.lokap.domain.repository.PostRepository
import vn.nhom2.lokap.domain.repository.UnsyncedPosts

/** Số cảm xúc theo emoji, lưu trong Room dạng JSON. */
@Serializable
internal data class ReactionCount(val emoji: String, val count: Int)

/**
 * Bài đăng trên Firestore, ảnh trên Cloudinary, cache bằng Room.
 * Đọc: truy vấn khớp đúng Security Rules (rules không lọc hộ, truy vấn sai là bị từ chối cả danh sách):
 * - feed Bạn bè theo từng tác giả và mốc kết bạn: `viewerIds array-contains uid` + `status == active`;
 * - Khám phá theo nhóm tác giả chưa bị chặn: `audience == public` + `status == active` + `publicVisibleAt <= giờ hiện tại`.
 * Ghi: tạo bài ở UploadPostWorker (upload Cloudinary → ghi Firestore), sửa/xoá/cảm xúc/báo cáo ghi thẳng.
 * Đăng lại: `posts/{id}/reposts/{uid}`; feed bạn bè hỏi nhóm "reposts" theo uid của mình + bạn bè.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class FirestorePostRepository @Inject constructor(
    private val dbLazy: dagger.Lazy<FirebaseFirestore>,
    private val dao: PostDao,
    private val auth: AuthRepository,
    private val graph: FirestoreGraph,
    private val cloudinary: CloudinaryUploader,
    private val localCache: LocalCache,
    private val workManager: Provider<WorkManager>,
    private val imageProcessor: ImageProcessor,
    private val refreshThrottles: RefreshThrottles,
    private val push: PushTrigger,
    private val reportedPosts: ReportedPostStore,
    private val relay: RelayClient? = null
) : PostRepository, PostUploader {

    private val db: FirebaseFirestore get() = dbLazy.get()
    private val posts get() = db.collection(Fs.POSTS)
    private val mutations = PostMutationLocks()
    private val flushScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    // Ngăn một lượt tải feed đã bắt đầu trước khi xoá chèn lại bài vừa được xác nhận xoá.
    private val cacheWrites = Mutex()
    private val removedIds = LinkedHashSet<String>()
    @Volatile private var resumedUploadsFor: String? = null
    @Volatile private var ownHistorySyncedFor: String? = null
    private val json = Json { ignoreUnknownKeys = true }
    private val publicMargin = PublicCutoffMargin()

    private val currentUid: Flow<String?> = auth.currentUser.map { it?.id }.distinctUntilChanged()

    // Lọc ngay lúc hiển thị, kể cả khi Room còn bài cũ hoặc một lượt tải trước khi chặn về muộn.
    private val visibility = combine(currentUid, graph.live) { uid, latest ->
        val state = latest?.takeIf { it.uid == uid }
        FeedVisibility(uid, state?.friends?.since?.mapValues { it.value?.toDate()?.time },
            state?.excluded.orEmpty())
    }.distinctUntilChanged()

    private fun Flow<List<PostEntity>>.visiblePosts(friendFeed: Boolean = false) =
        combine(distinctUntilChanged(), visibility) { list, access ->
            list.filter { access.canSee(it, friendFeed) }.map { it.toDomain() }
        }.flowOn(Dispatchers.Default)

    // Room truy vấn lại sau mỗi lần ghi bảng posts: bỏ kết quả trùng, giải mã JSON từng bài ngoài luồng chính
    override val friendFeed: Flow<List<Post>> = dao.observeFriendFeed().visiblePosts(friendFeed = true)

    override val publicPosts: Flow<List<Post>> = dao.observePublicFeed().visiblePosts()

    override val ownPosts: Flow<List<Post>> = currentUid.flatMapLatest { uid ->
        if (uid == null) flowOf(emptyList()) else dao.observeByAuthor(uid).visiblePosts()
    }

    /** users/{uid}/saved/{postId}: chỉ chủ đọc / ghi (rules), doc chỉ có createdAt. */
    private fun savedRef(uid: String) = db.collection(Fs.USERS).document(uid).collection(Fs.SAVED)

    override val savedPosts: Flow<List<Post>> =
        visibility.map { it.uid to it.ready }.distinctUntilChanged().flatMapLatest { (me, ready) ->
            if (me == null || !ready) {
                flowOf(emptyList())
            } else {
                savedRef(me).orderBy(Fs.CREATED_AT, Query.Direction.DESCENDING).limit(USER_POSTS_LIMIT).watch()
                    .map { docs -> docs.map { it.id } }
                    .retryListen(fallback = emptyList())
                    .distinctUntilChanged()
                    .flatMapLatest { ids ->
                        flow {
                            // Bài chưa có trên máy: đọc từ server (đã xoá / bị ẩn / hết quyền xem thì bỏ qua)
                            try {
                                cacheMissingPosts(ids, me)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                            }
                            emitAll(observeInOrder(ids))
                        }
                    }
                    .catch { emit(emptyList()) }
            }
        }.flowOn(Dispatchers.Default)

    override fun observeSaved(postId: String): Flow<Boolean> =
        currentUid.flatMapLatest { me ->
            if (me == null) flowOf(false)
            else savedRef(me).document(postId).watch().map { it.exists() }.retryListen(fallback = false)
        }.distinctUntilChanged()

    override suspend fun setSaved(postId: String, saved: Boolean): Result<Unit> = appCall {
        val me = requireMe()
        val ref = savedRef(me.id).document(postId)
        if (saved) {
            ref.set(mapOf(Fs.CREATED_AT to FieldValue.serverTimestamp())).await()
        } else {
            ref.delete().await()
        }
    }

    /** 1 lượt đăng lại trong feed bạn bè: giữ trong bộ nhớ, tải lại cùng refreshFeeds (bài thì nằm trong Room). */
    private data class RepostRef(val postId: String, val by: User, val at: Long)

    /** Chủ tài khoản + danh sách: đăng nhập tài khoản khác thì không hiện danh sách cũ. */
    private val repostRefs = MutableStateFlow<Pair<String?, List<RepostRef>>>(null to emptyList())

    override val friendReposts: Flow<List<Post>> =
        combine(repostRefs, visibility) { (owner, refs), access ->
            access to if (owner != null && owner == access.uid) refs.filter { access.canSeeReposter(it.by.id) }
                else emptyList()
        }.distinctUntilChanged()
            .flatMapLatest { (access, refs) ->
                if (refs.isEmpty()) {
                    flowOf(emptyList())
                } else {
                    dao.observeByIds(refs.map { it.postId }.distinct()).distinctUntilChanged().map { entities ->
                        val byId = entities.associateBy { it.id }
                        refs.mapNotNull { ref ->
                            byId[ref.postId]?.takeIf { access.canSee(it) }?.toDomain()?.copy(repostedBy = ref.by, repostedAt = Instant.ofEpochMilli(ref.at))
                        }
                    }
                }
            }.flowOn(Dispatchers.Default)

    override fun observeRepostedPosts(userId: String): Flow<List<Post>> =
        visibility.flatMapLatest { access ->
            val me = access.uid
            if (me == null || userId in access.excluded || !access.ready) {
                flowOf(emptyList())
            } else {
                repostsBy(listOf(userId)).limit(USER_POSTS_LIMIT).watch()
                    .map { docs -> docs.mapNotNull { it.repostedPostId() }.distinct() }
                    // Index nhóm "reposts" đang build / lỗi tạm: hiện rỗng rồi tự nghe lại, không đứng im tới khi mở lại app
                    .retryListen(fallback = emptyList())
                    .distinctUntilChanged()
                    .flatMapLatest { ids ->
                        flow {
                            // Bài chưa có trong máy: đọc từ server (đã xoá / bị ẩn thì bỏ); lỗi mạng thì hiện bài đã có
                            try {
                                cacheMissingPosts(ids, me)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                            }
                            emitAll(observeInOrder(ids))
                        }
                    }
                    .catch { emit(emptyList()) }
            }
        }.flowOn(Dispatchers.Default)

    override fun observeRepostState(postId: String): Flow<RepostState> =
        currentUid.flatMapLatest { me ->
            if (me == null) {
                flowOf(RepostState())
            } else {
                combine(posts.document(postId).collection(Fs.REPOSTS).watch(), visibility) { docs, access ->
                    if (!access.ready) RepostState() else RepostState(
                        count = docs.count { it.id !in access.excluded }, isMine = docs.any { it.id == me })
                }
                    .retryListen(fallback = RepostState())
            }
        }.distinctUntilChanged()

    override suspend fun setReposted(postId: String, reposted: Boolean): Result<Unit> = appCall {
        val me = requireMe()
        val ref = posts.document(postId).collection(Fs.REPOSTS).document(me.id)
        val before = repostRefs.value
        // Tab Bạn bè đổi ngay (ảnh mình vừa đăng lại lên đầu); lỗi thì trả lại
        repostRefs.update { (owner, refs) ->
            val rest = (if (owner == me.id) refs else emptyList()).filterNot { it.postId == postId && it.by.id == me.id }
            me.id to if (reposted) listOf(RepostRef(postId, me, System.currentTimeMillis())) + rest else rest
        }
        try {
            if (reposted) {
                ref.set(mapOf(Fs.UID to me.id, Fs.CREATED_AT to FieldValue.serverTimestamp())).await()
            } else {
                ref.delete().await()
            }
        } catch (e: Exception) {
            repostRefs.value = before
            throw e
        }
    }

    override fun observePost(postId: String): Flow<Post?> =
        combine(dao.observeById(postId).distinctUntilChanged(), visibility) { post, access ->
            post?.takeIf { access.canSee(it) }?.toDomain()
        }.flowOn(Dispatchers.Default)

    override fun observeUserPosts(userId: String): Flow<List<Post>> =
        combine(dao.observeByAuthor(userId).visiblePosts(), currentUid) { list, me ->
            val isMe = me == userId
            // Bài riêng (gửi 1 người) không hiện trên trang hồ sơ, trừ hồ sơ của chính mình
            list.filter { isMe || it.audience != Audience.DIRECT }
        }.flowOn(Dispatchers.Default)

    override fun observeLandmarkPosts(landmarkId: String): Flow<List<Post>> =
        dao.observeByLandmark(landmarkId).visiblePosts()

    override fun now(): Instant = Instant.now()

    // Mở màn (force = false) mà cùng tài khoản vừa tải xong chưa tới 30 giây thì bỏ qua: Feed, Bản đồ, Album vùng
    // cùng gọi hàm này lúc mở, trước đây mỗi màn tải lại toàn bộ feed và kết quả về đúng lúc đang Back
    override suspend fun refreshFeeds(force: Boolean): Result<Unit> {
        val uid = auth.currentUser.value?.id ?: return refreshFeedsNow()
        return refreshThrottles.feeds.run(uid, force) { refreshFeedsNow() }
    }

    private suspend fun refreshFeedsNow(): Result<Unit> = appCall {
        val me = requireMe()
        retryPendingDeletes(me.id)
        resumePendingUploads(me.id)
        val state = graph.currentRelations(me.id)
        val friends = state.friends
        val friendIds = friends.ids
        val blocked = state.excluded
        // Thu hồi quyền cũ, cập nhật tên tác giả. Không thêm bạn mới vào bài đã đăng.
        try {
            graph.reconcileMyPosts(me, friends)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Chưa ghi fingerprint thành công, lần làm mới sau sẽ thử lại.
        }

        // viewerIds có thể chưa kịp dọn. Mỗi truy vấn phải chứng minh cả quan hệ và mốc kết bạn.
        // Đọc vài bài mỗi người rồi chỉ đọc thêm ở người còn bài trong trang (không đọc đủ 50 bài × số bạn).
        val authors = friends.since + (me.id to null)
        val friend = newestAcross<DocumentSnapshot>(authors.keys, FEED_LIMIT.toInt(), FEED_FIRST_PAGE, { it.createdMillis() }) { author, after, size ->
            viewerPosts(me.id, author, authors[author], size.toLong(), after)
        }
        val public = publicPage(me.id, blocked, FEED_LIMIT).docs

        storeServerPosts(friend, me.id, inFriendFeed = true)
        storeServerPosts(public, me.id, inPublicFeed = true)
        dao.clearFriendFlagExcept(friend.map { it.id })
        dao.clearPublicFlagExcept(public.map { it.id })

        // Ảnh mình / bạn bè đăng lại: lỗi (chưa có index, rules cũ…) thì giữ danh sách cũ, feed vẫn tải xong
        try {
            refreshFriendReposts(me, friendIds, blocked, loaded = (friend + public).associateBy { it.id })
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
        // Bản đồ hiện mọi ảnh của mình, không chỉ những ảnh còn trong 50 bài mới nhất của feed
        try {
            syncOwnHistory(me.id)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    /**
     * Mỗi phiên tải 1 lần toàn bộ bài của mình (từng trang 100 bài). Bài cũ đã rời feed vẫn nằm trong Room
     * để bản đồ / album vùng tìm lại được; bài đã bị xoá ở máy khác thì bỏ khỏi máy.
     */
    private suspend fun syncOwnHistory(me: String) {
        // Gắn với lượt dọn máy: đăng xuất rồi vào lại cùng tài khoản (Room đã trống) thì tải lại lịch sử
        val key = "$me#${localCache.generation}"
        if (ownHistorySyncedFor == key) return
        val startedAt = System.currentTimeMillis()
        val mine = posts.whereEqualTo(Fs.AUTHOR_ID, me).orderBy(Fs.CREATED_AT, Query.Direction.DESCENDING)
        val seen = ArrayList<String>()
        var cursor: DocumentSnapshot? = null
        repeat(OWN_HISTORY_MAX_PAGES) {
            val page = (cursor?.let { mine.startAfter(it) } ?: mine).limit(USER_POSTS_LIMIT).get(Source.SERVER).await().documents
            if (auth.currentUser.value?.id != me) return
            storeServerPosts(page, me)
            seen += page.filterNot { it.getString(Fs.STATUS) == SERVER_DELETING }.map { it.id }
            if (page.size < USER_POSTS_LIMIT) {
                // Đủ cả lịch sử: bài đã gửi trước lúc bắt đầu mà server không còn thì xoá khỏi máy
                dao.deleteStaleOwnPosts(me, startedAt - OWN_HISTORY_GRACE.inWholeMilliseconds, seen)
                ownHistorySyncedFor = key
                return
            }
            cursor = page.last()
        }
        ownHistorySyncedFor = key
    }

    /** Lượt đăng lại mới nhất của mình + bạn bè (mỗi ảnh giữ lượt mới nhất), kèm bài và người đăng lại. */
    private suspend fun refreshFriendReposts(
        me: User,
        friendIds: List<String>,
        blocked: Set<String>,
        loaded: Map<String, DocumentSnapshot>
    ) {
        val reposterIds = (listOf(me.id) + friendIds).distinct().filterNot { it in blocked }
        val latest = reposterIds.chunked(IN_QUERY_LIMIT).flatMap { chunk ->
            repostsBy(chunk).limit(FEED_LIMIT).get().await().documents
        }.mapNotNull { doc ->
            val postId = doc.repostedPostId() ?: return@mapNotNull null
            val by = doc.getString(Fs.UID) ?: return@mapNotNull null
            val at = doc.getTimestamp(Fs.CREATED_AT, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time
                ?: return@mapNotNull null
            RepostHit(postId, by, at)
        }.sortedByDescending { it.at }.distinctBy { it.postId }.take(FEED_LIMIT.toInt())

        // Bài chưa có trong lần tải này thì đọc riêng; chỉ giữ ảnh công khai còn hoạt động, tác giả không bị chặn
        val fetched = fetchPosts(latest.map { it.postId }.filterNot { it in loaded })
        val visible = (loaded.values + fetched)
            .filter {
                it.getString(Fs.AUDIENCE) == AUDIENCE_PUBLIC && it.getString(Fs.STATUS) == Fs.ACTIVE &&
                    it.getString(Fs.AUTHOR_ID) !in blocked
            }
            .mapTo(HashSet()) { it.id }
        storeServerPosts(fetched.filter { it.id in visible }, me.id)

        val users = coroutineScope {
            latest.map { it.by }.distinct().map { uid ->
                async {
                    uid to if (uid == me.id) me else runCatching { db.collection(Fs.USERS).document(uid).get().await().toUser() }.getOrNull()
                }
            }.awaitAll().toMap()
        }
        repostRefs.value = me.id to latest.mapNotNull { hit ->
            val by = users[hit.by] ?: return@mapNotNull null
            if (hit.postId in visible) RepostRef(hit.postId, by, hit.at) else null
        }
    }

    private data class RepostHit(val postId: String, val by: String, val at: Long)

    /** Nhóm "reposts" của những người này, mới nhất trước (index: uid + createdAt, phạm vi nhóm). */
    private fun repostsBy(uids: List<String>): Query {
        val group = db.collectionGroup(Fs.REPOSTS)
        val filtered = if (uids.size == 1) group.whereEqualTo(Fs.UID, uids.single()) else group.whereIn(Fs.UID, uids)
        return filtered.orderBy(Fs.CREATED_AT, Query.Direction.DESCENDING)
    }

    private fun DocumentSnapshot.repostedPostId(): String? = reference.parent.parent?.id

    private fun DocumentSnapshot.createdMillis(): Long =
        getTimestamp(Fs.CREATED_AT, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: 0L

    /** Đọc từng bài song song; bài không còn, bị ẩn hoặc không còn quyền xem thì bỏ qua. */
    private suspend fun fetchPosts(ids: List<String>): List<DocumentSnapshot> = coroutineScope {
        ids.map { id ->
            async {
                try {
                    posts.document(id).get().await()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
        }.awaitAll().filterNotNull().filter { it.exists() && it.getString(Fs.STATUS) == Fs.ACTIVE }
    }

    private suspend fun cacheMissingPosts(ids: List<String>, me: String) {
        if (ids.isEmpty()) return
        val have = dao.getByIds(ids).mapTo(HashSet()) { it.id }
        storeServerPosts(fetchPosts(ids.filterNot { it in have }), me)
    }

    private fun observeInOrder(ids: List<String>): Flow<List<Post>> =
        if (ids.isEmpty()) {
            flowOf(emptyList())
        } else {
            dao.observeByIds(ids).visiblePosts().map { entities ->
                val byId = entities.associateBy { it.id }
                ids.mapNotNull { byId[it] }
            }
        }

    override suspend fun refreshPost(postId: String): Result<Unit> = appCall {
        val me = requireMe()
        val snap = try {
            posts.document(postId).get().await()
        } catch (e: Exception) {
            // Không còn quyền xem (bị huỷ kết bạn, bài bị ẩn…) cũng coi như bài không còn
            if (e.isPermissionDenied) null else throw e
        }
        val visible = snap != null && snap.exists() && snap.getString(Fs.STATUS) != SERVER_DELETING &&
            (snap.getString(Fs.STATUS) == Fs.ACTIVE || snap.getString(Fs.AUTHOR_ID) == me.id)
        if (!visible) {
            dao.deleteSentById(postId)
        } else {
            storeServerPosts(listOf(snap!!), me.id)
        }
    }

    override suspend fun refreshUserPosts(userId: String): Result<Unit> = appCall {
        val me = requireMe()
        // Bảng tin có thể nhận ảnh mới trong lúc hồ sơ còn đang tải bài công khai.
        val cachedIds = dao.sentProfileIds(userId)
        val docs = if (userId == me.id) {
            retryPendingDeletes(me.id)
            posts.whereEqualTo(Fs.AUTHOR_ID, me.id)
                .orderBy(Fs.CREATED_AT, Query.Direction.DESCENDING)
                .limit(USER_POSTS_LIMIT)
                .get(Source.SERVER).await().documents
                .also { storeServerPosts(it, me.id) }
        } else {
            val state = graph.currentRelations(me.id)
            if (userId in state.excluded) {
                dao.deleteByAuthor(userId)
                return@appCall
            }
            // Người lạ chỉ thấy bài public đã tới giờ; bạn bè thấy thêm bài có mình trong viewerIds
            val asViewer = if (userId !in state.friends.since) emptyList()
                else viewerPosts(me.id, userId, state.friends.since[userId], USER_POSTS_LIMIT)
            // Ảnh bạn bè đã được xác nhận quyền xem, hiện ngay cả khi truy vấn công khai chậm hoặc lỗi.
            storeServerPosts(asViewer, me.id)
            val viewerIds = asViewer.mapTo(HashSet()) { it.id }
            val publicOnly = publicPage(me.id, state.excluded, USER_POSTS_LIMIT, author = userId).docs
                .filterNot { it.id in viewerIds }
            storeServerPosts(publicOnly, me.id)
            asViewer + publicOnly
        }
        if (docs.size < USER_POSTS_LIMIT && auth.currentUser.value?.id == me.id) {
            val keepIds = docs.filterNot { it.getString(Fs.STATUS) == SERVER_DELETING }.mapTo(HashSet()) { it.id }
            (cachedIds - keepIds).chunked(500).forEach { dao.deleteSentByIds(it) }
        }
    }

    override suspend fun refreshLandmarkPosts(landmarkId: String): Result<Unit> = appCall {
        val me = requireMe()
        val blocked = graph.blockedIds(me.id)
        // Chỉ ảnh công khai đã tới giờ của tác giả không bị chặn mới có thể làm ảnh bìa.
        val page = publicPage(me.id, blocked, LANDMARK_POSTS_LIMIT, Fs.LANDMARK_ID, landmarkId)
        val docs = page.docs
        storeServerPosts(docs, me.id)
        if (!page.full && auth.currentUser.value?.id == me.id) {
            dao.deleteStaleByLandmark(landmarkId, me.id, page.cutoff, docs.map { it.id })
        }
    }

    override fun observeRegionPosts(level: String, code: String): Flow<List<Post>> =
        dao.observeByRegion(code, ward = level.equals(LEVEL_WARD, ignoreCase = true)).visiblePosts()

    override suspend fun refreshRegionPosts(level: String, code: String, limit: Long): Result<Boolean> = appCall {
        val me = requireMe()
        val ward = level.equals(LEVEL_WARD, ignoreCase = true)
        val blocked = graph.blockedIds(me.id)
        val page = publicPage(me.id, blocked, limit, if (ward) Fs.WARD_CODE else Fs.PROVINCE_CODE, code)
        val docs = page.docs
        storeServerPosts(docs, me.id)
        val hasMore = page.full
        // Có đủ cả vùng thì mới biết bài nào đã mất (đang cắt theo limit thì bài ngoài trang vẫn có thể còn)
        if (!hasMore && auth.currentUser.value?.id == me.id) {
            dao.deleteStaleByRegion(code, ward, me.id, page.cutoff, docs.map { it.id })
        }
        hasMore
    }

    override suspend fun unsentCount(): Int =
        auth.currentUser.value?.id?.let { dao.countUnsent(it) } ?: 0

    override suspend fun loadOlderPublicPosts(limit: Long): Result<Boolean> = appCall {
        val me = requireMe()
        val oldest = dao.oldestPublicFeedVisibleAt() ?: return@appCall false
        val blocked = graph.blockedIds(me.id)
        // Rules không cho truy vấn bài public bỏ điều kiện tác giả (14/12): đi đúng đường của trang đầu
        // (relay public-authors, hoặc từng nhóm tác giả), chỉ lùi mốc về trước bài cũ nhất đang có.
        val page = publicPage(me.id, blocked, limit, before = oldest - 1)
        storeServerPosts(page.docs, me.id, inPublicFeed = true)
        page.full
    }

    override suspend fun setPostLandmark(postId: String, landmark: Landmark?): Result<Unit> = appCall {
        val me = requireMe()
        val local = dao.getById(postId)
            ?: throw AppException("Bài đã bị xoá hoặc ẩn", AppException.Reason.NOT_FOUND)
        if (local.authorId != me.id) throw AppException("Chỉ gắn được ảnh của bạn")
        if (local.audience != Audience.PUBLIC.name) throw AppException("Chỉ ảnh công khai mới gắn được vào địa danh")
        if (local.sendState != PostSendState.SENT.name) throw AppException("Ảnh đang gửi, thử lại sau")
        val updated: PostEntity
        val changes: Map<String, Any?>
        if (landmark == null) {
            if (local.landmarkId == null) return@appCall
            // Gỡ ra: bài về mức tỉnh (tâm tỉnh), không giữ toạ độ của địa danh như thể vẫn "ở" đó
            val province = local.provinceCode?.let(ProvinceCatalog::findByCode)
                ?: throw AppException("Không xác định được tỉnh của bài để gỡ địa danh")
            updated = local.copy(
                landmarkId = null,
                locationLevel = LocationLevel.PROVINCE.name,
                wardCode = null,
                wardName = null,
                placeId = null,
                placeName = null,
                displayLat = province.lat,
                displayLng = province.lng
            )
            changes = mapOf(
                Fs.LANDMARK_ID to null,
                Fs.LOCATION_LEVEL to "province",
                Fs.WARD_CODE to null,
                Fs.WARD_NAME to null,
                Fs.PLACE_ID to null,
                Fs.PLACE_NAME to null,
                Fs.DISPLAY_LAT to province.lat,
                Fs.DISPLAY_LNG to province.lng
            )
        } else {
            // Chỉ gắn vào địa danh cùng tỉnh với bài: không "có thêm tỉnh" ở Dấu chân bằng cách gắn địa danh xa
            if (local.provinceCode != landmark.provinceCode) {
                throw AppException("Chỉ gắn được vào địa danh cùng tỉnh với nơi chụp ảnh")
            }
            // Vị trí hiển thị = điểm công khai của địa danh (rules so khớp với document địa danh)
            updated = local.copy(
                landmarkId = landmark.id,
                locationLevel = LocationLevel.PLACE.name,
                provinceCode = landmark.provinceCode,
                provinceName = landmark.provinceName,
                wardCode = landmark.wardCode,
                wardName = landmark.wardName,
                placeId = null,
                placeName = landmark.name,
                displayLat = landmark.lat,
                displayLng = landmark.lng
            )
            changes = mapOf(
                Fs.LANDMARK_ID to landmark.id,
                Fs.LOCATION_LEVEL to "place",
                Fs.PROVINCE_CODE to landmark.provinceCode,
                Fs.PROVINCE_NAME to landmark.provinceName,
                Fs.WARD_CODE to landmark.wardCode,
                Fs.WARD_NAME to landmark.wardName,
                Fs.PLACE_ID to null,
                Fs.PLACE_NAME to landmark.name,
                Fs.DISPLAY_LAT to landmark.lat,
                Fs.DISPLAY_LNG to landmark.lng
            )
        }
        posts.document(postId).update(changes).await()
        dao.updateLandmark(updated)
    }

    override suspend fun createPost(draft: PostDraft): Result<String> = appCall {
        val me = auth.currentUser.value
            ?: throw AppException("Bạn cần đăng nhập để gửi bài", AppException.Reason.NOT_SIGNED_IN)
        if (draft.audience == Audience.DIRECT && (draft.recipientId.isNullOrBlank() || draft.recipientId == me.id)) {
            throw AppException("Chưa chọn người nhận ảnh riêng")
        }
        val postId = UUID.randomUUID().toString()
        // Ghi file mới đã xoay, cắt vuông, thu nhỏ và KHÔNG có EXIF (không lộ toạ độ GPS trong ảnh)
        // Đọc lúc chụp (EXIF) trước khi ghi file mới: ảnh thư viện chụp hôm trước không ghi thành "vừa chụp"
        // Ảnh đã vẽ khung/dấu không còn EXIF: giờ chụp đọc từ ảnh gốc
        val (prepared, capturedAt) = withContext(Dispatchers.Default) {
            val source = File(draft.imagePath)
            val style = draft.decoration
            val shotAt = imageProcessor.capturedAt(source) ?: style.fallbackTime.toEpochMilli().takeIf { style.enabled }
            val output = File(localCache.pendingImagesDir, "$postId.jpg")
            imageProcessor.prepareForUpload(source, output) { square ->
                if (!style.enabled) square else StampRenderer().render(
                    square, style.template, style.stamp, Instant.ofEpochMilli(checkNotNull(shotAt)), style.placeLabel,
                    style.visaStamp
                )
            } to shotAt
        }
        // Voice: chép vào cùng thư mục chờ gửi (bản ghi gốc ở cache, máy có thể dọn bất cứ lúc nào)
        val voiceDuration = draft.audioDurationMs?.coerceAtMost(POST_VOICE_MAX_MS)?.takeIf { it >= POST_VOICE_MIN_MS }
        val voice = if (draft.audioPath != null && voiceDuration != null) {
            withContext(Dispatchers.IO) {
                File(draft.audioPath).takeIf { it.isFile && it.length() > 0 }
                    ?.copyTo(File(localCache.pendingImagesDir, "$postId.m4a"), overwrite = true)
            } ?: run {
                // Bản ghi đã mất (máy dọn cache): báo người dùng, không lặng lẽ gửi mỗi ảnh
                prepared.delete()
                throw AppException("Không tìm thấy bản ghi âm. Ghi lại hoặc bỏ voice rồi gửi.")
            }
        } else null
        if (auth.currentUser.value?.id != me.id) {
            prepared.delete()
            voice?.delete()
            throw AppException("Phiên đăng nhập đã thay đổi", AppException.Reason.NOT_SIGNED_IN)
        }
        val now = System.currentTimeMillis()
        val isPublic = draft.audience == Audience.PUBLIC
        dao.upsert(
            PostEntity(
                id = postId,
                authorId = me.id,
                authorUsername = me.username,
                authorDisplayName = me.displayName,
                authorAvatarUrl = me.avatarUrl,
                imagePath = "",
                localImagePath = prepared.absolutePath,
                remoteImageUrl = null,
                caption = draft.caption?.trim()?.limitPostCaption()?.ifEmpty { null },
                audience = draft.audience.name,
                locationLevel = draft.location.level.name,
                provinceCode = draft.location.provinceCode,
                provinceName = draft.location.provinceName,
                wardCode = draft.location.wardCode,
                wardName = draft.location.wardName,
                placeId = draft.placeId,
                placeName = draft.location.placeName,
                landmarkId = draft.location.landmarkId,
                displayLat = draft.location.lat,
                displayLng = draft.location.lng,
                takenAt = capturedAt ?: now,
                publicVisibleAt = if (isPublic) now + draft.publishDelay.days.days.inWholeMilliseconds else null,
                createdAt = now,
                reactionsJson = "[]",
                myReaction = null,
                sendState = PostSendState.PENDING.name,
                inFriendFeed = true,
                inPublicFeed = false,
                pendingDelayDays = if (isPublic) draft.publishDelay.days else 0,
                pendingRecipientId = draft.recipientId,
                pendingExactLat = draft.exactLocation?.lat,
                pendingExactLng = draft.exactLocation?.lng,
                pendingAccuracyM = draft.exactLocation?.accuracyM,
                localAudioPath = voice?.absolutePath,
                audioDurationMs = voiceDuration.takeIf { voice != null }
            )
        )
        enqueueUpload(postId, ExistingWorkPolicy.KEEP)
        postId
    }

    override suspend fun retrySend(postId: String) = mutations.run(postId) {
        val local = dao.getById(postId) ?: return@run
        if (local.authorId != auth.currentUser.value?.id || local.sendState != PostSendState.FAILED.name) return@run
        // Card đã báo "mất ghi âm": gửi lại nghĩa là gửi ảnh không kèm voice
        if (local.isVoiceLost()) dao.dropVoice(postId)
        dao.updateSendState(postId, PostSendState.PENDING.name)
        enqueueUpload(postId, ExistingWorkPolicy.REPLACE)
    }

    override suspend fun updateCaption(postId: String, caption: String?): Result<Unit> = appCall {
        val clean = caption?.trim()?.ifEmpty { null }
        mutations.run(postId) {
            val me = requireMe()
            val local = dao.getById(postId)
            if (local != null && local.authorId != me.id) throw AppException("Chỉ sửa được bài của bạn")
            if (local?.sendState == DELETING) throw AppException("Bài đang chờ xoá")
            if (clean != null && clean != clean.limitPostCaption()) {
                if (clean == local?.caption) return@run // Chú thích dài từ bản cũ, không thay đổi.
                throw AppException("Lời nhắn tối đa $POST_CAPTION_MAX_LENGTH ký tự")
            }
            if (local == null || local.sendState == PostSendState.SENT.name) {
                posts.document(postId).update(Fs.CAPTION, clean).await()
            }
            // Nếu đang tải tệp, bước ghi Firestore sẽ đọc lại lời nhắn dưới cùng khoá.
            if (auth.currentUser.value?.id == me.id) dao.updateCaption(postId, clean)
        }
    }

    override suspend fun deletePost(postId: String): Result<Unit> = deletePostAndCheckImage(postId).map { Unit }

    override suspend fun deletePostAndCheckImage(postId: String): Result<Boolean> = appCall {
        mutations.run(postId) {
            val me = requireMe()
            val local = dao.getById(postId)
            if (local == null) {
                return@run db.deletePostTree(posts.document(postId), cloudinary)
            }
            if (local.authorId != me.id) throw AppException("Chỉ xoá được bài của bạn")
            // Ghi ý định xoá trước khi hủy tác vụ gửi. Cả worker và lần làm mới đều có thể tiếp tục.
            dao.updateSendState(postId, DELETING)
            enqueueUpload(postId, ExistingWorkPolicy.REPLACE)
            try {
                finishDeletion(local)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!e.isRetryable()) throw e
                throw AppException(
                    "Đang chờ mạng để xoá. Người khác vẫn có thể thấy bài cho đến khi xoá xong.",
                    AppException.Reason.OFFLINE, e
                )
            }
        }
    }

    /** Chỉ bỏ bản trên máy sau khi chắc chắn bài không còn trên máy chủ. Gọi dưới khoá của bài. */
    private suspend fun finishDeletion(local: PostEntity): Boolean {
        if (requireMe().id != local.authorId) throw AppException("Phiên đăng nhập đã thay đổi")
        val ref = posts.document(local.id)
        val snapshot = ref.get(Source.SERVER).await()
        if (snapshot.metadata.hasPendingWrites()) throw IOException("Bài đang chờ máy chủ xác nhận")
        val imageDeleted = if (snapshot.exists()) {
            if (snapshot.getString(Fs.AUTHOR_ID) != local.authorId) throw AppException("Chỉ xoá được bài của bạn")
            db.deletePostTree(ref, cloudinary)
        } else {
            // Bài gửi lỗi sau khi đã tải ảnh/voice lên: dọn file trong thư mục của mình (không có thì thôi)
            discardUpload(local.id)
            true
        }
        removeLocal(local)
        return imageDeleted
    }

    private suspend fun retryPendingDeletes(uid: String) {
        for (id in dao.pendingDeletes(uid)) {
            try {
                mutations.run(id) {
                    val local = dao.getById(id) ?: return@run
                    if (local.authorId == uid && local.sendState == DELETING) finishDeletion(local)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Mất mạng thì dừng vòng lặp, vẫn cho đọc các bài khác đã lưu trên máy.
                if (e.isRetryable()) return
            }
        }
        // Yêu cầu xoá còn dở từ trước lần đăng xuất (Room đã bị dọn, chỉ còn id bài)
        for (id in localCache.pendingServerDeletes(uid)) {
            try {
                mutations.run(id) { finishServerOnlyDeletion(uid, id) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Mất mạng, hoặc vừa đăng xuất/đổi tài khoản giữa chừng: giữ yêu cầu xoá cho lần sau
                if (e.isRetryable() || auth.currentUser.value?.id != uid) return
                // Lỗi không thử lại được (không còn quyền…): bỏ, không lặp mãi
                localCache.forgetPendingDelete(uid, id)
            }
        }
    }

    /** Xoá bài chỉ còn id trong hàng chờ của tài khoản (không còn bản trong Room). Gọi dưới khoá của bài. */
    private suspend fun finishServerOnlyDeletion(uid: String, id: String) {
        if (requireMe().id != uid) return
        val ref = posts.document(id)
        val snapshot = ref.get(Source.SERVER).await()
        if (snapshot.exists()) {
            if (snapshot.getString(Fs.AUTHOR_ID) == uid) db.deletePostTree(ref, cloudinary)
        }
        localCache.forgetPendingDelete(uid, id)
        cacheWrites.withLock {
            removedIds.add(id)
            dao.deleteById(id)
        }
    }

    override suspend fun unsyncedPosts(): UnsyncedPosts {
        val me = auth.currentUser.value?.id ?: return UnsyncedPosts()
        return UnsyncedPosts(
            pendingSends = dao.unsentCount(me),
            pendingDeletes = dao.pendingDeletes(me).size + localCache.pendingServerDeletes(me).size
        )
    }

    override suspend fun flushPendingDeletes() {
        val me = auth.currentUser.value?.id ?: return
        // Gọi relay là lệnh chặn luồng (tới ~80 giây khi mạng chập chờn), huỷ coroutine không ngắt được nó.
        // Chạy tách khỏi người gọi và chỉ chờ tối đa FLUSH_TIMEOUT: đăng xuất không bị treo; phần chưa xong
        // dừng ở điểm chờ kế tiếp và vẫn nằm trong hàng chờ cho lần đăng nhập sau.
        val job = flushScope.launch {
            try {
                retryPendingDeletes(me)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
        if (withTimeoutOrNull(FLUSH_TIMEOUT) { job.join() } == null) job.cancel()
    }

    override suspend fun toggleReaction(postId: String, emoji: String): Result<Unit> = appCall {
        val me = requireMe()
        val local = dao.getById(postId)
            ?: throw AppException("Bài đã bị xoá hoặc ẩn", AppException.Reason.NOT_FOUND)
        if (local.sendState != PostSendState.SENT.name) return@appCall
        val next = if (local.myReaction == emoji) null else emoji
        // Đổi ngay trên máy cho mượt, lỗi thì trả lại
        val counts = recount(decodeReactions(local.reactionsJson), previous = local.myReaction, next = next)
        dao.updateReactions(postId, next, json.encodeToString(counts))
        try {
            // Rules: người xem chỉ được sửa đúng ô reactions.<uid của mình>
            val postRef = posts.document(postId)
            val field = FieldPath.of(Fs.REACTIONS, me.id)
            val value = next ?: FieldValue.delete()
            // id thông báo cố định theo bài + người thả (rules ép): đổi cảm xúc liên tục chỉ có 1 thông báo
            val notice = if (next != null && local.authorId != me.id) {
                db.collection(Fs.USERS).document(local.authorId).collection("notifications")
                    .document("reaction_${postId}_${me.id}")
            } else null
            var notified = false
            if (notice != null) {
                try {
                    db.batch().update(postRef, field, value)
                        .set(notice, notificationData("REACTION", me.id, postId = postId, sourceId = me.id))
                        .commit().await()
                    notified = true
                } catch (e: Exception) {
                    // Tác giả chưa xoá thông báo cũ → rules không cho tạo lại: chỉ đổi cảm xúc, không báo nữa
                    if (!e.isPermissionDenied) throw e
                }
            }
            if (!notified) db.batch().update(postRef, field, value).commit().await()
            if (notified && notice != null) push.notify(me.id, local.authorId, notice.id)
        } catch (e: Exception) {
            dao.updateReactions(postId, local.myReaction, local.reactionsJson)
            throw e
        }
    }

    override suspend fun reportPost(postId: String, reason: String): Result<Unit> = appCall {
        val me = requireMe()
        val postRef = posts.document(postId)
        val post = postRef.get().await()
        if (!post.exists()) throw AppException("Bài đã bị xoá hoặc ẩn", AppException.Reason.NOT_FOUND)
        val authorId = post.getString(Fs.AUTHOR_ID)
        if (authorId == me.id) throw AppException("Không thể báo cáo bài của chính mình")
        ReportPolicy.requireTrusted(db, me.id)
        val reportRef = postRef.collection(Fs.REPORTS).document(me.id)
        // Transaction: đếm báo cáo và tự ẩn bài khi đủ 3 (rules kiểm tra đúng +1 và có phiếu báo cáo đi kèm).
        // Phiếu ẩn bài phải kèm thông báo cho tác giả, không ghi tên người báo cáo.
        db.runTransaction { tx ->
            val fresh = tx.get(postRef)
            val already = tx.get(reportRef).exists()
            if (fresh.exists() && !already) {
                val count = (fresh.getLong(Fs.REPORT_COUNT) ?: 0L) + 1
                val hides = count >= ReportPolicy.VOTES_TO_HIDE
                tx.set(reportRef, mapOf(Fs.REASON to reason, Fs.CREATED_AT to FieldValue.serverTimestamp()))
                tx.update(
                    postRef,
                    mapOf(
                        Fs.REPORT_COUNT to count,
                        Fs.STATUS to if (hides) Fs.HIDDEN else (fresh.getString(Fs.STATUS) ?: Fs.ACTIVE)
                    )
                )
                val owner = fresh.getString(Fs.AUTHOR_ID)
                if (hides && owner != null) {
                    tx.set(
                        db.collection(Fs.USERS).document(owner).collection("notifications")
                            .document(ReportPolicy.postNoticeId(postId, count)),
                        ReportPolicy.notice(ReportPolicy.POST_HIDDEN, postId, postId)
                    )
                }
            }
            null
        }.await()
        // Bài mình đã báo cáo: bỏ khỏi máy và nhớ lại để lần tải sau (bài chưa đủ phiếu vẫn active) không hiện lại
        reportedPosts.add(me.id, postId)
        dao.deleteById(postId)
    }

    override suspend fun hidePostsByAuthor(authorId: String) = dao.deleteByAuthor(authorId)

    // ------------------------------------------------------------------ upload (UploadPostWorker)

    override suspend fun upload(postId: String): UploadOutcome {
        val local = dao.getById(postId) ?: return UploadOutcome.DONE
        // WorkManager có thể khởi động trước khi Firebase khôi phục xong hồ sơ.
        val me = auth.currentUser.value ?: return UploadOutcome.RETRY
        // Đăng xuất rồi người khác đăng nhập: bài cũ không được gửi dưới tên người mới (docx D04)
        if (!canUploadAs(me.id, local.authorId)) return UploadOutcome.DONE
        return try {
            if (local.sendState == DELETING) {
                mutations.run(postId) {
                    val pending = dao.getById(postId)
                    if (pending?.sendState == DELETING && pending.authorId == me.id) finishDeletion(pending)
                }
                return UploadOutcome.DONE
            }
            val direct = local.audience == Audience.DIRECT.name
            val existing = posts.document(postId).get(Source.SERVER).await()
            if (existing.metadata.hasPendingWrites()) return UploadOutcome.RETRY
            val viewers = if (existing.exists()) {
                // Bài thường có thể còn thiếu biên nhận dù Room đã là SENT.
                if (existing.getString(Fs.AUTHOR_ID) != me.id) return UploadOutcome.FAILED
                if (existing.getString(Fs.STATUS) == SERVER_DELETING) return UploadOutcome.DONE
                if (direct != (existing.getString(Fs.AUDIENCE) == "direct")) return UploadOutcome.FAILED
                mutations.run(postId) {
                    val latest = dao.getById(postId) ?: return@run
                    if (latest.sendState != PostSendState.PENDING.name || auth.currentUser.value?.id != me.id) return@run
                    if (latest.caption != existing.getString(Fs.CAPTION)) {
                        existing.reference.update(Fs.CAPTION, latest.caption).await()
                    }
                    completeUpload(latest, existing.getString(Fs.IMAGE_PUBLIC_ID).orEmpty(),
                        existing.getString(Fs.IMAGE_URL), existing.getTimestamp(Fs.PUBLIC_VISIBLE_AT)?.toDate()?.time,
                        existing.getString(Fs.AUDIO_URL))
                }
                (existing.get(Fs.VIEWER_IDS) as? List<*>)?.filterIsInstance<String>().orEmpty()
            } else {
                // Một bài đã gửi và bị xoá trên máy khác không được tạo lại khi thử bù thông báo.
                if (local.sendState != PostSendState.PENDING.name) return UploadOutcome.DONE
                val file = local.localImagePath?.let(::File)?.takeIf { it.exists() } ?: return UploadOutcome.FAILED
                // Voice đã ghi nhưng file chờ gửi mất: dừng (card báo mất ghi âm), không gửi mỗi ảnh như thể thành công
                if (local.audioDurationMs != null && local.localAudioPath?.let(::File)?.exists() != true) {
                    dao.markVoiceLost(postId)
                    return UploadOutcome.FAILED
                }
                if (auth.currentUser.value?.id != me.id) return UploadOutcome.DONE
                val recipient = if (direct) {
                    local.pendingRecipientId?.takeUnless { it.isBlank() || it == me.id } ?: return UploadOutcome.FAILED
                } else null
                // Bài riêng: hết là bạn thì dừng TRƯỚC khi tải ảnh lên (không để file mồ côi trên Cloudinary)
                if (recipient != null && recipient !in graph.currentRelations(me.id).friends.since) return UploadOutcome.FAILED
                val image = cloudinary.uploadPostImage(file, me.id, postId)
                // Voice sau ảnh, cùng public_id (overwrite=false: chạy lại trả file cũ).
                val audio = local.localAudioPath?.let(::File)?.takeIf { it.exists() && local.audioDurationMs != null }
                    ?.let { cloudinary.uploadPostAudio(it, me.id, postId) }
                if (auth.currentUser.value?.id != me.id) return UploadOutcome.DONE
                val current = graph.currentRelations(me.id)
                val ids = if (recipient != null) {
                    if (recipient !in current.friends.since) {
                        // Huỷ kết bạn trong lúc đang tải: bài không được tạo nên dọn luôn file vừa tải
                        discardUpload(postId)
                        return UploadOutcome.FAILED
                    }
                    listOf(me.id, recipient)
                } else {
                    // Chỉ những người đã là bạn lúc bấm Gửi (bài soạn lúc mất mạng không tới bạn kết sau đó)
                    viewersAtCompose(me.id, current.friends.since.mapValues { it.value?.toDate()?.time }, local.createdAt)
                }
                // Tên/ảnh tác giả lấy từ hồ sơ trên server: rules từ chối bản chụp lệch hồ sơ (chống giả danh)
                val author = graph.serverProfile(me.id)?.toAuthorMap() ?: return UploadOutcome.RETRY
                val outcome = mutations.run(postId) {
                    val latest = dao.getById(postId) ?: return@run UploadOutcome.DONE
                    if (latest.sendState != PostSendState.PENDING.name || latest.authorId != me.id ||
                        auth.currentUser.value?.id != me.id) return@run UploadOutcome.DONE
                    commitPost(latest, image, audio, me, author, ids)
                }
                if (outcome != UploadOutcome.DONE) return outcome
                ids
            }
            // Ảnh riêng đã có thông báo tin nhắn, không báo thêm một bài mới.
            if (!direct && auth.currentUser.value?.id == me.id && dao.getById(postId)?.sendState == PostSendState.SENT.name) {
                notifyPostViewers(postId, me.id, viewers)
            }
            UploadOutcome.DONE
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e.isRetryable()) UploadOutcome.RETRY else UploadOutcome.FAILED
        }
    }

    // Lỗi thông báo hoặc một worker cũ không được chuyển bài đã gửi hay đang xoá sang FAILED.
    override suspend fun markFailed(postId: String) = dao.failPending(postId)

    // ------------------------------------------------------------------ helpers

    private suspend fun commitPost(
        entity: PostEntity,
        image: UploadedImage,
        audio: UploadedImage?,
        me: User,
        author: Map<String, Any?>,
        viewers: List<String>
    ): UploadOutcome {
        val audience = Audience.valueOf(entity.audience)
        // Rules so giờ này với giờ server (cho lệch vài phút) → tính lúc gửi, không phải lúc soạn
        val visibleAt = if (audience == Audience.PUBLIC) {
            System.currentTimeMillis() + entity.pendingDelayDays.days.inWholeMilliseconds
        } else {
            null
        }
        val data = mapOf(
            Fs.AUTHOR_ID to me.id,
            Fs.AUTHOR to author,
            Fs.IMAGE_URL to image.url,
            Fs.IMAGE_PUBLIC_ID to image.publicId,
            Fs.CAPTION to entity.caption,
            Fs.AUDIENCE to audience.name.lowercase(),
            Fs.VIEWER_IDS to viewers,
            Fs.RECIPIENT_ID to entity.pendingRecipientId,
            Fs.LOCATION_LEVEL to entity.locationLevel.lowercase(),
            Fs.PROVINCE_CODE to entity.provinceCode,
            Fs.PROVINCE_NAME to entity.provinceName,
            Fs.WARD_CODE to entity.wardCode,
            Fs.WARD_NAME to entity.wardName,
            Fs.PLACE_ID to entity.placeId,
            Fs.PLACE_NAME to entity.placeName,
            Fs.LANDMARK_ID to entity.landmarkId,
            Fs.DISPLAY_LAT to entity.displayLat,
            Fs.DISPLAY_LNG to entity.displayLng,
            Fs.DELAY_DAYS to entity.pendingDelayDays,
            // Đăng ngay dùng cùng dấu thời gian máy chủ với createdAt, kể cả khi đồng hồ máy chạy nhanh.
            Fs.PUBLIC_VISIBLE_AT to when {
                visibleAt == null -> null
                entity.pendingDelayDays == 0 -> FieldValue.serverTimestamp()
                else -> Timestamp(Date(visibleAt))
            },
            Fs.TAKEN_AT to Timestamp(Date(entity.takenAt)),
            Fs.CREATED_AT to FieldValue.serverTimestamp(),
            Fs.STATUS to Fs.ACTIVE,
            Fs.REACTIONS to emptyMap<String, String>(),
            Fs.REPORT_COUNT to 0
        )
        // Rules: audioUrl và audioDurationMs đi cùng nhau; bài không voice thì không có 2 key này
        val audioDuration = entity.audioDurationMs
        val payload = if (audio != null && audioDuration != null) {
            data + mapOf(Fs.AUDIO_URL to audio.url, Fs.AUDIO_DURATION_MS to audioDuration)
        } else data
        val batch = db.batch()
        val postRef = posts.document(entity.id)
        batch.set(postRef, payload)
        val lat = entity.pendingExactLat
        val lng = entity.pendingExactLng
        if (lat != null && lng != null) {
            batch.set(
                postRef.collection(Fs.PRIVATE).document(Fs.LOCATION),
                mapOf(Fs.LAT to lat, Fs.LNG to lng, Fs.ACCURACY_M to entity.pendingAccuracyM?.toDouble())
            )
        }
        // Task<Void> trả null khi thành công. Trả Unit rõ ràng để phân biệt với timeout.
        try {
            withTimeoutOrNull(COMMIT_TIMEOUT) {
                batch.commit().await()
                Unit
            } ?: return UploadOutcome.RETRY
        } catch (e: Exception) {
            // Chỉ dọn file khi chính bài bị từ chối. Gửi tin lỗi sau đó vẫn cần ảnh cho lần thử lại.
            if (audience == Audience.DIRECT && e.isPermissionDenied) discardUpload(entity.id)
            throw e
        }
        completeUpload(entity, image.publicId, image.url, visibleAt, audio?.url.takeIf { audioDuration != null })
        return UploadOutcome.DONE
    }

    private suspend fun completeUpload(
        entity: PostEntity, publicId: String, url: String?, visibleAt: Long?, audioUrl: String?
    ) {
        // Giữ PENDING tới khi chat đã nhận. Nếu bị ngắt, lần sau dùng lại bài và mã tin cũ.
        if (entity.audience == Audience.DIRECT.name) {
            if (auth.currentUser.value?.id != entity.authorId) return
            db.sendDirectPhoto(entity.authorId, requireNotNull(entity.pendingRecipientId), entity.id, push)
        }
        dao.markSent(entity.id, publicId, url, visibleAt, audioUrl)
        // Ảnh đã lên Cloudinary: bỏ bản tạm trên máy (không để filesDir phình dần theo số bài đã gửi)
        deleteLocalImage(entity.localImagePath)
        deleteLocalImage(entity.localAudioPath)
    }

    /** Dọn ảnh + voice đã tải lên cho một bài không được tạo. Không chặn luồng chính khi relay lỗi. */
    private suspend fun discardUpload(postId: String) {
        try {
            cloudinary.deletePostImage(postId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    private fun PostEntity.isVoiceLost() =
        audioDurationMs != null && localAudioPath == null && remoteAudioUrl == null && sendState != PostSendState.SENT.name

    private suspend fun deleteLocalImage(path: String?) {
        path ?: return
        withContext(Dispatchers.IO) { runCatching { File(path).delete() } }
    }

    /**
     * Mỗi phiên đăng nhập chạy 1 lần: bài còn "đang gửi" mà mất tác vụ WorkManager (máy dọn dữ liệu, tác vụ bị huỷ)
     * thì xếp lại; ảnh tạm không còn bài nào dùng (sót từ bản cũ, bài đã xoá) thì xoá.
     */
    private suspend fun resumePendingUploads(me: String) {
        if (resumedUploadsFor == me) return
        resumedUploadsFor = me
        dao.getPending().filter { it.authorId == me }.forEach { enqueueUpload(it.id, ExistingWorkPolicy.KEEP) }
        val inUse = dao.localImagePaths().toSet() + dao.localAudioPaths()
        // Chừa file mới ghi: createPost ghi ảnh trước rồi mới lưu bài vào Room
        val cutoff = System.currentTimeMillis() - ORPHAN_IMAGE_AGE.inWholeMilliseconds
        withContext(Dispatchers.IO) {
            localCache.pendingImagesDir.listFiles().orEmpty()
                .filter { it.isFile && it.absolutePath !in inUse && it.lastModified() < cutoff }
                .forEach { runCatching { it.delete() } }
        }
    }

    private suspend fun viewerPosts(
        me: String, author: String, since: Timestamp?, limit: Long, after: DocumentSnapshot? = null
    ): List<DocumentSnapshot> {
        val query = posts.whereEqualTo(Fs.AUTHOR_ID, author)
            .whereArrayContains(Fs.VIEWER_IDS, me)
            .whereEqualTo(Fs.STATUS, Fs.ACTIVE)
        val scoped = if (since == null) query else query.whereGreaterThanOrEqualTo(Fs.CREATED_AT, since)
        val ordered = scoped.orderBy(Fs.CREATED_AT, Query.Direction.DESCENDING)
        return try {
            (after?.let { ordered.startAfter(it) } ?: ordered).limit(limit).get(Source.SERVER).await().documents
        } catch (e: Exception) {
            // Nếu quan hệ vừa mất giữa hai truy vấn, vẫn hiển thị được bài của các bạn khác.
            if (!e.isPermissionDenied || author == me || author in graph.currentRelations(me).friends.ids) throw e
            emptyList()
        }
    }

    /** [full] = nguồn (relay hoặc truy vấn) trả đủ [limit] bài: có thể còn bài cũ hơn, chưa được coi bài ngoài trang là đã mất. */
    private data class PublicPage(val docs: List<DocumentSnapshot>, val cutoff: Long, val full: Boolean)

    /** Gợi ý của relay: tác giả và (relay mới) id các bài public mới nhất theo giờ máy chủ. */
    private class PublicCandidates(val authors: List<String>, val postIds: List<String>?)

    /** Relay chỉ gợi ý. Mọi bài đều được kiểm tra quyền một lần nữa bằng Firestore Rules. */
    private suspend fun publicCandidates(field: String?, value: String?, cutoff: Long, limit: Long): PublicCandidates? {
        val client = relay?.takeIf { it.isEnabled && limit <= 2000 } ?: return null
        val body = buildJsonObject {
            if (field != null && value != null) {
                put("field", field)
                put("value", value)
            }
            put("limit", limit)
            put("cutoff", cutoff)
        }
        // Relay chỉ là lối tắt: cũ (404), quá tải (429), lỗi, mất mạng hay token cũ (403) thì đọc thẳng Firestore,
        // không để Khám phá kéo theo cả feed bạn bè không làm mới được
        val result = try {
            client.post("/api/public-authors", body.toString())
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return null
        }
        if (result.code != 200) return null
        val authors = runCatching {
            result.body["authors"]?.jsonArray?.map { it.jsonPrimitive.content }?.distinct()
        }.getOrNull() ?: return null
        val postIds = runCatching {
            (result.body["postIds"] as? JsonArray)?.map { it.jsonPrimitive.content }?.distinct()
        }.getOrNull()
        return PublicCandidates(authors, postIds)
    }

    /** Đọc từng bài relay gợi ý (Rules kiểm tra quyền từng bài); bài bị chặn / đã ẩn / không còn thì bỏ. */
    private suspend fun fetchPublicPosts(
        ids: List<String>, excluded: Set<String>, field: String?, value: String?
    ): List<DocumentSnapshot> = coroutineScope {
        ids.map { id ->
            async {
                try {
                    posts.document(id).get(Source.SERVER).await()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (e.isPermissionDenied) null else throw e
                }
            }
        }.awaitAll().filterNotNull().filter {
            it.exists() && it.getString(Fs.AUDIENCE) == AUDIENCE_PUBLIC && it.getString(Fs.STATUS) == Fs.ACTIVE &&
                it.getString(Fs.AUTHOR_ID) !in excluded && it.getTimestamp(Fs.PUBLIC_VISIBLE_AT) != null &&
                (field == null || it.get(field) == value)
        }.sortedByDescending { it.getTimestamp(Fs.PUBLIC_VISIBLE_AT) }
    }

    private suspend fun publicPage(
        me: String, excluded: Set<String>, limit: Long, field: String? = null, value: String? = null,
        author: String? = null,
        /** Khác null: trang cũ hơn, chỉ bài có publicVisibleAt <= mốc này (ms). */
        before: Long? = null
    ): PublicPage {
        // Mốc đối soát bài đã mất trên máy: giữ lề rộng, không xoá nhầm bài vừa tới giờ hiện
        val staleCutoff = System.currentTimeMillis() - STALE_PUBLIC_MARGIN.inWholeMilliseconds
        // Relay so với giờ của chính nó (kẹp mốc gửi lên), nên gửi mốc vượt trước: bài vừa đăng có ngay
        val candidates = if (author != null) null else
            publicCandidates(field, value, before ?: (System.currentTimeMillis() + RELAY_CUTOFF_AHEAD.inWholeMilliseconds), limit)
        candidates?.postIds?.let { ids ->
            // Bài bị lọc khi đọc lại (vừa ẩn, vừa chặn…) không làm trang trông như đã hết
            return PublicPage(fetchPublicPosts(ids, excluded, field, value).take(limit.toInt()), staleCutoff, ids.size >= limit)
        }

        suspend fun query(margin: Duration, blocked: Set<String>): PublicPage {
            val cutoff = (System.currentTimeMillis() - margin.inWholeMilliseconds).let { now -> before?.coerceAtMost(now) ?: now }
            val base = (if (field == null) posts else posts.whereEqualTo(field, value))
                .whereEqualTo(Fs.AUDIENCE, AUDIENCE_PUBLIC)
                .whereEqualTo(Fs.STATUS, Fs.ACTIVE)
                .whereLessThanOrEqualTo(Fs.PUBLIC_VISIBLE_AT, Timestamp(Date(cutoff)))
                .orderBy(Fs.PUBLIC_VISIBLE_AT, Query.Direction.DESCENDING)
                .limit(limit)
            var newest = emptyList<DocumentSnapshot>()
            suspend fun collect(ids: List<String>) {
                // Hai phép kiểm tra block mỗi tác giả, dưới giới hạn 10 lần đọc của rules.
                ids.filterNot { it in blocked }.chunked(4).chunked(8).forEach { groups ->
                    val page = coroutineScope {
                        groups.map { group ->
                            async { base.whereIn(Fs.AUTHOR_ID, group).get(Source.SERVER).await().documents }
                        }.awaitAll().flatten()
                    }
                    newest = (newest + page).sortedByDescending { it.getTimestamp(Fs.PUBLIC_VISIBLE_AT) }.take(limit.toInt())
                }
            }
            val ids = author?.let { listOf(it) } ?: candidates?.authors
            if (ids != null) {
                collect(ids)
            } else {
                // Emulator hoặc chưa có relay: đọc từng trang hồ sơ công khai, không truy vấn bài vô điều kiện.
                val users = db.collection(Fs.USERS).orderBy(FieldPath.documentId()).limit(30)
                var cursor: DocumentSnapshot? = null
                while (true) {
                    val page = (cursor?.let { users.startAfter(it) } ?: users).get(Source.SERVER).await().documents
                    collect(page.map { it.id })
                    if (page.size < 30) break
                    cursor = page.last()
                }
            }
            return PublicPage(newest, minOf(cutoff, staleCutoff), newest.size >= limit)
        }

        var blocked = excluded
        var attempts = 0
        while (true) {
            try {
                return query(publicMargin.current, blocked)
            } catch (e: Exception) {
                // Đồng hồ máy chạy nhanh (mốc vượt giờ máy chủ) hoặc có lượt chặn mới trong lúc tải.
                if (!e.isPermissionDenied || attempts++ >= PUBLIC_QUERY_ATTEMPTS) throw e
                blocked = graph.blockedIds(me)
                publicMargin.widen()
            }
        }
    }

    private fun enqueueUpload(postId: String, policy: ExistingWorkPolicy) {
        val request = OneTimeWorkRequestBuilder<UploadPostWorker>()
            .setInputData(workDataOf(UploadPostWorker.KEY_POST_ID to postId))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
            .addTag(UploadPostWorker.TAG)
            .build()
        workManager.get().enqueueUniqueWork(UploadPostWorker.uniqueName(postId), policy, request)
    }

    /** Separate small transactions retain all block checks without exceeding rules' batch access limit. */
    private suspend fun notifyPostViewers(postId: String, authorId: String, viewers: List<String>) {
        val notified = mutableListOf<String>()
        try {
            viewers.filter { it != authorId }.forEach { recipient ->
                if (auth.currentUser.value?.id != authorId) return
                val receipt = posts.document(postId).collection("notificationReceipts").document(recipient)
                var wroteNotice = false // transaction có thể chạy lại callback
                try {
                    db.runTransaction { tx ->
                        wroteNotice = false
                        if (!tx.get(receipt).exists()) {
                            tx.set(receipt, mapOf("createdAt" to FieldValue.serverTimestamp()))
                            tx.set(db.collection(Fs.USERS).document(recipient).collection("notifications").document("post_" + postId),
                                notificationData("NEW_POST", authorId, postId = postId, sourceId = postId))
                            wroteNotice = true
                        }
                    }.await()
                    if (wroteNotice) notified += recipient
                } catch (e: Exception) {
                    // A recipient can block the author while upload is in progress. Never bypass that block.
                    if (!e.isPermissionDenied) throw e
                }
            }
        } finally {
            // Lỗi giữa chừng: người đã có thông báo vẫn nhận push (lần chạy lại thấy biên nhận nên không ghi nữa).
            push.notify(authorId, notified.map { it to "post_$postId" })
        }
    }

    private suspend fun removeLocal(entity: PostEntity) {
        cacheWrites.withLock {
            removedIds.add(entity.id)
            if (removedIds.size > USER_POSTS_LIMIT) removedIds.remove(removedIds.first())
            dao.deleteById(entity.id)
        }
        entity.localImagePath?.let { path -> withContext(Dispatchers.IO) { File(path).delete() } }
        entity.localAudioPath?.let { path -> withContext(Dispatchers.IO) { File(path).delete() } }
    }

    /** Gộp bài từ server với bản trên máy (giữ ảnh local, cờ feed) rồi lưu. */
    private suspend fun storeServerPosts(
        docs: List<DocumentSnapshot>,
        me: String,
        inFriendFeed: Boolean? = null,
        inPublicFeed: Boolean? = null
    ) {
        if (docs.isEmpty()) return
        val existing = dao.getByIds(docs.map { it.id }).associateBy { it.id }
        // Đổi DocumentSnapshot → PostEntity (mã hoá JSON từng bài) ngoài luồng chính
        val entities = withContext(Dispatchers.Default) {
            docs.mapNotNull { it.toEntity(me, existing[it.id], inFriendFeed, inPublicFeed) }
        }
        cacheWrites.withLock {
            if (auth.currentUser.value?.id == me) {
                val excluded = graph.live.value?.takeIf { it.uid == me }?.excluded.orEmpty()
                val reported = reportedPosts.ids(me)
                // Bài đang chờ xoá từ trước lần đăng xuất: không hiện lại trong lúc chờ máy chủ xoá
                val deleting = localCache.pendingServerDeletes(me)
                dao.cacheServerPosts(entities.filterNot {
                    it.id in removedIds || it.id in reported || it.id in deleting || it.authorId in excluded
                })
            }
        }
    }

    private fun DocumentSnapshot.toEntity(
        me: String,
        existing: PostEntity?,
        inFriendFeed: Boolean?,
        inPublicFeed: Boolean?
    ): PostEntity? {
        if (getString(Fs.STATUS) == SERVER_DELETING || metadata.hasPendingWrites()) return null
        val authorId = getString(Fs.AUTHOR_ID) ?: return null
        val author = get(Fs.AUTHOR) as? Map<*, *>
        val reactions = (get(Fs.REACTIONS) as? Map<*, *>).orEmpty().entries
            .mapNotNull { (uid, emoji) -> if (uid is String && emoji is String) uid to emoji else null }
            .toMap()
        val counts = reactions.values.groupingBy { it }.eachCount()
            .map { (emoji, count) -> ReactionCount(emoji, count) }
            .sortedByDescending { it.count }
        fun millis(field: String): Long? =
            getTimestamp(field, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time
        return PostEntity(
            id = id,
            authorId = authorId,
            authorUsername = author?.get(Fs.USERNAME) as? String ?: existing?.authorUsername.orEmpty(),
            authorDisplayName = author?.get(Fs.DISPLAY_NAME) as? String ?: existing?.authorDisplayName.orEmpty(),
            authorAvatarUrl = author?.get(Fs.AVATAR_URL) as? String,
            imagePath = getString(Fs.IMAGE_PUBLIC_ID).orEmpty(),
            localImagePath = existing?.localImagePath,
            remoteImageUrl = getString(Fs.IMAGE_URL),
            caption = getString(Fs.CAPTION),
            audience = getString(Fs.AUDIENCE).orEmpty().uppercase(),
            locationLevel = getString(Fs.LOCATION_LEVEL).orEmpty().uppercase(),
            provinceCode = getString(Fs.PROVINCE_CODE),
            provinceName = getString(Fs.PROVINCE_NAME),
            wardCode = getString(Fs.WARD_CODE),
            wardName = getString(Fs.WARD_NAME),
            placeId = getString(Fs.PLACE_ID),
            placeName = getString(Fs.PLACE_NAME),
            landmarkId = getString(Fs.LANDMARK_ID),
            displayLat = getDouble(Fs.DISPLAY_LAT),
            displayLng = getDouble(Fs.DISPLAY_LNG),
            takenAt = millis(Fs.TAKEN_AT) ?: existing?.takenAt ?: 0L,
            publicVisibleAt = millis(Fs.PUBLIC_VISIBLE_AT),
            createdAt = millis(Fs.CREATED_AT) ?: existing?.createdAt ?: System.currentTimeMillis(),
            reactionsJson = json.encodeToString(counts),
            myReaction = reactions[me],
            sendState = PostSendState.SENT.name,
            inFriendFeed = inFriendFeed ?: existing?.inFriendFeed ?: false,
            inPublicFeed = inPublicFeed ?: existing?.inPublicFeed ?: false,
            localAudioPath = existing?.localAudioPath,
            remoteAudioUrl = getString(Fs.AUDIO_URL),
            audioDurationMs = getLong(Fs.AUDIO_DURATION_MS)
        )
    }

    private fun PostEntity.toDomain() = Post(
        id = id,
        author = User(id = authorId, username = authorUsername, displayName = authorDisplayName, avatarUrl = authorAvatarUrl),
        imageUrl = localImagePath ?: remoteImageUrl.orEmpty(),
        caption = caption,
        audience = enumOr(audience, Audience.FRIENDS),
        location = PostLocation(
            level = enumOr(locationLevel, LocationLevel.COUNTRY),
            provinceCode = provinceCode,
            provinceName = provinceName,
            wardCode = wardCode,
            wardName = wardName,
            placeName = placeName,
            landmarkId = landmarkId,
            lat = displayLat,
            lng = displayLng
        ),
        takenAt = Instant.ofEpochMilli(takenAt),
        publicVisibleAt = publicVisibleAt?.let(Instant::ofEpochMilli),
        reactions = decodeReactions(reactionsJson).map { Reaction(it.emoji, it.count) },
        myReaction = myReaction,
        sendState = enumOr(sendState, PostSendState.SENT),
        audioUrl = localAudioPath ?: remoteAudioUrl,
        audioDurationMs = audioDurationMs.takeIf { localAudioPath != null || remoteAudioUrl != null },
        voiceLost = isVoiceLost(),
        createdAt = Instant.ofEpochMilli(createdAt)
    )

    private inline fun <reified T : Enum<T>> enumOr(value: String, default: T): T =
        runCatching { enumValueOf<T>(value) }.getOrDefault(default)

    private fun decodeReactions(raw: String): List<ReactionCount> =
        runCatching { json.decodeFromString<List<ReactionCount>>(raw) }.getOrDefault(emptyList())

    private fun recount(current: List<ReactionCount>, previous: String?, next: String?): List<ReactionCount> {
        val counts = current.associate { it.emoji to it.count }.toMutableMap()
        if (previous != null) {
            val left = (counts[previous] ?: 1) - 1
            if (left <= 0) counts.remove(previous) else counts[previous] = left
        }
        if (next != null) counts[next] = (counts[next] ?: 0) + 1
        return counts.map { (emoji, count) -> ReactionCount(emoji, count) }.sortedByDescending { it.count }
    }

    private fun requireMe(): User = auth.currentUser.value
        ?: throw AppException("Bạn cần đăng nhập lại", AppException.Reason.NOT_SIGNED_IN)

    private inline fun <T> appCall(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e.toAppException())
    }

    private companion object {
        const val DELETING = "DELETING"
        const val SERVER_DELETING = "deleting"
        const val AUDIENCE_PUBLIC = "public"
        const val LEVEL_WARD = "WARD"
        const val FEED_LIMIT = 50L
        /** Số bài đọc trước của mỗi người trong feed Bạn bè; ai còn bài trong trang mới đọc thêm. */
        const val FEED_FIRST_PAGE = 10
        const val OWN_HISTORY_MAX_PAGES = 20
        const val USER_POSTS_LIMIT = 100L
        const val LANDMARK_POSTS_LIMIT = 100L
        /** Firestore giới hạn `in` 30 giá trị. */
        const val IN_QUERY_LIMIT = 30
        val COMMIT_TIMEOUT = 30.seconds
        val FLUSH_TIMEOUT = 8.seconds
        val STALE_PUBLIC_MARGIN = 2.minutes
        /** Relay kẹp mốc về giờ của nó; gửi vượt trước để không lùi theo đồng hồ máy chạy chậm. */
        val RELAY_CUTOFF_AHEAD = 15.minutes
        const val PUBLIC_QUERY_ATTEMPTS = 3
        val ORPHAN_IMAGE_AGE = 1.hours
        /** Bài vừa gửi trong lúc đang tải lịch sử không bị coi là đã xoá. */
        val OWN_HISTORY_GRACE = 10.minutes
    }
}
