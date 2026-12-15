package vn.nhom2.lokap.feature.region

import java.time.Instant
import vn.nhom2.lokap.BuildConfig
import vn.nhom2.lokap.core.common.formatTimeAgo
import vn.nhom2.lokap.domain.model.Post
import vn.nhom2.lokap.feature.passport.passportPosts

/**
 * Dấu "ĐÃ ĐẾN" trên bìa album vùng và bảng vùng của Bản đồ (LK-38): người đang đăng nhập có bài của chính mình
 * ở đúng vùng. Lọc bài giống Hồ sơ đếm "x/34 tỉnh" ([passportPosts]: đã gửi xong, không tính bài gửi riêng).
 * Không phụ thuộc bộ lọc đang chọn và không tính ảnh của người khác.
 */
internal fun hasVisitedRegion(posts: List<Post>, userId: String?, level: String, code: String): Boolean {
    if (userId.isNullOrBlank() || code.isBlank()) return false
    val ward = level.equals("WARD", ignoreCase = true)
    return passportPosts(posts.filter { it.author.id == userId }).any { post ->
        if (ward) post.location.wardCode == code else post.location.provinceCode == code
    }
}

/**
 * Trang tải Lokap: GitHub Releases của repo mà trình cập nhật trong app (AppUpdater) đọc bản mới.
 * Repo trống thì không kèm link.
 */
internal fun lokapDownloadUrl(repo: String = BuildConfig.GITHUB_REPO): String? =
    repo.trim().takeIf { it.isNotEmpty() }?.let { "https://github.com/$it/releases" }

/** Lời gửi qua bảng chia sẻ của Android khi chạm nút Chia sẻ trên album vùng (LK-39). */
internal fun regionShareText(regionName: String, photoCount: Int, downloadUrl: String?): String = buildString {
    val name = regionName.trim().ifEmpty { "khu vực này" }
    append(
        if (photoCount > 0) "Album $name trên Lokap có $photoCount khoảnh khắc."
        else "Album $name trên Lokap đang chờ khoảnh khắc đầu tiên."
    )
    downloadUrl?.takeIf { it.isNotBlank() }?.let { append("\nTải Lokap: ").append(it) }
}

/** Tên cho trợ năng của một ô ảnh trong album (LK-42): chú thích, thiếu thì tên người chụp + thời gian. */
internal fun regionPhotoDescription(post: Post, now: Instant): String {
    post.caption?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    val author = post.author.displayName.trim().ifEmpty {
        post.author.username.trim().takeIf { it.isNotEmpty() }?.let { "@$it" }.orEmpty()
    }
    val time = formatTimeAgo(post.takenAt, now)
    return if (author.isEmpty()) "Ảnh chụp $time" else "Ảnh của $author, $time"
}
