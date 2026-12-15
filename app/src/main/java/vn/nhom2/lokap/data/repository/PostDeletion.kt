package vn.nhom2.lokap.data.repository

import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FieldValue
import vn.nhom2.lokap.data.remote.CloudinaryUploader
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import kotlinx.coroutines.tasks.await
import vn.nhom2.lokap.data.remote.Fs

// Mỗi lượt xoá bình luận hoặc đăng lại có thể cần một lần tra quyền của bài cha.
private const val DELETE_PAGE_SIZE = 20L

/** Chỉ dùng cho nhóm tài liệu có cùng quyền xoá, không phải tra nhiều bài cha khác nhau. */
internal suspend fun FirebaseFirestore.deleteMatching(query: Query) {
    while (true) {
        val page = query.limit(DELETE_PAGE_SIZE).get(Source.SERVER).await().documents
        if (page.isEmpty()) return
        batch().apply { page.forEach { delete(it.reference) } }.commit().await()
        if (page.size < DELETE_PAGE_SIZE) return
    }
}

/** Chỉ thu hồi phần ảnh của tác giả. Không đụng tới nội dung hội thoại. */
internal suspend fun FirebaseFirestore.detachPhotoReplies(query: Query) {
    while (true) {
        val docs = query.limit(DELETE_PAGE_SIZE).get(Source.SERVER).await().documents
        if (docs.isEmpty()) return
        batch().apply {
            docs.forEach { update(it.reference, "replyTo", FieldValue.delete()) }
        }.commit().await()
        if (docs.size < DELETE_PAGE_SIZE) return
    }
}

/**
 * Khi xóa cả tài khoản, dọn tin trả lời và thông báo một lần ở FirebaseAuthRepository.
 * Khi xóa từng bài, khóa tương tác trước và chỉ bỏ tài liệu gốc sau khi dọn xong.
 * Trả về false nếu chưa xác nhận được việc xóa tệp ảnh trên dịch vụ lưu trữ.
 */
internal suspend fun FirebaseFirestore.deletePostTree(
    post: DocumentReference,
    cloudinary: CloudinaryUploader? = null
): Boolean {
    val owner = runTransaction { tx ->
        val current = tx.get(post)
        if (!current.exists()) return@runTransaction null
        if (current.getString(Fs.STATUS) != "deleting") tx.update(post, Fs.STATUS, "deleting")
        requireNotNull(current.getString(Fs.AUTHOR_ID))
    }.await() ?: return true

    if (cloudinary != null) {
        val chats = collection("conversations").whereArrayContains("members", owner).get(Source.SERVER).await()
        for (chat in chats.documents) {
            detachPhotoReplies(chat.reference.collection("messages")
                .whereEqualTo("replyTo.authorId", owner).whereEqualTo("replyTo.postId", post.id))
        }
        deleteMatching(collection(Fs.USERS).document(owner).collection("notifications")
            .whereEqualTo("postId", post.id))
    }
    deleteMatching(post.collection("comments"))
    deleteMatching(post.collection(Fs.REPOSTS))
    val receipts = post.collection("notificationReceipts").get(Source.SERVER).await().documents
    val imageDeleted = cloudinary?.deletePostImage(post.id) ?: false
    batch().apply {
        receipts.forEach {
            delete(it.reference)
            if (cloudinary != null) delete(collection(Fs.USERS).document(it.id)
                .collection("notifications").document("post_" + post.id))
        }
        delete(post.collection(Fs.PRIVATE).document(Fs.LOCATION))
        delete(post)
    }.commit().await()
    return imageDeleted
}
