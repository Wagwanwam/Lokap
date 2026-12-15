package vn.nhom2.lokap.data.city

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.media.ExifInterface
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import vn.nhom2.lokap.data.local.newImageDraft
import vn.nhom2.lokap.domain.repository.AppException

/**
 * Ảnh tư liệu trên máy. Ảnh chọn từ máy được chép tạm bằng [newImageDraft] (đăng xuất là dọn), rồi vẽ lại
 * thành JPEG mới trong `filesDir/city/<uid>/`: giữ tỉ lệ (không cắt vuông như ảnh bài), xoay theo EXIF,
 * cạnh dài tối đa [MAX_EDGE]. JPEG vẽ lại không mang EXIF nên không còn toạ độ GPS hay ngày chụp gốc.
 */
@Singleton
class CityImageStore @Inject constructor(@ApplicationContext private val context: Context) {

    fun dir(uid: String): File = File(context.filesDir, "city/$uid").apply { mkdirs() }

    suspend fun importDraft(uid: String, draftId: String, uri: String): File = withContext(Dispatchers.IO) {
        val temp = newImageDraft(context.cacheDir)
        try {
            val input = context.contentResolver.openInputStream(Uri.parse(uri)) ?: throw AppException("Không mở được ảnh này")
            input.use { source -> temp.outputStream().use { source.copyTo(it) } }
            if (temp.length() == 0L) throw AppException("Ảnh trống, chọn ảnh khác")
            val out = File(dir(uid), "$draftId.jpg")
            reencode(temp, out)
            out
        } finally {
            temp.delete()
        }
    }

    /** Ảnh vừa chụp ở màn chụp tiếp (file tạm trong cache): vẽ lại vào thư mục tư liệu, xoá file tạm. */
    suspend fun importCapture(uid: String, id: String, capturePath: String): File = withContext(Dispatchers.IO) {
        val capture = File(capturePath)
        try {
            if (!capture.canonicalPath.startsWith(context.cacheDir.canonicalPath) || capture.length() == 0L) {
                throw AppException("Không đọc được ảnh vừa chụp")
            }
            File(dir(uid), "$id.jpg").also { reencode(capture, it) }
        } finally {
            capture.delete()
        }
    }

    fun delete(path: String) {
        val file = File(path)
        // Chỉ xoá trong thư mục tư liệu của app
        if (file.canonicalPath.startsWith(File(context.filesDir, "city").canonicalPath)) file.delete()
    }

    private fun reencode(input: File, output: File) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(input.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw AppException("Không đọc được ảnh này")
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, MAX_EDGE) }
        val decoded = BitmapFactory.decodeFile(input.absolutePath, options) ?: throw AppException("Không đọc được ảnh này")
        val (w, h) = targetSize(decoded.width, decoded.height, MAX_EDGE)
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
        const val MAX_EDGE = 1600
        const val QUALITY = 85

        /** inSampleSize lớn nhất (luỹ thừa 2) mà cạnh dài vẫn ≥ [maxEdge]: đỡ tốn bộ nhớ khi giải mã ảnh lớn. */
        fun sampleSize(width: Int, height: Int, maxEdge: Int): Int {
            var sample = 1
            while (maxOf(width, height) / (sample * 2) >= maxEdge) sample *= 2
            return sample
        }

        /** Thu nhỏ giữ tỉ lệ để cạnh dài ≤ [maxEdge]; ảnh nhỏ hơn giữ nguyên. */
        fun targetSize(width: Int, height: Int, maxEdge: Int): Pair<Int, Int> {
            val long = maxOf(width, height)
            if (long <= maxEdge) return width to height
            val scale = maxEdge.toDouble() / long
            return maxOf(1, Math.round(width * scale).toInt()) to maxOf(1, Math.round(height * scale).toInt())
        }
    }
}
