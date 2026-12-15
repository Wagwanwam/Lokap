package vn.nhom2.lokap.domain.model

import androidx.compose.runtime.Immutable
import java.time.Instant

/** Rules giới hạn 45 đơn vị UTF-16. Không giữ nửa đầu một emoji ở biên cắt. */
const val POST_CAPTION_MAX_LENGTH = 45

fun String.limitPostCaption(): String {
    val end = minOf(length, POST_CAPTION_MAX_LENGTH)
    return substring(0, if (end > 0 && this[end - 1].isHighSurrogate()) end - 1 else end)
}

@Immutable
data class PostLocation(
    val level: LocationLevel,
    val provinceCode: String?,
    val provinceName: String?,
    val wardCode: String?,
    val wardName: String?,
    val placeName: String?,
    val landmarkId: String?,
    val lat: Double?,
    val lng: Double?
)

enum class PostSendState {
    PENDING,
    SENT,
    FAILED
}

@Immutable
data class Reaction(
    val emoji: String,
    val count: Int
)

@Immutable
data class Post(
    val id: String,
    val author: User,
    val imageUrl: String,
    val caption: String?,
    val audience: Audience,
    val location: PostLocation,
    val takenAt: Instant,
    val publicVisibleAt: Instant?,
    val reactions: List<Reaction>,
    val myReaction: String?,
    val sendState: PostSendState,
    /** Tab Bạn bè: ảnh công khai mà người này (mình hoặc bạn bè) đã đăng lại; null = bài gốc. */
    val repostedBy: User? = null,
    val repostedAt: Instant? = null,
    /** Voice kèm ảnh: đường dẫn file trên máy (bài đang gửi) hoặc URL https; null = không có voice. */
    val audioUrl: String? = null,
    val audioDurationMs: Long? = null,
    /** Bài gửi lỗi vì file ghi âm chờ gửi đã mất; Thử lại sẽ gửi ảnh không kèm voice. */
    val voiceLost: Boolean = false,
    /** Lúc đăng (ghi lên máy); null = nguồn không có, coi như takenAt. Chi tiết bài tách ngày chụp / ngày đăng. */
    val createdAt: Instant? = null
)

/** Bản ghi mới trên Android dài 1–30 giây. Không lọc bản ghi cũ khi phát. */
const val POST_VOICE_MAX_MS = 30_000L
const val POST_VOICE_MIN_MS = 1_000L

/** Số lượt đăng lại của 1 bài và mình đã đăng lại chưa. */
@Immutable
data class RepostState(
    val count: Int = 0,
    val isMine: Boolean = false
)
