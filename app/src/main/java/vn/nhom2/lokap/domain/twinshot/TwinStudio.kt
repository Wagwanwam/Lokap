package vn.nhom2.lokap.domain.twinshot

import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import vn.nhom2.lokap.domain.model.UsagePurpose
import vn.nhom2.lokap.domain.model.allows
import vn.nhom2.lokap.domain.studio.PhotoRef
import vn.nhom2.lokap.domain.studio.TwinPair

/**
 * Nối nhật ký đôi với Studio mẫu 05 "Yêu xa" (5c, CONTRACT §5.1/§5.3). Thuần Kotlin, không đọc mạng.
 * Ảnh TwinShot trong sách = `PhotoRef(id = "<sessionId>:<uid>", join = "twin:<sessionId>")`; URL luôn lấy mới
 * từ [TwinJournalReader.standing], không lưu trong sách.
 */
object TwinStudio {
    const val JOIN_PREFIX = "twin:"

    fun ref(sessionId: String, owner: String): PhotoRef = PhotoRef("$sessionId:$owner", "$JOIN_PREFIX$sessionId")

    /** sessionId của một ảnh TwinShot trong sách; null với ảnh khác (ảnh riêng, ảnh album nhóm). */
    fun sessionOf(ref: PhotoRef): String? =
        ref.join.takeIf { it.startsWith(JOIN_PREFIX) }?.removePrefix(JOIN_PREFIX)?.takeIf { TwinIds.parseSessionId(it) != null }

    private val TIME = DateTimeFormatter.ofPattern("HH:mm dd/MM")

    /** Giờ địa phương lúc chụp của một bên, ví dụ "19:30 19/12 (UTC+7)", "08:15 20/12 (UTC+5:30)", "12:00 19/12 (UTC)". */
    fun localTime(capturedAt: Instant, utcOffsetMin: Int): String {
        val offset = ZoneOffset.ofTotalSeconds(utcOffsetMin.coerceIn(TwinConst.UTC_OFFSET_MIN, TwinConst.UTC_OFFSET_MAX) * 60)
        return "${capturedAt.atOffset(offset).format(TIME)} (${offsetLabel(utcOffsetMin)})"
    }

    fun localTime(photo: TwinPhoto): String = photo.capturedAt?.let { localTime(it, photo.utcOffsetMin) }.orEmpty()

    fun offsetLabel(utcOffsetMin: Int): String {
        if (utcOffsetMin == 0) return "UTC"
        val sign = if (utcOffsetMin > 0) "+" else "-"
        val abs = kotlin.math.abs(utcOffsetMin)
        val h = abs / 60
        val m = abs % 60
        return if (m == 0) "UTC$sign$h" else "UTC$sign$h:${m.toString().padStart(2, '0')}"
    }
}

/** Cả hai chủ ảnh đồng ý cho cùng mục đích và đúng phiên bản. */
fun TwinEntry.allows(purpose: UsagePurpose): Boolean =
    purpose in TWIN_EXPORT_PURPOSES && mine.owner != theirs.owner && listOf(mine.owner, theirs.owner).all { uid ->
        val grant = consent[uid]?.get(purpose)
        grant != null && grant.ownerId == uid && grant.mediaId == sessionId && grant.allows(purpose, TwinConst.SCOPE_VERSION)
    }

fun TwinEntry.urls(): Map<PhotoRef, String> = mapOf(
    TwinStudio.ref(sessionId, mine.owner) to mine.url,
    TwinStudio.ref(sessionId, theirs.owner) to theirs.url
)

/** Nguồn tạo sách chưa chọn mục đích. Khi xuất phải hỏi lại đúng mục đích đã chọn. */
fun TwinEntry.shareable() = TWIN_EXPORT_PURPOSES.any(::allows)

fun TwinEntry.toPair(): TwinPair = TwinPair(
    activity = title.ifBlank { activity.title },
    mine = TwinStudio.ref(sessionId, mine.owner),
    theirs = TwinStudio.ref(sessionId, theirs.owner),
    myTime = TwinStudio.localTime(mine),
    theirTime = TwinStudio.localTime(theirs),
    myNote = mine.message,
    theirNote = theirs.message
)
