package vn.nhom2.lokap.data.repository

import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FirebaseFirestore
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

/**
 * Dùng chung khi xoá một bài và xoá tài khoản. Mỗi lô chỉ xét quyền trên một bài cha.
 * Khoá tương tác mới trước khi dọn. Nếu bị ngắt, tác giả vẫn có thể tiếp tục trên bài đang xoá.
 * Phiếu báo cáo được giữ theo chính sách. Biên nhận chỉ được xoá cùng lô với bài cha.
 */
internal suspend fun FirebaseFirestore.deletePostTree(post: DocumentReference) {
    val exists = runTransaction { tx ->
        val current = tx.get(post)
        if (!current.exists()) return@runTransaction false
        if (current.getString(Fs.STATUS) != "deleting") tx.update(post, Fs.STATUS, "deleting")
        true
    }.await()
    if (!exists) return

    deleteMatching(post.collection("comments"))
    deleteMatching(post.collection(Fs.REPOSTS))
    val receipts = post.collection("notificationReceipts").get(Source.SERVER).await().documents
    batch().apply {
        receipts.forEach { delete(it.reference) }
        delete(post.collection(Fs.PRIVATE).document(Fs.LOCATION))
        delete(post)
    }.commit().await()
}
