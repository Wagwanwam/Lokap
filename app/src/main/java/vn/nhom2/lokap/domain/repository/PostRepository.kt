package vn.nhom2.lokap.domain.repository

import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import vn.nhom2.lokap.domain.model.Audience
import vn.nhom2.lokap.domain.model.Landmark
import vn.nhom2.lokap.domain.model.Post
import vn.nhom2.lokap.domain.model.PhotoDecoration
import vn.nhom2.lokap.domain.model.PostLocation
import vn.nhom2.lokap.domain.model.RepostState
import vn.nhom2.lokap.domain.model.PublishDelay

/** Bài vừa soạn ở Composer, chưa gửi lên server. */
data class PostDraft(
    val imagePath: String,
    val caption: String?,
    val audience: Audience,
    /** Tên/mã tỉnh, phường, địa điểm để hiện ngay khi "Đang gửi…"; server tự tính lại toạ độ hiển thị. */
    val location: PostLocation,
    val placeId: String?,
    val publishDelay: PublishDelay,
    val recipientId: String? = null,
    /** Toạ độ GPS gốc: chỉ tác giả đọc được (posts/{id}/private/location), null khi chọn "Việt Nam". */
    val exactLocation: DeviceLocation? = null,
    val decoration: PhotoDecoration = PhotoDecoration(),
    /** Voice tự ghi (file .m4a trên máy) và độ dài; null = bài không có voice. */
    val audioPath: String? = null,
    val audioDurationMs: Long? = null
)

/** Việc còn dở trên máy, hỏi trước khi đăng xuất. */
data class UnsyncedPosts(val pendingSends: Int = 0, val pendingDeletes: Int = 0) {
    val isEmpty: Boolean get() = pendingSends == 0 && pendingDeletes == 0
}

/** Số bài mỗi lần Khám phá tải thêm; bằng số bài trang đầu của feed công khai. */
const val EXPLORE_PAGE_LIMIT = 50L

interface PostRepository {
    /** Feed Bạn bè: bài của mình (gồm bài đang gửi), của bạn bè, bài riêng gửi mình. Mới nhất trước. */
    val friendFeed: Flow<List<Post>>

    /** Bài public đã tới giờ hiện (tab Khám phá). */
    val publicPosts: Flow<List<Post>>

    /**
     * Ảnh công khai mà mình / bạn bè đã đăng lại (Post.repostedBy, repostedAt ≠ null), mới nhất trước.
     * Tải cùng [refreshFeeds]; tab Bạn bè trộn với [friendFeed] (Bản đồ, Album chỉ dùng [friendFeed]).
     */
    val friendReposts: Flow<List<Post>>

    /**
     * Mọi bài của chính mình đang có trên máy, kể cả bài đã rời [friendFeed] (feed chỉ giữ 50 bài mới nhất).
     * Bản đồ và Album vùng dùng để không làm mất ảnh cũ của mình.
     */
    val ownPosts: Flow<List<Post>> get() = flowOf(emptyList())

    /**
     * Tab "Đã lưu" ở Hồ sơ của chính mình (`users/{uid}/saved`, riêng tư), mới lưu trước.
     * Bài đã xoá, bị ẩn hoặc không còn quyền xem thì không hiện.
     */
    val savedPosts: Flow<List<Post>>

    /** Mình đã lưu bài này chưa (nút Lưu / Bỏ lưu). */
    fun observeSaved(postId: String): Flow<Boolean> = flowOf(false)

    /** Lưu / bỏ lưu một bài vào tab "Đã lưu". */
    suspend fun setSaved(postId: String, saved: Boolean): Result<Unit> =
        Result.failure(UnsupportedOperationException("Chưa hỗ trợ lưu bài"))

    /** Tab "Đăng lại" ở Hồ sơ của [userId], mới đăng lại trước. */
    fun observeRepostedPosts(userId: String): Flow<List<Post>>

    /** Số lượt đăng lại + mình đã đăng lại chưa (nút ↻ dưới ảnh công khai). */
    fun observeRepostState(postId: String): Flow<RepostState>

    /** Đăng lại / bỏ đăng lại ảnh công khai đã hiện của người khác. */
    suspend fun setReposted(postId: String, reposted: Boolean): Result<Unit>

    fun observePost(postId: String): Flow<Post?>

    /** Bài hiện trên trang hồ sơ của [userId], đã lọc theo luật hiển thị. */
    fun observeUserPosts(userId: String): Flow<List<Post>>

    /** Giờ hiện tại để tính "x phút trước". */
    fun now(): Instant

    /**
     * Tải feed bạn bè + Khám phá từ server về máy. `force = false` (lúc mở màn): bỏ qua nếu cùng tài khoản vừa tải
     * thành công chưa lâu, dữ liệu đã có trong máy. `force = true`: kéo để làm mới / Thử lại.
     */
    suspend fun refreshFeeds(force: Boolean = true): Result<Unit>

    suspend fun refreshPost(postId: String): Result<Unit>

    suspend fun refreshUserPosts(userId: String): Result<Unit>

    /** Lưu bài (trạng thái Đang gửi) và đưa vào hàng đợi upload. Trả về id bài. */
    suspend fun createPost(draft: PostDraft): Result<String>

    suspend fun retrySend(postId: String)

    /** Số bài đang chờ gửi / chờ xoá trên máy (hộp thoại Đăng xuất). */
    suspend fun unsyncedPosts(): UnsyncedPosts = UnsyncedPosts()

    /** Trước khi đăng xuất: thử xoá nốt các bài đang chờ xoá khi còn mạng. Không ném lỗi. */
    suspend fun flushPendingDeletes() {}

    suspend fun updateCaption(postId: String, caption: String?): Result<Unit>

    suspend fun deletePost(postId: String): Result<Unit>

    /** Trả về false nếu bài đã xóa, nhưng dịch vụ ảnh chưa xác nhận dọn tệp. */
    suspend fun deletePostAndCheckImage(postId: String): Result<Boolean> = deletePost(postId).map { true }

    /**
     * Ảnh của địa danh: bài public gắn [landmarkId] đã tải về máy (gồm bài của mình và bài bạn bè đang hẹn giờ).
     * Chưa sắp xếp; xem LandmarkPhotos.kt.
     */
    fun observeLandmarkPosts(landmarkId: String): Flow<List<Post>>

    /** Tải tối đa 100 bài public đã tới giờ của địa danh (cùng dữ liệu cho mọi người → cùng ảnh bìa). */
    suspend fun refreshLandmarkPosts(landmarkId: String): Result<Unit>

    /** Ảnh công khai của một tỉnh ([level] = PROVINCE) hoặc phường/xã (WARD) đã tải về máy. */
    fun observeRegionPosts(level: String, code: String): Flow<List<Post>>

    /**
     * Tải tối đa [limit] bài public đã tới giờ của vùng, không phụ thuộc feed Khám phá (feed chỉ có 50 bài
     * mới nhất cả nước). Trả true khi server có thể còn bài cũ hơn (đủ [limit] bài).
     */
    suspend fun refreshRegionPosts(level: String, code: String, limit: Long): Result<Boolean>

    /**
     * Tab Khám phá cuộn tới cuối (mục 13): tải thêm tối đa [limit] bài public đã hiện, cũ hơn bài cũ nhất đang
     * có trong feed. Trả true khi server có thể còn bài cũ hơn. Làm mới feed thì quay về trang đầu.
     */
    suspend fun loadOlderPublicPosts(limit: Long = EXPLORE_PAGE_LIMIT): Result<Boolean>

    /** Số bài của người đang đăng nhập chưa gửi lên server (chờ gửi hoặc lỗi); đăng xuất sẽ bỏ các bài này. */
    suspend fun unsentCount(): Int

    /**
     * Gắn bài public đã gửi của mình vào [landmark] (vị trí đổi sang điểm công khai của địa danh),
     * hoặc gỡ ra khi [landmark] = null.
     */
    suspend fun setPostLandmark(postId: String, landmark: Landmark?): Result<Unit>

    /** Bấm lại đúng emoji đang chọn thì bỏ cảm xúc. */
    suspend fun toggleReaction(postId: String, emoji: String): Result<Unit>

    suspend fun reportPost(postId: String, reason: String): Result<Unit>

    /** Sau khi chặn / huỷ kết bạn: bỏ ngay mọi bài của người đó khỏi máy. */
    suspend fun hidePostsByAuthor(authorId: String)
}
