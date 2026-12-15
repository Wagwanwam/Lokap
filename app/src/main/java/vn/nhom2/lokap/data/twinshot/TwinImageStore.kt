package vn.nhom2.lokap.data.twinshot

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import vn.nhom2.lokap.data.city.CityImageStore
import vn.nhom2.lokap.domain.repository.AppException

/**
 * Ảnh TwinShot trên máy (CONTRACT §2.5): ảnh vừa chụp nằm tạm trong cacheDir, khi bấm "Gửi" được vẽ lại thành JPEG mới
 * ở `filesDir/twinshot/<uid>/<requestId>.jpg` (không nằm trong cache nên không bị dọn khi máy thiếu chỗ). Giữ tỉ lệ,
 * xoay theo EXIF, cạnh dài tối đa [MAX_EDGE]; JPEG vẽ lại không mang EXIF nên không còn GPS hay giờ chụp gốc.
 * Cách làm giống [CityImageStore].
 */
@Singleton
class TwinImageStore @Inject constructor(@ApplicationContext private val context: Context) {

    private fun root(): File = File(context.filesDir, ROOT)

    fun dir(uid: String): File = File(root(), uid).apply { mkdirs() }

    fun file(uid: String, requestId: String): File = File(dir(uid), "$requestId.jpg")

    /** Vẽ lại ảnh chụp [capturePath] (phải nằm trong cacheDir) vào thư mục của [uid]. Xoá file tạm khi đã chép xong. */
    suspend fun import(uid: String, requestId: String, capturePath: String): File = withContext(Dispatchers.IO) {
        val capture = File(capturePath)
        if (!capture.canonicalPath.startsWith(context.cacheDir.canonicalPath + File.separator) || capture.length() == 0L) {
            throw AppException("Không đọc được ảnh vừa chụp")
        }
        val out = file(uid, requestId)
        try {
            reencode(capture, out)
        } catch (e: Exception) {
            out.delete()
            throw e
        }
        capture.delete()
        out
    }

    /** Chỉ xoá trong thư mục TwinShot của app. */
    fun delete(path: String) {
        val file = File(path)
        if (file.canonicalPath.startsWith(root().canonicalPath + File.separator)) file.delete()
    }

    private fun reencode(input: File, output: File) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(input.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw AppException("Không đọc được ảnh vừa chụp")
        val options = BitmapFactory.Options().apply {
            inSampleSize = CityImageStore.sampleSize(bounds.outWidth, bounds.outHeight, MAX_EDGE)
        }
        val decoded = BitmapFactory.decodeFile(input.absolutePath, options) ?: throw AppException("Không đọc được ảnh vừa chụp")
        val (w, h) = CityImageStore.targetSize(decoded.width, decoded.height, MAX_EDGE)
        val matrix = orientation(input).apply { preScale(w / decoded.width.toFloat(), h / decoded.height.toFloat()) }
        val drawn = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        try {
            output.outputStream().use { drawn.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }
        } finally {
            if (drawn !== decoded) drawn.recycle()
            decoded.recycle()
        }
    }

    private fun orientation(input: File) = Matrix().apply {
        val value = runCatching {
            ExifInterface(input.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        when (value) {
            ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { postRotate(90f); postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { postRotate(270f); postScale(-1f, 1f) }
        }
    }

    companion object {
        const val ROOT = "twinshot"
        const val MAX_EDGE = 1600
        const val QUALITY = 85
    }
}
