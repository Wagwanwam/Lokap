package vn.nhom2.lokap.data.twinshot

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.Transaction
import kotlinx.coroutines.tasks.await
import vn.nhom2.lokap.domain.repository.AppException
import vn.nhom2.lokap.domain.twinshot.TwinEndReason
import vn.nhom2.lokap.domain.twinshot.TwinGuards
import vn.nhom2.lokap.domain.twinshot.TwinIds
import vn.nhom2.lokap.domain.twinshot.TwinPairStatus
import vn.nhom2.lokap.domain.twinshot.friendOk

/**
 * Phần dùng chung giữa [FirestoreTwinShotRepository] và [FirestoreTwinPairCloser] (closer chỉ được phụ thuộc
 * Firestore/Auth/WorkManager/DB, không phụ thuộc repository).
 */
/** Lý do huỷ giao dịch nội bộ (không phải lỗi hiện cho người dùng), giữ nguyên khi SDK bọc lại. */
internal interface TwinAbort

internal object TwinPairOps {

    /** Giao dịch TwinShot (D20): luôn `runTransaction`, kiểm lại phiên đăng nhập trong giao dịch. */
    suspend fun <T> tx(db: FirebaseFirestore, auth: FirebaseAuth, me: String, block: (Transaction) -> T): T = try {
        db.runTransaction { t ->
            check(auth.currentUser?.uid == me) { "Phiên đăng nhập đã thay đổi" }
            block(t)
        }.await()
    } catch (e: Exception) {
        // Lý do huỷ ném trong giao dịch có thể bị SDK bọc lại: trả đúng AppException tiếng Việt
        throw e.appCause() ?: e
    }

    private fun Throwable.appCause(): Exception? {
        var c: Throwable? = this
        while (c != null) {
            if (c is AppException || c is TwinAbort) return c as Exception
            c = c.cause.takeIf { it !== c }
        }
        return null
    }

    fun denied(e: Throwable): Boolean =
        e is FirebaseFirestoreException && e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED

    fun other(pairId: String, me: String): String =
        TwinIds.members(pairId)?.takeIf { me in it }?.first { it != me } ?: throw AppException("Liên kết đã kết thúc")

    /**
     * Đọc trước khoá của bạn kia (§2.1 decline/stop): chỉ xoá khi khoá còn trỏ ĐÚNG {pairId, generation}.
     * Khoá không có / trỏ cặp khác → rules từ chối đọc → không xoá.
     */
    suspend fun partnerLockMatches(db: FirebaseFirestore, other: String, pairId: String, generation: Long): Boolean = try {
        db.twinLock(other).get(Source.SERVER).await().toTwinLock()?.let { it.pairId == pairId && it.generation == generation } == true
    } catch (e: FirebaseFirestoreException) {
        if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) false else throw e
    }

    fun endData(me: String, reason: TwinEndReason): Map<String, Any?> = mapOf(
        Tw.STATUS to TwinPairStatus.ENDED.wire,
        Tw.ENDED_AT to FieldValue.serverTimestamp(),
        Tw.ENDED_BY to me,
        Tw.END_REASON to reason.wire
    )

    /**
     * pair.closeOnUnfriend (§2.1): chỉ khi cặp đang invited/active và KHÔNG còn là bạn như lúc mời.
     * true = máy này vừa đóng cặp. PERMISSION_DENIED → đọc lại và thử thêm một lần.
     */
    suspend fun closeOnUnfriend(db: FirebaseFirestore, auth: FirebaseAuth, me: String, pairId: String): Boolean {
        val other = other(pairId, me)
        repeat(2) { attempt ->
            try {
                val current = db.twinPair(pairId).get(Source.SERVER).await().toTwinPair() ?: return false
                if (current.status == TwinPairStatus.ENDED) return false
                val partnerLock = partnerLockMatches(db, other, pairId, current.generation)
                return tx(db, auth, me) { t ->
                    val pairRef = db.twinPair(pairId)
                    val pair = t.get(pairRef).toTwinPair()
                    if (pair == null || pair.status == TwinPairStatus.ENDED) return@tx false
                    val friend = t.get(db.friendship(pairId)).toFriendLink()
                    if (pair.friendOk(friend)) return@tx false
                    val myLock = t.get(db.twinLock(me)).toTwinLock()
                    t.update(pairRef, endData(me, TwinEndReason.UNFRIENDED))
                    if (myLock?.pairId == pairId && myLock.generation == pair.generation) t.delete(db.twinLock(me))
                    if (partnerLock && pair.generation == current.generation) t.delete(db.twinLock(other))
                    true
                }
            } catch (e: Exception) {
                if (!denied(e) || attempt == 1) throw e
            }
        }
        return false
    }

    /** lock.selfHeal (§2.1, D8): xoá khoá của mình khi cặp nó trỏ tới không còn / ended / khác generation. */
    suspend fun healLock(db: FirebaseFirestore, auth: FirebaseAuth, me: String) {
        tx(db, auth, me) { t ->
            val lockRef = db.twinLock(me)
            val lock = t.get(lockRef).toTwinLock() ?: return@tx Unit
            val pair = t.get(db.twinPair(lock.pairId)).toTwinPair()
            if (TwinGuards.lockStale(lock, pair)) t.delete(lockRef)
            Unit
        }
    }
}
