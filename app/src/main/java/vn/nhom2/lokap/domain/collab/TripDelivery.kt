package vn.nhom2.lokap.domain.collab

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow

enum class DraftStatus { LOCAL, QUEUED, SENDING, CONFIRMING, FAILED, LOCKED, REMOVED, SENT }
enum class TripGate { OPEN, LOCKED, REMOVED }
class TripDenied(val reason: TripGate) : Exception()

/**
 * key là mã tệp riêng trên máy. media có thể đổi sau khi đối soát lần gửi trước.
 * bound* là chỗ relay đã giữ cho media. asked: đã gọi publish mà chưa biết máy chủ có nhận hay không.
 */
data class TripDraft(
    val uid: String, val key: String, val trip: String, val joinId: String, val intake: String, val stage: String,
    val path: String = "", val taken: Long? = null, val imported: Long = System.currentTimeMillis(),
    val batch: String = key, val position: Int = 0, val status: DraftStatus = DraftStatus.LOCAL,
    val media: String = key, val boundStage: String? = null, val boundIntake: String? = null,
    val url: String? = null, val attempts: Int = 0, val generation: String = tripId(),
    val lastAttempt: Long? = null,
    val boundJoin: String? = null, val asked: Boolean = false
) {
    val scheduled get() = status == DraftStatus.QUEUED || status == DraftStatus.SENDING || status == DraftStatus.CONFIRMING

    fun permission(active: Boolean, memberJoin: String, role: String, state: String, round: String): TripGate = when {
        !active || memberJoin != joinId || role !in setOf("owner","editor","contributor") -> TripGate.REMOVED
        state != "OPEN" || round != intake -> TripGate.LOCKED
        else -> TripGate.OPEN
    }
}

/** Chỉ gọi khi tác giả bấm gửi. Đã rời rồi vào lại thì gửi theo lần vào mới, không bao giờ sang album khác. */
fun TripDraft.resend(target: TripTarget, stage: String, taken: Long?, batch: String, position: Int): TripDraft {
    require(stage in target.stages && !scheduled && status != DraftStatus.SENT)
    require(trip.isEmpty() || trip == target.trip) { "Ảnh này thuộc album khác." }
    return copy(trip=target.trip,joinId=target.joinId,intake=target.intake,stage=stage,
        taken=taken ?: this.taken,batch=batch,position=position,status=DraftStatus.QUEUED,
        generation=tripId(),attempts=0)
}

data class TripTarget(
    val trip: String, val joinId: String, val intake: String, val stages: List<String>, val zone: String
)

fun TripAlbum.target() = TripTarget(info.id,me.joinId,info.intake,stages.map { it.id },info.zone)

interface TripTransfer {
    suspend fun gate(d: TripDraft): TripGate
    suspend fun contributed(d: TripDraft): Boolean
    suspend fun upload(d: TripDraft, valid: () -> Boolean): String
    suspend fun publish(d: TripDraft)
}

fun interface TripPending { suspend fun count(): Int }

interface TripQueue : TripPending {
    fun drafts(uid: String): Flow<List<TripDraft>>
    fun targets(uid: String): Flow<List<TripTarget>>
    suspend fun remember(uid: String, target: TripTarget?, trip: String)
    suspend fun prepare(uid: String, key: String, path: String, target: TripTarget?): TripDraft
    suspend fun enqueue(uid: String, key: String, target: TripTarget, stage: String, taken: Long?, batch: String, position: Int)
    fun cover(uid: String, trip: String): Flow<CoverDraft?>
    /** null là bỏ lựa chọn đang giữ. */
    suspend fun holdCover(uid: String, trip: String, draft: CoverDraft?)
    /** false khi ảnh đã vào album trước khi kịp dừng. */
    suspend fun stop(uid: String, key: String, discard: Boolean): Boolean
}

/** Mỗi lần chạy mới đều đọc lại bản ghi bền. Ghi checkpoint trước khi làm việc có tác dụng phụ. */
class TripDelivery(private val remote: TripTransfer) {
    private companion object { const val MAX_ATTEMPTS = 5 }

    /** Trước khi dừng hoặc xoá nháp: hỏi máy chủ đã nhận ảnh chưa. Không hỏi được thì không cho dừng. */
    suspend fun settle(row: TripDraft, save: suspend (TripDraft) -> Unit): TripDraft {
        if (!row.asked) return row
        val arrived = try {
            remote.contributed(row)
        } catch (e: IOException) {
            throw IllegalStateException("Chưa biết ảnh đã vào album chưa. Có mạng rồi thử lại.",e)
        }
        val next = if (arrived) row.copy(status=DraftStatus.SENT) else row.copy(asked=false)
        save(next)
        return next
    }

    suspend fun run(initial: TripDraft, valid: () -> Boolean, save: suspend (TripDraft) -> Unit) {
        if (!initial.scheduled || !valid()) return
        var row = initial
        suspend fun checkpoint(next: TripDraft) {
            currentCoroutineContext().ensureActive()
            if (!valid()) throw CancellationException()
            save(next)
            row = next
        }
        suspend fun checkGate() {
            if (!valid()) throw CancellationException()
            val gate = remote.gate(row)
            if (gate != TripGate.OPEN) throw TripDenied(gate)
        }
        try {
            // Ảnh ở lần vào cũ nhóm không còn thấy, nên vào lại là gửi mới chứ không đối soát.
            val rejoined = row.boundJoin != null && row.boundJoin != row.joinId
            if (row.boundStage != null && !rejoined) {
                if (remote.contributed(row)) {
                    checkpoint(row.copy(status=DraftStatus.SENT))
                    return
                }
                row = row.copy(asked=false)
            }
            checkGate()
            // Có thể bị ngắt ở lần cuối. Đối soát biên nhận trước khi dừng tự gửi.
            if (row.attempts >= MAX_ATTEMPTS) {
                checkpoint(row.copy(status=DraftStatus.FAILED))
                return
            }
            val moved = rejoined || row.boundStage != null && (row.boundStage != row.stage || row.boundIntake != row.intake)
            checkpoint(row.copy(status=DraftStatus.SENDING, attempts=row.attempts+1,
                lastAttempt=System.currentTimeMillis(), boundStage=row.stage, boundIntake=row.intake, boundJoin=row.joinId, asked=false,
                media=if (moved) tripId() else row.media, url=if (moved) null else row.url))
            if (row.url == null) {
                if (!valid()) return
                val receipt = remote.upload(row,valid)
                if (!valid()) return
                checkpoint(row.copy(url=receipt))
            }
            checkGate()
            if (!valid()) return
            // Nếu người dùng vừa dừng gửi thì Room từ chối checkpoint này.
            checkpoint(row.copy(status=DraftStatus.CONFIRMING,asked=true))
            if (!valid()) return
            remote.publish(row)
            checkpoint(row.copy(status=DraftStatus.SENT))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!valid()) return
            val attempts = maxOf(initial.attempts+1,row.attempts).coerceAtMost(MAX_ATTEMPTS)
            val status = when {
                e is TripDenied && e.reason == TripGate.LOCKED -> DraftStatus.LOCKED
                e is TripDenied -> DraftStatus.REMOVED
                e is IOException && attempts < MAX_ATTEMPTS -> DraftStatus.QUEUED
                else -> DraftStatus.FAILED
            }
            checkpoint(row.copy(status=status, attempts=attempts))
        }
    }
}

fun tripThumbnail(url: String): String =
    if (url.startsWith("https://res.cloudinary.com/")) url.replace("/image/upload/","/image/upload/c_fill,w_360,h_360,q_auto/")
    else url
