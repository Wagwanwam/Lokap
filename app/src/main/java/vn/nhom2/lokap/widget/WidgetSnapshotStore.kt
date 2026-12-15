package vn.nhom2.lokap.widget

import android.content.Context
import android.graphics.Bitmap
import java.io.File
import java.util.Properties

/** Ảnh widget đang hiện: của tài khoản nào, bài nào, tên bạn, và file ảnh/avatar đã thu nhỏ. */
internal data class WidgetSnapshot(
    val ownerId: String,
    val postId: String,
    val authorName: String,
    val photo: File,
    val avatar: File?
)

/**
 * Lưu ảnh widget trong cacheDir/widget (không sao lưu, hệ thống dọn được). Worker là nơi ghi duy nhất;
 * ghi ra file tạm rồi đổi tên nên widget đọc cùng lúc không bao giờ thấy ảnh ghi dở.
 */
internal object WidgetSnapshotStore {
    private const val PHOTO = "photo.jpg"
    private const val AVATAR = "avatar.png"
    private const val META = "meta.properties"

    private fun dir(context: Context) = File(context.cacheDir, "widget")

    fun read(context: Context): WidgetSnapshot? = runCatching {
        val dir = dir(context)
        val photo = File(dir, PHOTO).takeIf { it.exists() } ?: return null
        val props = Properties().apply { File(dir, META).inputStream().use { load(it) } }
        WidgetSnapshot(
            ownerId = props.getProperty("ownerId") ?: return null,
            postId = props.getProperty("postId") ?: return null,
            authorName = props.getProperty("authorName").orEmpty(),
            photo = photo,
            avatar = File(dir, AVATAR).takeIf { it.exists() }
        )
    }.getOrNull()

    fun write(context: Context, ownerId: String, postId: String, authorName: String, photo: Bitmap, avatar: Bitmap?) {
        val dir = dir(context).apply { mkdirs() }
        replace(File(dir, PHOTO)) { out -> photo.compress(Bitmap.CompressFormat.JPEG, 85, out) }
        if (avatar != null) {
            replace(File(dir, AVATAR)) { out -> avatar.compress(Bitmap.CompressFormat.PNG, 100, out) }
        } else {
            File(dir, AVATAR).delete()
        }
        val props = Properties().apply {
            setProperty("ownerId", ownerId)
            setProperty("postId", postId)
            setProperty("authorName", authorName)
        }
        replace(File(dir, META)) { out -> props.store(out, null) }
    }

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
