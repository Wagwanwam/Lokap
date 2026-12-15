package vn.nhom2.lokap.feature.twinshot.journal

import android.content.Context
import android.graphics.Bitmap
import coil3.ImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import vn.nhom2.lokap.data.local.newImageDraft
import vn.nhom2.lokap.domain.repository.AppException
import vn.nhom2.lokap.domain.repository.PhotoGalleryRepository

/** "Lưu vào máy" cho ảnh mình đã gửi (D9): dùng file trên máy nếu còn, không thì tải lại từ URL của chính mình. */
interface TwinPhotoSaver {
    fun requiresWritePermission(): Boolean
    suspend fun save(localPath: String?, url: String): Result<String>
}

@Singleton
class GalleryTwinPhotoSaver @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val gallery: PhotoGalleryRepository
) : TwinPhotoSaver {
    /** Không cache đĩa lẫn bộ nhớ: bản tải về chỉ là file tạm, xoá ngay sau khi chép vào thư viện. */
    private val loader by lazy {
        ImageLoader.Builder(context).diskCachePolicy(CachePolicy.DISABLED).memoryCachePolicy(CachePolicy.DISABLED).build()
    }

    override fun requiresWritePermission(): Boolean = gallery.requiresWritePermission()

    override suspend fun save(localPath: String?, url: String): Result<String> {
        val local = localPath?.let(::File)?.takeIf { it.isFile && it.length() > 0L }
        if (local != null) return gallery.savePhoto(local.absolutePath)
        val temp = try {
            download(url)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return Result.failure(if (e is AppException) e else AppException("Chưa tải được ảnh, thử lại sau", cause = e))
        }
        return try {
            gallery.savePhoto(temp.absolutePath)
        } finally {
            runCatching { temp.delete() }
        }
    }

    private suspend fun download(url: String): File = withContext(Dispatchers.IO) {
        val request = ImageRequest.Builder(context).data(url).allowHardware(false).build()
        val bitmap = (loader.execute(request) as? SuccessResult)?.image?.toBitmap()
            ?: throw AppException("Chưa tải được ảnh, thử lại sau")
        val file = newImageDraft(context.cacheDir)
        try {
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
            file
        } catch (e: Exception) {
            file.delete()
            throw e
        }
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class TwinJournalModule {
    @Binds
    abstract fun saver(impl: GalleryTwinPhotoSaver): TwinPhotoSaver
}
