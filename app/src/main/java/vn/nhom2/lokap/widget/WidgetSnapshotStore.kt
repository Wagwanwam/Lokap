package vn.nhom2.lokap.widget

import android.content.Context
import android.graphics.Bitmap
import java.io.File
import java.util.Properties
import vn.nhom2.lokap.data.local.WIDGET_CACHE_DIR
import vn.nhom2.lokap.domain.model.Post

/** Ảnh widget đang hiện: của tài khoản nào, bài nào, của bạn nào, và file ảnh/avatar đã thu nhỏ. */
internal data class WidgetSnapshot(
    val ownerId: String,
    val postId: String,
    val authorId: String,
    val authorName: String,
    val photo: File,
    val avatar: File?
) {
    val shown: ShownPhoto get() = ShownPhoto(ownerId, postId, authorId)
}

/**
 * Lưu ảnh widget trong cacheDir/widget (không sao lưu, hệ thống dọn được). Worker là nơi ghi duy nhất;
 * ghi ra file tạm rồi đổi tên nên widget đọc cùng lúc không bao giờ thấy ảnh ghi dở.
 * Ghi và xoá dùng chung khoá: đăng xuất vừa xoá xong thì worker đang chạy dở không ghi ảnh cũ trở lại.
 */
internal object WidgetSnapshotStore {
    private const val PHOTO = "photo.jpg"
    private const val AVATAR = "avatar.png"
    private const val META = "meta.properties"

    private fun dir(context: Context) = File(context.cacheDir, WIDGET_CACHE_DIR)

    @Synchronized
    fun read(context: Context): WidgetSnapshot? = runCatching {
        val dir = dir(context)
        val photo = File(dir, PHOTO).takeIf { it.exists() } ?: return null
        val props = Properties().apply { File(dir, META).inputStream().use { load(it) } }
        WidgetSnapshot(
            ownerId = props.getProperty("ownerId") ?: return null,
            postId = props.getProperty("postId") ?: return null,
            authorId = props.getProperty("authorId") ?: return null,
            authorName = props.getProperty("authorName").orEmpty(),
            photo = photo,
            avatar = File(dir, AVATAR).takeIf { it.exists() }
        )
    }.getOrNull()

    /** [allowed] được hỏi trong khoá, ngay trước khi ghi. Trả về false nếu không ghi. */
    @Synchronized
    fun write(
        context: Context,
        ownerId: String,
        post: Post,
        photo: Bitmap,
        avatar: Bitmap?,
        allowed: () -> Boolean
    ): Boolean {
        if (!allowed()) return false
        return runCatching { writeFiles(context, ownerId, post, photo, avatar) }.isSuccess
    }

    private fun writeFiles(context: Context, ownerId: String, post: Post, photo: Bitmap, avatar: Bitmap?) {
        val dir = dir(context).apply { mkdirs() }
        replace(File(dir, PHOTO)) { out -> photo.compress(Bitmap.CompressFormat.JPEG, 85, out) }
        if (avatar != null) {
            replace(File(dir, AVATAR)) { out -> avatar.compress(Bitmap.CompressFormat.PNG, 100, out) }
        } else {
            File(dir, AVATAR).delete()
        }
        val props = Properties().apply {
            setProperty("ownerId", ownerId)
            setProperty("postId", post.id)
            setProperty("authorId", post.author.id)
            setProperty("authorName", post.author.displayName)
        }
        replace(File(dir, META)) { out -> props.store(out, null) }
    }

    @Synchronized
    fun clear(context: Context) {
        dir(context).deleteRecursively()
    }

    private fun replace(target: File, write: (java.io.OutputStream) -> Unit) {
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.outputStream().use(write)
        if (!tmp.renameTo(target)) {
            target.delete()
            tmp.renameTo(target)
        }
    }
}
