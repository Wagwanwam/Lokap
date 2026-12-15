package vn.nhom2.lokap.domain.city

import java.time.Instant

/** Cách người góp ghi năm chụp. Không bao giờ lấy ngày quét, ngày đăng hay EXIF làm năm chụp. */
enum class YearKind(val wire: String) {
    EXACT("exact"),
    /** "Khoảng năm 1997": một năm, có nhãn ước lượng. */
    APPROX("approx"),
    /** "1995–1998": một khoảng năm, có nhãn ước lượng. */
    RANGE("range"),
    UNKNOWN("unknown");

    companion object {
        fun of(wire: String?) = entries.firstOrNull { it.wire == wire } ?: UNKNOWN
    }
}

/** Bản phục hồi hoặc tô màu luôn mang nhãn (docx mục 04). */
enum class Edition(val wire: String, val label: String?) {
    ORIGINAL("original", null),
    RESTORED("restored", "Bản phục hồi"),
    COLORIZED("colorized", "Bản tô màu");

    companion object {
        fun of(wire: String?) = entries.firstOrNull { it.wire == wire } ?: ORIGINAL
    }
}

enum class HistoryStatus(val wire: String, val label: String) {
    PENDING("pending", "Chờ duyệt"),
    NEEDS_INFO("needs_info", "Cần bổ sung"),
    APPROVED("approved", "Đã duyệt"),
    WITHDRAWN("withdrawn", "Đã rút");

    companion object {
        fun of(wire: String?) = entries.firstOrNull { it.wire == wire } ?: PENDING
    }
}

/** Năm chụp do người góp nhập. [from], [to] null khi chưa rõ. */
data class YearSpan(val kind: YearKind, val from: Int?, val to: Int?) {
    val isKnown: Boolean get() = kind != YearKind.UNKNOWN && from != null && to != null
    val isEstimate: Boolean get() = kind == YearKind.APPROX || kind == YearKind.RANGE

    fun covers(year: Int): Boolean = isKnown && year in from!!..to!!

    /** Khoảng cách tới [year] tính theo năm gần nhất của khoảng; chưa rõ năm thì null. */
    fun distanceTo(year: Int): Int? = when {
        !isKnown -> null
        year < from!! -> from - year
        year > to!! -> year - to
        else -> 0
    }

    val label: String get() = when (kind) {
        YearKind.EXACT -> "Năm $from"
        YearKind.APPROX -> "Khoảng năm $from"
        YearKind.RANGE -> "Ước lượng $from–$to"
        YearKind.UNKNOWN -> "Chưa rõ năm"
    }

    /** Lỗi cần sửa trước khi gửi, null khi hợp lệ. Giống rules: 1800 tới năm nay, khoảng tối đa 50 năm. */
    fun problem(thisYear: Int): String? = when (kind) {
        YearKind.UNKNOWN -> null
        YearKind.EXACT, YearKind.APPROX -> when {
            from == null -> "Nhập năm chụp"
            from < MIN_YEAR || from > thisYear -> "Năm từ $MIN_YEAR tới $thisYear"
            else -> null
        }
        YearKind.RANGE -> when {
            from == null || to == null -> "Nhập đủ năm đầu và năm cuối"
            from < MIN_YEAR || to > thisYear -> "Năm từ $MIN_YEAR tới $thisYear"
            from >= to -> "Năm đầu phải trước năm cuối"
            to - from > MAX_RANGE -> "Khoảng năm tối đa $MAX_RANGE năm"
            else -> null
        }
    }

    /** Dạng ghi lên server: năm chính xác và ước lượng một năm có from == to. */
    fun normalized(): YearSpan = when (kind) {
        YearKind.UNKNOWN -> YearSpan(kind, null, null)
        YearKind.EXACT, YearKind.APPROX -> YearSpan(kind, from, from)
        YearKind.RANGE -> this
    }

    companion object {
        const val MIN_YEAR = 1800
        const val MAX_RANGE = 50
        val Unknown = YearSpan(YearKind.UNKNOWN, null, null)
    }
}

/** Phần tác giả nhập (bước 2), dùng cho nháp, lần gửi đầu và lần bổ sung. */
data class HistoryContent(
    val years: YearSpan = YearSpan.Unknown,
    val angle: String = "",
    val story: String = "",
    val originalAuthor: String = "",
    val source: String = "",
    val edition: Edition = Edition.ORIGINAL,
    val allowReshoot: Boolean = true,
    /** Người góp báo "nơi này đã đổi tên / đóng cửa" (Đợt 4b); người duyệt đọc rồi sửa hồ sơ nơi. */
    val placeNote: String = ""
) {
    /** Lỗi đầu tiên cần sửa, null khi gửi được. */
    fun problem(thisYear: Int): String? = years.problem(thisYear) ?: when {
        angle.length > ANGLE_MAX -> "Tên góc chụp tối đa $ANGLE_MAX ký tự"
        story.length > STORY_MAX -> "Câu chuyện tối đa $STORY_MAX ký tự"
        originalAuthor.length > AUTHOR_MAX -> "Tên tác giả gốc tối đa $AUTHOR_MAX ký tự"
        source.isBlank() -> "Ghi nguồn ảnh (ví dụ: ảnh tự chụp, album gia đình)"
        source.length > SOURCE_MAX -> "Nguồn tối đa $SOURCE_MAX ký tự"
        placeNote.length > PLACE_NOTE_MAX -> "Ghi chú về nơi tối đa $PLACE_NOTE_MAX ký tự"
        else -> null
    }

    companion object {
        const val ANGLE_MAX = 60
        const val STORY_MAX = 500
        const val AUTHOR_MAX = 100
        const val SOURCE_MAX = 200
        const val NOTE_MAX = 300
        const val PLACE_NOTE_MAX = 200
    }
}

data class HistoryAuthor(val id: String, val username: String, val displayName: String, val avatarUrl: String?)

/** Tư liệu trên server (`landmarks/{landmarkId}/history/{id}`). */
data class HistoryItem(
    val id: String,
    val landmarkId: String,
    val author: HistoryAuthor,
    val imageUrl: String,
    val content: HistoryContent,
    val status: HistoryStatus,
    val version: Int,
    val reviewNote: String?,
    val withdrawReason: String?,
    val submittedAt: Instant?
) {
    val years: YearSpan get() = content.years
}

/** Nháp chỉ nằm trên máy, gắn với tài khoản tạo ra nó (Room `city.db`). */
data class HistoryDraft(
    val id: String,
    val ownerUid: String,
    val landmarkId: String,
    val landmarkName: String,
    /** Ảnh đã xoay, thu nhỏ và bỏ EXIF/GPS, nằm trong thư mục riêng của tài khoản. */
    val imagePath: String,
    val content: HistoryContent,
    val updatedAt: Long
)

/** Phiếu báo sai một tư liệu đã duyệt. */
data class HistoryReport(
    val landmarkId: String,
    val historyId: String,
    val reporterId: String,
    val reason: String,
    val createdAt: Instant?
)

/** Danh sách tư liệu đã duyệt của một địa danh. [truncated] = còn nhiều hơn số đã tải (hiện "200+"). */
data class ApprovedHistory(val items: List<HistoryItem>, val truncated: Boolean) {
    companion object {
        const val LIMIT = 200
        val Empty = ApprovedHistory(emptyList(), false)
    }
}
