package vn.nhom2.lokap.data.local

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import vn.nhom2.lokap.core.audio.VoiceRecorder
import vn.nhom2.lokap.data.repository.clearSingletonImageCaches
import vn.nhom2.lokap.data.worker.UploadPostWorker

/** Thư mục trong cacheDir chứa ảnh đang hiện trên widget. */
internal const val WIDGET_CACHE_DIR = "widget"

/** Dữ liệu của người đang đăng nhập nằm trên máy. Đăng xuất / xoá tài khoản thì xoá sạch. */
@Singleton
class LocalCache @Inject constructor(
    private val dao: PostDao,
    private val workManager: Provider<WorkManager>,
    @ApplicationContext private val context: Context,
    private val refreshThrottles: RefreshThrottles
) {
    /** Ảnh đã xoá EXIF chờ upload (filesDir để hệ thống không tự dọn như cacheDir). */
    val pendingImagesDir: File
        get() = File(context.filesDir, "pending_posts")

    /**
     * Bài đã bấm xoá nhưng máy chủ chưa xác nhận (mất mạng) mà người dùng đăng xuất: Room bị xoá sạch nên chỉ giữ
     * id bài theo tài khoản, lần đăng nhập sau của đúng tài khoản đó xoá tiếp. Không giữ ảnh, chú thích hay toạ độ.
     */
    private val deletePrefs = context.getSharedPreferences("lokap_pending_deletes", Context.MODE_PRIVATE)

    fun pendingServerDeletes(uid: String): Set<String> = deletePrefs.getStringSet(uid, null).orEmpty()

    @Synchronized
    fun forgetPendingDelete(uid: String, postId: String) {
        val rest = pendingServerDeletes(uid) - postId
        deletePrefs.edit { if (rest.isEmpty()) remove(uid) else putStringSet(uid, rest) }
    }

    /** Xoá tài khoản: mọi bài đã bị xoá trên máy chủ, không giữ dấu vết. */
    @Synchronized
    fun forgetPendingDeletes(uid: String) {
        deletePrefs.edit { remove(uid) }
    }

    @Synchronized
    private fun rememberPendingDeletes(byAuthor: Map<String, List<String>>) {
        if (byAuthor.isEmpty()) return
        deletePrefs.edit {
            byAuthor.forEach { (uid, ids) -> putStringSet(uid, pendingServerDeletes(uid) + ids) }
        }
    }

    /** Tăng mỗi lần dọn máy (đăng xuất): việc "mỗi phiên làm 1 lần" dựa vào đây để biết phải làm lại. */
    @Volatile
    var generation: Int = 0
        private set

    suspend fun clear() = withContext(Dispatchers.IO) {
        runCatching { workManager.get().cancelAllWorkByTag(UploadPostWorker.TAG) }
        // Trước khi xoá Room: yêu cầu xoá chưa xong không được mất theo (bài sẽ còn trên máy chủ mãi)
        rememberPendingDeletes(dao.allPendingDeletes().groupBy({ it.authorId }, { it.id }))
        dao.clearAll()
        generation++
        // Máy đã trống: lần mở màn sau phải tải lại dù vừa tải chưa tới 30 giây
        refreshThrottles.resetAll()
        pendingImagesDir.deleteRecursively()
        // Dọn cả bản ghi nháp sót lại nếu phiên trước bị hệ thống đóng.
        deleteImageDrafts(context.cacheDir)
        try {
            clearSingletonImageCaches(context)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Không dọn được cache ảnh", e)
        }
        Unit
    }

    private companion object {
        const val TAG = "LocalCache"
    }
}

/**
 * Xoá ảnh nháp trong cacheDir: lokap_*.jpg (ảnh vừa chụp, ảnh đã lọc màu, ảnh đại diện tạm)
 * thư mục gallery/ (ảnh chép từ thư viện, còn nguyên EXIF có toạ độ GPS), voice kèm ảnh và ảnh bạn bè lưu cho widget.
 */
internal fun deleteImageDrafts(cacheDir: File) {
    cacheDir.listFiles { file -> file.isFile && file.name.startsWith("lokap_") && file.name.endsWith(".jpg") }
        ?.forEach { it.delete() }
    File(cacheDir, "gallery").deleteRecursively()
    File(cacheDir, "voice").listFiles().orEmpty().forEach { VoiceRecorder.discardClip(cacheDir, it.absolutePath) }
    File(cacheDir, WIDGET_CACHE_DIR).deleteRecursively()
}

/** File ảnh tạm có tên mà [deleteImageDrafts] nhận ra: app bị tắt giữa chừng thì đăng xuất vẫn dọn được. */
internal fun newImageDraft(cacheDir: File): File = File.createTempFile("lokap_draft_", ".jpg", cacheDir)
