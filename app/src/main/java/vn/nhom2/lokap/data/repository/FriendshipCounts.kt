package vn.nhom2.lokap.data.repository

import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Transaction
import kotlinx.coroutines.tasks.await
import vn.nhom2.lokap.data.remote.Fs
import vn.nhom2.lokap.domain.repository.AppException

internal const val FRIEND_LIMIT = 20

/**
 * Hai hồ sơ được đọc trong cùng transaction với quan hệ. Khi hai lời mời được
 * chấp nhận đồng thời, Firestore chạy lại giao dịch sau với số lượng mới nhất.
 */
internal fun Transaction.checkFriendCapacity(
    db: FirebaseFirestore, me: String, other: String, accepting: Boolean
) {
    val mine = get(db.collection(Fs.USERS).document(me))
    val peer = get(db.collection(Fs.USERS).document(other))
    if (!mine.exists() || !peer.exists()) throw AppException("Tài khoản không còn tồn tại")
    if (mine.friendCount >= FRIEND_LIMIT) {
        throw AppException("Bạn đã đạt giới hạn $FRIEND_LIMIT người bạn", AppException.Reason.FRIEND_LIMIT)
    }
    if (peer.friendCount >= FRIEND_LIMIT) {
        throw AppException("Người này đã đủ $FRIEND_LIMIT bạn", AppException.Reason.FRIEND_LIMIT_OTHER)
    }
    if (accepting) {
        recordChange(db, me, other)
        update(mine.reference, Fs.FRIEND_COUNT, mine.friendCount + 1)
        update(peer.reference, Fs.FRIEND_COUNT, peer.friendCount + 1)
    }
}

private val DocumentSnapshot.friendCount: Long get() = getLong(Fs.FRIEND_COUNT) ?: 0L

// Rules dùng dấu này để đối chiếu cả hai bộ đếm với đúng một cặp thay đổi.
// Không đưa mã của bạn vừa thêm hoặc xoá vào hồ sơ công khai.
private fun Transaction.recordChange(db: FirebaseFirestore, me: String, other: String) {
    set(db.collection("friendChanges").document(me), mapOf(
        "pairId" to Fs.pairId(me, other), "changedAt" to FieldValue.serverTimestamp()
    ))
}

internal fun Transaction.deleteRelationship(
    db: FirebaseFirestore, me: String, other: String, pair: DocumentSnapshot
) {
    if (!pair.exists()) return
    if (pair.getString(Fs.STATUS) == Fs.ACCEPTED) {
        val profiles = listOf(me, other).map { get(db.collection(Fs.USERS).document(it)) }
        recordChange(db, me, other)
        profiles.filter { it.friendCount > 0 }.forEach {
            update(it.reference, Fs.FRIEND_COUNT, it.friendCount - 1)
        }
    }
    delete(pair.reference)
}

internal suspend fun removeFriendship(db: FirebaseFirestore, me: String, other: String) {
    val pair = db.collection(Fs.FRIENDSHIPS).document(Fs.pairId(me, other))
    db.runTransaction { tx -> tx.deleteRelationship(db, me, other, tx.get(pair)) }.await()
}
