package vn.nhom2.lokap.domain.city

import java.time.Duration
import java.time.Instant

/** Đợt 4c · "Chụp tiếp góc này". Lời nhờ và ảnh trả lời không có trường vị trí nào, chỉ hai người đọc. */
enum class ReshootStatus(val wire: String, val label: String) {
    PENDING("pending", "Đang chờ"),
    ACCEPTED("accepted", "Đã nhận"),
    LATER("later", "Để sau"),
    DECLINED("declined", "Đã từ chối");

    companion object {
        fun of(wire: String?) = entries.firstOrNull { it.wire == wire } ?: PENDING
    }
}

enum class ReshootAngle(val wire: String, val label: String) {
    SAME("same", "Cùng góc"),
    OTHER("other", "Góc khác");

    companion object {
        fun of(wire: String?) = entries.firstOrNull { it.wire == wire } ?: SAME
    }
}

data class ReshootRequest(
    val id: String,
    val fromId: String,
    val toId: String,
    val fromName: String,
    val landmarkId: String,
    val landmarkName: String,
    val historyId: String,
    val message: String,
    val status: ReshootStatus,
    val createdAt: Instant?,
    val respondedAt: Instant? = null
) {
    /** Hết hạn sau [Reshoot.TTL] tính từ giờ server lúc gửi; rules kiểm lại bằng giờ server. */
    fun isExpired(now: Instant): Boolean = createdAt != null && !now.isBefore(createdAt.plus(Reshoot.TTL))

    fun otherId(me: String): String = if (me == fromId) toId else fromId

    /** Người được nhờ: nhận, để sau, từ chối khi còn hạn. */
    fun canRespond(me: String, now: Instant): Boolean =
        me == toId && (status == ReshootStatus.PENDING || status == ReshootStatus.LATER) && !isExpired(now)

    /** Người được nhờ chụp một ảnh (nhận luôn nếu chưa nhận); người nhờ nối ảnh thứ ba khi đã có ảnh trả lời. */
    fun canReply(me: String, now: Instant, replied: Set<String>): Boolean = when {
        isExpired(now) || me in replied -> false
        me == toId -> status != ReshootStatus.DECLINED
        me == fromId -> toId in replied
        else -> false
    }
}

data class ReshootReply(
    val authorId: String,
    val imageUrl: String,
    val angle: ReshootAngle,
    val note: String,
    val createdAt: Instant?
)

sealed interface ReshootLoad {
    data object Loading : ReshootLoad
    data class Loaded(val request: ReshootRequest) : ReshootLoad
    /** Không còn, đã rút, hết là bạn hoặc chặn nhau: không lộ lý do. */
    data object Gone : ReshootLoad
}

object Reshoot {
    val TTL: Duration = Duration.ofDays(7)
    const val MESSAGE_MAX = 120
    const val NOTE_MAX = 120
    /** Rules đọc quan hệ bạn của từng cặp trong truy vấn `pairId in [...]`: tối đa 10 lần đọc mỗi truy vấn. */
    const val PAIRS_PER_QUERY = 10

    /** Trùng id `friendships/{uid nhỏ}_{uid lớn}`. */
    fun pairId(a: String, b: String): String = if (a < b) "${a}_$b" else "${b}_$a"
}

/** Giờ hiện tại, tách ra để test hạn 7 ngày. */
fun interface WallClock {
    fun now(): Instant
}
