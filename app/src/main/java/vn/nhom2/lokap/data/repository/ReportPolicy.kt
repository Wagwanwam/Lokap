package vn.nhom2.lokap.data.repository

import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import kotlinx.coroutines.tasks.await
import vn.nhom2.lokap.data.remote.Fs
import vn.nhom2.lokap.domain.repository.AppException
import kotlin.time.Duration.Companion.days

/**
 * Luật báo cáo dùng chung cho bài và địa danh, khớp `trustedReporter()` + `hiddenNotice()` trong firestore.rules:
 * - phiếu chỉ tính từ tài khoản đã tạo ít nhất 7 ngày và có ít nhất 1 bạn (khó dựng tài khoản ảo hàng loạt);
 * - phiếu thứ [VOTES_TO_HIDE] ẩn nội dung và bắt buộc kèm thông báo cho tác giả, không có tên người báo cáo.
 */
internal object ReportPolicy {
    const val VOTES_TO_HIDE = 3L
    val MIN_ACCOUNT_AGE = 7.days

    const val POST_HIDDEN = "POST_HIDDEN"
    const val LANDMARK_HIDDEN = "LANDMARK_HIDDEN"

    /** null = được báo cáo; ngược lại là câu báo lỗi cho người dùng. */
    fun problem(createdAtMillis: Long?, friendCount: Long?, now: Long = System.currentTimeMillis()): String? = when {
        createdAtMillis == null || now - createdAtMillis < MIN_ACCOUNT_AGE.inWholeMilliseconds ->
            "Tài khoản cần tạo từ 7 ngày trở lên mới báo cáo được"
        (friendCount ?: 0L) < 1L -> "Cần có ít nhất 1 bạn mới báo cáo được"
        else -> null
    }

    /** Đọc hồ sơ công khai của chính mình trên server (rules cũng đọc đúng document này). */
    suspend fun requireTrusted(db: FirebaseFirestore, uid: String) {
        val me = db.collection(Fs.USERS).document(uid).get(Source.SERVER).await()
        problem(me.getTimestamp(Fs.CREATED_AT)?.toDate()?.time, me.getLong(Fs.FRIEND_COUNT))?.let {
            throw AppException(it, AppException.Reason.ACCOUNT_TOO_NEW)
        }
    }

    /** Id thông báo theo số phiếu lúc ẩn: khôi phục trong Console rồi bị ẩn lại vẫn tạo được thông báo mới. */
    fun postNoticeId(postId: String, votes: Long) = "hidden_${postId}_$votes"
    fun landmarkNoticeId(landmarkId: String, votes: Long) = "lmhidden_${landmarkId}_$votes"

    fun notice(type: String, postId: String?, sourceId: String): Map<String, Any?> = mapOf(
        "type" to type,
        "actorId" to null,
        "postId" to postId,
        "conversationId" to null,
        "sourceId" to sourceId,
        Fs.CREATED_AT to FieldValue.serverTimestamp(),
        "isRead" to false
    )
}
