package vn.nhom2.lokap.domain.twinshot

import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.UUID

/** Id 32 hex không gạch (scheduleId, requestId, Cloudinary public id, D25). Không chứa `_`. */
fun twinId(): String = UUID.randomUUID().toString().replace("-", "")

/** Bản sao `Fs.pairId`: trùng id `friendships/{uid nhỏ}_{uid lớn}` (uid không chứa `_`). */
fun twinPairId(a: String, b: String): String = if (a < b) "${a}_$b" else "${b}_$a"

object TwinIds {
    private val HEX32 = Regex("^[0-9a-f]{32}$")
    private val DAY = Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$")
    private val UID = Regex("^[A-Za-z0-9]{1,128}$")

    fun isId(id: String): Boolean = HEX32.matches(id)

    /** Ngày dạng `yyyy-MM-dd` (D14). */
    fun dayKey(day: LocalDate): String = day.toString()

    fun parseDay(key: String): LocalDate? =
        if (!DAY.matches(key)) null else try { LocalDate.parse(key) } catch (_: DateTimeParseException) { null }

    fun pairId(a: String, b: String): String = twinPairId(a, b)

    /** `[a, b]` đã sắp xếp, null nếu id không hợp lệ. */
    fun members(pairId: String): List<String>? {
        val parts = pairId.split('_')
        if (parts.size != 2 || parts[0] == parts[1] || !parts.all { UID.matches(it) } || parts[0] > parts[1]) return null
        return parts
    }

    fun sessionId(scheduleId: String, day: LocalDate): String = "${scheduleId}_${dayKey(day)}"

    fun parseSessionId(id: String): Pair<String, LocalDate>? {
        val parts = id.split('_')
        if (parts.size != 2 || !isId(parts[0])) return null
        val day = parseDay(parts[1]) ?: return null
        return parts[0] to day
    }

    /** Ảnh TwinShot trên Cloudinary: `lokap/twinshot/<uid>/<requestId>`. */
    fun imagePublicId(uid: String, requestId: String): String = "lokap/twinshot/$uid/$requestId"
}

/** Id thông báo trong `users/{recipient}/notifications` (D3, D3′, D26). Ký tự `[A-Za-z0-9_-]`, ≤ 150. */
object TwinNoticeIds {
    const val INVITE = "twin_invite_"
    const val SCHEDULE = "twin_sched_"
    const val OVERRIDE = "twin_over_"
    const val READY = "twin_ready_"
    const val REMIND = "twin_remind_"

    fun invite(pairId: String, generation: Long): String = "$INVITE${pairId}_$generation"
    fun schedule(scheduleId: String, version: Int): String = "$SCHEDULE${scheduleId}_$version"
    fun override(scheduleId: String, day: LocalDate, version: Int): String = "$OVERRIDE${scheduleId}_${TwinIds.dayKey(day)}_$version"
    fun ready(sessionId: String): String = "$READY$sessionId"
    /** Chỉ dùng cho thông báo nhắc cục bộ, không ghi lên Firestore. */
    fun remind(sessionId: String): String = "$REMIND$sessionId"

    /** `sourceId` đi kèm mỗi loại thông báo (§1.9). */
    fun overrideSource(scheduleId: String, day: LocalDate): String = "${scheduleId}_${TwinIds.dayKey(day)}"

    /** Tách id để điều hướng. null = không phải id TwinShot hợp lệ. */
    fun target(id: String): TwinNoticeTarget? = when {
        id.startsWith(INVITE) -> {
            val rest = id.removePrefix(INVITE)
            val cut = rest.lastIndexOf('_')
            val pairId = if (cut > 0) rest.substring(0, cut) else null
            val gen = if (cut > 0) rest.substring(cut + 1).toPositiveLong() else null
            if (pairId != null && gen != null && TwinIds.members(pairId) != null) TwinNoticeTarget.Pair(pairId, gen) else null
        }
        id.startsWith(SCHEDULE) -> {
            val parts = id.removePrefix(SCHEDULE).split('_')
            val v = parts.getOrNull(1)?.toPositiveLong()
            if (parts.size == 2 && TwinIds.isId(parts[0]) && v != null && v <= Int.MAX_VALUE)
                TwinNoticeTarget.Schedule(parts[0], v.toInt()) else null
        }
        id.startsWith(OVERRIDE) -> {
            val parts = id.removePrefix(OVERRIDE).split('_')
            val day = parts.getOrNull(1)?.let(TwinIds::parseDay)
            val v = parts.getOrNull(2)?.toPositiveLong()
            if (parts.size == 3 && TwinIds.isId(parts[0]) && day != null && v != null && v <= Int.MAX_VALUE)
                TwinNoticeTarget.Override(parts[0], day, v.toInt()) else null
        }
        id.startsWith(READY) -> session(id.removePrefix(READY))
        id.startsWith(REMIND) -> session(id.removePrefix(REMIND))
        else -> null
    }

    private fun session(sid: String): TwinNoticeTarget? =
        TwinIds.parseSessionId(sid)?.let { TwinNoticeTarget.Session(sid, it.first, it.second) }

    private fun String.toPositiveLong(): Long? =
        if (isNotEmpty() && length <= 18 && all { it in '0'..'9' } && first() != '0') toLong() else null
}

sealed interface TwinNoticeTarget {
    data class Pair(val pairId: String, val generation: Long) : TwinNoticeTarget
    data class Schedule(val scheduleId: String, val version: Int) : TwinNoticeTarget
    data class Override(val scheduleId: String, val day: LocalDate, val version: Int) : TwinNoticeTarget
    data class Session(val sessionId: String, val scheduleId: String, val day: LocalDate) : TwinNoticeTarget
}
