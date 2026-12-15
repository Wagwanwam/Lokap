package vn.nhom2.lokap.domain.twinshot

import java.time.Instant
import java.time.LocalDate
import vn.nhom2.lokap.domain.model.UsageConsent
import vn.nhom2.lokap.domain.model.UsagePurpose
import vn.nhom2.lokap.domain.studio.PhotoRef

/** Cầu chỉ đọc cho Studio (5c). Mỗi lần gọi đọc server; không cache giữa các lần gọi. */
interface TwinJournalReader {
    /** Các buổi đã xong của cặp đang mở của người gọi (status done, đủ 2 ảnh), mới nhất trước. Rỗng nếu không có cặp mở. */
    suspend fun entries(uid: String): Result<List<TwinEntry>>

    /**
     * Với mỗi sessionId: OK + URL mới chỉ khi cặp còn mở, cùng generation, buổi done, đủ 2 ảnh và CẢ HAI
     * có exportConsent[uid][purpose] == GRANTED với scopeVersion 1; ngược lại NEEDS_CONSENT hoặc GONE.
     */
    suspend fun standing(uid: String, sessionIds: Set<String>, purpose: UsagePurpose): Result<Map<String, TwinStanding>>

    object None : TwinJournalReader {
        override suspend fun entries(uid: String): Result<List<TwinEntry>> = Result.success(emptyList())
        override suspend fun standing(uid: String, sessionIds: Set<String>, purpose: UsagePurpose): Result<Map<String, TwinStanding>> =
            Result.success(sessionIds.associateWith { TwinStanding(TwinUse.GONE) })
    }
}

data class TwinEntry(
    val sessionId: String, val pairId: String, val day: LocalDate, val activity: TwinActivity, val title: String,
    val mine: TwinPhoto, val theirs: TwinPhoto, val consent: Map<String, Map<UsagePurpose, UsageConsent>>
)

/** [capturedAt] đã chỉnh theo giờ server; giờ địa phương = [capturedAt] ở UTC+[utcOffsetMin]. */
data class TwinPhoto(
    val owner: String, val url: String, val capturedAt: Instant?, val utcOffsetMin: Int, val message: String, val cityLabel: String?
)

enum class TwinUse { OK, NEEDS_CONSENT, GONE }

data class TwinStanding(val use: TwinUse, val urls: Map<PhotoRef, String> = emptyMap())
