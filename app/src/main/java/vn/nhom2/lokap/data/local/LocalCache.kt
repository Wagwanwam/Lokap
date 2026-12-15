package vn.nhom2.lokap.data.local

import android.content.Context
import android.util.Log
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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

    suspend fun clear() = withContext(Dispatchers.IO) {
        runCatching { workManager.get().cancelAllWorkByTag(UploadPostWorker.TAG) }
        dao.clearAll()
        // Máy đã trống: lần mở màn sau phải tải lại dù vừa tải chưa tới 30 giây
        refreshThrottles.resetAll()
        pendingImagesDir.deleteRecursively()
        // Ảnh của người vừa đăng xuất: ảnh nháp camera, bản chép từ thư viện (còn EXIF GPS), ảnh đã tải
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
 * thư mục gallery/ (ảnh chép từ thư viện, còn nguyên EXIF có toạ độ GPS) và ảnh bạn bè lưu cho widget.
 */
internal fun deleteImageDrafts(cacheDir: File) {
    cacheDir.listFiles { file -> file.isFile && file.name.startsWith("lokap_") && file.name.endsWith(".jpg") }
        ?.forEach { it.delete() }
    File(cacheDir, "gallery").deleteRecursively()
    File(cacheDir, WIDGET_CACHE_DIR).deleteRecursively()
}

/** File ảnh tạm có tên mà [deleteImageDrafts] nhận ra: app bị tắt giữa chừng thì đăng xuất vẫn dọn được. */
internal fun newImageDraft(cacheDir: File): File = File.createTempFile("lokap_draft_", ".jpg", cacheDir)
