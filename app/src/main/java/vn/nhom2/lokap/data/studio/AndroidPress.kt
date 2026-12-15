package vn.nhom2.lokap.data.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.net.Uri
import android.provider.DocumentsContract
import coil3.ImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Precision
import coil3.size.Scale
import coil3.size.Size
import coil3.toBitmap
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import vn.nhom2.lokap.domain.studio.*

internal fun photoData(path: String): Any = if (path.startsWith("/")) File(path) else path

@Singleton
class AndroidPress @Inject constructor(@param:ApplicationContext private val context: Context) : Press {
    // Bộ tải riêng: bộ tải chung của app có thể đang hạ chất lượng ảnh theo chế độ tiết kiệm dữ liệu.
    private val loader by lazy {
        ImageLoader.Builder(context).diskCachePolicy(CachePolicy.DISABLED).memoryCachePolicy(CachePolicy.DISABLED).build()
    }

    private suspend fun load(path: String, size: Size): Bitmap? {
        val request = ImageRequest.Builder(context).data(photoData(path)).size(size).scale(Scale.FILL)
            .precision(Precision.INEXACT).allowHardware(false).build()
        return (loader.execute(request) as? SuccessResult)?.image?.toBitmap()
    }

    override suspend fun size(path: String): Pixels? = withContext(Dispatchers.IO) {
        if (path.startsWith("/")) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            if (bounds.outWidth > 0) Pixels(bounds.outWidth, bounds.outHeight) else null
        } else load(path, Size.ORIGINAL)?.let { Pixels(it.width, it.height) }
    }

    override fun overflows(book: Book, page: Page, line: Int, material: Material) =
        BookPainter.overflows(book.paper, page, line, material.words)

    override suspend fun print(book: Book, material: Material, out: File) = withContext(Dispatchers.Default) {
        val width = pixelsFor(book.paper.width)
        val height = pixelsFor(book.paper.height)
        PdfWriter(out.outputStream().buffered()).use { pdf ->
            book.pages.forEachIndexed { index, page ->
                ensureActive()
                val frames = page.frames()
                val images = page.photos.filterKeys { it in frames.indices }.mapNotNull { (slot, placed) ->
                    val path = material.photos[placed.photo] ?: return@mapNotNull null
                    val need = BookPainter.need(frames[slot], book.paper, width, placed.crop.zoom)
                    // Thiếu ảnh mà vẫn ra tệp thì người in không biết trang bị hỏng.
                    slot to (load(path, Size(need.width, need.height)) ?: throw IOException("Không tải được ảnh trang ${index + 1}"))
                }.toMap()
                val sheet = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                try {
                    BookPainter.draw(Canvas(sheet), width.toFloat(), book, page, index + 1, material, editing = false) { images[it] }
                    val jpeg = ByteArrayOutputStream().also { sheet.compress(Bitmap.CompressFormat.JPEG, 95, it) }.toByteArray()
                    pdf.page(jpeg, Pixels(width, height), book.paper.width, book.paper.height)
                } finally {
                    sheet.recycle()
                }
            }
        }
    }

    override suspend fun copy(file: File, uri: String) = withContext(Dispatchers.IO) {
        val target = context.contentResolver.openOutputStream(Uri.parse(uri), "w") ?: throw IOException("Không ghi được tệp")
        target.use { to -> file.inputStream().use { it.copyTo(to) } }
        Unit
    }

    override suspend fun discard(uri: String) = withContext(Dispatchers.IO) {
        runCatching { DocumentsContract.deleteDocument(context.contentResolver, Uri.parse(uri)) }
        Unit
    }
}
