package vn.nhom2.lokap.domain.city

import java.text.Normalizer
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import vn.nhom2.lokap.domain.model.Landmark
import vn.nhom2.lokap.domain.repository.DeviceLocation

enum class PlaceStatus(val wire: String, val label: String) {
    OPEN("open", "Đang mở"),
    CLOSED("closed", "Đã đóng cửa"),
    DEMOLISHED("demolished", "Đã phá dỡ"),
    RELOCATED("relocated", "Đã chuyển đi"),
    UNVERIFIED("unverified", "Chưa xác minh");

    /** Nơi không còn ở đây: không gợi ý, không mời ghé. */
    val isGone: Boolean get() = this == CLOSED || this == DEMOLISHED || this == RELOCATED

    companion object {
        fun of(wire: String?) = entries.firstOrNull { it.wire == wire } ?: UNVERIFIED
    }
}

/** Một tên của nơi trong một khoảng năm (null = không rõ mốc). */
data class PlaceName(val name: String, val fromYear: Int?, val toYear: Int?) {
    fun covers(year: Int) = (fromYear == null || year >= fromYear) && (toYear == null || year <= toYear)
    val period: String get() = when {
        fromYear != null && toYear != null -> "$fromYear–$toYear"
        fromYear != null -> "từ $fromYear"
        toYear != null -> "tới $toYear"
        else -> ""
    }
}

/** `placeProfiles/{landmarkId}`: chỉ người duyệt sửa. Không có hồ sơ thì coi như đang mở, bán kính mặc định. */
data class PlaceProfile(
    val landmarkId: String,
    val names: List<PlaceName> = emptyList(),
    val status: PlaceStatus = PlaceStatus.OPEN,
    val closedFrom: Int? = null,
    val closedTo: Int? = null,
    val successorId: String? = null,
    val predecessorId: String? = null,
    val source: String = "",
    val radiusM: Int = DEFAULT_RADIUS_M
) {
    /** Tên dùng ở năm [year]; không có tên cũ nào phủ năm đó thì dùng tên hiện tại của địa danh. */
    fun nameIn(year: Int, current: String): String = names.firstOrNull { it.covers(year) }?.name ?: current

    /** "Đã đóng cửa từ 2019" / "Đã phá dỡ 2015–2016". */
    val statusLabel: String get() = when {
        !status.isGone -> status.label
        closedFrom != null && closedTo != null && closedTo != closedFrom -> "${status.label} $closedFrom–$closedTo"
        closedFrom != null -> "${status.label} từ $closedFrom"
        else -> status.label
    }

    companion object {
        const val DEFAULT_RADIUS_M = 150
        const val MIN_RADIUS_M = 30
        const val MAX_RADIUS_M = 2000
        const val MAX_NAMES = 10
    }
}

/**
 * Chọn ứng viên cho thẻ gợi ý sau khi chụp (Đợt 4b, ca A02). Chỉ dùng vị trí màn soạn đã lấy:
 * tuổi ≤ 2 phút, sai số ≤ 100 m, `khoảng cách − sai số ≤ bán kính`. Nơi đã đóng cửa, phá dỡ, chuyển đi
 * không bao giờ được gợi ý. Không tự gắn: kể cả chỉ có một ứng viên, người dùng vẫn phải bấm chọn.
 */
object PlaceSuggest {
    const val MAX_FIX_AGE_MS = 2 * 60_000L
    const val MAX_ACCURACY_M = 100f
    const val MAX_CANDIDATES = 3

    data class Candidate(val landmark: Landmark, val distanceM: Double)

    fun candidates(
        fix: DeviceLocation?,
        nowElapsedMs: Long,
        landmarks: List<Landmark>,
        profiles: Map<String, PlaceProfile>,
        dismissed: Set<String> = emptySet()
    ): List<Candidate> {
        if (fix == null) return emptyList()
        val age = fix.ageMs(nowElapsedMs) ?: return emptyList()
        if (age > MAX_FIX_AGE_MS) return emptyList()
        val accuracy = fix.accuracyM ?: return emptyList()
        if (accuracy > MAX_ACCURACY_M) return emptyList()
        return landmarks.asSequence()
            .filterNot { it.id in dismissed }
            .filterNot { profiles[it.id]?.status?.isGone == true }
            .map { Candidate(it, distanceM(fix.lat, fix.lng, it.lat, it.lng)) }
            .filter { it.distanceM - accuracy <= (profiles[it.landmark.id]?.radiusM ?: PlaceProfile.DEFAULT_RADIUS_M) }
            .sortedBy { it.distanceM }
            .take(MAX_CANDIDATES)
            .toList()
    }

    fun distanceM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2).pow(2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2).pow(2)
        return 2 * r * atan2(sqrt(a), sqrt(1 - a))
    }
}

/** Tìm "Nơi cũ" theo tên hiện tại hoặc tên cũ, không phân biệt dấu (ca A05). */
object GhostSearch {
    data class Hit(val landmark: Landmark, val profile: PlaceProfile, val matchedName: String?)

    /** Nơi có hồ sơ đã đóng/phá dỡ/chuyển đi, hoặc có tên cũ. [query] rỗng thì trả hết. */
    fun search(query: String, landmarks: List<Landmark>, profiles: Map<String, PlaceProfile>): List<Hit> {
        val key = normalize(query)
        return landmarks.mapNotNull { landmark ->
            val profile = profiles[landmark.id] ?: return@mapNotNull null
            if (!profile.status.isGone && profile.names.isEmpty()) return@mapNotNull null
            if (key.isEmpty()) return@mapNotNull Hit(landmark, profile, null)
            val old = profile.names.firstOrNull { normalize(it.name).contains(key) }
            when {
                old != null && normalize(landmark.name).contains(key).not() -> Hit(landmark, profile, old.name)
                normalize(landmark.name).contains(key) -> Hit(landmark, profile, null)
                else -> null
            }
        }.sortedWith(compareBy({ !it.profile.status.isGone }, { it.landmark.name }))
    }

    fun normalize(text: String): String = Normalizer.normalize(text.trim().lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
        .replace('đ', 'd')
}

/** Đồng hồ khởi động (`SystemClock.elapsedRealtime`), tách ra để test được. */
fun interface ElapsedClock {
    fun now(): Long
}
